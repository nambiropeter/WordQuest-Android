package com.mamatiquest.app.ui.screens.multiplayer

import android.content.Intent
import com.mamatiquest.app.BuildConfig
import com.mamatiquest.app.models.PartyMode

/**
 * Debug-only test hook (mirrors iOS `-partyMode`):
 * `adb shell am start -S -n com.mamatiquest.app/.MainActivity --es partyMode duel|tug|battle|race|classic
 *   [--ei partyBots N] [--ez partyStart true] [--ei partyStartAfter S]` or `--ez partyJoin true`
 * opens Local Multiplayer, hosts (or joins the first room found) and fills it with bots.
 */
object PartyDebugLaunch {
    var mode: PartyMode? = null
    var join = false
    var joinAddress: String? = null
    var bots = 1
    var start = false
    var startAfterSeconds = 2
    val active get() = mode != null || join || joinAddress != null

    fun read(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        mode = intent.getStringExtra("partyMode")?.let { raw -> PartyMode.entries.firstOrNull { it.name.equals(raw, true) } }
        join = intent.getBooleanExtra("partyJoin", false)
        joinAddress = intent.getStringExtra("partyJoinAddress")
        bots = intent.getIntExtra("partyBots", 1)
        start = intent.getBooleanExtra("partyStart", false)
        startAfterSeconds = intent.getIntExtra("partyStartAfter", 2)
    }
}
