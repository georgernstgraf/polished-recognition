package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

/**
 * #362: the Android 11+ package-visibility `<queries>` entry for the
 * session-folder directory link. Without the VIEW /
 * `vnd.android.document/directory` intent query `packageManager.resolveActivity`
 * finds no DocumentsUI handler on API 30+ in a fresh process (measured on the
 * 7T under a foreign app UID), so the explorer button would silently stay
 * hidden and the path text shown. The #270 SEND text/plain entry stays.
 */
class SessionFilesQueryTest {

    private fun manifest(): String =
        File(moduleDir(), "src/main/AndroidManifest.xml").readText(Charsets.UTF_8)

    private fun queriesBlock(): String {
        val text = manifest()
        val start = text.indexOf("<queries>")
        val end = text.indexOf("</queries>")
        assertThat(start).isGreaterThan(-1)
        assertThat(end).isGreaterThan(start)
        return text.substring(start, end)
    }

    @Test
    fun `the queries block declares the VIEW query for a directory document`() {
        val block = queriesBlock()
        val viewIntent = Regex(
            "<intent>\\s*<action\\s+android:name=\"android\\.intent\\.action\\.VIEW\"\\s*/>" +
                "\\s*<data\\s+android:mimeType=\"vnd\\.android\\.document/directory\"\\s*/>\\s*</intent>"
        )
        assertThat(viewIntent.containsMatchIn(block)).isTrue()
    }

    @Test
    fun `the 270 SEND text plain query entry stays`() {
        val block = queriesBlock()
        val sendIntent = Regex(
            "<intent>\\s*<action\\s+android:name=\"android\\.intent\\.action\\.SEND\"\\s*/>" +
                "\\s*<data\\s+android:mimeType=\"text/plain\"\\s*/>\\s*</intent>"
        )
        assertThat(sendIntent.containsMatchIn(block)).isTrue()
    }

    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/xml").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate the app module from " + File(".").absolutePath)
    }
}
