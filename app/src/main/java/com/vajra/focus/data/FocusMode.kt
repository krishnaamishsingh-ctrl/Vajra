package com.vajra.focus.data

enum class FocusMode(val displayName: String) {
    TIMER("Timer"),
    POMODORO("Pomodoro"),
    STOPWATCH("Stopwatch");

    companion object {
        fun fromName(name: String?): FocusMode {
            return entries.firstOrNull { it.name == name } ?: TIMER
        }
    }
}

enum class PomodoroRound(val label: String, val durationMinutes: Int) {
    FOCUS("Focus Round", 25),
    BREAK("Break Round", 5);

    companion object {
        fun fromName(name: String?): PomodoroRound {
            return entries.firstOrNull { it.name == name } ?: FOCUS
        }
    }
}
