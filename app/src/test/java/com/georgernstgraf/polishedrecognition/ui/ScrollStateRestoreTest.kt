package com.georgernstgraf.polishedrecognition.ui

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.ScrollView
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/**
 * #329: the six Settings screens keep their scroll position across a
 * recreation — the platform saves `ScrollY` for a `ScrollView` with an id, and
 * the Activity's view-hierarchy restore applies it after the content is built.
 *
 * The content height is synthetic (`minimumHeight` on the child) and the root
 * is laid out with fixed specs: Robolectric measures text heights as constants
 * (pitfalls/testing.md), so a text-metric scroll pin would measure nothing.
 */
@RunWith(RobolectricTestRunner::class)
class ScrollStateRestoreTest {

    private data class Screen(
        val cls: Class<out Activity>,
        val rootId: Int,
        val scrollId: Int,
        val layout: String,
        val rootName: String,
        val scrollName: String,
    )

    private val screens = listOf(
        Screen(
            SettingsActivity::class.java,
            R.id.settings_root, R.id.settings_scroll,
            "activity_settings.xml", "settings_root", "settings_scroll",
        ),
        Screen(
            ProvidersActivity::class.java,
            R.id.providers_root, R.id.providers_scroll,
            "activity_providers.xml", "providers_root", "providers_scroll",
        ),
        Screen(
            PromptsActivity::class.java,
            R.id.prompts_root, R.id.prompts_scroll,
            "activity_prompts.xml", "prompts_root", "prompts_scroll",
        ),
        Screen(
            OutputControlActivity::class.java,
            R.id.output_control_root, R.id.output_control_scroll,
            "activity_output_control.xml", "output_control_root", "output_control_scroll",
        ),
        Screen(
            AdvancedActivity::class.java,
            R.id.advanced_root, R.id.advanced_scroll,
            "activity_advanced.xml", "advanced_root", "advanced_scroll",
        ),
        Screen(
            DebuggingActivity::class.java,
            R.id.debugging_root, R.id.debugging_scroll,
            "activity_debugging.xml", "debugging_root", "debugging_scroll",
        ),
    )

    @Before
    fun setUp() {
        Toasts.cancelAll()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        SettingsDraft.clear()
    }

    private fun scroll(activity: Activity, screen: Screen): ScrollView =
        activity.findViewById(screen.scrollId)

    private fun layoutRoot(activity: Activity, screen: Screen, viewportHeight: Int = 500) {
        val root = activity.findViewById<View>(screen.rootId)
        val sv = scroll(activity, screen)
        sv.getChildAt(0).minimumHeight = 4000
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(viewportHeight, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 1000, viewportHeight)
    }

    @Test
    fun `the scroll position survives a recreation on every settings screen`() {
        for (screen in screens) {
            SettingsDraft.clear()
            val controller = Robolectric.buildActivity(screen.cls)
            val first = controller.setup().get()
            layoutRoot(first, screen)
            val sv = scroll(first, screen)
            val maxScroll = sv.getChildAt(0).height - sv.height
            assertThat(maxScroll).isGreaterThan(TARGET_SCROLL)
            sv.scrollTo(0, TARGET_SCROLL)
            assertThat(sv.scrollY).isEqualTo(TARGET_SCROLL)

            val saved = Bundle()
            controller.pause().stop()
            controller.saveInstanceState(saved)
            controller.destroy()

            val reborn = Robolectric.buildActivity(screen.cls)
            val recreated = reborn.create(saved).get()
            // The content height must exist before the first layout: ScrollView
            // applies the pending saved scroll position in onLayout and clamps
            // it against the content height there.
            scroll(recreated, screen).getChildAt(0).minimumHeight = 4000
            reborn.start().restoreInstanceState(saved).postCreate(saved).resume().visible()
            layoutRoot(recreated, screen)

            assertThat(scroll(recreated, screen).scrollY)
                .isEqualTo(TARGET_SCROLL)
        }
    }

    @Test
    fun `a cold start without saved state begins at the top on every settings screen`() {
        for (screen in screens) {
            SettingsDraft.clear()
            val activity = Robolectric.buildActivity(screen.cls).setup().get()
            layoutRoot(activity, screen)

            assertThat(scroll(activity, screen).scrollY).isEqualTo(0)
        }
    }

    @Test
    fun `each settings layout gives its ScrollView its own id as a direct child of the root`() {
        for (screen in screens) {
            val elements = parseLayout(screen.layout)
            assertThat(elements.first().name).isEqualTo("FrameLayout")
            assertThat(idOf(elements.first())).isEqualTo(screen.rootName)
            val scrollElement = elements[1]
            assertThat(scrollElement.name).isEqualTo("ScrollView")
            assertThat(idOf(scrollElement)).isEqualTo(screen.scrollName)
            assertThat(elements.count { it.name == "ScrollView" }).isEqualTo(1)
        }
    }

    // ------------------------------------------------------------ static SAX

    private data class Element(
        val name: String,
        val attributes: Map<String, String>,
        val depth: Int,
    )

    private fun resDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) {
                return File(dir, "src/main/res/layout")
            }
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate app/src/main/res/layout")
    }

    private fun parseLayout(name: String): List<Element> {
        val elements = mutableListOf<Element>()
        var depth = 0
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isValidating = false
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        File(resDir(), name).inputStream().use { input ->
            factory.newSAXParser().parse(
                input,
                object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String,
                        atts: Attributes,
                    ) {
                        val attributes = LinkedHashMap<String, String>(atts.length)
                        for (i in 0 until atts.length) {
                            attributes[atts.getQName(i)] = atts.getValue(i)
                        }
                        elements += Element(qName, attributes, depth)
                        depth++
                    }

                    override fun endElement(uri: String?, localName: String?, qName: String) {
                        depth--
                    }
                },
            )
        }
        return elements
    }

    private fun idOf(element: Element): String? =
        element.attributes["android:id"]
            ?.removePrefix("@+id/")
            ?.removePrefix("@id/")

    @Test
    fun `help keeps its webview id`() {
        val help = parseLayout("activity_help.xml")
        assertThat(help.single().name).isEqualTo("WebView")
        assertThat(idOf(help.single())).isEqualTo("help_webview")
    }

    private companion object {
        const val TARGET_SCROLL = 200
    }
}
