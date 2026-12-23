package com.jetpackduba.gitnuro.data.git.stash

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.GitCommand
import org.eclipse.jgit.api.errors.JGitInternalException
import org.eclipse.jgit.api.errors.NoHeadException
import org.eclipse.jgit.api.errors.UnmergedPathsException
import org.eclipse.jgit.dircache.DirCache
import org.eclipse.jgit.dircache.DirCacheEditor
import org.eclipse.jgit.dircache.DirCacheEntry
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.errors.UnmergedPathException
import org.eclipse.jgit.internal.JGitText
import org.eclipse.jgit.lib.*
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.AbstractTreeIterator
import org.eclipse.jgit.treewalk.FileTreeIterator
import org.eclipse.jgit.treewalk.TreeWalk
import org.eclipse.jgit.treewalk.WorkingTreeIterator
import org.eclipse.jgit.treewalk.filter.AndTreeFilter
import org.eclipse.jgit.treewalk.filter.IndexDiffFilter
import org.eclipse.jgit.treewalk.filter.PathFilterGroup
import java.io.File
import java.io.IOException

private const val MSG_INDEX = "index on %s: %s %s"
private const val MSG_UNTRACKED = "untracked files on %s: %s %s"
private const val MSG_WORKING_DIR = "WIP on %s: %s %s"

/**
 * Equivalent to `git stash push --include-untracked -- <paths>`: only the given paths (files or directories)
 * are stashed, both their staged and unstaged changes, and then they are restored to HEAD.
 * The rest of the working tree and index is left untouched.
 *
 * The stash commits keep Git's standard layout (W commit with parents HEAD, index commit and optionally the
 * untracked commit), so these stashes can be applied by Gitnuro, JGit or the git CLI.
 */
class PathsStashCreateCommand(
    repository: Repository,
    private val paths: List<String>,
    private val message: String?,
    private val person: PersonIdent = PersonIdent(repository),
) : GitCommand<RevCommit?>(repository) {

    private class Change(
        val path: String,
        val inHead: Boolean,
        /** Index entry, null if the file is not in the index (deleted or untracked) */
        val indexEntry: DirCacheEntry?,
        /** Working tree entry, null if the file does not exist in the working tree */
        val workTreeEntry: DirCacheEntry?,
    ) {
        val isUntracked get() = !inHead && indexEntry == null
    }

    override fun call(): RevCommit? {
        checkCallable()
        require(paths.isNotEmpty()) { "At least one path is required" }

        val head = repo.exactRef(Constants.HEAD)
        if (head?.objectId == null) throw NoHeadException(JGitText.get().headRequiredToStash)

        try {
            repo.newObjectReader().use { reader ->
                val headCommit = RevWalk(reader).use { it.parseCommit(head.objectId) }
                val stashCommitId: ObjectId

                repo.newObjectInserter().use { inserter ->
                    val changes = collectChanges(reader, inserter, headCommit)
                    if (changes.isEmpty()) return null

                    val branch = Repository.shortenRefName(head.target.name)
                    val abbrev = headCommit.abbreviate(Constants.OBJECT_ID_ABBREV_STRING_LENGTH).name()
                    val shortMessage = headCommit.shortMessage

                    // Index commit: HEAD + staged state of the selected paths
                    val cache = DirCache.newInCore()
                    cache.builder().apply {
                        addTree(ByteArray(0), DirCacheEntry.STAGE_0, reader, headCommit.tree)
                        finish()
                    }
                    cache.editor().apply {
                        changes.filterNot { it.isUntracked }.forEach { change ->
                            val entry = change.indexEntry
                            if (entry != null) add(setEntry(entry)) else add(DirCacheEditor.DeletePath(change.path))
                        }
                        finish()
                    }

                    val builder = newCommitBuilder()
                    builder.setParentId(headCommit)
                    builder.setTreeId(cache.writeTree(inserter))
                    builder.message = MSG_INDEX.format(branch, abbrev, shortMessage)
                    val indexCommit = inserter.insert(builder)

                    // Untracked commit (no parents), only if untracked files were selected
                    val untracked = changes.filter { it.isUntracked }.mapNotNull { it.workTreeEntry }
                    val untrackedCommit = if (untracked.isNotEmpty()) {
                        val untrackedCache = DirCache.newInCore()
                        untrackedCache.builder().apply {
                            // Already in the canonical order given by the TreeWalk
                            untracked.forEach { add(it) }
                            finish()
                        }
                        builder.setParentIds()
                        builder.setTreeId(untrackedCache.writeTree(inserter))
                        builder.message = MSG_UNTRACKED.format(branch, abbrev, shortMessage)
                        inserter.insert(builder)
                    } else null

                    // Working tree commit: index commit + working tree state of the selected tracked paths
                    cache.editor().apply {
                        changes.filterNot { it.isUntracked }.forEach { change ->
                            val entry = change.workTreeEntry
                            if (entry != null) add(setEntry(entry)) else add(DirCacheEditor.DeletePath(change.path))
                        }
                        finish()
                    }

                    builder.setParentId(headCommit)
                    builder.addParentId(indexCommit)
                    if (untrackedCommit != null) builder.addParentId(untrackedCommit)
                    builder.setTreeId(cache.writeTree(inserter))
                    builder.message = message ?: MSG_WORKING_DIR.format(branch, abbrev, shortMessage)
                    stashCommitId = inserter.insert(builder)
                    inserter.flush()

                    updateStashRef(stashCommitId, builder.message)

                    restorePaths(headCommit, changes)
                }

                return RevWalk(reader).use { it.parseCommit(stashCommitId) }
            }
        } catch (e: IOException) {
            throw JGitInternalException(JGitText.get().stashFailed, e)
        }
    }

    private fun collectChanges(reader: ObjectReader, inserter: ObjectInserter, headCommit: RevCommit): List<Change> {
        val changes = mutableListOf<Change>()
        val dirCache = repo.readDirCache()

        TreeWalk(repo, reader).use { treeWalk ->
            treeWalk.isRecursive = true
            treeWalk.addTree(headCommit.tree)
            treeWalk.addTree(DirCacheIterator(dirCache))
            treeWalk.addTree(FileTreeIterator(repo))
            treeWalk.getTree(2, FileTreeIterator::class.java).setDirCacheIterator(treeWalk, 1)
            // IndexDiffFilter skips unchanged and ignored files
            treeWalk.filter = AndTreeFilter.create(
                PathFilterGroup.createFromStrings(paths),
                IndexDiffFilter(1, 2),
            )

            while (treeWalk.next()) {
                val headIterator = treeWalk.getTree(0, AbstractTreeIterator::class.java)
                val indexIterator = treeWalk.getTree(1, DirCacheIterator::class.java)
                val workTreeIterator = treeWalk.getTree(2, WorkingTreeIterator::class.java)

                val indexEntry = indexIterator?.dirCacheEntry
                if (indexEntry != null && !indexEntry.isMerged) {
                    throw UnmergedPathsException(UnmergedPathException(indexEntry))
                }

                val workTreeEntry = workTreeIterator?.let { wt ->
                    val entry = DirCacheEntry(treeWalk.rawPath)
                    entry.fileMode = wt.entryFileMode
                    entry.setLength(wt.entryLength)
                    entry.setLastModified(wt.entryLastModifiedInstant)

                    if (indexIterator != null && wt.idEqual(indexIterator)) {
                        entry.setObjectId(indexIterator.entryObjectId)
                    } else {
                        // openEntryStream applies the clean filters (autocrlf, LFS...)
                        wt.openEntryStream().use { input ->
                            entry.setObjectId(inserter.insert(Constants.OBJ_BLOB, wt.entryContentLength, input))
                        }
                    }
                    entry
                }

                changes += Change(
                    path = treeWalk.pathString,
                    inHead = headIterator != null,
                    indexEntry = indexEntry,
                    workTreeEntry = workTreeEntry,
                )
            }
        }

        return changes
    }

    /** Leaves the stashed paths as they are in HEAD (index and working tree) */
    private fun restorePaths(headCommit: RevCommit, changes: List<Change>) {
        val git = Git.wrap(repo)
        val workTree = repo.workTree

        val pathsInHead = changes.filter { it.inHead }.map { it.path }
        if (pathsInHead.isNotEmpty()) {
            git.checkout()
                .setStartPoint(headCommit)
                .addPaths(pathsInHead)
                .call()
        }

        val newPaths = changes.filterNot { it.inHead }
        val stagedNewPaths = newPaths.filter { it.indexEntry != null }
        if (stagedNewPaths.isNotEmpty()) {
            git.rm().setCached(true).apply {
                stagedNewPaths.forEach { addFilepattern(it.path) }
            }.call()
        }

        newPaths.forEach { change ->
            val file = File(workTree, change.path)
            if (file.delete()) {
                deleteEmptyParents(file.parentFile, workTree)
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

    private fun setEntry(source: DirCacheEntry) = object : DirCacheEditor.PathEdit(source.pathString) {
        override fun apply(ent: DirCacheEntry) {
            ent.fileMode = source.fileMode
            ent.setObjectId(source.objectId)
            ent.setLength(source.length)
            ent.setLastModified(source.lastModifiedInstant)
        }
    }

    private fun newCommitBuilder() = CommitBuilder().apply {
        author = person
        committer = person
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
