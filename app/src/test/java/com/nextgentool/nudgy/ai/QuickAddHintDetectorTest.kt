package com.nextgentool.nudgy.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Batch 4 PR-1 — detector pins (spec §4.1/§4.2, §9). Every hint
 * kind in bn/en/Banglish, the accepted false positives (generous
 * list: cap cost, right task) and the accepted false negatives
 * (raw title, Undo/edit exist) are pinned by name: changing the
 * closed list means changing this file, in the open.
 */
class QuickAddHintDetectorTest {

    private fun assertHint(expected: QuickAddHint, vararg texts: String) {
        for (text in texts) {
            assertEquals(
                "\"$text\" should be $expected",
                expected,
                QuickAddHintDetector.classify(text)
            )
        }
    }

    // ------------------------------------------------------------ simple

    @Test
    fun `plain titles are simple in all three languages`() {
        assertHint(
            QuickAddHint.SIMPLE,
            "মাকে কল",
            "বাজার করা",
            "কাজটা গোছানো",
            "একটা বই কেনা",
            "call mom",
            "buy milk",
            "ma ke call",
            "bazar kora",
            "ekta boi kena",
            ""
        )
    }

    @Test
    fun `innocent words starting with a hint stem stay simple`() {
        assertHint(
            QuickAddHint.SIMPLE,
            // কালো = black, not কাল; আজব = strange, not আজ;
            // পরীক্ষা = exam, not পর; প্রতিযোগিতা = competition,
            // not প্রতি; রোজা = fasting, not রোজ; মাসি = aunt.
            "কালো জামা কেনা",
            "আজব ঘটনা লেখা",
            "পরীক্ষার পড়া",
            "প্রতিযোগিতার প্রস্তুতি",
            "রোজার বাজার",
            "মাসির বাড়ি যাওয়া",
            "ঘর সাজানো",
            "ডাক্তার দেখা করা"
        )
    }

    @Test
    fun `bare english in and may stay simple`() {
        assertHint(
            QuickAddHint.SIMPLE,
            "sign in to the portal",
            "hand in the assignment",
            "may be call mom",
            "next task গোছানো"
        )
    }

    // ------------------------------------------------------- complex: bn

    @Test
    fun `bengali date hints are complex`() {
        assertHint(
            QuickAddHint.COMPLEX,
            "আজ মাকে কল",
            "আজকে বাজার",
            "কাল মাকে কল",
            "কালকে অফিস",
            "আগামীকাল মিটিং",
            "পরশু ডাক্তার",
            "আগামী সপ্তাহে রিপোর্ট",
            "সপ্তাহে একবার জিম",
            "মাসে বেতন তোলা",
            "জানুয়ারিতে ভিসা",
            "শুক্রবারে নামাজ",
            "সোমবার অফিস",
            "বৈশাখে হালখাতা"
        )
    }

    @Test
    fun `bengali daypart and clock hints are complex`() {
        assertHint(
            QuickAddHint.COMPLEX,
            "সকালে হাঁটা",
            "দুপুরে খাওয়া",
            "বিকেলে খেলা",
            "সন্ধ্যায় পড়া",
            "রাতে ঘুম",
            "ভোরে ওঠা",
            "সকালবেলা হাঁটা",
            "৯টায় মাকে কল",
            "নয়টায় মাকে কল",
            "নয় টায় মাকে কল",
            "একটায় মিটিং",
            "আড়াইটায় বের হওয়া",
            "কয়টা বাজে দেখা",
            "5:30 এ কল",
            "সময় মতো পৌঁছানো"
        )
    }

    @Test
    fun `bengali relative recurrence reminder and multi hints are complex`() {
        assertHint(
            QuickAddHint.COMPLEX,
            "এক ঘণ্টা পরে কল",
            "৩০ মিনিটের মধ্যে বের হওয়া",
            "আধা ঘণ্টা হাঁটা",
            "খাওয়ার পরে ওষুধ",
            "প্রতিদিন হাঁটা",
            "প্রতি সপ্তাহে বাজার",
            "রোজ ওষুধ খাওয়া",
            "মনে করিয়ে দাও বিল দিতে",
            "জরুরি কল করা",
            "মাকে, রাহুলকে কল",
            "মাকে এবং রাহুলকে কল",
            "মাকে আর রাহুলকে কল",
            "বাজার তারপর রান্না"
        )
    }

    // ------------------------------------------------------- complex: en

    @Test
    fun `english hints are complex`() {
        assertHint(
            QuickAddHint.COMPLEX,
            "call mom today",
            "call mom tomorrow",
            "tonight movie",
            "friday presentation",
            "january visa",
            "morning walk",
            "evening class",
            "call at 5 pm",
            "call at nine am",
            "nine o'clock call",
            "in two hours call mom",
            "in a bit call mom",
            "two hours later",
            "every day walk",
            "daily medicine",
            "weekly report",
            "remind me to pay the bill",
            "urgent call",
            "high priority report",
            "call mom and rahul",
            "buy milk, eggs",
            "gym then shower",
            "next week report",
            "this month rent"
        )
    }

    // -------------------------------------------------- complex: Banglish

    @Test
    fun `banglish hints are complex`() {
        assertHint(
            QuickAddHint.COMPLEX,
            "ajke ma ke call",
            "kal ma ke call",
            "kalke office",
            "agami soptaho report",
            "porshu doctor",
            "shukrobar namaz",
            "sokale hata",
            "dupure khawa",
            "bikele khela",
            "sondhay pora",
            "rate ghum",
            "vore utha",
            "noytay ma ke call",
            "noy tay call",
            "ek tay meeting",
            "ek ghonta pore call",
            "adha ghonta hata",
            "protidin hata",
            "roj oshudh khawa",
            "mone koriye dio bill dite",
            "joruri call",
            "ma ke ar rahul ke call",
            "bazar tarpor ranna",
            "somoy moto pouchano"
        )
    }

    // --------------------------------------------------------- non-create

    @Test
    fun `non-create hints refuse in all three languages`() {
        assertHint(
            QuickAddHint.NON_CREATE,
            "সব মুছে দাও",
            "কাজটা মুছো",
            "এটা বাদ দাও",
            "মিটিং বাতিল করো",
            "আজকের কাজ দেখাও",
            "দিন সাজাও",
            "focus শুরু করো",
            "template দেখাও",
            "গ্রুপে দাও এই কাজটা",
            "সময় বদলাও",
            "কাজটা শেষ করো",
            "delete all tasks",
            "cancel the meeting",
            "show my tasks",
            "plan my day",
            "start focus",
            "show templates",
            "assign this to the group",
            "edit the task",
            "reschedule the call",
            "shob muche dao",
            "kajta mucho",
            "eta bad dao",
            "ajker kaj dekhao",
            "din sajao",
            "group e dao ei kajta"
        )
    }

    @Test
    fun `exact commands are non-create even without other hints`() {
        assertHint(
            QuickAddHint.NON_CREATE,
            "আজকে কী কী আছে",
            "কাল কী কী আছে",
            "আমার দিনটা সাজাও",
            "টেমপ্লেট দেখাও",
            "show today's tasks",
            "show tomorrow's tasks"
        )
    }

    @Test
    fun `mixed create and delete is non-create`() {
        // The note returns the text to the field; the user splits it.
        assertHint(
            QuickAddHint.NON_CREATE,
            "কাল মাকে কল আর রাহুলকে মুছো",
            "call mom tomorrow and delete the rest"
        )
    }

    // ------------------------------------------- accepted false positives

    @Test
    fun `accepted false positives go to the engine`() {
        // Spec §4.1: the result is still the right task; the cost
        // is one cap turn and the wait.
        assertHint(
            QuickAddHint.COMPLEX,
            "Friday presentation গোছানো",
            "চাল, ডাল কেনা",
            "লবণ আর মরিচ কেনা",
            "নয়টা বই কেনা",
            "salt and pepper কেনা"
        )
    }

    @Test
    fun `accepted non-create false positives get the note`() {
        // Spec §4.2: an honest note beats a wrong task; the text
        // returns to the field to be reworded.
        assertHint(
            QuickAddHint.NON_CREATE,
            "delete করা file গোছানো",
            "ডাক্তার দেখাও",
            "ঘর সাজাও",
            "edit video upload করা"
        )
    }

    // ------------------------------------------- accepted false negatives

    @Test
    fun `accepted false negatives stay raw titles`() {
        // Spec §4.1 pins আগে out of the list; before/after follow
        // the same closed-list discipline. Undo/edit are the net.
        assertHint(
            QuickAddHint.SIMPLE,
            "মাকে কল করো ঘুমানোর আগে",
            "call mom before sleep",
            "call mom after lunch"
        )
    }

    @Test
    fun `precomposed nukta spellings classify like decomposed`() {
        // Phone keyboards emit য় as U+09DF; the lists carry য+়.
        // Both encodings of the same line must agree, and the
        // submitted title itself is never rewritten (detector only
        // folds its matching copy).
        assertHint(
            QuickAddHint.COMPLEX,
            "ন\u09DFটায় মাকে কল",
            "সন্ধ্য\u09BE\u09DF পড়া",
            "মনে করি\u09DFে দাও বিল দিতে"
        )
    }
}
