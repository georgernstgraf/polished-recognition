package com.georgernstgraf.polishedrecognition.ui

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test

/** #178: which Workbench controls are usable on a given page. */
class WorkbenchActionsTest {

    private val bools = listOf(false, true)

    private val ints = listOf(0, 1, 2)

    private fun enabled(
        hasRaw: Boolean = false,
        hasPolished: Boolean = false,
        polishing: Boolean = false,
        ringSize: Int = 0,
        onCompose: Boolean = false,
        onLeftover: Boolean = false
    ) = WorkbenchActions.enabled(hasRaw, hasPolished, polishing, ringSize, onCompose, onLeftover)

    @Test
    fun `the empty compose slot offers only new`() {
        assertThat(enabled(onCompose = true)).isEqualTo(
            WorkbenchActions.Actions(
                polish = false,
                promote = false,
                clearPolished = false,
                copyRaw = false,
                copyPolished = false,
                prev = false,
                next = false,
                new = true,
                // #244: the spinner is enabled whenever the page CAN carry
                // text — "choose the language first, then dictate".
                language = true,
                shareRaw = false,
                sharePolished = false,
            )
        )
    }

    @Test
    fun `a stored raw dictation can be polished, copied and navigated`() {
        val actions = enabled(hasRaw = true, ringSize = 3)

        assertThat(actions.polish).isTrue()
        assertThat(actions.copyRaw).isTrue()
        assertThat(actions.prev).isTrue()
        assertThat(actions.next).isTrue()
        assertThat(actions.new).isTrue()
        assertThat(actions.promote).isFalse()
        assertThat(actions.clearPolished).isFalse()
        assertThat(actions.copyPolished).isFalse()
    }

    @Test
    fun `a filled polished slot enables every polished control`() {
        val actions = enabled(hasRaw = true, hasPolished = true, ringSize = 1)

        assertThat(actions.promote).isTrue()
        assertThat(actions.clearPolished).isTrue()
        assertThat(actions.copyPolished).isTrue()
    }

    @Test
    fun `a running polish never re-enables the polish control`() {
        val actions = enabled(hasRaw = true, polishing = true, ringSize = 2)

        assertThat(actions.polish).isFalse()
        assertThat(actions.copyRaw).isTrue()
        assertThat(actions.prev).isTrue()
        assertThat(actions.next).isTrue()
    }

    /**
     * #173 decision 7 / #178: the compose slot sits outside the ring, so a
     * single stored card is a destination there — but on a stored card ◀ / ▶
     * with one entry would only swap the card for itself.
     */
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
        assertThat(actions.copyRaw).isFalse()
        assertThat(actions.promote).isTrue()
        assertThat(actions.clearPolished).isTrue()
        assertThat(actions.copyPolished).isTrue()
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

    /**
     * #244 (bugfix 1b): the language spinner is enabled whenever the page can
     * carry text — disabled ONLY on a leftover page (no text, no focus). Not
     * coupled to raw text: the empty compose slot and an empty stored-field
     * state both allow choosing the language BEFORE dictating.
     */
    @Test
    fun `the language spinner is enabled wherever the page can carry text`() {
        // the empty compose slot — the pick-before-dictate case the old
        // actions.polish coupling swallowed
        assertThat(enabled(onCompose = true).language).isTrue()
        // raw text, polished text, a running polish — never the spinner's
        // business
        assertThat(enabled(hasRaw = true, ringSize = 2).language).isTrue()
        assertThat(enabled(hasPolished = true, ringSize = 2).language).isTrue()
        assertThat(enabled(hasRaw = true, polishing = true, ringSize = 2).language).isTrue()
        // the leftover page — no text, no focus, no language choice
        assertThat(enabled(onLeftover = true).language).isFalse()
        assertThat(enabled(onLeftover = true, hasPolished = true).language).isFalse()
    }

    /**
     * #244 (share wave, R2/B7): the share flags are SEPARATE and derived
     * exactly like the copy flags — a page shares from exactly the field
     * that carries text, and two empty fields share nothing.
     */
    @Test
    fun `the share flags follow their own field`() {
        // Raw-only: share raw works, polished has nothing to share.
        val rawOnly = enabled(hasRaw = true, ringSize = 2)
        assertThat(rawOnly.shareRaw).isTrue()
        assertThat(rawOnly.sharePolished).isFalse()
        assertThat(rawOnly.copyRaw).isTrue()
        assertThat(rawOnly.copyPolished).isFalse()

        // Polished-only: the inverse.
        val polishedOnly = enabled(hasPolished = true, ringSize = 2)
        assertThat(polishedOnly.shareRaw).isFalse()
        assertThat(polishedOnly.sharePolished).isTrue()
        assertThat(polishedOnly.copyRaw).isFalse()
        assertThat(polishedOnly.copyPolished).isTrue()

        // Both empty: NEVER an empty share.
        val none = enabled()
        assertThat(none.shareRaw).isFalse()
        assertThat(none.sharePolished).isFalse()

        // Both filled: both enabled.
        val both = enabled(hasRaw = true, hasPolished = true, ringSize = 2)
        assertThat(both.shareRaw).isTrue()
        assertThat(both.sharePolished).isTrue()
    }

    /**
     * #295 Q4/Q6: the Raw trash deletes the WHOLE dictation — enabled only
     * when the page carries raw text and no polish is in flight. The empty
     * compose slot, a leftover page and a running polish keep it disabled.
     */
    @Test
    fun `the whole-dictation delete follows hasRaw and no running polish`() {
        assertThat(enabled(hasRaw = true, ringSize = 2).deleteDictation).isTrue()
        assertThat(enabled(hasRaw = true, hasPolished = true, ringSize = 2).deleteDictation)
            .isTrue()
        // Empty compose slot: disabled.
        assertThat(enabled(onCompose = true).deleteDictation).isFalse()
        // Leftover (hasRaw=false): disabled — it keeps its own Dismiss.
        assertThat(enabled(onLeftover = true).deleteDictation).isFalse()
        assertThat(enabled(onLeftover = true, hasPolished = true).deleteDictation).isFalse()
        // Polish in flight: disabled.
        assertThat(enabled(hasRaw = true, polishing = true, ringSize = 2).deleteDictation)
            .isFalse()
        // Polished-only page (hasRaw=false): disabled.
        assertThat(enabled(hasPolished = true, ringSize = 2).deleteDictation).isFalse()
    }

    /**
     * The whole truth table (2 × 2 × 2 × 3 × 2 = 48 rows): every combination
     * of raw text, polished text, running polish, ring size and page.
     */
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

                            assertWithMessage("polish, $where").that(actions.polish)
                                .isEqualTo(hasRaw && !polishing)
                            assertWithMessage("promote, $where").that(actions.promote)
                                .isEqualTo(hasPolished)
                            assertWithMessage("clearPolished, $where").that(actions.clearPolished)
                                .isEqualTo(hasPolished)
                            assertWithMessage("copyRaw, $where").that(actions.copyRaw)
                                .isEqualTo(hasRaw)
                            assertWithMessage("copyPolished, $where").that(actions.copyPolished)
                                .isEqualTo(hasPolished)
                            assertWithMessage("prev, $where").that(actions.prev)
                                .isEqualTo(canNavigate)
                            assertWithMessage("next, $where").that(actions.next)
                                .isEqualTo(canNavigate)
                            assertWithMessage("new, $where").that(actions.new).isTrue()
                            // #244: enabled everywhere, disabled on a leftover page only.
                            assertWithMessage("language, $where").that(actions.language).isTrue()
                            // #244: the share flags are the copy flags' twins.
                            assertWithMessage("shareRaw, $where").that(actions.shareRaw)
                                .isEqualTo(hasRaw)
                            assertWithMessage("sharePolished, $where").that(actions.sharePolished)
                                .isEqualTo(hasPolished)
                            // #295: whole-dictation delete = hasRaw && !polishing.
                            assertWithMessage("deleteDictation, $where")
                                .that(actions.deleteDictation).isEqualTo(hasRaw && !polishing)
                        }
                    }
                }
            }
        }
    }
}
