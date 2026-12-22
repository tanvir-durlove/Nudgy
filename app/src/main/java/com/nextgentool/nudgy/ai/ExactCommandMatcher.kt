package com.nextgentool.nudgy.ai

/**
 * Batch 3 PR-3 — the closed exact-command list (spec §1.1).
 *
 * Whole-message match only: trim, case-insensitive, trailing
 * punctuation ignored. One extra character and it is NOT exact — the
 * message goes to the proxy. Banglish forms are deliberately absent
 * (B1): Banglish always goes to the proxy. Adding a command here is a
 * spec change, not a code tweak — this list must never grow the way
 * the old intent bank did.
 */
enum class ExactCommand {
    TODAY_TASKS,
    TOMORROW_TASKS,
    PLAN_DAY,
    START_FOCUS,
    SHOW_TEMPLATES
}

object ExactCommandMatcher {

    private val COMMANDS: Map<String, ExactCommand> = mapOf(
        "show today's tasks" to ExactCommand.TODAY_TASKS,
        "আজকের কাজ দেখাও" to ExactCommand.TODAY_TASKS,
        "আজকে কী কী আছে" to ExactCommand.TODAY_TASKS,
        "show tomorrow's tasks" to ExactCommand.TOMORROW_TASKS,
        "কালকের কাজ দেখাও" to ExactCommand.TOMORROW_TASKS,
        "কাল কী কী আছে" to ExactCommand.TOMORROW_TASKS,
        "plan my day" to ExactCommand.PLAN_DAY,
        "আমার দিনটা সাজাও" to ExactCommand.PLAN_DAY,
        "দিন সাজাও" to ExactCommand.PLAN_DAY,
        "start focus" to ExactCommand.START_FOCUS,
        "focus শুরু করো" to ExactCommand.START_FOCUS,
        "show templates" to ExactCommand.SHOW_TEMPLATES,
        "template দেখাও" to ExactCommand.SHOW_TEMPLATES,
        "টেমপ্লেট দেখাও" to ExactCommand.SHOW_TEMPLATES
    )

    /** The exact command [message] is, or null when it is anything else. */
    fun match(message: String): ExactCommand? {
        val normalized = message.trim()
            .trimEnd('.', '!', '?', '।', '…')
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), " ")
        return COMMANDS[normalized]
    }
}
