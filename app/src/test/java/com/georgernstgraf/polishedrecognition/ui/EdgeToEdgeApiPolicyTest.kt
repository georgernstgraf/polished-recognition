package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

/**
 * #316 — static guard against the Play Console's deprecated edge-to-edge APIs.
 *
 * The warning named `Window.setStatusBarColor`/`setNavigationBarColor` and
 * Material's `BottomSheetDialog`/`EdgeToEdgeUtils`/`SheetDialog`, but its
 * release `3020300 (3.2.3)` belongs to `zazentimer`: this repo builds
 * `10703`/`1.7.3` and is Material- and AppCompat-free since #61. This test
 * pins that invariant here:
 *
 *  1. No production source calls the two deprecated window colour setters —
 *     a raw text scan, so a `@Suppress("DEPRECATION")` cannot hide one.
 *  2. No Material or AppCompat dependency enters the app (the warning comes
 *     from a library dependency, not from app code).
 *  3. The non-deprecated edge-to-edge path stays present app-wide
 *     (`WindowCompat.setDecorFitsSystemWindows(window, false)` and
 *     `service/ImeWindowInsets.kt`), without pinning an activity or a call
 *     count so #317 insets work can move it.
 *
 * Every rule carries a synthetic positive/negative probe (#320 lesson).
 */
class EdgeToEdgeApiPolicyTest {

    private val deprecatedCall = Regex("\\b(setStatusBarColor|setNavigationBarColor)\\s*\\(")

    private val forbiddenDependency =
        Regex("com\\.google\\.android\\.material|androidx\\.appcompat")

    private val decorFitsFalse =
        Regex("WindowCompat\\.setDecorFitsSystemWindows\\(\\s*\\w+\\s*,\\s*false\\s*\\)")

    // ------------------------------------------------------------------ rule 1

    @Test
    fun `no production source calls the deprecated window colour setters`() {
        val files = productionKotlinFiles()
        val violations = files.flatMap { file ->
            deprecatedWindowCalls(file.readText(Charsets.UTF_8))
                .map { "${file.relativeTo(moduleDir()).path}: $it" }
        }

        assertWithMessage(
            "deprecated edge-to-edge API call in production code (#316):\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()
        assertWithMessage("the source scan collapsed — only ${files.size} files read")
            .that(files.size).isGreaterThan(10)
    }

    @Test
    fun `the deprecated-call scan flags both setters and accepts the WindowCompat path`() {
        assertThat(deprecatedWindowCalls("window.setStatusBarColor(0)"))
            .containsExactly("setStatusBarColor")
        assertThat(deprecatedWindowCalls("window.setNavigationBarColor(0)"))
            .containsExactly("setNavigationBarColor")
        assertThat(
            deprecatedWindowCalls(
                "@Suppress(\"DEPRECATION\") window.setStatusBarColor(0)"
            )
        ).containsExactly("setStatusBarColor")
        assertThat(
            deprecatedWindowCalls("WindowCompat.setDecorFitsSystemWindows(window, false)")
        ).isEmpty()
    }

    private fun deprecatedWindowCalls(text: String): List<String> =
        deprecatedCall.findAll(text).map { it.groupValues[1] }.toList()

    // ------------------------------------------------------------------ rule 2

    @Test
    fun `no Material or AppCompat dependency enters the app`() {
        val gradle = File(moduleDir(), "build.gradle.kts")
        val violations = forbiddenDependencies(gradle.readText(Charsets.UTF_8))

        assertWithMessage(
            "Material/AppCompat reintroduced — this app stays Material-free (#61):\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    @Test
    fun `the dependency scan flags Material and AppCompat but not core-ktx`() {
        assertThat(
            forbiddenDependencies(
                "implementation(\"com.google.android.material:material:1.13.0\")"
            )
        ).hasSize(1)
        assertThat(
            forbiddenDependencies("implementation(\"androidx.appcompat:appcompat:1.7.0\")")
        ).hasSize(1)
        assertThat(
            forbiddenDependencies("implementation(\"androidx.core:core-ktx:1.12.0\")")
        ).isEmpty()
        assertThat(
            forbiddenDependencies(
                "// no com.google.android.material here\n" +
                    "implementation(\"androidx.core:core-ktx:1.12.0\")"
            )
        ).isEmpty()
    }

    private fun forbiddenDependencies(gradleText: String): List<String> =
        gradleText.lineSequence()
            .map { it.substringBefore("//").trim() }
            .filter { it.isNotEmpty() && forbiddenDependency.containsMatchIn(it) }
            .toList()

    // ------------------------------------------------------------------ rule 3

    @Test
    fun `the non-deprecated edge-to-edge path stays present app-wide`() {
        val matches = productionKotlinFiles()
            .filter { hasWindowCompatEdgeToEdge(it.readText(Charsets.UTF_8)) }
            .map { it.relativeTo(moduleDir()).path }

        assertWithMessage(
            "WindowCompat.setDecorFitsSystemWindows(..., false) disappeared (#316/#317)"
        ).that(matches).isNotEmpty()
        assertWithMessage("service/ImeWindowInsets.kt disappeared")
            .that(
                File(
                    moduleDir(),
                    "src/main/java/com/georgernstgraf/polishedrecognition/" +
                        "service/ImeWindowInsets.kt",
                ).isFile
            ).isTrue()
    }

    @Test
    fun `the edge-to-edge path scan accepts only the false call`() {
        assertThat(
            hasWindowCompatEdgeToEdge("WindowCompat.setDecorFitsSystemWindows(window, false)")
        ).isTrue()
        assertThat(
            hasWindowCompatEdgeToEdge("WindowCompat.setDecorFitsSystemWindows(window, true)")
        ).isFalse()
        assertThat(hasWindowCompatEdgeToEdge("setStatusBarColor(0)")).isFalse()
    }

    private fun hasWindowCompatEdgeToEdge(text: String): Boolean =
        decorFitsFalse.containsMatchIn(text)

    // ------------------------------------------------------------------ helpers

    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/xml").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError(
            "cannot locate the app module from " + File(".").absolutePath
        )
    }

    private fun productionKotlinFiles(): List<File> =
        File(moduleDir(), "src/main").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
}
