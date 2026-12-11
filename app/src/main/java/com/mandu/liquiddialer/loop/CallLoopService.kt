package com.mandu.liquiddialer.loop

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.Call
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import com.mandu.liquiddialer.MainActivity
import com.mandu.liquiddialer.R
import com.mandu.liquiddialer.telecom.CallManager

/** User ka shuru kiya hua call loop: number par baar baar call, jab tak STOP na ho.
 *  Do timer mode, smart data check, auto-cut, mute, speaker, hold aur countdown notification.
 *  Har setting user ki hai; koi call bina START ke nahi jaati. */
class CallLoopService : Service() {

    companion object {
        const val ACTION_START = "com.mandu.liquiddialer.loop.START"
        const val ACTION_STOP = "com.mandu.liquiddialer.loop.STOP"
        private const val CHANNEL = "ld_call_loop"
        private const val NOTIF_ID = 4712
        private const val PENDING_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        fun start(ctx: Context) {
            val i = Intent(ctx, CallLoopService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, CallLoopService::class.java).setAction(ACTION_STOP)
            try { ctx.startService(i) } catch (_: Throwable) { }
        }
    }

    @Volatile private var stopFlag = false
    @Volatile private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    @Volatile private var lastNotifText = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        makeChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat(buildNotification("Call Loop", "Taiyaar hai"))
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopFlag = true
            CallLoopPrefs.setRunning(this, false)
            CallLoop.state.value = CallLoop.State(false, CallLoop.state.value.attempt, "stopped", 0, "Band hai")
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        if (action == ACTION_START) {
            stopFlag = false
            CallLoopPrefs.setRunning(this, true)
            startWorker()
            return START_STICKY
        }
        if (CallLoopPrefs.load(this).running) {
            startWorker()
            return START_STICKY
        }
        stopForegroundCompat()
        stopSelf()
        return START_NOT_STICKY
    }

    private fun startWorker() {
        if (worker?.isAlive == true) return
        acquireWake()
        worker = Thread {
            try { runLoop() } catch (_: Throwable) { }
            CallLoopPrefs.setRunning(this, false)
            CallLoop.state.value = CallLoop.State(false, CallLoop.state.value.attempt, "stopped", 0, "Band hai")
            releaseWake()
            stopForegroundCompat()
            stopSelf()
        }.also { it.start() }
    }

    private fun runLoop() {
        var attempt = 0
        while (!stopFlag) {
            val s = CallLoopPrefs.load(this)
            if (s.maxCalls > 0 && attempt >= s.maxCalls) {
                publish(false, attempt, "stopped", 0, "Ho gaya: $attempt call")
                break
            }
            if (s.number.isBlank()) {
                publish(false, attempt, "stopped", 0, "Number nahi hai")
                break
            }
            // 1. smart data check: data chalu ho to call nahi
            if (s.dataCheck) {
                while (!stopFlag && dataWorking()) {
                    publish(true, attempt, "waitingData", 0, "Data chal raha hai - call nahi laga rahe")
                    notify("Data chal raha hai", "Call nahi laga rahe, data band hone par lagegi")
                    for (i in 0 until 12) { if (stopFlag) break; sleep(1000) }
                }
                if (stopFlag) break
            }
            attempt++
            val n = attempt
            publish(true, n, "dialing", 0, "Call #$n lag rahi hai")
            notify("Call #$n ja rahi hai", "Call lag raha hai...")
            val placedAt = SystemClock.elapsedRealtime()
            if (!place(s.number)) {
                publish(true, n, "countdown", 0, "Call #$n nahi lag payi")
            }
            if (s.mode == 1) {
                var connected = false
                val waitFrom = SystemClock.elapsedRealtime()
                while (!stopFlag && SystemClock.elapsedRealtime() - waitFrom < 25_000L) {
                    if (inCall()) { connected = true; break }
                    sleep(400)
                }
                if (connected) {
                    onConnected(n, s)
                    var cutDone = false
                    val callFrom = SystemClock.elapsedRealtime()
                    while (!stopFlag && SystemClock.elapsedRealtime() - callFrom < 1_800_000L) {
                        if (!inCall()) break
                        if (!cutDone && s.autoCut && SystemClock.elapsedRealtime() - callFrom >= s.autoCutSec * 1000L) {
                            cutDone = true
                            autoCut(n)
                        }
                        sleep(600)
                    }
                    afterCall(n)
                } else {
                    publish(true, n, "countdown", 0, "Call #$n connect nahi hui")
                }
                if (stopFlag) break
                countdown(s.intervalSec.toLong(), n)
            } else {
                val cycleMs = s.intervalSec * 1000L
                var connected = false
                var cutDone = false
                var cutByApp = false
                while (!stopFlag) {
                    val el = SystemClock.elapsedRealtime() - placedAt
                    if (el >= cycleMs) break
                    val up = inCall()
                    if (up && !connected) { connected = true; onConnected(n, s) }
                    if (!up && !cutByApp && (connected || el > 15_000L)) break
                    if (up && !cutDone && s.autoCut && el >= s.autoCutSec * 1000L) {
                        cutDone = true
                        if (autoCut(n)) cutByApp = true
                    }
                    val remain = (cycleMs - el + 999L) / 1000L
                    publish(true, n, if (up) "inCall" else "countdown", remain,
                        "Agli call ${CallLoop.fmt(remain)} me (#${n + 1})")
                    if (remain % 5 == 0L) notify("Call Loop chalu", "Agli call ${CallLoop.fmt(remain)} me")
                    sleep(500)
                }
                if (stopFlag) break
                endLiveCall()
                afterCall(n)
            }
        }
    }

    private fun countdown(secs: Long, n: Int) {
        var s = secs
        while (s > 0 && !stopFlag) {
            publish(true, n, "countdown", s, "Agli call ${CallLoop.fmt(s)} me (#${n + 1})")
            if (s % 5L == 0L) notify("Call Loop chalu", "Agli call ${CallLoop.fmt(s)} me")
            sleep(1000)
            s--
        }
    }

    private fun onConnected(n: Int, s: LoopSettings) {
        publish(true, n, "inCall", 0, "Call #$n connect hui")
        if (s.muteCall) setMute(true)
        if (s.speakerOn) setSpeaker(true)
        if (s.holdOn) {
            val call = CallManager.primary()
            if (call == null) {
                publish(true, n, "inCall", 0, "Hold nahi laga - default phone app chahiye")
            } else {
                try { if (CallManager.state(call) != Call.STATE_HOLDING) call.hold() } catch (_: Throwable) { }
            }
        }
    }

    private fun autoCut(n: Int): Boolean {
        val ok = hangUp()
        publish(true, n, "inCall", 0, if (ok) "Auto-cut: call kaat di" else "Auto-cut nahi ho paya")
        return ok
    }

    private fun afterCall(n: Int) {
        setMute(false)
        setSpeaker(false)
        publish(true, n, "countdown", 0, "Call #$n khatam")
    }

    private fun endLiveCall() {
        if (!inCall()) return
        hangUp()
        val t = SystemClock.elapsedRealtime()
        while (!stopFlag && SystemClock.elapsedRealtime() - t < 6_000L) {
            if (!inCall()) return
            sleep(400)
        }
    }

    private fun place(number: String): Boolean = try {
        CallManager.place(this, number, null)
    } catch (_: Throwable) { false }

    private fun inCall(): Boolean {
        try {
            val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (tm != null) {
                @Suppress("DEPRECATION")
                val st = tm.callState
                return st != TelephonyManager.CALL_STATE_IDLE
            }
        } catch (_: Throwable) { }
        return CallManager.calls.value.any { CallManager.state(it) != Call.STATE_DISCONNECTED }
    }

    private fun hangUp(): Boolean {
        try {
            if (CallManager.primary() != null) { CallManager.end(); return true }
        } catch (_: Throwable) { }
        try {
            val tm = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (tm != null) { tm.endCall(); return true }
        } catch (_: Throwable) { }
        return false
    }

    private fun setMute(on: Boolean) {
        try {
            if (CallManager.service != null) {
                if ((CallManager.audio.value?.isMuted ?: false) != on) CallManager.toggleMute()
                return
            }
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.isMicrophoneMute = on
        } catch (_: Throwable) { }
    }

    private fun setSpeaker(on: Boolean) {
        try {
            if (CallManager.service != null) {
                if (CallManager.isSpeaker() != on) CallManager.toggleSpeaker()
                return
            }
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            am.isSpeakerphoneOn = on
        } catch (_: Throwable) { }
    }

    private fun dataWorking(): Boolean {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val n = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(n) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Throwable) { return false }
    }

    private fun sleep(ms: Long) {
        try { Thread.sleep(ms) } catch (_: InterruptedException) { }
    }

    private fun publish(running: Boolean, attempt: Int, phase: String, remain: Long, msg: String) {
        CallLoop.state.value = CallLoop.State(running, attempt, phase, remain, msg)
        if (phase == "inCall" || phase == "countdown" || phase == "waitingData") {
            if (msg != lastNotifText) {
                lastNotifText = msg
                notify("Call Loop", msg)
            }
        }
    }

    private fun acquireWake() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "liquiddialer:callloop")
            wake?.acquire(6L * 60L * 60L * 1000L)
        } catch (_: Throwable) { }
    }

    private fun releaseWake() {
        try { if (wake?.isHeld == true) wake?.release() } catch (_: Throwable) { }
        wake = null
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun stopForegroundCompat() {
        try { stopForeground(true) } catch (_: Throwable) { }
    }

    private fun notify(title: String, text: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.notify(NOTIF_ID, buildNotification(title, text))
        } catch (_: Throwable) { }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, 0, open, PENDING_FLAGS)
        val stop = Intent(this, CallLoopService::class.java).setAction(ACTION_STOP)
        val stopPi = PendingIntent.getService(this, 1, stop, PENDING_FLAGS)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        b.setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_call)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .addAction(Notification.Action.Builder(null, "STOP", stopPi).build())
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_LOW)
        return b.build()
    }

    private fun makeChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "Call Loop", NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }
    }

    override fun onDestroy() {
        stopFlag = true
        releaseWake()
        super.onDestroy()
    }
}
