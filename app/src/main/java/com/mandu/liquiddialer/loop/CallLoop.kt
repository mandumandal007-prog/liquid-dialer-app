package com.mandu.liquiddialer.loop

import kotlinx.coroutines.flow.MutableStateFlow

/** Loop ki live halat - UI aur quick tile dono yahin se padhte hain. */
object CallLoop {
    data class State(
        val running: Boolean = false,
        val attempt: Int = 0,
        val phase: String = "idle", // idle | waitingData | dialing | inCall | countdown | stopped
        val remainingSec: Long = 0,
        val message: String = ""
    )

    val state = MutableStateFlow(State())

    fun fmt(sec: Long): String {
        val v = if (sec < 0) 0 else sec
        val m = v / 60
        val s = v % 60
        return (if (m < 10) "0" else "") + m + ":" + (if (s < 10) "0" else "") + s
    }

    /** Mode 2: timer call lagane ke waqt se chalta hai, isliye bacha hua time. */
    fun cycleRemaining(placedAtMs: Long, nowMs: Long, intervalSec: Int): Long {
        val left = intervalSec * 1000L - (nowMs - placedAtMs)
        return (left + 999L) / 1000L
    }
}
