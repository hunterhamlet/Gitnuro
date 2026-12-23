package com.jetpackduba.gitnuro.data.git.stash

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PathsStashCreateCommandTest {
    @TempDir
    lateinit var dir: File

    private lateinit var git: Git
    private val person = PersonIdent("Test", "test@example.com")

    private fun file(path: String) = File(dir, path)
    private fun write(path: String, content: String) = file(path).apply { parentFile.mkdirs() }.writeText(content)
    private fun read(path: String) = file(path).readText()

    @BeforeEach
    fun setUp() {
        git = Git.init().setDirectory(dir).setInitialBranch("main").call()
        write("a.txt", "a\n")
        write("b.txt", "b\n")
        write("dir/e.txt", "e\n")
        git.add().addFilepattern(".").call()
        git.commit().setMessage("initial").setAuthor(person).setCommitter(person).setSign(false).call()
    }

    @AfterEach
    fun tearDown() = git.close()

    private fun stash(vararg paths: String, message: String? = null) =
        PathsStashCreateCommand(git.repository, paths.toList(), message, person).call()

    @Test
    fun `stashes only selected paths and restores them on apply`() {
        write("a.txt", "a staged\n")
        git.add().addFilepattern("a.txt").call()
        write("a.txt", "a staged\na unstaged\n")    // a.txt: staged + unstaged changes
        write("b.txt", "b modified\n")               // b.txt: not selected
        write("c.txt", "c untracked\n")              // c.txt: untracked
        write("d.txt", "d new staged\n")             // d.txt: new staged file
        git.add().addFilepattern("d.txt").call()
        file("dir/e.txt").delete()                   // dir/e.txt: deleted (selected through its directory)

        val commit = stash("a.txt", "c.txt", "d.txt", "dir", message = "my stash")

        assertNotNull(commit)
        assertEquals("my stash", commit!!.fullMessage)
        assertEquals(1, git.stashList().call().count())

        // Selected paths are back to HEAD
        assertEquals("a\n", read("a.txt"))
        assertFalse(file("c.txt").exists())
        assertFalse(file("d.txt").exists())
        assertEquals("e\n", read("dir/e.txt"))

        // Not selected changes are kept
        assertEquals("b modified\n", read("b.txt"))
        val status = git.status().call()
        assertEquals(setOf("b.txt"), status.modified)
        assertTrue(status.added.isEmpty())
        assertTrue(status.changed.isEmpty())
        assertTrue(status.untracked.isEmpty())

        // Applying the stash restores everything, including the index
        git.stashApply().setRestoreIndex(true).setRestoreUntracked(true).call()

        assertEquals("a staged\na unstaged\n", read("a.txt"))
        assertEquals("c untracked\n", read("c.txt"))
        assertEquals("d new staged\n", read("d.txt"))
        assertFalse(file("dir/e.txt").exists())

        val restored = git.status().call()
        assertEquals(setOf("a.txt"), restored.changed)
        assertEquals(setOf("d.txt"), restored.added)
        assertEquals(setOf("c.txt"), restored.untracked)
        assertTrue(restored.missing.contains("dir/e.txt"))
    }

    @Test
    fun `returns null when selected paths have no changes`() {
        write("b.txt", "b modified\n")

        assertNull(stash("a.txt"))
        assertTrue(git.stashList().call().none())
        assertEquals("b modified\n", read("b.txt"))
    }

    @Test
    fun `uses git default message when none is given`() {
        write("a.txt", "a modified\n")

        val commit = stash("a.txt")

        assertTrue(commit!!.fullMessage.startsWith("WIP on main: "))
    }

    @Test
    fun `removes empty directories of stashed untracked files`() {
        write("new/deep/f.txt", "f\n")

        stash("new")

        assertFalse(file("new").exists())
    }
}
