package com.georgernstgraf.polishedrecognition.ui

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.service.chooser.ChooserResult
import android.view.View
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.dictation.DictationStore
import com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal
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
import org.robolectric.shadows.ShadowDrawable
import java.io.File

/**
 * #244 (share wave): the ACTION_SEND text share over the field bars.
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

    private fun WorkbenchActivity.click(id: Int) = findViewById<View>(id).performClick()

    private fun WorkbenchActivity.enabled(id: Int) = findViewById<View>(id).isEnabled

    private fun WorkbenchActivity.button(id: Int): ImageButton = findViewById(id)

    /**
     * #250: the Raw bar is ONE layout included twice — `raw_bar_share` exists
     * TWICE, so the Raw share button is always resolved SCOPED to its copy
     * (an unscoped lookup would always hit copy 1).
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

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_share)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        // #244 (review B4): the SENDER pin on the LEGACY runtime — the
        // SDK-34 framework writes the IntentSender under the LEGACY extra;
        // the modern extra must be absent here (the split at API 35).
        assertThat(chooser.getParcelableExtra<android.content.IntentSender>(
            Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER
        )).isNotNull()
        @Suppress("DEPRECATION")
        assertThat(chooser.getParcelableExtra<android.content.IntentSender>(
            Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER
        )).isNull()
        // The share intent is NESTED under EXTRA_INTENT (the createChooser
        // contract on EVERY API).
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertThat(send?.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(send?.type).isEqualTo("text/plain")
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text")
    }

    /**
     * #250: the BOTTOM Raw copy shares exactly like the top one — the share
     * button of the second include runs the same shareRaw() handler (before
     * this ticket no test clicked it).
     */
    @Test
    fun `the bottom raw bar shares like the top one`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.raw_bar_bottom, R.id.raw_bar_share)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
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

        activity.clickInBar(R.id.polished_bar_top, R.id.polished_bar_share)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("polished text")
    }

    /**
     * #251: the BOTTOM Polished copy (the sticky bar) shares exactly like the
     * top one — the share button of the second include runs the same
     * sharePolished() handler against the chooser + EXTRA_TEXT.
     */
    @Test
    fun `the bottom polished bar shares like the top one`() {
        val store = seed("filler", "raw text")
        store.updatePolished(store.loadAll().last().id, "polished text")
        val activity = launch()
        activity.showNewest()

        activity.clickInBar(R.id.polished_bar_bottom, R.id.polished_bar_share)

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertThat(send?.action).isEqualTo(Intent.ACTION_SEND)
        assertThat(send?.type).isEqualTo("text/plain")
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

        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_share)

        assertThat(store.loadAll().last().raw).isEqualTo("raw text, edited")
        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertThat(send?.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("raw text, edited")
    }

    /** An empty field is a disabled button — never an empty share. */
    @Test
    fun `an empty field has no share and nothing starts`() {
        val activity = launch()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_share)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_share)).isFalse()
        activity.clickInBar(R.id.raw_bar_top, R.id.raw_bar_share)
        assertThat(Shadows.shadowOf(activity).nextStartedActivity).isNull()
    }

    /**
     * #244 (R2/B7): the share flags follow their OWN field — a raw-only page
     * shares raw, a polished-only page shares polished, never both.
     */
    @Test
    fun `the share buttons follow their own field`() {
        seed("raw only")
        val activity = launch()
        activity.showNewest()

        assertThat(activity.enabledInBar(R.id.raw_bar_top, R.id.raw_bar_share)).isTrue()
        assertThat(activity.enabledInBar(R.id.polished_bar_top, R.id.polished_bar_share)).isFalse()
        assertThat(activity.enabledInBar(R.id.polished_bar_bottom, R.id.polished_bar_share)).isFalse()
    }

    // ------------------------------------------- the legacy callback payload

    @Test
    fun `a legacy callback persists the chosen app package`() {
        val icon = android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())
        val activity = launch()
        // The icon path is deterministic through the loader seam (the
        // platform getApplicationIcon is not resolvable under Robolectric).
        activity.appIconLoader = { pkg ->
            if (pkg == "com.example.share") icon else null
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
        // The icon followed: the tint is gone (R2/N2 — the logo's own colours).
        assertThat(
            activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).imageTintList
        ).isNull()
        assertThat(activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).drawable)
            .isSameInstanceAs(icon)
    }

    /**
     * #244 (review B1): a COLD START with a pre-filled lastShareTarget shows
     * the last app's icon AND the dropped tint — WITHOUT any call to
     * renderShareIcon() from the test. The lifecycle call (onCreate, after
     * the tint capture) is the thing under test here; the old test hid this
     * exact gap by calling the render method itself.
     */
    @Test
    fun `a cold start renders the persisted last-share icon without a callback`() {
        SettingsStore(context).lastShareTarget = "com.example.coldstart"
        val icon = android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        // The seam must be in place BEFORE onCreate — the lifecycle call is
        // the subject, so the icon has to come from the injected loader.
        controller.get().appIconLoader = { pkg ->
            if (pkg == "com.example.coldstart") icon else null
        }
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()

        val rawTop = activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share)
        assertThat(rawTop.drawable).isSameInstanceAs(icon)
        assertThat(rawTop.imageTintList).isNull()
        // All four buttons render the same icon.
        assertThat(activity.buttonInBar(R.id.polished_bar_bottom, R.id.polished_bar_share).drawable)
            .isSameInstanceAs(icon)
    }

    /**
     * #244 (review B1): the recreation path too — a saved-instance recreate
     * with a pre-filled target must render the icon from the lifecycle.
     */
    @Test
    fun `a recreated screen renders the persisted last-share icon`() {
        SettingsStore(context).lastShareTarget = "com.example.recreate"
        val icon = android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().appIconLoader = { pkg ->
            if (pkg == "com.example.recreate") icon else null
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

        val rawTop = recreated.findViewById<View>(R.id.raw_bar_top)
            .findViewById<ImageButton>(R.id.raw_bar_share)
        assertThat(rawTop.drawable).isSameInstanceAs(icon)
        assertThat(rawTop.imageTintList).isNull()
    }

    // -------------------------------------------------------- the icon rules

    @Test
    fun `a known last target renders its icon and a fallback restores the tint`() {
        seed("filler", "raw text")
        val activity = launch()
        activity.showNewest()

        // No target yet: the generic glyph with the layout tint (R2/N2).
        val before = activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).imageTintList
        assertThat(before).isNotNull()

        // The last app's icon takes over — the tint is DROPPED so the logo
        // keeps its own colours (never a one-colour silhouette). The loader
        // is injected: the platform getApplicationIcon is not resolvable
        // under Robolectric, and the seam makes the ICON path deterministic.
        val icon = android.graphics.drawable.ColorDrawable(0xFF00CC00.toInt())
        activity.appIconLoader = { pkg ->
            if (pkg == "com.example.app") icon else null
        }
        SettingsStore(context).lastShareTarget = "com.example.app"
        activity.renderShareIcon()

        assertThat(
            activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).imageTintList
        ).isNull()
        assertThat(activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).drawable)
            .isSameInstanceAs(icon)
        assertThat(activity.buttonInBar(R.id.polished_bar_bottom, R.id.polished_bar_share).imageTintList).isNull()
        // #250: the BOTTOM Raw copy shows the same icon and drops its tint
        // too; the fallback below restores glyph and tint on that copy.
        val bottomShare = activity.buttonInBar(R.id.raw_bar_bottom, R.id.raw_bar_share)
        assertThat(bottomShare.drawable).isSameInstanceAs(icon)
        assertThat(bottomShare.imageTintList).isNull()

        // The app disappears (or nothing was shared): the glyph comes back
        // and the layout tint is restored. The loader returning null for the
        // unknown package exercises the same fallback path.
        SettingsStore(context).lastShareTarget = null
        activity.renderShareIcon()
        assertThat(activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).imageTintList)
            .isEqualTo(before)
        assertThat(activity.buttonInBar(R.id.polished_bar_bottom, R.id.polished_bar_share).imageTintList)
            .isEqualTo(activity.buttonInBar(R.id.polished_bar_bottom, R.id.polished_bar_share)
                .let { activity.shareTintForTest(it) })
        // #250 (closes the open state/workbench.md point for the bottom copy):
        // the fallback restores the GLYPH too, not only the tint.
        assertThat(Shadows.shadowOf(bottomShare.drawable).createdFromResId)
            .isEqualTo(R.drawable.ic_share)
        assertThat(bottomShare.imageTintList).isEqualTo(activity.shareTintForTest(bottomShare))
        assertThat(bottomShare.imageTintList).isNotNull()

        // A deinstalled app falls back deterministically through the seam:
        // the loader returns null, the glyph and the layout tint return.
        SettingsStore(context).lastShareTarget = "com.example.uninstalled"
        activity.renderShareIcon()
        assertThat(activity.buttonInBar(R.id.raw_bar_top, R.id.raw_bar_share).imageTintList)
            .isEqualTo(before)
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
            .findViewById<View>(R.id.raw_bar_share).performClick()

        val chooser = Shadows.shadowOf(activity).nextStartedActivity
        assertThat(chooser.action).isEqualTo(Intent.ACTION_CHOOSER)
        // The SDK-35 framework writes the sender under the MODERN extra
        // (Flags.enableChooserResult is on there) — read with the CORRECT
        // type (createChooser stores the IntentSender itself); the legacy
        // extra must be EMPTY on this runtime (never both).
        assertThat(chooser.getParcelableExtra<android.content.IntentSender>(
            Intent.EXTRA_CHOOSER_RESULT_INTENT_SENDER
        )).isNotNull()
        @Suppress("DEPRECATION")
        assertThat(chooser.getParcelableExtra<android.content.IntentSender>(
            Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER
        )).isNull()
        // The share intent stays NESTED under EXTRA_INTENT on every API.
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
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
        val rawShare = activity.findViewById<View>(R.id.raw_bar_top)
            .findViewById<ImageButton>(R.id.raw_bar_share)
        assertThat(rawShare.imageTintList).isNull()
        assertThat(rawShare.drawable).isSameInstanceAs(icon)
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
