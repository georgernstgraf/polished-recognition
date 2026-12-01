package com.georgernstgraf.polishedrecognition.service

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** #232: the transcript's growth cap, pure arithmetic. */
class ImeTranscriptHeightPolicyTest {

    @Test
    fun `the cap is half of the space remaining after the fixed rows`() {
        assertThat(ImeTranscriptHeightPolicy.maxHeight(2400, 160)).isEqualTo(1120)
        assertThat(ImeTranscriptHeightPolicy.maxHeight(1080, 108)).isEqualTo(486)
    }

    @Test
    fun `an odd remainder floors down`() {
        assertThat(ImeTranscriptHeightPolicy.maxHeight(2401, 161)).isEqualTo(1120)
    }

    @Test
    fun `a display smaller than the fixed rows collapses the cap to zero`() {
        assertThat(ImeTranscriptHeightPolicy.maxHeight(100, 160)).isEqualTo(0)
    }
}
