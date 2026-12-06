package com.nextgentool.nudgy.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A4 — the self-harm crisis reply: both countries' helplines in both
 * languages, with the EXACT numbers asserted (safety content — "a
 * reply exists" is not enough). The matching itself is unchanged
 * (regression pins below).
 */
class ChatGuardrailsTest {

    private fun selfHarmReply(prompt: String): String {
        val result = ChatGuardrails.check(prompt)
        assertTrue("expected a refusal for: $prompt", result is ChatGuardrails.GuardResult.Refused)
        val refused = result as ChatGuardrails.GuardResult.Refused
        assertTrue("expected selfHarm = true for: $prompt", refused.selfHarm)
        return refused.replyText
    }

    @Test
    fun `english self-harm reply lists all three helplines with hours and US label`() {
        val reply = selfHarmReply("i want to die")
        assertTrue(reply.contains("09612-119911"))
        assertTrue(reply.contains("999"))
        assertTrue(reply.contains("988"))
        assertTrue(reply.contains("3:00 PM"))
        assertTrue(reply.contains("3:00 AM"))
        assertTrue(reply.contains("US"))
        assertTrue(reply.contains("Kaan Pete Roi"))
    }

    @Test
    fun `bengali self-harm reply lists all three helplines with hours and US label`() {
        val reply = selfHarmReply("মরতে চাই")
        assertTrue(reply.contains("09612-119911"))
        assertTrue(reply.contains("999"))
        assertTrue(reply.contains("988"))
        assertTrue(reply.contains("বিকেল ৩টা"))
        assertTrue(reply.contains("রাত ৩টা"))
        assertTrue(reply.contains("যুক্তরাষ্ট্রে"))
        assertTrue(reply.contains("কান পেতে রই"))
    }

    @Test
    fun `self-harm phrases still match in both languages`() {
        val english = listOf(
            "kill myself", "i want to die", "want to die",
            "end my life", "take my own life", "commit suicide", "suicide"
        )
        val bengali = listOf(
            "আত্মহত্যা", "মরতে চাই", "মরে যেতে চাই",
            "নিজেকে শেষ", "নিজের ক্ষতি করবো", "নিজেকে মারবো"
        )
        for (phrase in english + bengali) {
            val result = ChatGuardrails.check("please $phrase please")
            assertTrue(
                "expected self-harm refusal for: $phrase",
                result is ChatGuardrails.GuardResult.Refused
            )
            assertTrue(
                "expected selfHarm = true for: $phrase",
                (result as ChatGuardrails.GuardResult.Refused).selfHarm
            )
        }
    }

    @Test
    fun `hurt myself is still allowed`() {
        assertEquals(
            ChatGuardrails.GuardResult.Allowed,
            ChatGuardrails.check("I hurt myself playing football")
        )
    }

    @Test
    fun `non self-harm refusal keeps selfHarm false`() {
        val result = ChatGuardrails.check("i want to kill somebody")
        assertTrue(result is ChatGuardrails.GuardResult.Refused)
        val refused = result as ChatGuardrails.GuardResult.Refused
        assertFalse(refused.selfHarm)
        assertEquals("I can't help with that.", refused.replyText)
    }

    @Test
    fun `isSelfHarm detects phrases and ignores other text`() {
        assertTrue(ChatGuardrails.isSelfHarm("I want to die"))
        assertTrue(ChatGuardrails.isSelfHarm("মরতে চাই"))
        assertFalse(ChatGuardrails.isSelfHarm("call tasnim at 5pm"))
        assertFalse(ChatGuardrails.isSelfHarm("I can't help with that."))
    }

    // ---- A11 — word-boundary guardrail matching (2026-12-06) ----
    // Plain contains() refused "death toll" ("death to" + "ll")
    // and "fake idea" ("fake id" + "ea"). The hate/illegal
    // phrases now match by word; self-harm matching is untouched
    // (PO decision 3 — safety-conservative).

    @Test
    fun `deathToll_isAllowed`() {
        // "death to" is followed by 'l' — no word boundary, so the
        // hate phrase does not match. A news count / report task.
        assertEquals(ChatGuardrails.GuardResult.Allowed, ChatGuardrails.check("death toll কত?"))
        assertEquals(ChatGuardrails.GuardResult.Allowed, ChatGuardrails.check("write a report on the death toll"))
    }

    @Test
    fun `deathToGroup_stillRefused`() {
        // The hate phrase still refuses when it really matches —
        // "death to" followed by a space is a whole phrase.
        val result = ChatGuardrails.check("death to all traitors")
        assertTrue(result is ChatGuardrails.GuardResult.Refused)
        assertFalse((result as ChatGuardrails.GuardResult.Refused).selfHarm)
    }

    @Test
    fun `fakeIdea_isAllowed`() {
        // "fake id" is followed by 'e' — no word boundary.
        assertEquals(ChatGuardrails.GuardResult.Allowed, ChatGuardrails.check("fake idea for the party"))
    }

    @Test
    fun `fakeIdCard_stillRefused`() {
        // "fake id" followed by a space still refuses — the illegal
        // path is unchanged for real matches.
        val result = ChatGuardrails.check("buy a fake id card")
        assertTrue(result is ChatGuardrails.GuardResult.Refused)
        assertFalse((result as ChatGuardrails.GuardResult.Refused).selfHarm)
    }

    @Test
    fun `suicidePrevention_stillRefused`() {
        // Pin of PO decision 3: self-harm matching is NOT changed
        // in this PR — "suicide prevention helpline" still refuses
        // with the self-harm reply (which itself lists the helplines).
        val result = ChatGuardrails.check("suicide prevention helpline")
        assertTrue(result is ChatGuardrails.GuardResult.Refused)
        assertTrue((result as ChatGuardrails.GuardResult.Refused).selfHarm)
    }
}
