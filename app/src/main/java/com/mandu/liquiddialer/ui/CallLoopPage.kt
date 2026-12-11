package com.mandu.liquiddialer.ui

import android.app.role.RoleManager
import android.os.Build
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mandu.liquiddialer.loop.CallLoop
import com.mandu.liquiddialer.loop.CallLoopPrefs
import com.mandu.liquiddialer.loop.CallLoopService
import com.mandu.liquiddialer.loop.LoopSettings

/** Call Loop: number par baar baar call, jab tak STOP na ho.
 *  Har feature ka apna on/off. Timer dono tarah ka: call ke saath ya call ke baad. */
@Composable
fun CallLoopPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val p = LocalLd.current
    var s by remember { mutableStateOf(CallLoopPrefs.load(ctx)) }
    val live by CallLoop.state.collectAsState()
    var num by remember { mutableStateOf(s.number) }
    var gap by remember { mutableStateOf((s.intervalSec / 60).coerceAtLeast(1).toString()) }
    var cutSec by remember { mutableStateOf(s.autoCutSec.toString()) }
    var maxCalls by remember { mutableStateOf(s.maxCalls.toString()) }
    var note by remember { mutableStateOf("") }

    fun save(next: LoopSettings) {
        s = next
        CallLoopPrefs.save(ctx, next)
    }

    fun commitFields() {
        val g = gap.toIntOrNull() ?: 1
        val c = cutSec.toIntOrNull() ?: 30
        val m = maxCalls.toIntOrNull() ?: 0
        save(s.copy(number = num.trim(), intervalSec = (g * 60).coerceIn(5, 86_400),
            autoCutSec = c.coerceIn(5, 3_600), maxCalls = m.coerceAtLeast(0)))
    }

    PageFrame("Call Loop", onBack) {
        LdText("Number par baar baar call", 20f, FontWeight.Bold, maxLines = 2)
        LdText("Loop phone band hone tak chalta hai - jab tak tum STOP na dabao. Ye settings sirf isi feature ki hain, app ki baaki settings alag rehti hain.", 13f, color = p.muted, maxLines = 6)

        GlassCard(Modifier.padding(top = 12.dp)) {
            LdText("NUMBER", 11.5f, FontWeight.Bold, p.muted, letter = 1.2f)
            LdField(num, { num = it; note = "" }, "Jaise 1991", phone = true, modifier = Modifier.testTag("callloop_number"))
            Spacer(Modifier.height(10.dp))
            LdText("CALL CHHUTE KE BAAD KITNE MINUTE (interval)", 11.5f, FontWeight.Bold, p.muted, letter = 1.2f)
            LdField(gap, { gap = it; note = "" }, "1", modifier = Modifier.testTag("callloop_interval"))
            Spacer(Modifier.height(10.dp))
            LdText("KITNI CALL KE BAAD RUKNA HAI (0 = kabhi nahi)", 11.5f, FontWeight.Bold, p.muted, letter = 1.2f)
            LdField(maxCalls, { maxCalls = it; note = "" }, "0", modifier = Modifier.testTag("callloop_max"))
        }

        SecTitle("Timer ka tareeka")
        GlassCard {
            Segmented(listOf("Call ke baad", "Call ke saath"), if (s.mode == 1) 0 else 1) { i ->
                save(s.copy(mode = if (i == 0) 1 else 2)); note = ""
            }
            Spacer(Modifier.height(8.dp))
            LdText(
                if (s.mode == 1) "Call khatam hone ke baad timer shuru hota hai, phir nayi call."
                else "Call lagate hi timer shuru - poora hote hi call cut aur turant nayi call.",
                12.5f, color = p.muted, maxLines = 4, modifier = Modifier.testTag("callloop_mode_note")
            )
        }

        SecTitle("Features - har ek ka apna on/off")
        GlassCard {
            SwitchRow("Smart data check", "Data chalu ho to call nahi lagayegi, data band ho to lagegi. Default OFF - jab behaviour dekh lo tab on karo.", s.dataCheck) { save(s.copy(dataCheck = it)) }
            SwitchRow("Auto-cut", "Call lage to itne second baad khud cut, phir timer ke hisaab se nayi call. Call cut karne ke liye permission ya default phone app chahiye.", s.autoCut) { save(s.copy(autoCut = it)) }
            LdField(cutSec, { cutSec = it }, "Call kitne second chale (default 30)", modifier = Modifier.testTag("callloop_cutsec"))
            SwitchRow("Call mute", "Call lage to mic band - IVR ki awaaz sunni nahi padegi.", s.muteCall) { save(s.copy(muteCall = it)) }
            SwitchRow("Speaker auto ON", "Call lage to awaaz speaker par.", s.speakerOn) { save(s.copy(speakerOn = it)) }
            SwitchRow("Hold auto (default phone app chahiye)", "Call lage to hold par. App default phone app na ho to hold nahi lagega - call chalti rahegi, loop rukega nahi.", s.holdOn) { save(s.copy(holdOn = it)) }
            SwitchRow("Restart ke baad chalu", "Phone restart ho aur loop pehle chalu tha to apne aap shuru. Realme/Oppo par auto-start allow karna padega.", s.bootRestart, last = true) { save(s.copy(bootRestart = it)) }
        }

        SecTitle("Quick tile")
        GlassCard {
            LdText("Tile phone ke notification shade se loop on/off karta hai. Tile ko app khud add ya hata nahi sakti - shade kholo, edit (pencil) dabao, \"Call Loop\" tile add karo. Android 13+ par system apne aap add karne ka option deta hai.", 12.5f, color = p.muted, maxLines = 6)
        }

        SecTitle("Chalana")
        GlassCard {
            val isDefault = if (Build.VERSION.SDK_INT >= 29) {
                runCatching {
                    val rm = ctx.getSystemService(RoleManager::class.java)
                    rm?.isRoleHeld(RoleManager.ROLE_DIALER) == true
                }.getOrDefault(false)
            } else false
            if (!isDefault) LdText("Liquid Dialer abhi default phone app nahi hai. Call lag jayegi, par call cut/mute/speaker/hold app ke apne call screen se control nahi honge (permission ke saath kuch cheezein fir bhi chalengi).", 12.5f, color = p.muted, maxLines = 6)
            Spacer(Modifier.height(8.dp))
            PrimaryButton(if (live.running) "STOP" else "START", danger = live.running, modifier = Modifier.fillMaxWidth().testTag("callloop_toggle")) {
                if (live.running) {
                    CallLoopService.stop(ctx)
                } else {
                    if (num.trim().length < 2) { note = "Pehle number daalo" } else {
                        commitFields()
                        CallLoopService.start(ctx)
                        note = "Loop shuru ho raha hai"
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LdText(
                if (live.running && live.phase == "countdown") live.message
                else if (live.running) live.message.ifBlank { "Chalu hai" }
                else "Band hai",
                14f, FontWeight.SemiBold, if (live.running) p.accent else p.muted,
                modifier = Modifier.testTag("callloop_status"), maxLines = 3
            )
            if (live.running && live.attempt > 0) LdText("Koshish #${live.attempt}", 12f, color = p.muted, maxLines = 1)
        }

        if (note.isNotBlank()) LdText(note, 12.5f, color = p.accent, maxLines = 3, modifier = Modifier.padding(top = 8.dp).testTag("callloop_note"))
        Spacer(Modifier.height(10.dp))
        LdText("Dhyan rakho: lagatar calls se operator ka number spam me daal sakta hai. IVR (jaise 1991) khud call kaat de to app phir se laga dega. Ye app ki taraf se koi call apne aap kabhi nahi jaati - sirf tumhare START se.", 12f, color = p.muted, maxLines = 8)
    }
}
