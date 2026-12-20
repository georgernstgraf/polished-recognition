package com.georgernstgraf.polishedrecognition

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * #215 (F3 + "small extra"): the Retrofit builders normalize the base URL
 * (exactly one trailing slash) instead of failing with
 * `IllegalArgumentException: baseUrl must end in /`. Other invalid URLs stay
 * rejected — the normalization softens nothing.
 */
@RunWith(RobolectricTestRunner::class)
class AppRetrofitUrlTest {

    private val app get() = RuntimeEnvironment.getApplication() as PolishedRecognitionApp

    @Test
    fun `base url without a trailing slash builds both clients`() {
        app.getSttApi("https://openrouter.ai/api/v1")
        app.getChatApi("https://openrouter.ai/api/v1")
        app.getSttApi("https://OpenRouter.ai/api/v1/")
        app.getChatApi("https://OpenRouter.ai/api/v1/")
    }

    @Test
    fun `an invalid url is still rejected`() {
        val error = runCatching { app.getSttApi("not a url") }.exceptionOrNull()
        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        val chatError = runCatching { app.getChatApi("not a url") }.exceptionOrNull()
        assertThat(chatError).isInstanceOf(IllegalArgumentException::class.java)
    }
}
