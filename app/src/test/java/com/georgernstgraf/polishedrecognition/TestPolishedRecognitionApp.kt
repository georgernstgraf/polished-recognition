package com.georgernstgraf.polishedrecognition

import java.util.Collections

/**
 * #276/#375: the production app wakes the recovery healer on every trigger
 * (foreground entry, IME bind / recording start / released take, a Workbench
 * reconnect, a clean live delivery) on `Dispatchers.Default`; under
 * Robolectric that coroutine can outlive its test's sandbox and touch
 * ContextImpl state that the next test's reset has already cleared (measured
 * in CI after the live-capture throttle made the suite fast:
 * `sSharedPrefsCache is null` on DefaultDispatcher-worker), and a seeded
 * session would get journal writes and a real coordinator run behind the
 * test's back.
 *
 * The ONE choke point is the app's `wakeRecovery(trigger)` (production code
 * never calls the coordinator directly). This application overrides it:
 * it RECORDS every trigger and, while [wakeSuppressed] is `true` (the
 * default), calls no super — no journal read, no `markReplayAttempt` /
 * `markReplayFailure`, no coordinator run, no coroutine.
 * `BackgroundRecoveryTriggerTest` sets `wakeSuppressed = false` to drive the
 * real implementation.
 */
class TestPolishedRecognitionApp : PolishedRecognitionApp() {

    /** Every trigger the production code asked for, in call order. */
    val wakeTriggers: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** `true` (default): record the trigger only — nothing real runs. */
    @Volatile
    var wakeSuppressed: Boolean = true

    override fun wakeRecovery(trigger: String) {
        wakeTriggers += trigger
        if (wakeSuppressed) return
        super.wakeRecovery(trigger)
    }

    /** Forgets the triggers recorded so far (a test clears them in @Before). */
    fun clearWakeTriggers() {
        wakeTriggers.clear()
    }
}
