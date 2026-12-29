package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #348: the read-only evidence log reader — text-only allow-list, session-age
 * ordering, tail reads (never the whole large file), and the canonical-path
 * containment check that keeps audio and foreign paths closed.
 */
class EvidenceLogsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun file(root: File, relativePath: String, content: String = "{}"): File {
        val target = File(root, relativePath)
        target.parentFile?.mkdirs()
        target.writeText(content)
        return target
    }

    @Test
    fun `listing returns only text files and never audio`() {
        val root = tmp.newFolder("audio")
        file(root, "20261229-1415-aaaaaaaa/session.json", """{"ok":true}""")
        file(root, "20261229-1415-aaaaaaaa/extra.LOG", "log line")
        file(root, "20261229-1415-aaaaaaaa/notes.txt", "txt")
        file(root, "20261229-1415-aaaaaaaa/uploads/upload_000001.wav", "RIFF")
        file(root, "20261229-1600-bbbbbbbb/uploads/upload_000002.ogg", "OggS")

        val paths = EvidenceLogs.list(root).map { it.relativePath }

        assertThat(paths).containsExactly(
            "20261229-1415-aaaaaaaa/session.json",
            "20261229-1415-aaaaaaaa/extra.LOG",
            "20261229-1415-aaaaaaaa/notes.txt",
        )
        assertThat(paths.none { it.endsWith(".wav") || it.endsWith(".ogg") }).isTrue()
    }

    @Test
    fun `upload directories are not walked`() {
        val root = tmp.newFolder("audio")
        file(root, "20261229-1415-aaaaaaaa/session.json", """{"ok":true}""")
        // Text-looking files inside uploads must stay invisible: only audio
        // lives there, so the walk never enters the directory at all.
        file(root, "20261229-1415-aaaaaaaa/uploads/note.txt", "not a log file")
        file(root, "20261229-1415-aaaaaaaa/uploads/upload_000001.wav", "RIFF")

        assertThat(EvidenceLogs.list(root).map { it.relativePath })
            .containsExactly("20261229-1415-aaaaaaaa/session.json")
    }

    @Test
    fun `missing root yields an empty list and is not created`() {
        val missing = File(tmp.root, "audio-missing")

        assertThat(EvidenceLogs.list(missing)).isEmpty()
        assertThat(missing.exists()).isFalse()
    }

    @Test
    fun `sessions are ordered by session dir time even with equal file mtimes`() {
        val root = tmp.newFolder("audio")
        val olderDir = File(root, "20261229-1415-aaaaaaaa").apply { mkdirs() }
        val newerDir = File(root, "20261229-1600-bbbbbbbb").apply { mkdirs() }
        val olderFile = file(root, "20261229-1415-aaaaaaaa/session.json", "older")
        val newerFile = file(root, "20261229-1600-bbbbbbbb/session.json", "newer")
        // Coarse/equal mtimes must not hide the session-name ordering.
        val same = 1_700_000_000_000L
        assertThat(olderDir.setLastModified(same)).isTrue()
        assertThat(newerDir.setLastModified(same)).isTrue()
        assertThat(olderFile.setLastModified(same)).isTrue()
        assertThat(newerFile.setLastModified(same)).isTrue()

        val entries = EvidenceLogs.list(root)

        assertThat(entries.map { it.relativePath }).containsExactly(
            "20261229-1600-bbbbbbbb/session.json",
            "20261229-1415-aaaaaaaa/session.json",
        ).inOrder()
        assertThat(entries[0].ageMs).isEqualTo(SessionDirTime.of(newerDir))
        assertThat(entries[1].ageMs).isEqualTo(SessionDirTime.of(olderDir))
    }

    @Test
    fun `the session name wins even when the newer-named dir has the older mtime`() {
        val root = tmp.newFolder("audio")
        val olderNamed = File(root, "20261229-1415-aaaaaaaa").apply { mkdirs() }
        val newerNamed = File(root, "20261229-1600-bbbbbbbb").apply { mkdirs() }
        val olderFile = file(root, "20261229-1415-aaaaaaaa/session.json", "older name")
        val newerFile = file(root, "20261229-1600-bbbbbbbb/session.json", "newer name")
        // The newer-named dir carries the OLDER modification time — the name wins.
        assertThat(olderNamed.setLastModified(1_800_000_000_000L)).isTrue()
        assertThat(newerNamed.setLastModified(1_500_000_000_000L)).isTrue()
        assertThat(olderFile.setLastModified(1_600_000_000_000L)).isTrue()
        assertThat(newerFile.setLastModified(1_600_000_000_000L)).isTrue()

        assertThat(EvidenceLogs.list(root).map { it.relativePath }).containsExactly(
            "20261229-1600-bbbbbbbb/session.json",
            "20261229-1415-aaaaaaaa/session.json",
        ).inOrder()
    }

    @Test
    fun `legacy bare-uuid session dir falls back to its directory mtime`() {
        val root = tmp.newFolder("audio")
        val oldDir = File(root, "11111111-1111-1111-1111-111111111111").apply { mkdirs() }
        val newDir = File(root, "22222222-2222-2222-2222-222222222222").apply { mkdirs() }
        val oldFile = file(root, "11111111-1111-1111-1111-111111111111/session.json", "old")
        val newFile = file(root, "22222222-2222-2222-2222-222222222222/session.json", "new")
        // The files' own mtimes point the OTHER way — the dir age must win.
        oldDir.setLastModified(1_600_000_000_000L)
        newDir.setLastModified(1_700_000_000_000L)
        oldFile.setLastModified(1_800_000_000_000L)
        newFile.setLastModified(1_500_000_000_000L)

        val entries = EvidenceLogs.list(root)

        assertThat(entries.map { it.relativePath }).containsExactly(
            "22222222-2222-2222-2222-222222222222/session.json",
            "11111111-1111-1111-1111-111111111111/session.json",
        ).inOrder()
    }

    @Test
    fun `a root-level file uses its own mtime and then file time and path break ties`() {
        val root = tmp.newFolder("audio")
        val legacyDir = File(root, "11111111-1111-1111-1111-111111111111").apply { mkdirs() }
        legacyDir.setLastModified(1_600_000_000_000L)
        val inside = file(root, "11111111-1111-1111-1111-111111111111/session.json", "inside")
        // The file's own mtime is newer than the root-level file, but the
        // session age (the dir mtime) sorts first.
        inside.setLastModified(1_800_000_000_000L)
        val rootFile = file(root, "root-level.json", "root")
        rootFile.setLastModified(1_700_000_000_000L)

        val ordered = EvidenceLogs.list(root).map { it.relativePath }
        assertThat(ordered).containsExactly("root-level.json", "11111111-1111-1111-1111-111111111111/session.json")
            .inOrder()

        // Equal ages: the file's lastModified descending wins, then relativePath descending.
        val rootTie = tmp.newFolder("tie")
        val sessionDir = File(rootTie, "11111111-1111-1111-1111-111111111111").apply { mkdirs() }
        sessionDir.setLastModified(1_600_000_000_000L)
        val a = file(rootTie, "11111111-1111-1111-1111-111111111111/a.txt", "a")
        val b = file(rootTie, "11111111-1111-1111-1111-111111111111/b.txt", "b")
        a.setLastModified(1_650_000_000_000L)
        b.setLastModified(1_600_000_000_001L)
        assertThat(EvidenceLogs.list(rootTie).map { it.relativePath }).containsExactly(
            "11111111-1111-1111-1111-111111111111/a.txt",
            "11111111-1111-1111-1111-111111111111/b.txt",
        ).inOrder()

        val sameTime = 1_600_000_000_000L
        a.setLastModified(sameTime)
        b.setLastModified(sameTime)
        assertThat(EvidenceLogs.list(rootTie).map { it.relativePath }).containsExactly(
            "11111111-1111-1111-1111-111111111111/b.txt",
            "11111111-1111-1111-1111-111111111111/a.txt",
        ).inOrder()
    }

    @Test
    fun `readTail returns a small file whole and marks it not truncated`() {
        val root = tmp.newFolder("audio")
        val target = file(root, "20261229-1415-aaaaaaaa/session.json", "hello tail")

        val tail = EvidenceLogs.readTail(target, root)

        assertThat(tail).isNotNull()
        assertThat(tail!!.text).isEqualTo("hello tail")
        assertThat(tail.truncated).isFalse()
    }

    @Test
    fun `readTail of a large file returns only the end and marks it truncated`() {
        val root = tmp.newFolder("audio")
        val head = "HEAD-MARKER-" + "x".repeat(200)
        val target = file(root, "20261229-1415-aaaaaaaa/session.json", head + "TAIL-MARKER")

        val tail = EvidenceLogs.readTail(target, root, maxBytes = 16)

        assertThat(tail).isNotNull()
        assertThat(tail!!.truncated).isTrue()
        assertThat(tail.text).endsWith("TAIL-MARKER")
        assertThat(tail.text).doesNotContain("HEAD-MARKER")
    }

    @Test
    fun `readTail of a missing file is null`() {
        val root = tmp.newFolder("audio")
        val missing = File(root, "20261229-1415-aaaaaaaa/session.json")

        assertThat(EvidenceLogs.readTail(missing, root)).isNull()
    }

    @Test
    fun `readTail refuses audio extensions and paths outside the root`() {
        val root = tmp.newFolder("audio")
        val wav = file(root, "20261229-1415-aaaaaaaa/uploads/upload_000001.wav", "RIFF")
        val ogg = file(root, "20261229-1415-aaaaaaaa/uploads/upload_000002.ogg", "OggS")
        val outside = file(tmp.newFolder("elsewhere"), "secret.json", "{}")

        assertThat(EvidenceLogs.readTail(wav, root)).isNull()
        assertThat(EvidenceLogs.readTail(ogg, root)).isNull()
        assertThat(EvidenceLogs.readTail(outside, root)).isNull()
    }
}
