package com.jetpackduba.gitnuro.data.git.stash

import org.eclipse.jgit.api.GitCommand
import org.eclipse.jgit.api.errors.JGitInternalException
import org.eclipse.jgit.api.errors.NoHeadException
import org.eclipse.jgit.api.errors.UnmergedPathsException
import org.eclipse.jgit.diff.RawText
import org.eclipse.jgit.diff.RawTextComparator
import org.eclipse.jgit.dircache.DirCacheCheckout
import org.eclipse.jgit.dircache.DirCacheEditor
import org.eclipse.jgit.dircache.DirCacheEntry
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.errors.UnmergedPathException
import org.eclipse.jgit.internal.JGitText
import org.eclipse.jgit.lib.*
import org.eclipse.jgit.merge.MergeAlgorithm
import org.eclipse.jgit.merge.MergeFormatter
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.*
import org.eclipse.jgit.treewalk.TreeWalk.OperationType
import org.eclipse.jgit.treewalk.filter.PathFilterGroup
import org.eclipse.jgit.treewalk.filter.TreeFilter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

private const val MSG_INDEX = "index on %s: %s %s"
private const val MSG_WORKING_DIR = "WIP on %s: %s %s"

/**
 * Thrown when a file has unstaged changes that overlap its staged changes, so the staged changes can't be removed
 * from the working tree without losing work. Nothing is modified when this is thrown.
 */
class StagedStashOverlapException(val paths: List<String>) :
    Exception("Staged and unstaged changes overlap in: ${paths.joinToString()}")

/**
 * Equivalent to `git stash push --staged`: only the staged changes are stashed and then removed from the index and
 * the working tree. Unstaged and untracked changes are kept, also when a file has both staged and unstaged changes
 * (the staged changes are removed from the working tree with a 3-way merge).
 *
 * The stash keeps Git's standard layout, so it can be applied by Gitnuro, JGit or the git CLI.
 */
class StagedStashCreateCommand(
    repository: Repository,
    private val message: String?,
    private val person: PersonIdent = PersonIdent(repository),
) : GitCommand<RevCommit?>(repository) {

    /** What to leave in the working tree for a staged path once its staged changes are stashed */
    private sealed interface WorkTreeAction {
        data object Keep : WorkTreeAction
        data object Delete : WorkTreeAction
        class Write(val blobId: ObjectId, val metadata: DirCacheCheckout.CheckoutMetadata) : WorkTreeAction
    }

    private class StagedChange(
        val path: String,
        val headEntry: Pair<ObjectId, FileMode>?,
        val workTreeAction: WorkTreeAction,
    )

    override fun call(): RevCommit? {
        checkCallable()

        val head = repo.exactRef(Constants.HEAD)
        if (head?.objectId == null) throw NoHeadException(JGitText.get().headRequiredToStash)

        try {
            repo.newObjectReader().use { reader ->
                val headCommit = RevWalk(reader).use { it.parseCommit(head.objectId) }
                val stashCommitId: ObjectId

                val cache = repo.lockDirCache()
                try {
                    repo.newObjectInserter().use { inserter ->
                        val stagedPaths = findStagedPaths(reader, headCommit, cache)
                        if (stagedPaths.isEmpty()) return null

                        // Everything is computed before writing anything, so a failure leaves the repository untouched
                        val changes = planChanges(reader, inserter, headCommit, cache, stagedPaths)

                        val branch = Repository.shortenRefName(head.target.name)
                        val abbrev = headCommit.abbreviate(Constants.OBJECT_ID_ABBREV_STRING_LENGTH).name()
                        val shortMessage = headCommit.shortMessage

                        // Like git, both the index and working tree commits contain the current index
                        val indexTree = cache.writeTree(inserter)

                        val builder = CommitBuilder().apply {
                            author = person
                            committer = person
                        }
                        builder.setParentId(headCommit)
                        builder.setTreeId(indexTree)
                        builder.message = MSG_INDEX.format(branch, abbrev, shortMessage)
                        val indexCommit = inserter.insert(builder)

                        builder.setParentIds(headCommit, indexCommit)
                        builder.setTreeId(indexTree)
                        builder.message = message ?: MSG_WORKING_DIR.format(branch, abbrev, shortMessage)
                        stashCommitId = inserter.insert(builder)
                        inserter.flush()

                        updateStashRef(stashCommitId, builder.message)

                        // Remove the staged changes from the index...
                        cache.editor().apply {
                            changes.forEach { change ->
                                val headEntry = change.headEntry
                                if (headEntry == null) {
                                    add(DirCacheEditor.DeletePath(change.path))
                                } else {
                                    add(object : DirCacheEditor.PathEdit(change.path) {
                                        override fun apply(ent: DirCacheEntry) {
                                            ent.fileMode = headEntry.second
                                            ent.setObjectId(headEntry.first)
                                            // The working tree file changes later: force a content check
                                            ent.smudgeRacilyClean()
                                        }
                                    })
                                }
                            }
                            finish()
                        }
                        cache.write()
                        cache.commit()

                        // ...and from the working tree
                        applyWorkTreeActions(reader, changes)
                    }
                } finally {
                    cache.unlock()
                }

                return RevWalk(reader).use { it.parseCommit(stashCommitId) }
            }
        } catch (e: IOException) {
            throw JGitInternalException(JGitText.get().stashFailed, e)
        }
    }

    private fun findStagedPaths(
        reader: ObjectReader,
        headCommit: RevCommit,
        cache: org.eclipse.jgit.dircache.DirCache,
    ): List<String> {
        val paths = mutableListOf<String>()

        TreeWalk(repo, reader).use { treeWalk ->
            treeWalk.isRecursive = true
            treeWalk.addTree(headCommit.tree)
            treeWalk.addTree(DirCacheIterator(cache))
            treeWalk.filter = TreeFilter.ANY_DIFF

            while (treeWalk.next()) {
                val indexEntry = treeWalk.getTree(1, DirCacheIterator::class.java)?.dirCacheEntry
                if (indexEntry != null && !indexEntry.isMerged) {
                    throw UnmergedPathsException(UnmergedPathException(indexEntry))
                }
                paths += treeWalk.pathString
            }
        }

        return paths
    }

    private fun planChanges(
        reader: ObjectReader,
        inserter: ObjectInserter,
        headCommit: RevCommit,
        cache: org.eclipse.jgit.dircache.DirCache,
        stagedPaths: List<String>,
    ): List<StagedChange> {
        val changes = mutableListOf<StagedChange>()
        val overlapping = mutableListOf<String>()

        TreeWalk(repo, reader).use { treeWalk ->
            treeWalk.operationType = OperationType.CHECKOUT_OP
            treeWalk.isRecursive = true
            treeWalk.addTree(headCommit.tree)
            treeWalk.addTree(DirCacheIterator(cache))
            treeWalk.addTree(FileTreeIterator(repo))
            treeWalk.getTree(2, FileTreeIterator::class.java).setDirCacheIterator(treeWalk, 1)
            treeWalk.filter = PathFilterGroup.createFromStrings(stagedPaths)

            val stagedSet = stagedPaths.toSet()

            while (treeWalk.next()) {
                val path = treeWalk.pathString
                if (path !in stagedSet) continue

                val headIterator = treeWalk.getTree(0, AbstractTreeIterator::class.java)
                val indexIterator = treeWalk.getTree(1, DirCacheIterator::class.java)
                val workTreeIterator = treeWalk.getTree(2, WorkingTreeIterator::class.java)

                val headEntry = headIterator?.let { it.entryObjectId to it.entryFileMode }
                val metadata = DirCacheCheckout.CheckoutMetadata(
                    treeWalk.getEolStreamType(OperationType.CHECKOUT_OP),
                    treeWalk.getFilterCommand(Constants.ATTR_FILTER_TYPE_SMUDGE),
                )

                val action = when {
                    // Staged deletion: the file is restored unless it still exists in the working tree
                    indexIterator == null ->
                        if (workTreeIterator == null && headEntry != null) WorkTreeAction.Write(headEntry.first, metadata)
                        else WorkTreeAction.Keep

                    // Deleted after staging: keep the unstaged deletion
                    workTreeIterator == null -> WorkTreeAction.Keep

                    // No unstaged changes on top of the staged ones: back to HEAD
                    workTreeIterator.idEqual(indexIterator) ->
                        if (headEntry != null) WorkTreeAction.Write(headEntry.first, metadata) else WorkTreeAction.Delete

                    // Staged and unstaged changes in the same file: keep only the unstaged ones
                    else -> {
                        val merged = mergeKeepingUnstaged(
                            base = reader.open(indexIterator.entryObjectId).bytes,
                            workTree = workTreeIterator.openEntryStream().use { it.readBytes() },
                            head = headEntry?.let { reader.open(it.first).bytes } ?: ByteArray(0),
                        )

                        if (merged == null) {
                            overlapping += path
                            WorkTreeAction.Keep
                        } else {
                            WorkTreeAction.Write(inserter.insert(Constants.OBJ_BLOB, merged), metadata)
                        }
                    }
                }

                changes += StagedChange(path, headEntry, action)
            }
        }

        if (overlapping.isNotEmpty()) throw StagedStashOverlapException(overlapping)

        return changes
    }

    /**
     * 3-way merge that removes the staged changes (base = index) from the working tree content, leaving it as
     * HEAD + unstaged changes. Returns null if the changes overlap or the file is binary.
     */
    private fun mergeKeepingUnstaged(
        base: ByteArray,
        workTree: ByteArray,
        head: ByteArray,
    ): ByteArray? {
        if (RawText.isBinary(base) || RawText.isBinary(workTree) || RawText.isBinary(head)) return null

        val result = MergeAlgorithm().merge(
            RawTextComparator.DEFAULT,
            RawText(base),
            RawText(workTree),
            RawText(head),
        )

        if (result.containsConflicts()) return null

        return ByteArrayOutputStream().use { out ->
            MergeFormatter().formatMerge(out, result, listOf("index", "worktree", "HEAD"), Charsets.UTF_8)
            out.toByteArray()
        }
    }

    private fun applyWorkTreeActions(reader: ObjectReader, changes: List<StagedChange>) {
        val workTree = repo.workTree
        val options = repo.config.get(WorkingTreeOptions.KEY)

        changes.forEach { change ->
            val file = File(workTree, change.path)

            when (val action = change.workTreeAction) {
                WorkTreeAction.Keep -> Unit
                WorkTreeAction.Delete -> if (file.delete()) deleteEmptyParents(file.parentFile, workTree)
                is WorkTreeAction.Write -> {
                    file.parentFile.mkdirs()
                    file.outputStream().use { out ->
                        DirCacheCheckout.getContent(
                            repo, change.path, action.metadata, reader.open(action.blobId), options, out,
                        )
                    }
                    // Keep the executable bit as it is in HEAD
                    change.headEntry?.let { (_, mode) ->
                        if (mode == FileMode.EXECUTABLE_FILE) repo.fs.setExecute(file, true)
                    }
                }
            }
        }
    }

    private fun deleteEmptyParents(directory: File?, workTree: File) {
        var current = directory
        while (current != null && current != workTree && current.list()?.isEmpty() == true) {
            current.delete()
            current = current.parentFile
        }
    }

    private fun updateStashRef(commitId: ObjectId, refLogMessage: String) {
        val currentRef = repo.findRef(Constants.R_STASH)
        val refUpdate = repo.updateRef(Constants.R_STASH)
        refUpdate.setNewObjectId(commitId)
        refUpdate.refLogIdent = person
        refUpdate.setRefLogMessage(refLogMessage, false)
        refUpdate.setForceRefLog(true)
        refUpdate.setExpectedOldObjectId(currentRef?.objectId ?: ObjectId.zeroId())
        refUpdate.forceUpdate()
    }
}
