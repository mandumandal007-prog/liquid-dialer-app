package com.mandu.liquiddialer.loop

import android.content.Context

/** Call-loop settings. Apna alag SharedPreferences store - main settings/backup
 *  surface ko chhua nahi jaata, isliye loop feature self-contained rehta hai. */
data class LoopSettings(
    val number: String = "",
    val intervalSec: Int = 60,
    val mode: Int = 2,              // 1 = timer call khatam hone ke baad, 2 = timer call lagate hi
    val dataCheck: Boolean = false, // data chalu ho to call nahi
    val autoCut: Boolean = false,
    val autoCutSec: Int = 30,
    val muteCall: Boolean = false,
    val speakerOn: Boolean = false,
    val holdOn: Boolean = false,
    val bootRestart: Boolean = true,
    val maxCalls: Int = 0,          // 0 = kabhi khud na ruke
    val running: Boolean = false
)

object CallLoopPrefs {
    private const val FILE = "ld_call_loop"

    fun load(ctx: Context): LoopSettings {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return LoopSettings(
            number = p.getString("number", "") ?: "",
            intervalSec = p.getInt("interval", 60).coerceIn(5, 86_400),
            mode = if (p.getInt("mode", 2) == 1) 1 else 2,
            dataCheck = p.getBoolean("dataCheck", false),
            autoCut = p.getBoolean("autoCut", false),
            autoCutSec = p.getInt("autoCutSec", 30).coerceIn(5, 3_600),
            muteCall = p.getBoolean("muteCall", false),
            speakerOn = p.getBoolean("speakerOn", false),
            holdOn = p.getBoolean("holdOn", false),
            bootRestart = p.getBoolean("bootRestart", true),
            maxCalls = p.getInt("maxCalls", 0).coerceAtLeast(0),
            running = p.getBoolean("running", false)
        )
    }

    fun save(ctx: Context, s: LoopSettings) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("number", s.number)
            .putInt("interval", s.intervalSec)
            .putInt("mode", s.mode)
            .putBoolean("dataCheck", s.dataCheck)
            .putBoolean("autoCut", s.autoCut)
            .putInt("autoCutSec", s.autoCutSec)
            .putBoolean("muteCall", s.muteCall)
            .putBoolean("speakerOn", s.speakerOn)
            .putBoolean("holdOn", s.holdOn)
            .putBoolean("bootRestart", s.bootRestart)
            .putInt("maxCalls", s.maxCalls)
            .apply()
    }

    fun setRunning(ctx: Context, running: Boolean) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("running", running).apply()
    }
}
