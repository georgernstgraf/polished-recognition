package com.georgernstgraf.polishedrecognition.pipeline

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RotatingJsonLoggerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newLogger(): Pair<File, RotatingJsonLogger> {
        val dir = tmp.newFolder("logs")
        return dir to RotatingJsonLogger(dir)
    }

    @Test
    fun `log writes base json with verbatim content`() {
        val (dir, logger) = newLogger()
        logger.log("llm-prompt", """{"model":"x"}""")
        assertThat(File(dir, "llm-prompt.json").readText()).isEqualTo("""{"model":"x"}""")
    }

    @Test
    fun `rotation shifts files per base name`() {
        val (dir, logger) = newLogger()
        repeat(3) { i -> logger.log("stt-response", "content $i") }

        assertThat(File(dir, "stt-response.json").readText()).isEqualTo("content 2")
        assertThat(File(dir, "stt-response_1.json").readText()).isEqualTo("content 1")
        assertThat(File(dir, "stt-response_2.json").readText()).isEqualTo("content 0")
        assertThat(File(dir, "stt-response_3.json").exists()).isFalse()
    }

    @Test
    fun `bases rotate independently`() {
        val (dir, logger) = newLogger()
        logger.log("llm-prompt", "p0")
        logger.log("stt-response", "s0")
        logger.log("llm-prompt", "p1")

        assertThat(File(dir, "llm-prompt.json").readText()).isEqualTo("p1")
        assertThat(File(dir, "llm-prompt_1.json").readText()).isEqualTo("p0")
        assertThat(File(dir, "stt-response.json").readText()).isEqualTo("s0")
        assertThat(File(dir, "stt-response_1.json").exists()).isFalse()
    }

    @Test
    fun `rotation caps at underscore 9`() {
        val (dir, logger) = newLogger()
        repeat(11) { i -> logger.log("llm-response", "content $i") }

        assertThat(File(dir, "llm-response.json").readText()).isEqualTo("content 10")
        assertThat(File(dir, "llm-response_9.json").readText()).isEqualTo("content 1")
        assertThat(File(dir, "llm-response_10.json").exists()).isFalse()
        // content 0 is the oldest dropped entry — must not survive anywhere
        dir.listFiles().orEmpty().forEach { assertThat(it.readText()).isNotEqualTo("content 0") }
    }

    @Test
    fun `legacy prompt json and md files are swept on construction`() {
        val dir = tmp.newFolder("legacy")
        File(dir, "prompt.md").writeText("old md")
        File(dir, "prompt_3.md").writeText("old md3")
        File(dir, "prompt.json").writeText("old json")
        File(dir, "prompt_5.json").writeText("old json5")

        RotatingJsonLogger(dir)

        assertThat(File(dir, "prompt.md").exists()).isFalse()
        assertThat(File(dir, "prompt_3.md").exists()).isFalse()
        assertThat(File(dir, "prompt.json").exists()).isFalse()
        assertThat(File(dir, "prompt_5.json").exists()).isFalse()
    }

    @Test
    fun `construction deletes rotation files above depth 32 and keeps the window`() {
        val dir = tmp.newFolder("depth32")
        File(dir, "stt-upload.json").writeText("base")
        for (i in 1..32) File(dir, "stt-upload_$i.json").writeText("kept $i")
        for (i in 33..99) File(dir, "stt-upload_$i.json").writeText("orphan $i")

        RotatingJsonLogger(dir, maxCount = 32)

        assertThat(File(dir, "stt-upload.json").exists()).isTrue()
        for (i in 1..32) assertThat(File(dir, "stt-upload_$i.json").exists()).isTrue()
        for (i in 33..99) assertThat(File(dir, "stt-upload_$i.json").exists()).isFalse()
    }

    @Test
    fun `construction sweeps above a smaller depth without touching the window`() {
        val dir = tmp.newFolder("small")
        File(dir, "stt-upload.json").writeText("base")
        File(dir, "stt-upload_1.json").writeText("kept 1")
        File(dir, "stt-upload_3.json").writeText("kept 3")
        File(dir, "stt-upload_4.json").writeText("orphan 4")
        File(dir, "stt-upload_9.json").writeText("orphan 9")

        RotatingJsonLogger(dir, maxCount = 3)

        assertThat(File(dir, "stt-upload.json").exists()).isTrue()
        assertThat(File(dir, "stt-upload_1.json").exists()).isTrue()
        assertThat(File(dir, "stt-upload_3.json").exists()).isTrue()
        assertThat(File(dir, "stt-upload_4.json").exists()).isFalse()
        assertThat(File(dir, "stt-upload_9.json").exists()).isFalse()
    }

    @Test
    fun `construction sweeps retired streams above depth too`() {
        val dir = tmp.newFolder("retired")
        File(dir, "stt-shadow.json").writeText("kept base")
        File(dir, "stt-shadow_2.json").writeText("kept 2")
        File(dir, "stt-shadow_5.json").writeText("orphan 5")
        File(dir, "stt-shadow_50.json").writeText("orphan 50")

        RotatingJsonLogger(dir, maxCount = 3)

        assertThat(File(dir, "stt-shadow.json").exists()).isTrue()
        assertThat(File(dir, "stt-shadow_2.json").exists()).isTrue()
        assertThat(File(dir, "stt-shadow_5.json").exists()).isFalse()
        assertThat(File(dir, "stt-shadow_50.json").exists()).isFalse()
    }

    @Test
    fun `sweep keeps files of any other shape`() {
        val dir = tmp.newFolder("shapes")
        File(dir, "ime-lifecycle.log").writeText("trace")
        File(dir, "x.json").writeText("kept base")
        File(dir, "x_2.json").writeText("kept 2")
        File(dir, "x_old.json").writeText("non-numeric suffix")
        File(dir, "_5.json").writeText("empty stream prefix")
        File(dir, "X_5.JSON").writeText("uppercase extension")
        File(dir, "x5.json").writeText("digits without underscore")

        RotatingJsonLogger(dir, maxCount = 3)

        for (kept in listOf("ime-lifecycle.log", "x.json", "x_2.json", "x_old.json", "_5.json", "X_5.JSON", "x5.json")) {
            assertThat(File(dir, kept).exists()).isTrue()
        }
    }

    @Test
    fun `sweep counts leading zeros numerically and deletes overflow suffixes`() {
        val dir = tmp.newFolder("numeric")
        File(dir, "x_04.json").writeText("leading zero above depth")
        File(dir, "x_003.json").writeText("leading zero within depth")
        File(dir, "x_99999999999999999999.json").writeText("suffix too large for a long")

        RotatingJsonLogger(dir, maxCount = 3)

        assertThat(File(dir, "x_04.json").exists()).isFalse()
        assertThat(File(dir, "x_003.json").exists()).isTrue()
        assertThat(File(dir, "x_99999999999999999999.json").exists()).isFalse()
    }

    @Test
    fun `rotation keeps working after the sweep`() {
        val dir = tmp.newFolder("after")
        for (i in 1..5) File(dir, "stt-text_$i.json").writeText("orphan $i")

        val logger = RotatingJsonLogger(dir, maxCount = 2)
        logger.log("stt-text", "fresh")

        assertThat(File(dir, "stt-text.json").readText()).isEqualTo("fresh")
        assertThat(File(dir, "stt-text_1.json").exists()).isFalse()
        for (i in 3..5) assertThat(File(dir, "stt-text_$i.json").exists()).isFalse()
    }
}
