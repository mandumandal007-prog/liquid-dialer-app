package com.mandu.liquiddialer.loop

import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.mandu.liquiddialer.MainActivity

/** Quick settings tile: ek tap me loop on/off. Tile ka add/remove phone ke shade
 *  editor ka kaam hai - app use khud add ya hata nahi sakti. */
class CallLoopTile : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        sync()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        sync()
    }

    private fun running(): Boolean = CallLoop.state.value.running || CallLoopPrefs.load(this).running

    private fun sync() {
        try {
            val t = qsTile ?: return
            val on = running()
            t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            t.label = "Call Loop"
            if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "Chalu hai" else "Band hai"
            t.updateTile()
        } catch (_: Throwable) { }
    }

    override fun onClick() {
        super.onClick()
        try {
            if (running()) {
                CallLoopService.stop(this)
            } else {
                val s = CallLoopPrefs.load(this)
                if (s.number.isBlank()) {
                    val open = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivityAndCollapse(open)
                    return
                }
                CallLoopService.start(this)
            }
        } catch (_: Throwable) { }
        sync()
    }
}
