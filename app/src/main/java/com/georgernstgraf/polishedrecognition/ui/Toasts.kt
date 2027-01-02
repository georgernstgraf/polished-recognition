package com.georgernstgraf.polishedrecognition.ui

import android.content.Context
import android.view.Gravity
import android.widget.Toast

/**
 * #207: the ONE toast surface of the app. Every production `Toast.makeText`
 * routes through [show]/[short]/[hint] — the kind of surface is decided here,
 * not at the call sites.
 *
 * #374: [show] raises a persistent, dismissible app-drawn BUBBLE (the
 * [ToastQueue] holds the pending messages; the attached [ToastHost]s — the
 * IME's input view and every full-screen Activity window — render them as a
 * stacked column until the user taps the bubble's OK button). A message
 * raised while no host is attached stays in the in-memory pending list and
 * appears when the next host attaches — remembered across window loss, no
 * system-toast fallback, no disk persistence. Only the MOST RECENTLY attached
 * host renders; the queue is shared, so a dismiss from any host removes the
 * bubble everywhere. There is no timer and no auto-hide handler: a bubble
 * outlives every window until OK.
 *
 * [short] and the #88 [hint]/[dismissHint] stay Android system toasts with
 * their #333 mechanics unchanged: [short] is one `Toast.LENGTH_SHORT` (it
 * cancels a live hint and leaves the bubbles alone), [hint] keeps the reused
 * instance with `setGravity` (a no-op for text toasts on API 30+; kept for
 * older APIs, N2 #333) and is ended by [dismissHint]. Every system-toast text
 * is still pinned to the one two-line character budget by `ToastTextPolicyTest`
 * (#333 Q6); the owned bubbles are no longer constrained by it (texts stay as
 * they are). Technical causes live in the log only.
 *
 * Call-site decisions (#207): [show] is the default for every informative
 * message; [short] exists only for genuinely trivial confirmations
 * ("Settings saved", "Token valid", …); [hint] keeps the #88 mechanics.
 */
object Toasts {

    /** #374: a surface that renders the pending bubbles (Activity overlay or IME). */
    interface ToastHost {
        fun render(messages: List<ToastMessage>)
    }

    // A stack: the last attached host is the renderer. attachHost moves an
    // already-attached host back to the top (idempotent push), detachHost
    // removes it wherever it sits.
    private val hosts = mutableListOf<ToastHost>()

    private var hint: Toast? = null

    init {
        ToastQueue.addListener { renderHosts() }
    }

    /**
     * #374: raises a persistent bubble for [text]. The context is kept only
     * for source compatibility with the call sites — the attached host draws
     * the bubble, and with no host attached the message waits in [ToastQueue]
     * until the next host attaches. Cancels a live #88 hint as today.
     */
    fun show(context: Context, text: CharSequence) {
        cancelHint()
        ToastQueue.add(text)
    }

    /**
     * The trivial-confirmation variant: a plain single LENGTH_SHORT system
     * toast, deliberately NOT chained — one-word acknowledgements need no
     * bubble. Cancels a live hint, never touches the pending bubbles.
     */
    fun short(context: Context, text: CharSequence) {
        cancelHint()
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    }

    /**
     * The #88 long-press hint: one reused system-toast instance (repeated
     * long-presses must not churn show/cancel through the notification
     * manager), never chained — [dismissHint] ends it when the finger lifts.
     * The legacy top-centre gravity is set for older APIs; on API 30+ it is a
     * no-op and the system places the hint at its standard position (N2
     * #333). The reused instance never becomes a bubble and leaves the
     * pending messages untouched.
     */
    fun hint(context: Context, text: CharSequence, yOffsetPx: Int) {
        val toast = hint ?: Toast.makeText(context, text, Toast.LENGTH_LONG).apply {
            setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, yOffsetPx)
            hint = this
        }
        toast.setText(text)
        toast.show()
    }

    /**
     * Ends the hint when the long press is over. The hint is a separate
     * instance from the bubbles, and [show]/[short] dismiss the hint FIRST —
     * so a finger lift can only ever cancel the hint itself.
     */
    fun dismissHint() {
        cancelHint()
    }

    /**
     * Dismisses every pending bubble and the hint — tests and explicit
     * "dismiss everything". The IME's `onDestroy` no longer calls this:
     * bubbles must survive window loss (#374).
     */
    fun cancelAll() {
        ToastQueue.clear()
        dismissHint()
    }

    /** #374: the OK-button path — removes the bubble with [id] everywhere. */
    fun dismiss(id: Long) {
        ToastQueue.dismiss(id)
    }

    /**
     * #374: registers [host] as the rendering surface and pushes it to the
     * top of the stack. Attaching an already-attached host is idempotent: it
     * moves to the top (the IME re-attaches on every `onStartInputView`).
     */
    fun attachHost(host: ToastHost) {
        hosts.remove(host)
        hosts += host
        renderHosts()
    }

    /**
     * #374: unregisters [host] wherever it sits in the stack (the Workbench
     * can die while the IME host is on top). Idempotent; the new top host
     * takes over the rendering.
     */
    fun detachHost(host: ToastHost) {
        if (!hosts.remove(host)) return
        // The leaving surface is cleared explicitly (it is no longer in the
        // stack, so renderHosts would not reach it), and the new top host
        // takes the pending messages over.
        host.render(emptyList())
        renderHosts()
    }

    /**
     * #374: the pending texts, oldest first — the test seam that replaces the
     * `ShadowToast` text assertions of [show].
     */
    internal fun pendingTexts(): List<CharSequence> = ToastQueue.list().map { it.text }

    /**
     * Only the top host renders the pending messages; every other attached
     * host renders an empty list, so a hidden surface never shows a stale
     * bubble once another host is in front.
     */
    private fun renderHosts() {
        val messages = ToastQueue.list()
        val top = hosts.lastOrNull()
        for (host in hosts.toList()) {
            host.render(if (host === top) messages else emptyList())
        }
    }

    private fun cancelHint() {
        hint?.cancel()
        hint = null
    }
}
