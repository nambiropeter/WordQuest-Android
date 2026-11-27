package com.mamatiquest.app.services

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.glance.appwidget.updateAll
import com.mamatiquest.app.MainActivity
import com.mamatiquest.app.R
import com.mamatiquest.app.data.ContentStore
import com.mamatiquest.app.data.ProgressStore
import com.mamatiquest.app.models.GameMode
import com.mamatiquest.app.models.GameTheme
import com.mamatiquest.app.ui.widget.ContinueWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** `wordquest://` links shared with iOS: widgets, app shortcuts and the dynamic "Continue". */
object DeepLinks {
    const val SCHEME = "wordquest"
    val continueLast: Uri = Uri.parse("wordquest://continue")
    val multiplayer: Uri = Uri.parse("wordquest://multiplayer")
    fun play(mode: GameMode, themeId: String? = null): Uri =
        Uri.parse("wordquest://play/${mode.wire}" + (themeId?.let { "/$it" } ?: ""))

    /** Same wire names as iOS's GameMode raw values. */
    val GameMode.wire get() = if (this == GameMode.TRIVIA) "trivia" else "wordSearch"
    fun modeOf(wire: String?): GameMode? = when (wire) {
        "wordSearch" -> GameMode.WORD_SEARCH
        "trivia" -> GameMode.TRIVIA
        else -> null
    }

    fun intent(context: Context, uri: Uri): Intent =
        Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}

/** Links that arrived from outside (widget, shortcuts) waiting for the nav graph to pick them up. */
object DeepLinkBus {
    val pending = kotlinx.coroutines.flow.MutableStateFlow<Uri?>(null)
    fun open(uri: Uri?) { if (uri?.scheme == DeepLinks.SCHEME) pending.value = uri }
}

/** Where the player left off — read by the home screen widget. */
@Serializable
data class ContinueSnapshot(
    val mode: String,
    val themeId: String,
    val themeName: String,
    val colorPrimary: String,
    val colorSecondary: String,
    val nextLevel: Int,
    val totalStars: Int,
    val levelsCompleted: Int,
) {
    val modeName get() = if (mode == "trivia") "Trivia" else "Word Search"
    val uri: Uri get() = DeepLinks.play(DeepLinks.modeOf(mode) ?: GameMode.WORD_SEARCH, themeId)
}

/**
 * Keeps the "continue" surfaces in step with play (Android counterpart to
 * iOS's ContinueTracker): the widget snapshot and the dynamic launcher
 * shortcut, which also shows up in long-press and Assistant suggestions.
 */
object ContinueTracker {
    private const val PREFS = "wq_continue"
    private const val KEY_MODE = "mode"
    private const val KEY_THEME = "theme"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val SHORTCUT_ID = "continue"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun load(context: Context): ContinueSnapshot? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SNAPSHOT, null)
            ?.let { runCatching { Json.decodeFromString(ContinueSnapshot.serializer(), it) }.getOrNull() }

    /** A level screen opened. */
    fun played(context: Context, mode: GameMode, theme: GameTheme) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_MODE, with(DeepLinks) { mode.wire }).putString(KEY_THEME, theme.id).apply()
        refresh(context)
    }

    /** Rebuilds the snapshot from the last theme played and current progress. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val mode = DeepLinks.modeOf(prefs.getString(KEY_MODE, null)) ?: return
        val themeId = prefs.getString(KEY_THEME, null) ?: return
        val theme = ContentStore.getInstance(app).theme(themeId)
        val progress = ProgressStore.getInstance(app)
        val snapshot = ContinueSnapshot(
            mode = with(DeepLinks) { mode.wire }, themeId = theme.id, themeName = theme.name,
            colorPrimary = theme.colorPrimary, colorSecondary = theme.colorSecondary,
            nextLevel = progress.furthestReachedLevel(mode, theme),
            totalStars = progress.wordSearchResults.value.values.sumOf { it.stars } +
                progress.triviaResults.value.values.sumOf { it.stars },
            levelsCompleted = progress.wordSearchResults.value.size + progress.triviaResults.value.size,
        )
        if (snapshot == load(app)) return
        prefs.edit().putString(KEY_SNAPSHOT, Json.encodeToString(ContinueSnapshot.serializer(), snapshot)).apply()

        ShortcutManagerCompat.pushDynamicShortcut(
            app,
            ShortcutInfoCompat.Builder(app, SHORTCUT_ID)
                .setShortLabel("Continue")
                .setLongLabel("Continue ${snapshot.themeName} · Level ${snapshot.nextLevel}")
                .setIcon(IconCompat.createWithResource(app, R.drawable.ic_shortcut_continue))
                .setIntent(DeepLinks.intent(app, snapshot.uri))
                .setRank(0)
                .build(),
        )
        scope.launch {
            runCatching { ContinueWidget().updateAll(app) }
                .onFailure { android.util.Log.w("ContinueTracker", "widget update failed", it) }
        }
    }
}
