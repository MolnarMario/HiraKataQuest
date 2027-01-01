package com.hive.hiragana.domain.model

/**
 * Everything that makes two reading quizzes comparable. Each setup has its own
 * best time, stored under [key], so changing what the key looks like drops
 * every saved best.
 */
data class BestSetup(
    val words: Boolean,
    /** The answer style: choose, type or match. */
    val answer: String,
    /** From the reading to the kana. */
    val reverse: Boolean,
    val testMeaning: Boolean,
    val script: Script,
    val items: Int,
    val source: BestSource,
) {
    val key: String
        get() = listOf(
            if (words) "words" else "kana",
            answer,
            if (reverse) "to-kana" else "to-reading",
            // Kana have no meaning, so a switch left on changes nothing there.
            if (words && testMeaning) "meaning" else "reading-only",
            script.key,
            items.toString(),
            source.key,
        ).joinToString("|")
}

/** Where a quiz draws its items from. */
sealed interface BestSource {
    val key: String

    /** The Library scope with its three opt-ins. */
    data class Scope(val voiced: Boolean, val combined: Boolean, val extended: Boolean) : BestSource {
        override val key get() = "scope:voiced=$voiced,combined=$combined,extended=$extended"
    }

    /** A saved set. Its members belong to the key, so an edited set starts fresh; its name does not. */
    data class SavedSet(val id: Long, val members: List<String>) : BestSource {
        override val key get() = "set:$id:" + members.sorted().joinToString(",")
    }
}

/** How a reading quiz went, as far as its time is concerned. */
data class FinishedRun(
    /** From the start to the answer that left nothing unanswered; null if nobody measured it. */
    val millis: Long?,
    val items: Int,
    val right: Int,
    /** Some answer in the run was wrong, also one the learner went back and corrected. */
    val everWrong: Boolean,
    val timedOut: Boolean,
    val retake: Boolean,
    val todaysTen: Boolean,
) {
    /** The time that may become a best, or null if this run doesn't count. */
    val countingMillis: Long?
        get() = millis?.takeIf {
            items > 0 && right == items && !everWrong && !timedOut && !retake && !todaysTen
        }
}

/** A counting run next to the best time from before it, null if it was the first. */
data class BestResult(val millis: Long, val previous: Long?) {
    val isNew: Boolean get() = beats(millis, previous)
    val best: Long get() = if (isNew) millis else previous ?: millis

    companion object {
        /** An equal time is not a new best. */
        fun beats(millis: Long, previous: Long?): Boolean = previous == null || millis < previous
    }
}
