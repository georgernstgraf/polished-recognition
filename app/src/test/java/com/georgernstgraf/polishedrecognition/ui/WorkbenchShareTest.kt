package com.georgernstgraf.polishedrecognition.ui

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.IntentSender
import android.os.Bundle
import android.os.Parcel
import android.service.chooser.ChooserResult
import android.view.View
import android.widget.ImageButton
import androidx.core.content.IntentCompat
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
import com.georgernstgraf.polishedrecognition.pipeline.LineWrapPolicy
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/** #296: a real logo rides inside SharePair's 24-dp [android.graphics.drawable.DrawableWrapper]. */
private fun ImageButton.shownLogo(): android.graphics.drawable.Drawable? =
    (drawable as? android.graphics.drawable.DrawableWrapper)?.drawable ?: drawable

/**
 * #244 (share wave), extended by #264/#270: the ACTION_SEND text share over the
 * field bars — the GLYPH (`bar_share_pick`, always) opens the app chooser, the
 * slot beside it (`bar_share_direct`) sends the same text straight to the
 * remembered app: the #270 DUMMY until the first pick, the app logo after.
 *
 * The tests are SPLIT BY RUNTIME (R4/B6) — the sender extra's NAME and the
 * callback payload both change at API 35:
 *
 * - **Legacy (this file's default, the suite's `robolectric.properties` sdk=34
 *   pin):** `createChooser(target, title, sender)` puts the sender under
 *   [Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER]; the receiver's fallback
 *   reads [Intent.EXTRA_CHOSEN_COMPONENT] as a ComponentName.
 * - **Modern ([modern] class, `@Config(sdk = [35])` — Robolectric 4.14.1
 *   carries the SDK-35 shadows; SDK 36 needs >= 4.16, which does not exist
 *   yet):** the sender sits under [Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER]
 *   (the SDK-35 `Flags.enableChooserResult` is on), and the callback payload
 *   is a [ChooserResult] under [Intent.EXTRA_CHOOSER_RESULT] — the guarded
 *   production path (SDK_INT >= 35).
 */
@RunWith(RobolectricTestRunner::class)
class WorkbenchShareTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
    }

    private fun seed(vararg texts: String): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        texts.forEach { store.append(it) }
        return store
    }

    private fun launch(): WorkbenchActivity {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        return controller.setup().get()
    }

    /** A deterministic stand-in for a foreign app's logo (R2/N2 keeps its colours). */
    private fun icon(): android.graphics.drawable.Drawable =
        android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())

    private fun remember(component: ComponentName) {
        SettingsStore(context).lastShareTarget = component.packageName
        SettingsStore(context).lastShareComponent = component.flattenToString()
    }

    private fun WorkbenchActivity.click(id: Int) = findViewById<View>(id).performClick()

    private fun WorkbenchActivity.enabled(id: Int) = findViewById<View>(id).isEnabled

    private fun WorkbenchActivity.button(id: Int): ImageButton = findViewById(id)

    /**
     * #250/#264/#291: the Raw and Polished bar modules each include the pair
     * — every child id
     * (`bar_share_pick`, `bar_share_direct`) exists in each copy, so a share
     * button is always resolved SCOPED to its copy (an unscoped lookup would
     * always hit copy 1).
     */
    private fun WorkbenchActivity.inBar(barId: Int, childId: Int): View =
        findViewById<View>(barId).findViewById(childId)

    private fun WorkbenchActivity.clickInBar(barId: Int, childId: Int) =
        inBar(barId, childId).performClick()

    private fun WorkbenchActivity.enabledInBar(barId: Int, childId: Int) =
        inBar(barId, childId).isEnabled

    private fun WorkbenchActivity.buttonInBar(barId: Int, childId: Int): ImageButton =
        inBar(barId, childId) as ImageButton

    /** ◀/▶ enter the ring at the newest dictation (one stored entry is enough). */
    private fun WorkbenchActivity.showNewest() {
        click(R.id.workbench_next)
    }

    // ------------------------------------------------------- the chooser

    @Test
    fun `the raw share opens the text chooser with the visible raw text`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        // #244 (review B4): the SENDER pin on the LEGACY runtime — the
        // SDK-34 framework writes the IntentSender under the LEGACY extra;
        // the modern extra must be absent here (the split at API 35).
        assertThat(
            IntentCompat.getParcelableExtra(
                chooser, Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER, IntentSender::class.java
            )
        ).isNotNull()
        assertThat(
            IntentCompat.getParcelableExtra(
                chooser, Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER, IntentSender::class.java
            )
        ).isNull()
        // The share intent is NESTED under EXTRA_INTENT (the createChooser
        // contract on EVERY API).
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(send?.type).isEqualTo("text/plain")
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
    }

    @Test
    fun `the polished share sends the polished text`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("polished text")
    }

    /**
     * #202/#203: every reader commits first — the raw share must reach the
     * store with the edit, not with the last persisted draft.
     */
    @Test
    fun `the raw share commits the draft before it shares`() {
        val store = seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()
        activity.findViewById<android.widget.EditText>(R.id.workbench_raw)
            .setText("raw text, edited")

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        assertThat(store.loadAll().last().raw).isEqualTo("raw text, edited")
        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text, edited")
    }

    /** An empty field is a disabled button — never an empty share. */
    @Test
    fun `an empty field has no share and nothing starts`() {
        val activity = launch()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_pick)).isFalse()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_direct)).isFalse()
        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        assertThat(Shadows.shadowOf(activity).nextStartedActivity).isNull()
    }

    /**
     * #302 Q8: the shared text decision enables share whenever there is text
     * (raw or polished); the same button prefers polished over raw.
     */
    @Test
    fun `the share button follows the shared text decision`() {
        seed("raw only")
        val activity = launch()
        activity.showNewest()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_pick)).isTrue()
        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.bar_share_direct)).isTrue()
    }

    // ---------------------------------------------------- the direct button

    /**
     * #264 task 5: the logo sends the SAME payload as the glyph — but as an
     * EXPLICIT intent to the remembered component, with no chooser anywhere.
     * Raw still commits its edit first (#202/#203).
     */
    @Test
    fun `the direct button sends the remembered app the text without a chooser`() {
        val store = seed("filler", "raw text")
        val component = ComponentName("com.example.termux", "com.example.termux.SendActivity")
        remember(component)
        val activity = launch()
        activity.showNewest()
        activity.findViewById<android.widget.EditText>(R.id.workbench_raw)
            .setText("raw text, edited")

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)

        val sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(sent.component).isEqualTo(component)
        assertThat(sent.type).isEqualTo("text/plain")
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text, edited")
        // No chooser on ANY shape: no EXTRA_INTENT wrapper, and the queue is empty.
        assertThat(sent.hasExtra(Intent.EXTRA_INTENT)).isFalse()
        assertThat(Shadows.shadowOf(activity).nextStartedActivity).isNull()
        assertThat(store.loadAll().last().raw).isEqualTo("raw text, edited")
    }

    @Test
    fun `the polished direct button sends the polished text`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        remember(ComponentName("com.example.termux", "com.example.termux.SendActivity"))
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)

        val sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.component?.packageName).isEqualTo("com.example.termux")
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("polished text")
    }

    /**
     * #263/#264: a value stored BEFORE the component existed only knows the
     * package — the direct send still works, package-addressed
     * ([ShareTarget.fallbackIntent]), never a crash and never a chooser.
     */
    @Test
    fun `a legacy package-only target sends by package`() {
        seed("filler", "raw text")
        SettingsStore(context).lastShareTarget = "com.example.legacy"
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)

        val sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(sent.`package`).isEqualTo("com.example.legacy")
        assertThat(sent.component).isNull()
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
    }

    /**
     * #264 task 7, #270-revised: without a remembered app the direct slot
     * wears the DUMMY — visible on EVERY bar copy (the owner: "das icon
     * fehlt auf allen 4 Leisten … bei ersten Mal brauchen wir da ein dummy").
     */
    @Test
    fun `without a remembered app the direct slot wears the dummy`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        for (bar in listOf(R.id.raw_bar_top)) {
            val direct = activity.inBar(bar, R.id.bar_share_direct)
            assertThat(direct.visibility).isEqualTo(View.VISIBLE)
            assertThat(Shadows.shadowOf(activity.buttonInBar(bar, R.id.bar_share_direct).drawable)
                .createdFromResId).isEqualTo(R.drawable.ic_share_target_placeholder)
            // The picker never becomes the dummy: it keeps the share glyph.
            assertThat(Shadows.shadowOf(activity.buttonInBar(bar, R.id.bar_share_pick).drawable)
                .createdFromResId).isEqualTo(R.drawable.ic_share)
        }
    }

    /**
     * #264 task 5 (owner checklist): the remembered app was uninstalled — the
     * tap forgets it, the logo disappears and the picker opens with the same
     * text. The throw is injected: the REAL resolver is the only place an
     * uninstalled component fails, and Robolectric resolves nothing.
     */
    @Test
    fun `a stale target forgets the app and opens the picker`() {
        seed("filler", "raw text")
        val component = ComponentName("com.example.gone", "com.example.gone.MainActivity")
        remember(component)
        val goneIcon = icon()
        val activity = launch()
        activity.appIconLoader = { pkg -> if (pkg == component.packageName) goneIcon else null }
        activity.renderShareTarget()
        activity.showNewest()
        assertThat(activity.inBar(R.id.raw_bar_top, R.id.bar_share_direct).visibility)
            .isEqualTo(View.VISIBLE)

        activity.shareStarter = { throw ActivityNotFoundException() }
        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)

        assertThat(SettingsStore(context).lastShareTarget).isNull()
        assertThat(SettingsStore(context).lastShareComponent).isNull()
        // #270: the slot never hides — the dummy returns with the forgotten
        // target (renderShareTarget runs on forget).
        assertThat(activity.inBar(R.id.raw_bar_top, R.id.bar_share_direct).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(
            Shadows.shadowOf(activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct).drawable)
                .createdFromResId
        ).isEqualTo(R.drawable.ic_share_target_placeholder)
        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
    }

    // ------------------------------------------- the legacy callback payload

    @Test
    fun `a legacy callback persists the chosen app package and paints the logo`() {
        val logo = icon()
        val activity = launch()
        // The icon path is deterministic through the loader seam (the
        // platform getApplicationIcon is not resolvable under Robolectric).
        activity.appIconLoader = { pkg ->
            if (pkg == "com.example.share") logo else null
        }

        val broadcast = Intent(WorkbenchActivity.ACTION_SHARE_TARGET_PICKED)
            .setPackage(activity.packageName)
            .putExtra(
                Intent.EXTRA_CHOSEN_COMPONENT,
                ComponentName("com.example.share", "com.example.share.MainActivity"),
            )
        activity.lastShareReceiver.onReceive(activity, broadcast)

        assertThat(SettingsStore(context).lastShareTarget)
            .isEqualTo("com.example.share")
        assertThat(SettingsStore(context).lastShareComponent)
            .isEqualTo(
                ComponentName("com.example.share", "com.example.share.MainActivity")
                    .flattenToString()
            )
        // #264: the LOGO is the direct button's — untinted (R2/N2), the glyph
        // keeps its bar tint and stays the share icon.
        val direct = activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        assertThat(direct.imageTintList).isNull()
        assertThat(direct.shownLogo()).isSameInstanceAs(logo)
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
        val pick = activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        assertThat(pick.imageTintList).isNotNull()
        assertThat(Shadows.shadowOf(pick.drawable).createdFromResId).isEqualTo(R.drawable.ic_share)
    }

    /**
     * #244 (review B1), #264: a COLD START with a pre-filled lastShareTarget
     * shows the last app's logo on the DIRECT button — WITHOUT any call to a
     * render method from the test. The lifecycle call (onCreate) is the thing
     * under test here; the old test hid this exact gap by calling the render
     * method itself.
     */
    @Test
    fun `a cold start renders the persisted logo only on the direct button`() {
        SettingsStore(context).lastShareTarget = "com.example.coldstart"
        val logo = icon()
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        // The seam must be in place BEFORE onCreate — the lifecycle call is
        // the subject, so the icon has to come from the injected loader.
        controller.get().appIconLoader = { pkg ->
            if (pkg == "com.example.coldstart") logo else null
        }
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()

        // The logo lives on the direct button …
        val direct = activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        assertThat(direct.shownLogo()).isSameInstanceAs(logo)
        assertThat(direct.imageTintList).isNull()
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
        // … and the picker never shows it: the glyph stays the share glyph.
        for (bar in listOf(R.id.raw_bar_top)) {
            val pick = activity.buttonInBar(bar, R.id.bar_share_pick)
            assertThat(Shadows.shadowOf(pick.drawable).createdFromResId)
                .isEqualTo(R.drawable.ic_share)
            assertThat(pick.imageTintList).isNotNull()
        }
    }

    /**
     * #244 (review B1), #264: the recreation path too — a saved-instance
     * recreate with a pre-filled target must render the logo from the
     * lifecycle.
     */
    @Test
    fun `a recreated screen renders the persisted logo`() {
        SettingsStore(context).lastShareTarget = "com.example.recreate"
        val logo = icon()
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().appIconLoader = { pkg ->
            if (pkg == "com.example.recreate") logo else null
        }
        controller.get().ioDispatcher = Dispatchers.Unconfined
        controller.setup()
        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()
        val reborn = Robolectric.buildActivity(WorkbenchActivity::class.java)
        reborn.get().appIconLoader = controller.get().appIconLoader
        reborn.get().ioDispatcher = Dispatchers.Unconfined
        val recreated = reborn.create(saved).start().resume().visible().get()

        val direct = recreated.findViewById<View>(R.id.raw_bar_top)
            .findViewById<ImageButton>(R.id.bar_share_direct)
        assertThat(direct.shownLogo()).isSameInstanceAs(logo)
        assertThat(direct.imageTintList).isNull()
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
    }

    // -------------------------------------------------------- the icon rules

    @Test
    fun `the remembered app shows on the direct slot and falls back to the dummy without one`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        // No target yet: the slot wears the #270 dummy, tinted with the
        // theme text role (#314; the placeholder is a mono #FF000000 vector).
        val pick = activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        val barTint = pick.imageTintList
        assertThat(barTint).isNotNull()
        assertThat(activity.inBar(R.id.raw_bar_top, R.id.bar_share_direct).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(
            Shadows.shadowOf(activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct).drawable)
                .createdFromResId
        ).isEqualTo(R.drawable.ic_share_target_placeholder)

        // The remembered app's logo takes over the direct slot — the tint on
        // it stays empty so the logo keeps its own colours (never a one-colour
        // silhouette). The loader is injected: the platform getApplicationIcon
        // is not resolvable under Robolectric.
        val logo = icon()
        activity.appIconLoader = { pkg ->
            if (pkg == "com.example.app") logo else null
        }
        SettingsStore(context).lastShareTarget = "com.example.app"
        activity.renderShareTarget()

        val direct = activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        assertThat(direct.imageTintList).isNull()
        assertThat(direct.shownLogo()).isSameInstanceAs(logo)
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
        // The glyph is untouched by the logo: same drawable, same tint.
        assertThat(pick.imageTintList).isEqualTo(barTint)
        assertThat(Shadows.shadowOf(pick.drawable).createdFromResId)
            .isEqualTo(R.drawable.ic_share)

        // The app disappears (or nothing was shared): the slot falls back to
        // the #270 dummy; there is no glyph to restore, because the glyph
        // never left its own button.
        SettingsStore(context).lastShareTarget = null
        activity.renderShareTarget()
        assertThat(activity.inBar(R.id.raw_bar_top, R.id.bar_share_direct).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(
            Shadows.shadowOf(activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct).drawable)
                .createdFromResId
        ).isEqualTo(R.drawable.ic_share_target_placeholder)
        assertThat(pick.imageTintList).isEqualTo(barTint)
        assertThat(Shadows.shadowOf(pick.drawable).createdFromResId)
            .isEqualTo(R.drawable.ic_share)

        // A deinstalled app falls back deterministically through the seam:
        // the loader returns null, the slot wears the dummy.
        SettingsStore(context).lastShareTarget = "com.example.uninstalled"
        activity.renderShareTarget()
        assertThat(activity.inBar(R.id.raw_bar_top, R.id.bar_share_direct).visibility)
            .isEqualTo(View.VISIBLE)
        assertThat(
            Shadows.shadowOf(activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct).drawable)
                .createdFromResId
        ).isEqualTo(R.drawable.ic_share_target_placeholder)
    }

    /**
     * #270 (finding 14): the LOGO follows the same ladder as the direct send
     * — the package key first, else the package derived from the remembered
     * component — so a component-only memory paints the real logo, and a
     * bare render() (any page change) repaints the stand idempotently.
     */
    @Test
    fun `a component-only memory paints the logo and every render keeps it`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        // (a) ONLY the component is remembered (#263's key): the direct send
        // already works from it alone — the logo must follow suit, not let
        // the #270 dummy stand. The loader is injected: the platform
        // getApplicationIcon is not resolvable under Robolectric.
        val component = ComponentName("com.example.only", "com.example.only.MainActivity")
        SettingsStore(context).lastShareComponent = component.flattenToString()
        val logo = icon()
        activity.appIconLoader = { pkg -> if (pkg == "com.example.only") logo else null }
        activity.renderShareTarget()
        val bars = listOf(R.id.raw_bar_top)
        for (barId in bars) {
            val direct = activity.buttonInBar(barId, R.id.bar_share_direct)
            assertThat(direct.shownLogo()).isSameInstanceAs(logo)
            // R2/N2: a foreign logo keeps its own colours — never tinted.
            assertThat(direct.imageTintList).isNull()
            assertThat(direct.visibility).isEqualTo(View.VISIBLE)
        }

        // (b) BOTH keys together: the explicit package key wins, same logo.
        SettingsStore(context).lastShareTarget = "com.example.only"
        activity.renderShareTarget()
        assertThat(activity.buttonInBar(R.id.raw_bar_top, R.id.bar_share_direct).shownLogo())
            .isSameInstanceAs(logo)

        // The idempotent repaint: a PAGE CHANGE runs render() — the logo
        // must survive it on both bars (the ordering guard of #270).
        activity.showNewest()
        for (barId in bars) {
            assertThat(activity.buttonInBar(barId, R.id.bar_share_direct).shownLogo())
                .isSameInstanceAs(logo)
        }

        // (c) nothing remembered: the #270 dummy returns on every bar —
        // tinted with the theme text role again (#314; the logo stays untinted).
        SettingsStore(context).lastShareTarget = null
        SettingsStore(context).lastShareComponent = null
        activity.renderShareTarget()
        for (barId in bars) {
            val direct = activity.buttonInBar(barId, R.id.bar_share_direct)
            assertThat(Shadows.shadowOf(direct.drawable).createdFromResId)
                .isEqualTo(R.drawable.ic_share_target_placeholder)
            assertThat(direct.imageTintList).isNotNull()
            val expected = serviceTint(direct, android.R.attr.textColorPrimary)
            assertThat(direct.imageTintList!!.defaultColor).isEqualTo(expected)
        }
    }

    /** The theme's textColorPrimary in the direct button's context (#314). */
    private fun serviceTint(view: android.view.View, attr: Int): Int {
        val attrs = view.context.obtainStyledAttributes(intArrayOf(attr))
        return try {
            attrs.getColorStateList(0)!!.defaultColor
        } finally {
            attrs.recycle()
        }
    }

    /**
     * #270 (finding 14) / #296: the remembered logo is pinned to the 24-dp
     * icon box inside the 48-dp button — the same visual size as the other
     * 24-dp bar icons (its style scale 1.2× applies on top). Removing the 8-dp
     * padding means the `ImageView` would otherwise stretch an intrinsicless
     * logo to its 48-dp content rect; `SharePair` wraps the logo in a
     * `DrawableWrapper` that reports the 24-dp box and centres the child.
     */
    @Test
    fun `an oversized remembered logo is pinned to the 24dp icon box`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        val oversized = android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())
        SettingsStore(context).lastShareTarget = "com.example.app"
        activity.appIconLoader = { pkg -> if (pkg == "com.example.app") oversized else null }
        activity.renderShareTarget()

        val iconPx = (24 * activity.resources.displayMetrics.density).toInt()
        for (barId in listOf(R.id.raw_bar_top)) {
            val direct = activity.buttonInBar(barId, R.id.bar_share_direct)
            assertThat(direct.drawable)
                .isInstanceOf(android.graphics.drawable.DrawableWrapper::class.java)
            assertThat(direct.shownLogo()).isSameInstanceAs(oversized)
            // No padding on the direct button any more (#296).
            assertThat(direct.paddingLeft).isEqualTo(0)
            assertThat(direct.paddingRight).isEqualTo(0)
            // The inner logo's painted bounds are the 24-dp box, not the 48-dp button.
            assertThat(oversized.bounds.width()).isEqualTo(iconPx)
            assertThat(oversized.bounds.height()).isEqualTo(iconPx)
            assertThat(oversized.bounds.width()).isLessThan(direct.width)
            // The wrapper's own intrinsic size is the same 24-dp box.
            assertThat(direct.drawable.intrinsicWidth).isEqualTo(iconPx)
            assertThat(direct.drawable.intrinsicHeight).isEqualTo(iconPx)
        }
    }

    /**
     * The PendingIntent carries the MUTABLE flag the callback needs (API 31+)
     * and is package-scoped (the NOT_EXPORTED pairing).
     */
    @Test
    fun `the share sender pending intent is mutable and package-scoped`() {
        val activity = launch()

        val sender = activity.shareSender
        val flags = Shadows.shadowOf(sender).getFlags()
        assertThat(flags and PendingIntent.FLAG_MUTABLE).isEqualTo(PendingIntent.FLAG_MUTABLE)
        assertThat(flags and PendingIntent.FLAG_UPDATE_CURRENT)
            .isEqualTo(PendingIntent.FLAG_UPDATE_CURRENT)
        assertThat(Shadows.shadowOf(sender).getSavedIntent().`package`)
            .isEqualTo(activity.packageName)
    }

    // ------------------------------------ #271: the summary as the title

    /** Seeds one dictation WITH a summary in the language the spinner holds. */
    private fun seedWithSummary(text: String = "raw text", summary: String = "the headline"): DictationStore {
        val store = DictationStore(context, fifoSize = { 10 })
        store.append("filler")
        val dictation = store.append(text)
        store.applyPolish(dictation.id, text, summary, null)
        return store
    }

    /**
     * #271: the chooser payload carries the summary as `EXTRA_SUBJECT` — the
     * GitHub app reads it as the issue TITLE, `EXTRA_TEXT` stays the body.
     */
    @Test
    fun `the chooser sends the summary as the subject beside the raw text`() {
        seedWithSummary()
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }

    @Test
    fun `the polished chooser sends the summary too`() {
        val store = DictationStore(context, fifoSize = { 10 })
        store.append("filler")
        val dictation = store.append("raw text")
        store.applyPolish(dictation.id, "polished text", "the headline", null)
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("polished text")
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }

    /**
     * #271: the DIRECT send (component and legacy-package ladder) carries the
     * same payload as the chooser — one builder, so the two cannot drift.
     */
    @Test
    fun `the direct send carries the summary as the subject`() {
        seedWithSummary()
        remember(ComponentName("com.example.termux", "com.example.termux.SendActivity"))
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)

        val sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
        assertThat(sent.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }

    @Test
    fun `the polished direct send carries the summary as the subject`() {
        val store = DictationStore(context, fifoSize = { 10 })
        store.append("filler")
        val dictation = store.append("raw text")
        store.applyPolish(dictation.id, "polished text", "the headline", null)
        remember(ComponentName("com.example.termux", "com.example.termux.SendActivity"))
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)

        val sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("polished text")
        assertThat(sent.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }

    /** A never-polished dictation shares without a title — no empty extra. */
    @Test
    fun `a page without a summary sends no subject and no error`() {
        seed("filler", "raw text")
        remember(ComponentName("com.example.termux", "com.example.termux.SendActivity"))
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.hasExtra(Intent.EXTRA_SUBJECT)).isFalse()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        val sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.hasExtra(Intent.EXTRA_SUBJECT)).isFalse()
    }

    /**
     * #302 Q6: a spinner change neither hides nor deletes the summary — the
     * stored headline is still sent as the title.
     */
    @Test
    fun `a summary in another language is still sent`() {
        val store = DictationStore(context, fifoSize = { 10 })
        store.append("filler")
        val dictation = store.append("raw text")
        store.applyPolish(dictation.id, "raw text", "the german headline", "German")
        val activity = launch()
        activity.showNewest()
        activity.polishLanguage = "English"

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the german headline")
    }

    /**
     * #305 regression: polish → promote → light raw edit → share must send the
     * kept summary as the subject, even though the edit happens inside the
     * 500 ms draft debounce and the field was never left.
     */
    @Test
    fun `a raw edit after promote still sends the kept summary as the subject`() {
        seedWithSummary()
        val activity = launch()
        activity.showNewest()
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_promote)
        activity.findViewById<android.widget.EditText>(R.id.workbench_raw)
            .setText("raw text, edited")

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text, edited")
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }

    // ------------------------------------ #296: the delivery-boundary wrap

    private val longRaw = "eins zwei drei vier fünf sechs sieben acht neun zehn elf zwölf"
    private val longPolished = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda"

    private fun WorkbenchActivity.clipboardText(): String =
        context.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip?.getItemAt(0)?.text.toString()

    /**
     * #302 Q8: the ONE copy button copies the preferred text (Polished when
     * present, else Raw), wrapped globally exactly once, leaving field and
     * store untouched (N5). The clipboard carries no subject.
     */
    @Test
    fun `the one copy button prefers polished, falls back to raw, and wraps once`() {
        SettingsStore(context).wrapWidth = 20
        val store = seed("filler", longRaw)
        val id = store.loadAll().last().id
        val activity = launch()
        activity.showNewest()

        // Raw-only page: copies Raw, wrapped once.
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)
        assertThat(activity.clipboardText()).isEqualTo(LineWrapPolicy.wrap(longRaw, 20))
        assertThat(activity.findViewById<android.widget.EditText>(R.id.workbench_raw).text.toString())
            .isEqualTo(longRaw)
        assertThat(store.loadAll().last().raw).isEqualTo(longRaw)

        // With polished text present it prefers Polished.
        store.updatePolished(id, longPolished)
        val polishedActivity = launch()
        polishedActivity.showNewest()
        polishedActivity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)
        assertThat(polishedActivity.clipboardText())
            .isEqualTo(LineWrapPolicy.wrap(longPolished, 20))
        assertThat(polishedActivity.findViewById<android.widget.TextView>(R.id.workbench_polished).text.toString())
            .isEqualTo(longPolished)
        assertThat(store.loadAll().last().polished).isEqualTo(longPolished)
    }

    /**
     * #296/#302: the chooser payload is the preferred text (Polished when
     * present, else Raw) with the global wrap applied exactly once; the
     * headline stays untouched.
     */
    @Test
    fun `the chooser wraps the preferred text once and keeps the subject`() {
        SettingsStore(context).wrapWidth = 20
        val store = DictationStore(context, fifoSize = { 10 })
        store.append("filler")
        val rawOnly = store.append(longRaw)
        val activity = launch()
        activity.showNewest()

        // Raw-only page shares Raw.
        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        var chooser = Shadows.shadowOf(activity).nextStartedActivity
        var send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT))
            .isEqualTo(LineWrapPolicy.wrap(longRaw, 20))
        assertThat(send?.hasExtra(Intent.EXTRA_SUBJECT)).isFalse()

        // Polished present: the same button shares Polished, with the subject.
        store.applyPolish(rawOnly.id, longPolished, "the headline", null)
        val polishedActivity = launch()
        polishedActivity.showNewest()
        polishedActivity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        chooser = Shadows.shadowOf(polishedActivity).nextStartedActivity
        send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT))
            .isEqualTo(LineWrapPolicy.wrap(longPolished, 20))
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }

    /**
     * #296/#302: the direct send wraps the preferred text once (Polished when
     * present, else Raw), and the fallback into the chooser (no remembered
     * target) uses the same already-wrapped text — never a second wrap.
     */
    @Test
    fun `the direct and fallback sends wrap the preferred text once`() {
        SettingsStore(context).wrapWidth = 20
        val store = DictationStore(context, fifoSize = { 10 })
        store.append("filler")
        val dictation = store.append(longRaw)
        val component = ComponentName("com.example.termux", "com.example.termux.SendActivity")
        remember(component)
        val activity = launch()
        activity.showNewest()

        // Raw-only page: direct send of Raw.
        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        var sent = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT))
            .isEqualTo(LineWrapPolicy.wrap(longRaw, 20))

        // Polished present: the same button sends Polished with the subject.
        store.applyPolish(dictation.id, longPolished, "the headline", null)
        val polishedActivity = launch()
        polishedActivity.showNewest()
        polishedActivity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        sent = Shadows.shadowOf(polishedActivity).nextStartedActivity
        assertThat(sent.getStringExtra(Intent.EXTRA_TEXT))
            .isEqualTo(LineWrapPolicy.wrap(longPolished, 20))
        assertThat(sent.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")

        // No remembered target: the direct ladder falls back to the chooser
        // with the SAME wrapped text (no double wrap).
        SettingsStore(context).lastShareTarget = null
        SettingsStore(context).lastShareComponent = null
        polishedActivity.clickInBar(R.id.raw_bar_top, R.id.bar_share_direct)
        val chooser = Shadows.shadowOf(polishedActivity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT))
            .isEqualTo(LineWrapPolicy.wrap(longPolished, 20))
    }

    /**
     * #302 N3/#305: a raw edit inside the 500-ms debounce discards the polish;
     * the copy button commits first and therefore copies Raw, not the
     * already-discarded polished text, while the share commits the same edit
     * and sends the kept summary as the subject.
     */
    @Test
    fun `copy and share commit a raw edit before choosing the text`() {
        val store = seed("filler", "raw text")
        val id = store.loadAll().last().id
        store.applyPolish(id, "polished text", "old headline", null)
        val activity = launch()
        activity.showNewest()
        activity.findViewById<android.widget.EditText>(R.id.workbench_raw)
            .setText("raw text, edited")

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_copy)
        assertThat(activity.clipboardText()).isEqualTo("raw text, edited")
        assertThat(store.loadAll().last().polished).isNull()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)
        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text, edited")
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("old headline")
    }

    /**
     * #302 Q7/Q8: after the long-press clear, the preferred text is Raw and
     * the kept summary is still the share subject.
     */
    @Test
    fun `after clearing the polish the share sends raw with the kept summary`() {
        seedWithSummary()
        val activity = launch()
        activity.showNewest()
        val preview = activity.findViewById<View>(R.id.workbench_polished_preview)
        assertThat(preview.performLongClick()).isTrue()

        activity.clickInBar(R.id.raw_bar_top, R.id.bar_share_pick)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
        assertThat(send?.getStringExtra(Intent.EXTRA_SUBJECT)).isEqualTo("the headline")
    }
}

/**
 * #244 (R4/B6): the MODERN callback path — the same chain on a runtime with
 * the API-35 behaviour. Robolectric 4.14.1 (the suite pin) ships the SDK-35
 * shadows (`android-all 15-robolectric-12650502`), and the SDK-35
 * `Flags.enableChooserResult` is on, so `createChooser(…, sender)` writes
 * [Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER] and the guarded receiver reads
 * a [ChooserResult]. The production runtime (API 35+) behaves the same way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkbenchShareModernPathTest {

    private val context get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    @Before
    fun setUp() {
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
    }

    @Test
    fun `the modern chooser carries the sender under the API-35 extra`() {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()

        val store = DictationStore(context, fifoSize = { 10 })
        store.append("raw text")
        activity.findViewById<View>(R.id.workbench_next).performClick()

        activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<View>(R.id.bar_share_pick).performClick()

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        // The SDK-35 framework writes the sender under the MODERN extra
        // (Flags.enableChooserResult is on there) — read with the CORRECT
        // type (createChooser stores the IntentSender itself); the legacy
        // extra must be EMPTY on this runtime (never both).
        assertThat(
            IntentCompat.getParcelableExtra(
                chooser, Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER, IntentSender::class.java
            )
        ).isNotNull()
        assertThat(
            IntentCompat.getParcelableExtra(
                chooser, Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER, IntentSender::class.java
            )
        ).isNull()
        // The share intent stays NESTED under EXTRA_INTENT on every API.
        val send = IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)
        assertThat(send?.type).isEqualTo("text/plain")
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
    }

    @Test
    fun `a ChooserResult callback persists the chosen app package`() {
        val icon = android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()
        // The icon path is deterministic through the loader seam.
        activity.appIconLoader = { pkg ->
            if (pkg == "com.example.modern") icon else null
        }

        // The ChooserResult constructor is @TestApi — build it through its
        // Parcelable shape instead.
        val parcel = Parcel.obtain()
        parcel.writeInt(ChooserResult.CHOOSER_RESULT_SELECTED_COMPONENT)
        ComponentName("com.example.modern", "com.example.modern.MainActivity")
            .writeToParcel(parcel, 0)
        parcel.writeBoolean(false)
        parcel.setDataPosition(0)
        val result = ChooserResult.CREATOR.createFromParcel(parcel)
        parcel.recycle()

        assertThat(result.type).isEqualTo(ChooserResult.CHOOSER_RESULT_SELECTED_COMPONENT)
        assertThat(result.selectedComponent?.packageName).isEqualTo("com.example.modern")

        val broadcast = Intent(WorkbenchActivity.ACTION_SHARE_TARGET_PICKED)
            .setPackage(activity.packageName)
            .putExtra(Intent.EXTRA_CHOOSER_RESULT, result)
        activity.lastShareReceiver.onReceive(activity, broadcast)

        assertThat(SettingsStore(context).lastShareTarget).isEqualTo("com.example.modern")
        // #263: the FULL component rides along, not just the package.
        assertThat(SettingsStore(context).lastShareComponent)
            .isEqualTo(
                ComponentName("com.example.modern", "com.example.modern.MainActivity")
                    .flattenToString()
            )
        // #264: the logo lands on the direct button, untinted (R2/N2).
        val direct = activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<ImageButton>(R.id.bar_share_direct)
        assertThat(direct.imageTintList).isNull()
        assertThat(direct.shownLogo()).isSameInstanceAs(icon)
        assertThat(direct.visibility).isEqualTo(View.VISIBLE)
    }

    /**
     * The fallback ladder: a modern runtime WITHOUT a ChooserResult payload
     * (the change id is @Overridable — an OEM may switch it off) still
     * honours the legacy ComponentName.
     */
    @Test
    fun `a modern runtime without a chooser payload falls back to the legacy form`() {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()

        val broadcast = Intent(WorkbenchActivity.ACTION_SHARE_TARGET_PICKED)
            .setPackage(activity.packageName)
            .putExtra(
                Intent.EXTRA_CHOSEN_COMPONENT,
                ComponentName("com.example.legacy", "com.example.legacy.MainActivity"),
            )
        activity.lastShareReceiver.onReceive(activity, broadcast)

        assertThat(SettingsStore(context).lastShareTarget).isEqualTo("com.example.legacy")
        assertThat(SettingsStore(context).lastShareComponent)
            .isEqualTo(
                ComponentName("com.example.legacy", "com.example.legacy.MainActivity")
                    .flattenToString()
            )
    }

    /** A ChooserResult of a non-selection type (copy/edit) changes nothing. */
    @Test
    fun `a non-selection chooser result is ignored`() {
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()

        val parcel = Parcel.obtain()
        parcel.writeInt(ChooserResult.CHOOSER_RESULT_COPY)
        ComponentName("com.example.copy", "com.example.copy.MainActivity")
            .writeToParcel(parcel, 0)
        parcel.writeBoolean(false)
        parcel.setDataPosition(0)
        val result = ChooserResult.CREATOR.createFromParcel(parcel)
        parcel.recycle()

        val broadcast = Intent(WorkbenchActivity.ACTION_SHARE_TARGET_PICKED)
            .setPackage(activity.packageName)
            .putExtra(Intent.EXTRA_CHOOSER_RESULT, result)
        activity.lastShareReceiver.onReceive(activity, broadcast)

        assertThat(SettingsStore(context).lastShareTarget).isNull()
        assertThat(SettingsStore(context).lastShareComponent).isNull()
    }
}
