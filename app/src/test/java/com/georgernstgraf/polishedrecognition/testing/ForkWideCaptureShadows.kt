package com.georgernstgraf.polishedrecognition.testing

import org.robolectric.internal.ShadowProvider
import javax.annotation.Priority

/**
 * #269: the fork-wide install point of [CaptureThreadGuard] — a shadow
 * provider that provides no shadows.
 *
 * Robolectric discovers shadow providers through the ServiceLoader
 * (`app/src/test/resources/META-INF/services/org.robolectric.internal.ShadowProvider`)
 * and re-instantiates them *inside each test sandbox's class loader*
 * (`ShadowProviders.inClassLoader`). That is the class loader the tests
 * themselves see, so the [CaptureThreadGuard] installed here is the instance
 * the test code observes — a plain plugin instance would live in the test
 * worker's class loader and be a second copy with separate state (measured
 * while building this: the worker copy captured, the test copy stayed empty).
 *
 * Timing is the other half of the point: this runs while the sandbox is built,
 * before the first test and before the first Application.
 * `PolishedRecognitionApp.onCreate` chains onto whichever handler is the
 * default when it runs (#194), so the guard ends up at the bottom of every
 * app-handler chain for the whole fork — no test class has to install it.
 *
 * The empty shadow set keeps the sandbox untouched; the constructor installs
 * the guard.
 */
@Priority(-1)
class ForkWideCaptureShadows : ShadowProvider {

    init {
        CaptureThreadGuard.install()
        CaptureAudioThrottle.install()
    }

    override fun getProvidedPackageNames(): Array<String> = emptyArray()

    override fun getShadows(): Collection<Map.Entry<String, String>> = emptyList()

    override fun reset() {
        // Robolectric's own ShadowAudioRecord @Resetter clears the source
        // between tests; reinstall ours after the reset so every test keeps
        // the throttled capture (#276).
        CaptureAudioThrottle.install()
    }
}
