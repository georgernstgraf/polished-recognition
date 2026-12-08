package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.georgernstgraf.polishedrecognition.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.core.view.isVisible
import kotlinx.coroutines.Dispatchers
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h892dp")
class ProbeTest {
    @Test
    fun probe() {
        val context = RuntimeEnvironment.getApplication() as com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
        context.getSharedPreferences("polished_recognition_settings", 0).edit().clear().commit()
        File(context.filesDir, com.georgernstgraf.polishedrecognition.dictation.DictationStore.DIR_NAME).deleteRecursively()
        File(context.filesDir, com.georgernstgraf.polishedrecognition.pipeline.FragmentJournal.DIR_NAME).deleteRecursively()
        context.recoveryCoordinator.recordReplayFailures = false
        context.backgroundRecoveryStarted = true
        val store = com.georgernstgraf.polishedrecognition.dictation.DictationStore(context, fifoSize = { 10 })
        store.append("filler"); store.append("raw text")
        val controller = Robolectric.buildActivity(WorkbenchActivity::class.java)
        controller.get().ioDispatcher = Dispatchers.Unconfined
        val activity = controller.setup().get()
        activity.findViewById<View>(R.id.workbench_next).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val scroll = activity.findViewById<com.georgernstgraf.polishedrecognition.service.MaxHeightScrollView>(R.id.workbench_raw_scroll)
        val content = scroll.parent as LinearLayout
        val widthPx = content.width - content.paddingLeft - content.paddingRight
        println("PROBE contentWidth=$widthPx contentPad t/b=${content.paddingTop}/${content.paddingBottom} childCount=${content.childCount}")
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var mine = content.paddingTop + content.paddingBottom
        for (i in 0 until content.childCount) {
            val child = content.getChildAt(i)
            child.measure(widthSpec, heightSpec)
            val lp = child.layoutParams as? ViewGroup.MarginLayoutParams
            val add = child.measuredHeight + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
            val gone = !child.isVisible
            if (!gone) mine += add
            val rid = if (child.id == View.NO_ID) "<no-id>" else child.resources.getResourceEntryName(child.id)
            println("PROBE child[$i] $rid h=${child.measuredHeight} m=${lp?.topMargin}/${lp?.bottomMargin} gone=$gone ${if (gone) "(skipped)" else "+"}${add}")
        }
        println("PROBE mySum=$mine")
        println("PROBE prodFixed=${com.georgernstgraf.polishedrecognition.ui.WorkbenchRawHeights.fixedRowsPx(content, widthPx, exclude = listOf(scroll, activity.findViewById<View>(R.id.workbench_raw_preview_scroll)))}")
        println("PROBE sticky=${activity.findViewById<View>(R.id.workbench_actions_polished_bottom).height}")
        println("PROBE displayH=${activity.resources.displayMetrics.heightPixels} cap=${scroll.maxHeightPx}")
    }
}
