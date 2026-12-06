package com.nextgentool.nudgy.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

/**
 * Sprint 3-4 — [BrainDumpSplitter] is pure (no Android): the dump's
 * sentence/line + time-token split rules are pinned here. The rule
 * that matters most is the time-token guard on conjunctions: "buy
 * milk and bread" stays ONE piece (an "and"-list is not two tasks),
 * while "buy milk and call mom at 3pm" splits (the right side has a
 * time). A wrong split only costs a preview row the user can remove;
 * a missed split silently merges two tasks into one — so the guard
 * is deliberately time-driven, not conjunction-driven.
 */
@RunWith(JUnit4::class)
class BrainDumpSplitterTest {

    @Test
    fun `empty and blank transcripts split to nothing`() {
        assertTrue(BrainDumpSplitter.split("").isEmpty())
        assertTrue(BrainDumpSplitter.split("   \n  ").isEmpty())
        assertTrue(BrainDumpSplitter.split("...").isEmpty())
    }

    @Test
    fun `sentences split on terminators`() {
        assertEquals(
            listOf("Buy milk", "Call mom at 3pm"),
            BrainDumpSplitter.split("Buy milk. Call mom at 3pm.")
        )
    }

    @Test
    fun `newlines split`() {
        assertEquals(
            listOf("Buy milk", "Call mom at 3pm"),
            BrainDumpSplitter.split("Buy milk\nCall mom at 3pm")
        )
    }

    @Test
    fun `and splits when the right side has a time`() {
        assertEquals(
            listOf("buy milk", "call mom at 3pm"),
            BrainDumpSplitter.split("buy milk and call mom at 3pm")
        )
    }

    @Test
    fun `and splits when the left side has a time`() {
        assertEquals(
            listOf("call mom at 3pm", "buy milk"),
            BrainDumpSplitter.split("call mom at 3pm and buy milk")
        )
    }

    @Test
    fun `and without any time stays one piece`() {
        assertEquals(
            listOf("buy milk and bread"),
            BrainDumpSplitter.split("buy milk and bread")
        )
    }

    @Test
    fun `comma before a timed second task splits`() {
        assertEquals(
            listOf("buy milk", "call mom at 3pm"),
            BrainDumpSplitter.split("buy milk, call mom at 3pm")
        )
    }

    @Test
    fun `comma without a time stays one piece`() {
        assertEquals(
            listOf("buy milk, bread"),
            BrainDumpSplitter.split("buy milk, bread")
        )
    }

    @Test
    fun `then splits when a time is present`() {
        assertEquals(
            listOf("buy milk", "call mom at 5pm"),
            BrainDumpSplitter.split("buy milk then call mom at 5pm")
        )
    }

    @Test
    fun `tomorrow counts as a time token`() {
        assertEquals(
            listOf("call mom tomorrow", "buy milk"),
            BrainDumpSplitter.split("call mom tomorrow and buy milk")
        )
    }

    @Test
    fun `three sentences become three pieces`() {
        assertEquals(
            listOf("buy milk", "call mom at 3pm", "gym tomorrow"),
            BrainDumpSplitter.split("buy milk. call mom at 3pm. gym tomorrow")
        )
    }

    @Test
    fun `bengali dari splits sentences`() {
        assertEquals(
            listOf("বাজার করো", "তাসনিমকে কল করো"),
            BrainDumpSplitter.split("বাজার করো। তাসনিমকে কল করো")
        )
    }

    @Test
    fun `bengali ar splits when the left side has a time`() {
        assertEquals(
            listOf("কাল সকালে বাজার করো", "তাসনিমকে কল করো"),
            BrainDumpSplitter.split("কাল সকালে বাজার করো আর তাসনিমকে কল করো")
        )
    }

    @Test
    fun `bengali ar without a time stays one piece`() {
        assertEquals(
            listOf("বাজার করো আর দুধ কিনো"),
            BrainDumpSplitter.split("বাজার করো আর দুধ কিনো")
        )
    }

    @Test
    fun `bengali clock time drives a split`() {
        assertEquals(
            listOf("বাজার করো", "তাসনিমকে ৩টায় কল করো"),
            BrainDumpSplitter.split("বাজার করো আর তাসনিমকে ৩টায় কল করো")
        )
    }

    // Chat fix (2026-12-03) — repeated verb-led items split at
    // commas, even with no time anywhere: each side IS a task.
    @Test
    fun `repeated call verbs split into three tasks`() {
        assertEquals(
            listOf("Call Tasnim", "Call Mom", "Call Rahul"),
            BrainDumpSplitter.split("Call Tasnim, Call Mom, Call Rahul")
        )
    }

    @Test
    fun `bengali repeated call verbs split into two tasks`() {
        assertEquals(
            listOf("তাসনিমকে কল করো", "মাকে কল করো"),
            BrainDumpSplitter.split("তাসনিমকে কল করো, মাকে কল করো")
        )
    }

    @Test
    fun `different verbs on both sides still split`() {
        assertEquals(
            listOf("buy milk", "call mom"),
            BrainDumpSplitter.split("buy milk, call mom")
        )
    }

    @Test
    fun `one time at the end of a verb list applies to every piece`() {
        assertEquals(
            listOf("Call Tasnim at 11pm", "Call Mom at 11pm", "Call Rahul at 11pm"),
            BrainDumpSplitter.split("Call Tasnim, Call Mom, Call Rahul at 11pm")
        )
    }

    @Test
    fun `per piece times stay with their own piece`() {
        assertEquals(
            listOf("call Tasnim at 5", "call Mom at 6"),
            BrainDumpSplitter.split("call Tasnim at 5, call Mom at 6")
        )
    }

    // Chat fix (2026-12-03) — shared-verb list, Bengali verb last:
    // one go-verb governs three places; the verb and the shared
    // time ("আজকে") are distributed to every piece.
    @Test
    fun `bengali shared go verb splits three places`() {
        assertEquals(
            listOf("আজকে স্কুলে যেতে হবে", "আজকে কলেজে যেতে হবে", "আজকে মসজিদে যেতে হবে"),
            BrainDumpSplitter.split("আমার আজকে স্কুলে, কলেজে, মসজিদে যেতে হবে")
        )
    }

    @Test
    fun `english shared go verb splits three places`() {
        assertEquals(
            listOf("go to school today", "go to college today", "go to mosque today"),
            BrainDumpSplitter.split("I need to go to school, college, and mosque today")
        )
    }

    // Precomposed Bengali — what a keyboard/STT emits on a device:
    // ড় is U+09DC and য় is U+09DF. The source pipeline writes both
    // decomposed (base + nukta), so these tests pin the \u escapes
    // in the splitter, not the decomposed spellings: a decomposed
    // literal would compile but never match real input.
    @Test
    fun `precomposed drr verb splits repeated items`() {
        val pieces = BrainDumpSplitter.split("বই প\u09DCো, খাতা প\u09DCো")
        assertEquals(2, pieces.size)
    }

    @Test
    fun `precomposed yya place passes the shared verb rule`() {
        val pieces = BrainDumpSplitter.split("আমার আজকে বাসা\u09DF, স্কুলে যেতে হবে")
        assertEquals(2, pieces.size)
        assertTrue(pieces[0].contains("বাসা"))
        assertTrue(pieces[1].contains("স্কুলে"))
    }

    // The guard, unchanged: a plain object list is ONE task — the
    // items are not places or people, and no side has a task verb.
    @Test
    fun `object list stays one piece`() {
        assertEquals(
            listOf("buy milk, bread, butter"),
            BrainDumpSplitter.split("buy milk, bread, butter")
        )
    }

    @Test
    fun `single item stays one piece`() {
        assertEquals(
            listOf("Call Tasnim"),
            BrainDumpSplitter.split("Call Tasnim")
        )
    }

    // ---- Parser fixes A1/A2/A3 — splitter fold + BN weekday tokens (2026-12-04) ----

    @Test
    fun `bengali weekday splits at the conjunction`() {
        // A3: BN weekday names are time tokens now. Without the token
        // the left side has no time and the "আর" never splits.
        assertEquals(
            listOf("শুক্রবারে বাজার করো", "মাকে ফোন করো"),
            BrainDumpSplitter.split("শুক্রবারে বাজার করো আর মাকে ফোন করো")
        )
    }

    @Test
    fun `precomposed daypart splits at the conjunction`() {
        // The fold at split() entry turns the precomposed য় (U+09DF)
        // a keyboard/STT emits into the decomposed form the
        // BN_TIME_TOKEN literal uses — so the daypart counts as a time
        // token and the "and" splits. The expected pieces are the
        // decomposed spellings the app stores.
        assertEquals(
            listOf("buy milk", "call mom সন্ধ্যায়"),
            BrainDumpSplitter.split("buy milk and call mom সন্ধ্যা\u09df")
        )
    }

    @Test
    fun `precomposed title renders identically to the decomposed spelling`() {
        // One piece, no split: the fold normalises the precomposed য়
        // so the stored title is byte-identical to the decomposed
        // spelling everywhere else in the app.
        assertEquals(
            listOf("সন্ধ্যায় মাকে ফোন করো"),
            BrainDumpSplitter.split("সন্ধ্যা\u09df মাকে ফোন করো")
        )
    }

    // ---- Parser polish A15 — bare "বিকাল" is a time token (2026-12-06) ----

    @Test
    fun `bikalDaypart_splitsAtConjunction`() {
        // A15: "বিকাল" joined BN_TIME_TOKEN, so the left side of the
        // comma has a time and the time-conjunction rule splits.
        // Without the token neither side would count as timed.
        assertEquals(
            listOf("বিকাল মিটিং", "সকালে বাজার"),
            BrainDumpSplitter.split("বিকাল মিটিং, সকালে বাজার")
        )
    }
}
