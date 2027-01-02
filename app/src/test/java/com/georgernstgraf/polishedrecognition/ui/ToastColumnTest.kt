package com.georgernstgraf.polishedrecognition.ui

import android.view.View
import android.widget.Button
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #374: the bubble column view — one row per pending message, each with a
 * real OK `Button`; `GONE` when empty; clicking OK removes exactly that bubble
 * and re-renders.
 */
@RunWith(RobolectricTestRunner::class)
class ToastColumnTest {

    private lateinit var column: ToastColumn
    private var host: Toasts.ToastHost? = null

    @Before
    fun setUp() {
        Toasts.cancelAll()
        column = ToastColumn(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        host?.let { Toasts.detachHost(it) }
        host = null
        Toasts.cancelAll()
    }

    private fun attachColumnHost() {
        val attached = object : Toasts.ToastHost {
            override fun render(messages: List<ToastMessage>) {
                column.render(messages)
            }
        }
        host = attached
        Toasts.attachHost(attached)
    }

    @Test
    fun `an empty list keeps the column GONE and rowless`() {
        column.render(emptyList())

        assertThat(column.visibility).isEqualTo(View.GONE)
        assertThat(column.rowCount()).isEqualTo(0)
    }

    @Test
    fun `two queued messages render two bubble rows with a real OK button each`() {
        val context = RuntimeEnvironment.getApplication()
        Toasts.show(context, "first message")
        Toasts.show(context, "second message")

        column.render(ToastQueue.list())

        assertThat(column.visibility).isEqualTo(View.VISIBLE)
        assertThat(column.rowCount()).isEqualTo(2)
        assertThat(column.rowText(0).toString()).isEqualTo("first message")
        assertThat(column.rowText(1).toString()).isEqualTo("second message")
        for (index in 0..1) {
            val button = column.okButton(index) as Button
            assertThat(button.text.toString()).isEqualTo("OK")
            assertThat(button.id).isEqualTo(R.id.toast_bubble_ok)
        }
    }

    @Test
    fun `clicking OK removes only that bubble and re-renders the column`() {
        val context = RuntimeEnvironment.getApplication()
        attachColumnHost()
        Toasts.show(context, "first message")
        Toasts.show(context, "second message")
        assertThat(column.rowCount()).isEqualTo(2)

        column.okButton(0).performClick()

        assertThat(Toasts.pendingTexts()).containsExactly("second message")
        assertThat(column.rowCount()).isEqualTo(1)
        assertThat(column.rowText(0).toString()).isEqualTo("second message")
        assertThat(column.visibility).isEqualTo(View.VISIBLE)
    }

    @Test
    fun `dismissing the last bubble hides the column again`() {
        val context = RuntimeEnvironment.getApplication()
        attachColumnHost()
        Toasts.show(context, "only one")
        assertThat(column.visibility).isEqualTo(View.VISIBLE)

        column.okButton(0).performClick()

        assertThat(Toasts.pendingTexts()).isEmpty()
        assertThat(column.rowCount()).isEqualTo(0)
        assertThat(column.visibility).isEqualTo(View.GONE)
    }
}
