package com.jetpackduba.gitnuro.data.git.stash

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StagedStashCreateCommandTest {
    @TempDir
    lateinit var dir: File

    private lateinit var git: Git
    private val person = PersonIdent("Test", "test@example.com")

    private fun file(path: String) = File(dir, path)
    private fun write(path: String, content: String) = file(path).apply { parentFile.mkdirs() }.writeText(content)
    private fun read(path: String) = file(path).readText()
    private fun stage(vararg paths: String) = git.add().apply { paths.forEach { addFilepattern(it) } }.call()

    private val lines = (1..10).joinToString("") { "line $it\n" }

    @BeforeEach
    fun setUp() {
        git = Git.init().setDirectory(dir).setInitialBranch("main").call()
        write("a.txt", "a\n")
        write("b.txt", "b\n")
        write("m.txt", lines)
        write("del.txt", "del\n")
        stage(".")
        git.commit().setMessage("initial").setAuthor(person).setCommitter(person).setSign(false).call()
    }

    @AfterEach
    fun tearDown() = git.close()

    private fun stash(message: String? = null) = StagedStashCreateCommand(git.repository, message, person).call()

    @Test
    fun `stashes only staged changes and keeps the rest`() {
        write("a.txt", "a staged\n"); stage("a.txt")      // staged
        write("b.txt", "b unstaged\n")                     // unstaged, not stashed
        write("n.txt", "new staged\n"); stage("n.txt")    // new staged file
        write("u.txt", "untracked\n")                      // untracked, not stashed
        git.rm().addFilepattern("del.txt").call()          // staged deletion

        val commit = stash("staged only")

        assertEquals("staged only", commit!!.fullMessage)
        assertEquals("a\n", read("a.txt"))
        assertFalse(file("n.txt").exists())
        assertEquals("del\n", read("del.txt"))
        assertEquals("b unstaged\n", read("b.txt"))
        assertEquals("untracked\n", read("u.txt"))

        val status = git.status().call()
        assertEquals(setOf("b.txt"), status.modified)
        assertEquals(setOf("u.txt"), status.untracked)
        assertTrue(status.added.isEmpty() && status.changed.isEmpty() && status.removed.isEmpty())

        // Applying restores the staged changes into the index
        git.stashApply().setRestoreIndex(true).call()
        val restored = git.status().call()
        assertEquals(setOf("a.txt"), restored.changed)
        assertEquals(setOf("n.txt"), restored.added)
        assertEquals(setOf("del.txt"), restored.removed)
        assertEquals("a staged\n", read("a.txt"))
    }

    @Test
    fun `keeps unstaged changes of a file that also has staged changes`() {
        write("m.txt", lines.replace("line 2\n", "line 2 staged\n")); stage("m.txt")
        write("m.txt", lines.replace("line 2\n", "line 2 staged\n").replace("line 9\n", "line 9 unstaged\n"))

        stash()

        assertEquals(lines.replace("line 9\n", "line 9 unstaged\n"), read("m.txt"))
        val status = git.status().call()
        assertEquals(setOf("m.txt"), status.modified)
        assertTrue(status.changed.isEmpty())
    }

    @Test
    fun `fails without touching anything when staged and unstaged changes overlap`() {
        write("m.txt", lines.replace("line 2\n", "line 2 staged\n")); stage("m.txt")
        write("m.txt", lines.replace("line 2\n", "line 2 staged and unstaged\n"))

        val ex = assertThrows<StagedStashOverlapException> { stash() }

        assertEquals(listOf("m.txt"), ex.paths)
        assertTrue(git.stashList().call().none())
        assertEquals(lines.replace("line 2\n", "line 2 staged and unstaged\n"), read("m.txt"))
        assertEquals(setOf("m.txt"), git.status().call().changed)
    }

    @Test
    fun `git CLI sees the same status and can pop the stash`() {
        val gitCli = listOf("git", "-C", dir.absolutePath)
        fun run(vararg args: String) = ProcessBuilder(gitCli + args).redirectErrorStream(true).start()
            .let { p -> p.inputStream.bufferedReader().readText().also { p.waitFor() } }

        write("a.txt", "a staged\n"); stage("a.txt")
        write("b.txt", "b unstaged\n")
        stash()

        assertEquals(" M b.txt\n", run("status", "--porcelain"))
        run("stash", "pop", "--index")
        assertEquals("M  a.txt\n M b.txt\n", run("status", "--porcelain"))
    }

    @Test
    fun `returns null when nothing is staged`() {
        write("a.txt", "a unstaged\n")

        assertNull(stash())
        assertEquals("a unstaged\n", read("a.txt"))
    }
}
