package com.georgernstgraf.polishedrecognition

/**
 * #276: the production app launches background recovery in `onCreate` on
 * `Dispatchers.Default`; under Robolectric that coroutine can outlive its
 * test's sandbox and touch ContextImpl state that the next test's reset has
 * already cleared (measured in CI after the live-capture throttle made the
 * suite fast: `sSharedPrefsCache is null` on DefaultDispatcher-worker).
 *
 * Suppress the automatic trigger in unit tests; tests that drive the trigger
 * themselves (BackgroundRecoveryTriggerTest) re-arm `backgroundRecoveryStarted`
 * just as before.
 */
class TestPolishedRecognitionApp : PolishedRecognitionApp() {
    override fun onCreate() {
        backgroundRecoveryStarted = true
        super.onCreate()
    }
}
