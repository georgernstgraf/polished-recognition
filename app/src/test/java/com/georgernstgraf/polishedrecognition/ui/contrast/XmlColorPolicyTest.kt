package com.georgernstgraf.polishedrecognition.ui.contrast

import android.content.res.ColorStateList
import android.view.ContextThemeWrapper
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xml.sax.Attributes
import org.xml.sax.Locator
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #314 — the STATIC colour policy for the resource XML, rewritten when the
 * palette layer was dissolved (owner: "Die App kennt die Farbnamen des
 * Betriebssystems, aber keine Farbwerte."): colours belong to the operating
 * system.
 *
 * Rules, in the order of the issue:
 *  1. **No raw colour literal** in `layout/`, `layout-land/`, `xml/` and
 *     `drawable/`. Allow-list: the launcher files and `ic_notification_mic.xml`
 *     (wholly); in drawables the canonical mono placeholder `#FF000000` on
 *     `fillColor`/`strokeColor` is allowed and enforced at the usage site by
 *     `DeleteIconTintPolicyTest` (F1). `@android:color/transparent` is the one
 *     allowed platform colour reference; every other `@android:color/…`
 *     (the `@android:color/white` class) is forbidden.
 *  2. **No bare theme attribute** (`?attr/…`): only `?android:attr/…`.
 *  3. **No `@color/NAME` reference outside the allow-list** — in the scanned
 *     layouts/xml/drawables and in `values/themes.xml`. [OWNED_COLOURS] is the
 *     own-colour allow-list (the recording red); the theme-derived line role
 *     `@color/line` (#333, `res/color/line.xml`) is allowed alongside it
 *     without becoming part of the palette.
 *  4. **Palette allow-list parity**: `values/colors.xml` and
 *     `values-night/colors.xml` declare exactly those names (PITFALLS #59).
 *  5. **Theme neutrality**: `Theme.PolishedRecognition.Plain` sets no
 *     colour/text/control attribute (static) and resolves the colour
 *     attributes identically to `Theme.DeviceDefault.DayNight`, day and night
 *     (Robolectric).
 *  6. **Kotlin**: no `R.color` read outside the allow-list; no ARGB literal;
 *     no `Color.parseColor`; no named `Color.X` constant except
 *     `Color.TRANSPARENT` — a source scan over `app/src/main/java`.
 *  7. **There is no lint baseline, and `lint.xml` keeps `TextContrast` an
 *     ERROR**.
 *
 * Scope notes: `values/ic_launcher_background.xml` (launcher, single mode by
 * design) is out of scope; `themes.xml` is scanned by rule 3 for `@color/`
 * references and by rule 5 for colour items.
 */
@RunWith(RobolectricTestRunner::class)
class XmlColorPolicyTest {

    // ------------------------------------------------------------------ rule 1

    @Test
    fun `no layout, xml or drawable attribute carries a raw colour literal`() {
        val violations = mutableListOf<String>()
        var attributes = 0

        for (file in scannedFiles) {
            if (file.name in RAW_LITERAL_ALLOWED) continue
            val isDrawable = file.parentFile?.name == "drawable"
            for (element in parse(file)) {
                for ((name, value) in element.attributes) {
                    attributes++
                    if (RAW_LITERAL.containsMatchIn(value)) {
                        if (isDrawable && isMonoPlaceholder(name, value)) continue
                        violations += "${element.where()} $name=\"$value\" is a raw colour " +
                            "literal; take the colour from the system theme (rule 3 allow-list)"
                    }
                    if (value.startsWith(ANDROID_COLOR_PREFIX) && value != TRANSPARENT) {
                        violations += "${element.where()} $name=\"$value\" is a platform colour " +
                            "outside the allow-list ($TRANSPARENT only; the #FF000000 vector " +
                            "placeholder + usage-site tint is the F1 rule)"
                    }
                }
            }
        }

        assertWithMessage(
            "raw colour literals bypass the theme:\n" + violations.joinToString("\n")
        ).that(violations).isEmpty()
        assertWithMessage("the attribute scan collapsed — only $attributes attributes read")
            .that(attributes).isGreaterThan(100)
    }

    // ------------------------------------------------------------------ rule 2

    @Test
    fun `no theme attribute reference outside the android namespace`() {
        val violations = bareAttributeViolations(scannedFiles.flatMap { parse(it) })

        assertWithMessage(
            "theme attributes outside the android namespace do not resolve here:\n" +
                violations.joinToString("\n")
        ).that(violations).isEmpty()
    }

    @Test
    fun `the bare-attribute rule flags a synthetic reference and passes the android namespace`() {
        val bare = Element(
            "probe_layout.xml", 7, "TextView",
            linkedMapOf("android:textColor" to "?attr/textColorPrimary"), "",
        )
        assertWithMessage("a bare ?attr/ reference must be flagged — otherwise the rule is vacuous")
            .that(bareAttributeViolations(listOf(bare))).hasSize(1)

        val platform = Element(
            "probe_layout.xml", 7, "TextView",
            linkedMapOf("android:textColor" to "?android:attr/textColorPrimary"), "",
        )
        assertWithMessage("?android:attr/ is the accepted form and must not be flagged")
            .that(bareAttributeViolations(listOf(platform))).isEmpty()
    }

    private fun bareAttributeViolations(elements: List<Element>): List<String> {
        val violations = mutableListOf<String>()
        for (element in elements) {
            for ((name, value) in element.attributes) {
                if (!value.startsWith("?")) continue
                if (value.startsWith(ANDROID_ATTR)) continue
                violations += "${element.where()} $name=\"$value\" references a non-platform " +
                    "theme attribute; only $ANDROID_ATTR resolves in this platform-only app"
            }
        }
        return violations
    }

    // ------------------------------------------------------------------ rule 3

    @Test
    fun `no colour reference outside the allow-list in layouts, drawables or themes`() {
        val scanned = scannedFiles + listOf(File(resDir(), "values/themes.xml"))
        val violations = mutableListOf<String>()
        var references = 0

        for (file in scanned) {
            for (element in parse(file)) {
                for ((name, value) in element.attributes) {
                    val colour = colourReference(value) ?: continue
                    references++
                    if (colour !in allowedColours) {
                        violations += "${element.where()} $name=\"$value\" — @color/$colour is " +
                            "not on the allow-list (OWNED_COLOURS: $OWNED_COLOURS)"
                    }
                }
            }
        }

        assertWithMessage(
            "colour references must stay on the allow-list:\n" + violations.joinToString("\n")
        ).that(violations).isEmpty()
        assertWithMessage("the scanned tree is empty — the rule is vacuous")
            .that(scanned).isNotEmpty()
        // references may be zero once only the Kotlin allow-list is left; the scan counts
        // them for diagnostics, the declarations rule 4 proves the palette itself.
        assertWithMessage("scanned files: ${scanned.size}").that(references).isAtLeast(0)
    }

    // ------------------------------------------------------------------ rule 4

    @Test
    fun `both palettes declare exactly the allow-listed colour names`() {
        val light = palette(LIGHT_DIR)
        val night = palette(NIGHT_DIR)

        assertWithMessage(
            "$LIGHT_DIR/colors.xml must declare exactly $OWNED_COLOURS, found $light"
        ).that(light).containsExactlyElementsIn(OWNED_COLOURS)

        assertWithMessage(
            "$NIGHT_DIR/colors.xml must declare exactly $OWNED_COLOURS, found $night"
        ).that(night).containsExactlyElementsIn(OWNED_COLOURS)

        val lightOnly = (light - night).sorted()
        val nightOnly = (night - light).sorted()
        assertWithMessage(
            "$LIGHT_DIR/colors.xml declares ${lightOnly.size} colour(s) that " +
                "$NIGHT_DIR/colors.xml does not: $lightOnly (PITFALLS #59)"
        ).that(lightOnly).isEmpty()
        assertWithMessage(
            "$NIGHT_DIR/colors.xml declares ${nightOnly.size} colour(s) that " +
                "$LIGHT_DIR/colors.xml does not: $nightOnly (PITFALLS #59)"
        ).that(nightOnly).isEmpty()
    }

    // ------------------------------------------------------------------ rule 5

    @Test
    fun `the plain theme sets only the window shape, no colour, text or control attribute`() {
        val themes = File(resDir(), "values/themes.xml")
        val plain = parse(themes).firstOrNull {
            it.name == "style" && it.attributes["name"] == "Theme.PolishedRecognition.Plain"
        } ?: throw AssertionError("values/themes.xml declares no Theme.PolishedRecognition.Plain")
        val items = itemsOfStyle(themes, "Theme.PolishedRecognition.Plain")
        assertWithMessage(
            "Theme.PolishedRecognition.Plain may only set the window shape, found: $items"
        ).that(items).containsExactly("android:windowNoTitle", "android:windowActionBar")
        assertWithMessage("the style parent must stay Theme.DeviceDefault.DayNight")
            .that(plain.attributes["parent"]).isEqualTo("@android:style/Theme.DeviceDefault.DayNight")
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `the plain theme resolves the colour roles like DeviceDefault DayNight - light`() {
        assertThemeNeutralRuntime()
    }

    @Test
    @Config(qualifiers = "night")
    fun `the plain theme resolves the colour roles like DeviceDefault DayNight - night`() {
        assertThemeNeutralRuntime()
    }

    private fun assertThemeNeutralRuntime() {
        val app = RuntimeEnvironment.getApplication()
        val plain = ContextThemeWrapper(app, R.style.Theme_PolishedRecognition_Plain)
        val base = ContextThemeWrapper(app, android.R.style.Theme_DeviceDefault_DayNight)
        for (attr in NEUTRAL_ATTRS) {
            val name = app.resources.getResourceEntryName(attr)
            assertWithMessage("Theme.PolishedRecognition.Plain vs DeviceDefault.DayNight: $name")
                .that(resolved(plain, attr)).isEqualTo(resolved(base, attr))
        }
    }

    private fun resolved(context: ContextThemeWrapper, attr: Int): Int {
        val attrs = context.obtainStyledAttributes(intArrayOf(attr))
        return try {
            val list: ColorStateList? = attrs.getColorStateList(0)
            if (list != null) list.defaultColor else attrs.getColor(0, 0)
        } finally {
            attrs.recycle()
        }
    }

    /** `<item name=...>` children of a style in a given XML file (style nesting is flat here). */
    private fun itemsOfStyle(file: File, styleName: String): List<String> {
        val out = mutableListOf<String>()
        val text = file.readText()
        val block = Regex(
            "<style\\s+name=\"${Regex.escape(styleName)}\"[^>]*>(.*?)</style>",
            RegexOption.DOT_MATCHES_ALL,
        ).find(text)?.groupValues?.get(1) ?: return emptyList()
        Regex("<item\\s+name=\"([^\"]+)\"").findAll(block).forEach { out += it.groupValues[1] }
        return out
    }

    // ------------------------------------------------------------------ rule 6

    @Test
    fun `kotlin keeps no colour reads, argb literals or named colours outside the allow-list`() {
        val violations = mutableListOf<String>()
        val files = File(moduleDir(), "src/main/java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()

        for (file in files) {
            val relative = file.relativeTo(moduleDir()).path
            val code = stripComments(file.readText())
            val lines = code.lines()
            lines.forEachIndexed { index, line ->
                val where = "$relative:${index + 1}"
                Regex("""R\.color\.([A-Za-z0-9_]+)""").findAll(line).forEach { match ->
                    val name = match.groupValues[1]
                    val allowed = name in OWNED_COLOURS
                    if (!allowed) {
                        violations += "$where R.color.$name is outside the allow-list " +
                            "(OWNED_COLOURS $OWNED_COLOURS)"
                    }
                }
                if (line.contains("Color.parseColor")) {
                    violations += "$where Color.parseColor is forbidden — take the theme role"
                }
                Regex("""(?<![A-Za-z0-9_])Color\.([A-Z][A-Za-z0-9_]*)""")
                    .findAll(line).forEach { match ->
                        val constant = match.groupValues[1]
                        if (constant != "TRANSPARENT") {
                            violations += "$where Color.$constant is a named colour constant " +
                                "(only Color.TRANSPARENT is allowed)"
                        }
                    }
                Regex("""(?<![A-Za-z0-9_])0x([0-9A-Fa-f]+)""").findAll(line).forEach { match ->
                    val digits = match.groupValues[1]
                    // N5: 8-hex-digit ARGB literals are forbidden; 0x00-prefixed masks
                    // (0x00FFFFFF), short alpha constants (0xFF) and 16-bit masks are fine.
                    if (digits.length == 8 && !digits.startsWith("00")) {
                        violations += "$where 0x$digits is an ARGB literal — use a theme role"
                    }
                }
            }
        }

        assertWithMessage("Kotlin colour policy violations:\n" + violations.joinToString("\n"))
            .that(violations).isEmpty()
        assertWithMessage("the Kotlin scan read no files — vacuous")
            .that(files.size).isGreaterThan(10)
    }

    /** Drops `//` line comments and block comments so docs/examples are not scanned as code. */
    private fun stripComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inString = false
        var inBlock = 0
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            if (inBlock > 0) {
                if (c == '*' && next == '/') {
                    inBlock--
                    i += 2
                    continue
                }
                if (c == '/' && next == '*') {
                    inBlock++
                    i += 2
                    continue
                }
                if (c == '\n') out.append('\n')
                i++
                continue
            }
            if (inString) {
                out.append(c)
                if (c == '\\' && next != null) {
                    out.append(next)
                    i += 2
                    continue
                }
                if (c == '"') inString = false
                i++
                continue
            }
            if (c == '"') {
                inString = true
                out.append(c)
                i++
                continue
            }
            if (c == '/' && next == '/') {
                while (i < source.length && source[i] != '\n') i++
                continue
            }
            if (c == '/' && next == '*') {
                inBlock++
                i += 2
                continue
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    // ------------------------------------------------------------------ rule 7

    @Test
    fun `the lint baseline is gone and TextContrast stays an error`() {
        val module = moduleDir()
        val lintConfig = File(module, "lint.xml")
        val baseline = File(module, "lint-baseline.xml")

        assertWithMessage("app/lint.xml is missing").that(lintConfig.isFile).isTrue()
        assertWithMessage(
            "app/lint.xml must declare TextContrast as an error — it is the one check that " +
                "may never be downgraded to a backlog item"
        ).that(lintConfig.readText()).contains("id=\"TextContrast\" severity=\"error\"")

        // #193/#197: the 77-entry baseline was burned down to zero and deleted; the gate is
        // total now. Do not "regenerate" it — a re-appearing baseline silently re-legalises
        // every finding it captures. Fix the finding at the source, or write an inline
        // `@Suppress` / `lint.xml` ignore that names its reason at the line.
        assertWithMessage(
            "app/lint-baseline.xml exists again — a baseline silently re-legalises every " +
                "finding it captures, so it must never return (#193). Fix the finding or write " +
                "an inline suppression with a reason; never re-baseline."
        ).that(baseline.isFile).isFalse()
    }

    // ------------------------------------------------------------------ scanning

    /**
     * Every layout, layout-land, xml, drawable and color resource must have been
     * read, so a renamed directory or a swallowed parse error cannot silently
     * shrink the policy's reach.
     */
    @Test
    fun `the scan covers every layout, layout-land, xml and drawable resource`() {
        val res = File(moduleDir(), "src/main/res")
        listOf("layout", "layout-land", "xml", "drawable", "color").forEach { kind ->
            val expected = File(res, kind).listFiles { f -> f.isFile && f.extension == "xml" }
                .orEmpty().map { it.name }.sorted()
            val scanned = scannedFiles.filter { it.parentFile?.name == kind }.map { it.name }
            assertWithMessage("res/$kind is not fully covered by the policy test")
                .that(scanned).containsExactlyElementsIn(expected)
            assertWithMessage("res/$kind holds no XML — the policy test is vacuous")
                .that(expected).isNotEmpty()
        }
        assertWithMessage("res/layout must hold the known layouts")
            .that(scannedFiles.count { it.parentFile?.name == "layout" }).isAtLeast(8)
    }

    /**
     * #333: the one line role is derived from the theme (system foreground at
     * 30 % alpha, `android:alpha` on the selector item since API 23; minSdk 29)
     * and resolves that way on API 29 and 34 alike.
     */
    @Test
    fun `the line role is the theme foreground at 30 percent`() {
        val line = File(resDir(), "color/line.xml")
        assertWithMessage("res/color/line.xml must exist (#333)").that(line.isFile).isTrue()
        val item = parse(line).firstOrNull { it.name == "item" }
            ?: throw AssertionError("res/color/line.xml declares no <item>")
        assertWithMessage("the line role takes the theme foreground (#333)")
            .that(item.attributes["android:color"]).isEqualTo("?android:attr/colorForeground")
        assertWithMessage("the line role carries the 30 % alpha (#333)")
            .that(item.attributes["android:alpha"]).isEqualTo("0.3")
    }

    @Test
    @Config(sdk = [29, 34])
    fun `the line role resolves to 30 percent of the theme foreground on API 29 and 34`() {
        val app = RuntimeEnvironment.getApplication()
        val themed = ContextThemeWrapper(app, R.style.Theme_PolishedRecognition_Plain)
        val foreground = resolved(themed, android.R.attr.colorForeground)
        val line = androidx.core.content.ContextCompat.getColorStateList(themed, R.color.line)!!
            .defaultColor
        val expected = android.graphics.Color.argb(
            Math.round(0.3f * 255),
            android.graphics.Color.red(foreground),
            android.graphics.Color.green(foreground),
            android.graphics.Color.blue(foreground),
        )
        assertWithMessage("R.color.line must be the 30 % foreground on SDK ${android.os.Build.VERSION.SDK_INT}")
            .that(line).isEqualTo(expected)
    }

    // ------------------------------------------------------------------ plumbing

    private data class Element(
        val file: String,
        val line: Int,
        val name: String,
        val attributes: Map<String, String>,
        var text: String,
    ) {
        fun where(): String = "$file:$line"
    }

    private fun parse(file: File): List<Element> {
        val collector = Collector(file.name)
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        file.inputStream().use { factory.newSAXParser().parse(it, collector) }
        return collector.elements
    }

    private class Collector(private val fileName: String) : DefaultHandler() {
        val elements = mutableListOf<Element>()
        private val open = mutableListOf<Pair<Element, StringBuilder>>()
        private var locator: Locator? = null

        override fun setDocumentLocator(locator: Locator) {
            this.locator = locator
        }

        override fun startElement(uri: String?, localName: String?, qName: String, atts: Attributes) {
            val attributes = LinkedHashMap<String, String>(atts.length)
            for (i in 0 until atts.length) attributes[atts.getQName(i)] = atts.getValue(i)
            val element = Element(fileName, locator?.lineNumber ?: -1, qName, attributes, "")
            elements += element
            open += element to StringBuilder()
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (open.isEmpty()) return
            open.last().second.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            if (open.isEmpty()) return
            val (element, text) = open.removeAt(open.lastIndex)
            element.text = text.toString().trim()
        }
    }

    /** `<color name>` entries of one palette file. */
    private fun palette(dir: String): Set<String> =
        parse(File(resDir(), "$dir/colors.xml"))
            .filter { it.name == "color" }
            .mapNotNull { it.attributes["name"] }
            .toSet()

    private fun isMonoPlaceholder(attributeName: String, value: String): Boolean =
        attributeName in MONO_COLOUR_ATTRS && value == MONO_PLACEHOLDER

    /** `@color/NAME` → `NAME`; `@android:color/…`, `?android:attr/…` and plain values → null. */
    private fun colourReference(value: String): String? =
        if (value.startsWith(OUR_COLOR_PREFIX)) value.removePrefix(OUR_COLOR_PREFIX) else null

    private fun resDir(): File = File(moduleDir(), "src/main/res")

    /**
     * The `app` module directory. Unit tests run with the module as working directory, but the
     * walk up keeps the test correct when the host changes that (it looks for `src/main/res`).
     */
    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError(
            "cannot locate the app module (src/main/res/layout) from " +
                File(System.getProperty("user.dir") ?: ".").absolutePath
        )
    }

    private companion object {
        const val LIGHT_DIR = "values"
        const val NIGHT_DIR = "values-night"

        const val ANDROID_ATTR = "?android:attr/"
        const val ANDROID_COLOR_PREFIX = "@android:color/"
        const val TRANSPARENT = "@android:color/transparent"
        const val OUR_COLOR_PREFIX = "@color/"
        const val MONO_PLACEHOLDER = "#FF000000"

        val MONO_COLOUR_ATTRS = setOf("android:fillColor", "android:strokeColor")

        /** `#RGB`, `#ARGB`, `#RRGGBB`, `#AARRGGBB` — longest first so the match is greedy. */
        val RAW_LITERAL = Regex("#(?:[0-9A-Fa-f]{8}|[0-9A-Fa-f]{6}|[0-9A-Fa-f]{4}|[0-9A-Fa-f]{3})(?![0-9A-Fa-f])")

        /** Files exempt from rule 1 (launcher icon + the status-bar notification icon). */
        val RAW_LITERAL_ALLOWED = setOf("ic_launcher_foreground.xml", "ic_notification_mic.xml")

        /** The final allow-list (#314 owner decision 3, Q2). */
        val OWNED_COLOURS = setOf(
            "recording_pulse_red",
            "toast_strip_background",
            "toast_strip_text",
        )

        const val LINE_ROLE = "line"

        /** Own colours (palettes) plus the one theme-derived role `res/color/line.xml`. */
        val allowedColours: Set<String> get() = OWNED_COLOURS + LINE_ROLE

        /** Colour attributes that must resolve identically to DeviceDefault.DayNight. */
        val NEUTRAL_ATTRS = intArrayOf(
            android.R.attr.colorBackground,
            android.R.attr.textColorPrimary,
            android.R.attr.textColorSecondary,
            android.R.attr.textColorTertiary,
            android.R.attr.colorControlNormal,
            android.R.attr.colorControlActivated,
            android.R.attr.colorAccent,
            android.R.attr.colorForeground,
            android.R.attr.textColorPrimaryInverse,
        )
    }

    /** Every layout, layout-land, xml, drawable and color resource, sorted for stable messages. */
    private val scannedFiles: List<File> by lazy {
        val res = resDir()
        listOf("layout", "layout-land", "xml", "drawable", "color").flatMap { kind ->
            File(res, kind).listFiles { f -> f.isFile && f.extension == "xml" }.orEmpty().toList()
        }.sortedBy { it.path }
    }
}
