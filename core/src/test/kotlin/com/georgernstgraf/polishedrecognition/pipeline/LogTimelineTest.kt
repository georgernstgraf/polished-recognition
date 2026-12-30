package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #360: the aggregated log lines reader — pure JVM, read-only, bounded.
 */
class LogTimelineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun logDir(): File = File(temp.root, "logs").also { it.mkdirs() }

    private fun seed(dir: File, name: String, content: String, mtimeMs: Long? = null): File {
        val file = File(dir, name)
        file.writeText(content)
        if (mtimeMs != null) file.setLastModified(mtimeMs)
        return file
    }

    @Test
    fun `missing folder yields an empty result and is not created`() {
        val missing = File(temp.root, "missing-logs")

        val result = LogTimeline.read(missing)

        assertThat(result.lines).isEmpty()
        assertThat(result.omittedCount).isEqualTo(0)
        assertThat(missing.exists()).isFalse()
    }

    @Test
    fun `json files become one line each with write time and rotation-free stream name`() {
        val dir = logDir()
        seed(dir, "stt-response.json", """{"a":1}""", 1_000L)
        seed(dir, "stt-response_3.json", """{"a":2}""", 2_000L)
        seed(dir, "insertion_12.json", """{"a":3}""", 3_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.omittedCount).isEqualTo(0)
        assertThat(result.lines).containsExactly(
            LogTimeline.Line(3_000L, "insertion", """{"a":3}"""),
            LogTimeline.Line(2_000L, "stt-response", """{"a":2}"""),
            LogTimeline.Line(1_000L, "stt-response", """{"a":1}"""),
        ).inOrder()
    }

    @Test
    fun `json text is re-serialized compact on one line`() {
        val dir = logDir()
        seed(dir, "stt-text.json", "{\n  \"text\" : \"hello  world\",\n  \"n\": [1, 2]\n}\n", 1_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines).hasSize(1)
        assertThat(result.lines[0].text).isEqualTo("""{"text":"hello  world","n":[1,2]}""")
        assertThat(result.lines[0].text).doesNotContain("\n")
    }

    @Test
    fun `invalid json is shown raw with whitespace runs collapsed and trimmed`() {
        val dir = logDir()
        seed(dir, "broken.json", "  not\n  json\t\t{  ", 1_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines[0].text).isEqualTo("not json {")
    }

    @Test
    fun `log lines take the leading epoch token as time and strip token plus one space from the text`() {
        val dir = logDir()
        seed(
            dir,
            "ime-lifecycle.log",
            "1700000000000 pid=42 bind\n" +
                "1700000001000  pid=42  double-space\n" +
                "no-token line  \n" +
                "\n" +
                "   \n",
            5_000L
        )

        val result = LogTimeline.read(dir)

        assertThat(result.lines).containsExactly(
            LogTimeline.Line(1_700_000_001_000L, "ime-lifecycle", " pid=42  double-space"),
            LogTimeline.Line(1_700_000_000_000L, "ime-lifecycle", "pid=42 bind"),
            LogTimeline.Line(5_000L, "ime-lifecycle", "no-token line"),
        ).inOrder()
    }

    @Test
    fun `blank log lines contribute neither a line nor a count`() {
        val dir = logDir()
        seed(dir, "ime-lifecycle.log", "10 pid=1 a\n\n   \n20 pid=1 b", 5_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines).hasSize(2)
        assertThat(result.omittedCount).isEqualTo(0)
    }

    @Test
    fun `subdirectories and other extensions are ignored`() {
        val dir = logDir()
        File(dir, "sub").mkdirs()
        seed(File(dir, "sub"), "nested.json", """{"nested":true}""", 9_000L)
        seed(dir, "notes.txt", "text", 9_000L)
        seed(dir, "stt.json", """{"ok":true}""", 1_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines).containsExactly(LogTimeline.Line(1_000L, "stt", """{"ok":true}"""))
        assertThat(result.omittedCount).isEqualTo(0)
    }

    @Test
    fun `equal times sort deterministically by stream then text`() {
        val dir = logDir()
        seed(dir, "b.json", """{"x":2}""", 1_000L)
        seed(dir, "a.json", """{"x":9}""", 1_000L)
        seed(dir, "a_1.json", """{"x":1}""", 1_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines.map { it.stream to it.text }).containsExactly(
            "a" to """{"x":1}""",
            "a" to """{"x":9}""",
            "b" to """{"x":2}""",
        ).inOrder()
    }

    @Test
    fun `more than 500 candidates emit the newest 500 and report the omitted count`() {
        val dir = logDir()
        for (i in 1..510) {
            seed(dir, "stream_$i.json", """{"i":$i}""", i.toLong())
        }

        val result = LogTimeline.read(dir)

        assertThat(result.lines).hasSize(LogTimeline.MAX_LINES)
        assertThat(result.lines.first().timeMs).isEqualTo(510L)
        assertThat(result.lines.last().timeMs).isEqualTo(11L)
        assertThat(result.omittedCount).isEqualTo(10)
    }

    @Test
    fun `record files older than the newest 500 stay out of the emitted lines and count as omitted`() {
        val dir = logDir()
        // The oldest record is far too large in size terms only if read; 500 newer
        // records exist, so it stays out of the emitted top 500 either way.
        val huge = File(dir, "old.json")
        huge.writeText("x".repeat((LogTimeline.MAX_FILE_BYTES + 1).toInt()))
        huge.setLastModified(1L)
        for (i in 1..500) {
            seed(dir, "new_$i.json", """{"i":$i}""", 1_000L + i)
        }

        val result = LogTimeline.read(dir)

        assertThat(result.lines).hasSize(500)
        assertThat(result.lines.any { it.stream == "old" }).isFalse()
        assertThat(result.omittedCount).isEqualTo(1)
    }

    @Test
    fun `a record above 1 MB becomes one placeholder line naming its size`() {
        val dir = logDir()
        val size = (LogTimeline.MAX_FILE_BYTES + 5).toInt()
        File(dir, "huge.json").writeText("y".repeat(size))
        File(dir, "huge.json").setLastModified(2_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines).hasSize(1)
        assertThat(result.lines[0].stream).isEqualTo("huge")
        assertThat(result.lines[0].timeMs).isEqualTo(2_000L)
        assertThat(result.lines[0].text).isEqualTo("[log record too large: $size bytes]")
        assertThat(result.omittedCount).isEqualTo(0)
    }

    @Test
    fun `a log file above 1 MB is ignored entirely and counts zero`() {
        val dir = logDir()
        val big = File(dir, "big.log")
        big.writeText("10 pid=1 a\n".repeat((LogTimeline.MAX_FILE_BYTES / 10 + 5).toInt()))
        big.setLastModified(2_000L)
        seed(dir, "small.log", "20 pid=1 b\n", 1_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines).containsExactly(LogTimeline.Line(20L, "small", "pid=1 b"))
        assertThat(result.omittedCount).isEqualTo(0)
    }

    @Test
    fun `a line above 20_000 characters is cut with a marker naming the cut count`() {
        val dir = logDir()
        val text = "{" + "\"k\":\"" + "a".repeat(LogTimeline.MAX_TEXT_CHARS + 123) + "\"}"
        seed(dir, "long.json", text, 1_000L)

        val result = LogTimeline.read(dir)

        val line = result.lines[0].text
        assertThat(line).startsWith(text.take(LogTimeline.MAX_TEXT_CHARS))
        assertThat(line).endsWith(" … [${text.length - LogTimeline.MAX_TEXT_CHARS} characters cut]")
        assertThat(line.length).isLessThan(text.length)
    }

    @Test
    fun `an unreadable record file is dropped without a line and without counting as omitted`() {
        val dir = logDir()
        seed(dir, "a.json", """{"a":1}""", 1_000L)
        seed(dir, "b.json", """{"a":2}""", 2_000L)
        seed(dir, "c.json", """{"a":3}""", 3_000L)
        val unreadable = seed(dir, "broken.json", """{"a":4}""", 4_000L)
        unreadable.setReadable(false)
        assertThat(unreadable.canRead()).isFalse()

        val result = LogTimeline.read(dir)

        assertThat(result.lines.map { it.stream }).containsExactly("c", "b", "a").inOrder()
        assertThat(result.omittedCount).isEqualTo(0)
    }

    @Test
    fun `read is read-only and writes no file`() {
        val dir = logDir()
        seed(dir, "stt.json", """{"a":1}""", 1_000L)
        val before = dir.list()!!.sorted()

        LogTimeline.read(dir)

        assertThat(dir.list()!!.sorted()).isEqualTo(before)
    }

    @Test
    fun `a log line without a trailing newline is read`() {
        val dir = logDir()
        seed(dir, "ime-lifecycle.log", "10 pid=1 a\n20 pid=1 b", 1_000L)

        val result = LogTimeline.read(dir)

        assertThat(result.lines.map { it.text }).containsExactly("pid=1 b", "pid=1 a").inOrder()
    }
}
