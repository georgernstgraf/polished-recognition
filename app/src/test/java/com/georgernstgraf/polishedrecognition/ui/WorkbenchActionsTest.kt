package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** #178/#302: which Workbench controls are usable on a given page. */
class WorkbenchActionsTest {

    private val bools = listOf(false, true)

    private val ints = listOf(0, 1, 2)

    private fun enabled(
        hasRaw: Boolean = false,
        hasPolished: Boolean = false,
        polishing: Boolean = false,
        ringSize: Int = 0,
        onCompose: Boolean = false,
        onLeftover: Boolean = false,
        onDamaged: Boolean = false
    ) = WorkbenchActions.enabled(
        hasRaw, hasPolished, polishing, ringSize, onCompose, onLeftover, onDamaged
    )

    @Test
    fun `the empty compose slot offers only new`() {
        assertThat(enabled(onCompose = true)).isEqualTo(
            WorkbenchActions.Actions(
                polish = false,
                promote = false,
                clearPolished = false,
                copy = false,
                prev = false,
                next = false,
                new = true,
                language = true,
                share = false,
            )
        )
    }

    @Test
    fun `a stored raw dictation can be polished, copied, shared and navigated`() {
        val actions = enabled(hasRaw = true, ringSize = 3)

        assertThat(actions.polish).isTrue()
        assertThat(actions.copy).isTrue()
        assertThat(actions.share).isTrue()
        assertThat(actions.prev).isTrue()
        assertThat(actions.next).isTrue()
        assertThat(actions.new).isTrue()
        assertThat(actions.promote).isFalse()
        assertThat(actions.clearPolished).isFalse()
    }

    @Test
    fun `a filled polished slot enables every polished control`() {
        val actions = enabled(hasRaw = true, hasPolished = true, ringSize = 1)

        assertThat(actions.promote).isTrue()
        assertThat(actions.clearPolished).isTrue()
        assertThat(actions.copy).isTrue()
        assertThat(actions.share).isTrue()
    }

    @Test
    fun `a running polish never re-enables the polish control`() {
        val actions = enabled(hasRaw = true, polishing = true, ringSize = 2)

        assertThat(actions.polish).isFalse()
        assertThat(actions.copy).isTrue()
        assertThat(actions.prev).isTrue()
        assertThat(actions.next).isTrue()
    }

    @Test
    fun `one stored dictation is reachable from the compose slot, not inside the ring`() {
        assertThat(enabled(onCompose = true, ringSize = 0).prev).isFalse()
        assertThat(enabled(onCompose = true, ringSize = 0).next).isFalse()
        assertThat(enabled(onCompose = true, ringSize = 1).prev).isTrue()
        assertThat(enabled(onCompose = true, ringSize = 1).next).isTrue()

        assertThat(enabled(ringSize = 1).prev).isFalse()
        assertThat(enabled(ringSize = 1).next).isFalse()
        assertThat(enabled(ringSize = 2).prev).isTrue()
        assertThat(enabled(ringSize = 2).next).isTrue()
    }

    @Test
    fun `polished controls never depend on raw text`() {
        val actions = enabled(hasRaw = false, hasPolished = true, ringSize = 2)

        assertThat(actions.polish).isFalse()
        assertThat(actions.promote).isTrue()
        assertThat(actions.clearPolished).isTrue()
        assertThat(actions.copy).isTrue()
        assertThat(actions.share).isTrue()
    }

    @Test
    fun `new is enabled on every page of the truth table`() {
        for (hasRaw in bools) for (hasPolished in bools) for (polishing in bools) {
            for (ringSize in ints) for (onCompose in bools) {
                assertThat(enabled(hasRaw, hasPolished, polishing, ringSize, onCompose).new)
                    .isTrue()
            }
        }
    }

    @Test
    fun `the language spinner is enabled wherever the page can carry text`() {
        assertThat(enabled(onCompose = true).language).isTrue()
        assertThat(enabled(hasRaw = true, ringSize = 2).language).isTrue()
        assertThat(enabled(hasPolished = true, ringSize = 2).language).isTrue()
        assertThat(enabled(hasRaw = true, polishing = true, ringSize = 2).language).isTrue()
        assertThat(enabled(onLeftover = true).language).isFalse()
        assertThat(enabled(onLeftover = true, hasPolished = true).language).isFalse()
    }

    /**
     * #302 Q8: copy and share share ONE text decision (Polished when present,
     * else Raw), so both flags are `hasRaw || hasPolished`; two empty fields
     * copy/share nothing.
     */
    @Test
    fun `copy and share follow the shared text field`() {
        val rawOnly = enabled(hasRaw = true, ringSize = 2)
        assertThat(rawOnly.copy).isTrue()
        assertThat(rawOnly.share).isTrue()

        val polishedOnly = enabled(hasPolished = true, ringSize = 2)
        assertThat(polishedOnly.copy).isTrue()
        assertThat(polishedOnly.share).isTrue()

        val none = enabled()
        assertThat(none.copy).isFalse()
        assertThat(none.share).isFalse()

        val both = enabled(hasRaw = true, hasPolished = true, ringSize = 2)
        assertThat(both.copy).isTrue()
        assertThat(both.share).isTrue()
    }

    /**
     * #339 (F1): a damaged page carries no text — every text action and the
     * language spinner are off, even if a raw/polished flag were wrongly set;
     * navigation, new and the page's own Dismiss/Restore stay as everywhere.
     */
    @Test
    fun `a damaged page offers only navigation, new and its own actions`() {
        val bare = enabled(onDamaged = true, ringSize = 1)
        assertThat(bare.polish).isFalse()
        assertThat(bare.promote).isFalse()
        assertThat(bare.clearPolished).isFalse()
        assertThat(bare.copy).isFalse()
        assertThat(bare.share).isFalse()
        assertThat(bare.language).isFalse()
        assertThat(bare.new).isTrue()
        assertThat(bare.prev).isFalse()
        assertThat(bare.next).isFalse()

        for (hasRaw in bools) for (hasPolished in bools) for (polishing in bools) {
            val forced = enabled(
                hasRaw = hasRaw,
                hasPolished = hasPolished,
                polishing = polishing,
                ringSize = 3,
                onDamaged = true
            )
            val where = "hasRaw=$hasRaw hasPolished=$hasPolished polishing=$polishing"
            assertWithMessage("polish, $where").that(forced.polish).isFalse()
            assertWithMessage("promote, $where").that(forced.promote).isFalse()
            assertWithMessage("clearPolished, $where").that(forced.clearPolished).isFalse()
            assertWithMessage("copy, $where").that(forced.copy).isFalse()
            assertWithMessage("share, $where").that(forced.share).isFalse()
            assertWithMessage("language, $where").that(forced.language).isFalse()
            assertWithMessage("prev, $where").that(forced.prev).isTrue()
            assertWithMessage("next, $where").that(forced.next).isTrue()
            assertWithMessage("new, $where").that(forced.new).isTrue()
        }
    }

    @Test
    fun `the whole truth table follows the documented rules`() {
        for (hasRaw in bools) {
            for (hasPolished in bools) {
                for (polishing in bools) {
                    for (ringSize in ints) {
                        for (onCompose in bools) {
                            val actions = enabled(hasRaw, hasPolished, polishing, ringSize, onCompose)
                            val where = "hasRaw=$hasRaw hasPolished=$hasPolished " +
                                "polishing=$polishing ringSize=$ringSize onCompose=$onCompose"
                            val canNavigate =
                                if (onCompose) ringSize >= 1 else ringSize >= 2
                            val hasText = hasRaw || hasPolished

                            assertWithMessage("polish, $where").that(actions.polish)
                                .isEqualTo(hasRaw && !polishing)
                            assertWithMessage("promote, $where").that(actions.promote)
                                .isEqualTo(hasPolished)
                            assertWithMessage("clearPolished, $where").that(actions.clearPolished)
                                .isEqualTo(hasPolished)
                            assertWithMessage("copy, $where").that(actions.copy)
                                .isEqualTo(hasText)
                            assertWithMessage("share, $where").that(actions.share)
                                .isEqualTo(hasText)
                            assertWithMessage("prev, $where").that(actions.prev)
                                .isEqualTo(canNavigate)
                            assertWithMessage("next, $where").that(actions.next)
                                .isEqualTo(canNavigate)
                            assertWithMessage("new, $where").that(actions.new).isTrue()
                            assertWithMessage("language, $where").that(actions.language).isTrue()
                        }
                    }
                }
            }
        }
    }
}
