package com.healthify.app.ui.checkin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import com.healthify.app.journal.DayTags
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Declaration order is the order asked; SUMMARY is always last. */
enum class Question { MOOD, WATER, FOOD, SLEEP, RATING, STEPS, NOTE, SUMMARY }

/** How the check-in moves between its questions. Pure. */
object CheckInFlow {

    /** Sleep and steps are only asked when Health Connect can't answer them. */
    fun questions(askSleep: Boolean, askSteps: Boolean): List<Question> = Question.entries.filter {
        when (it) {
            Question.SLEEP -> askSleep
            Question.STEPS -> askSteps
            else           -> true
        }
    }

    /**
     * Where [current] is in [questions]. One that just dropped out of the
     * list (Health Connect answered) resolves to the next one still in it.
     */
    fun indexOf(questions: List<Question>, current: Question): Int =
        questions.indexOf(current).takeIf { it >= 0 } ?: questions.indexOfFirst { it > current }

    /** The question after [current]; back to the summary when it was opened from there. */
    fun next(questions: List<Question>, current: Question, fromSummary: Boolean): Question {
        if (fromSummary) return Question.SUMMARY
        val i = indexOf(questions, current)
        return questions[(i + 1).coerceAtMost(questions.lastIndex)]
    }

    /**
     * The question before [current], or null when going back leaves the
     * check-in: from the first question, and from the summary of an edit
     * (which opens there).
     */
    fun back(questions: List<Question>, current: Question, fromSummary: Boolean, editing: Boolean): Question? {
        if (fromSummary) return Question.SUMMARY
        if (editing && current == Question.SUMMARY) return null
        return questions.getOrNull(indexOf(questions, current) - 1)
    }
}

/**
 * Everything being answered. Survives rotation and process death through
 * [Saver], and leaving the screen through [CheckInDrafts].
 */
class CheckInForm {
    var mood by mutableStateOf(-1)
    var water by mutableStateOf(0)
    /** Glasses already in the log when [water] was filled in; saving applies the difference. */
    var loggedWater by mutableStateOf(0)
    var food by mutableStateOf("")
    var sleep by mutableStateOf(7f)
    /** [sleep] was typed in on Home that morning. */
    var sleepTyped by mutableStateOf(false)
    var rating by mutableStateOf(0)
    var steps by mutableStateOf(0)
    var note by mutableStateOf("")
    var tags by mutableStateOf<Set<String>>(emptySet())
    var loggedMeals by mutableStateOf(0)
    var editing by mutableStateOf(false)

    var question by mutableStateOf(Question.MOOD)
    /** [question] was opened from the summary and goes back to it. */
    var fromSummary by mutableStateOf(false)
    var prefilled by mutableStateOf(false)
    /** Saved; only the celebration is left. */
    var done by mutableStateOf(false)
    /** Resumed from a draft the user left behind. */
    var resumed by mutableStateOf(false)

    /** The answers alone, to tell whether anything was changed. */
    fun answers(): List<Any> = listOf(mood, water - loggedWater, food, sleep, rating, steps, note, DayTags.store(tags))

    /** Glasses logged elsewhere while this was open move the answer along with them. */
    fun rebaseWater(nowLogged: Int) {
        water = (water + nowLogged - loggedWater).coerceAtLeast(0)
        loggedWater = nowLogged
    }

    fun save(): List<Any> = listOf(
        mood, water, loggedWater, food, sleep, sleepTyped, rating, steps, note, DayTags.store(tags),
        loggedMeals, editing, question.name, fromSummary, prefilled, done,
    )

    companion object {
        fun restore(s: List<Any>): CheckInForm = CheckInForm().apply {
            mood = s[0] as Int; water = s[1] as Int; loggedWater = s[2] as Int
            food = s[3] as String; sleep = s[4] as Float; sleepTyped = s[5] as Boolean
            rating = s[6] as Int; steps = s[7] as Int; note = s[8] as String
            tags = DayTags.parse(s[9] as String)
            loggedMeals = s[10] as Int; editing = s[11] as Boolean
            question = Question.valueOf(s[12] as String)
            fromSummary = s[13] as Boolean; prefilled = s[14] as Boolean; done = s[15] as Boolean
        }

        val Saver: Saver<CheckInForm, Any> = listSaver({ it.save() }, { restore(it) })
    }
}

/**
 * The check-in someone closed half-way, kept until they come back to it
 * (or the app's process ends). One day at a time.
 */
object CheckInDrafts {
    private var kept: Pair<String, List<Any>>? = null

    fun keep(date: String, form: CheckInForm) { kept = date to form.save() }
    fun take(date: String): CheckInForm? =
        kept?.takeIf { it.first == date }?.let { CheckInForm.restore(it.second).apply { resumed = true } }
    fun clear(date: String) { if (kept?.first == date) kept = null }
}

/** The check-in's wording for its day: today, yesterday, or a past weekday. */
class DayWords(val day: LocalDate, val today: LocalDate) {
    val isToday = day == today
    val isYesterday = day == today.minusDays(1)
    private val weekday = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)

    /** "today", "yesterday", "on Tuesday". */
    val on = if (isToday) "today" else if (isYesterday) "yesterday" else "on $weekday"
    /** "today", "yesterday", "that day". */
    val then = if (isToday) "today" else if (isYesterday) "yesterday" else "that day"
    /** "your day", "yesterday", "Tuesday". */
    val name = if (isToday) "your day" else if (isYesterday) "yesterday" else weekday

    val mood = if (isToday) "How are you feeling right now?" else "How did you feel $on?"
    val rate = if (isToday) "Rate your day so far" else "Rate $name"
    val rateHint = if (isToday) "Overall, how has today been?" else "Overall, how was it?"

    fun banner(editing: Boolean): String? = when {
        isToday -> if (editing) "Editing today's check-in" else null
        isYesterday -> if (editing) "Editing yesterday's check-in" else "Checking in for yesterday"
        else -> "Editing $weekday's check-in"
    }
}
