package com.nextgentool.nudgy.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Batch 3 PR-3 — the closed exact-command list (spec §1.1, B1). */
class ExactCommandMatcherTest {

    @Test
    fun `every listed form matches`() {
        assertEquals(ExactCommand.TODAY_TASKS, ExactCommandMatcher.match("show today's tasks"))
        assertEquals(ExactCommand.TODAY_TASKS, ExactCommandMatcher.match("আজকের কাজ দেখাও"))
        assertEquals(ExactCommand.TODAY_TASKS, ExactCommandMatcher.match("আজকে কী কী আছে"))
        assertEquals(ExactCommand.TOMORROW_TASKS, ExactCommandMatcher.match("show tomorrow's tasks"))
        assertEquals(ExactCommand.TOMORROW_TASKS, ExactCommandMatcher.match("কালকের কাজ দেখাও"))
        assertEquals(ExactCommand.TOMORROW_TASKS, ExactCommandMatcher.match("কাল কী কী আছে"))
        assertEquals(ExactCommand.PLAN_DAY, ExactCommandMatcher.match("plan my day"))
        assertEquals(ExactCommand.PLAN_DAY, ExactCommandMatcher.match("আমার দিনটা সাজাও"))
        assertEquals(ExactCommand.PLAN_DAY, ExactCommandMatcher.match("দিন সাজাও"))
        assertEquals(ExactCommand.START_FOCUS, ExactCommandMatcher.match("start focus"))
        assertEquals(ExactCommand.START_FOCUS, ExactCommandMatcher.match("focus শুরু করো"))
        assertEquals(ExactCommand.SHOW_TEMPLATES, ExactCommandMatcher.match("show templates"))
        assertEquals(ExactCommand.SHOW_TEMPLATES, ExactCommandMatcher.match("template দেখাও"))
        assertEquals(ExactCommand.SHOW_TEMPLATES, ExactCommandMatcher.match("টেমপ্লেট দেখাও"))
    }

    @Test
    fun `trim case and trailing punctuation are ignored`() {
        assertEquals(ExactCommand.PLAN_DAY, ExactCommandMatcher.match("  Plan My Day!  "))
        assertEquals(ExactCommand.TODAY_TASKS, ExactCommandMatcher.match("আজকের কাজ দেখাও।"))
        assertEquals(ExactCommand.START_FOCUS, ExactCommandMatcher.match("start focus?"))
    }

    @Test
    fun `one extra word is not exact`() {
        assertNull(ExactCommandMatcher.match("plan my day please"))
        assertNull(ExactCommandMatcher.match("show today's tasks now"))
        assertNull(ExactCommandMatcher.match("আজকের কাজ দেখাও তো"))
        assertNull(ExactCommandMatcher.match("start focus on math"))
    }

    @Test
    fun `banglish forms are not exact and go to the proxy`() {
        assertNull(ExactCommandMatcher.match("ajker kaj dekhao"))
        assertNull(ExactCommandMatcher.match("din sajao"))
        assertNull(ExactCommandMatcher.match("kal ki ki ache"))
    }
}
