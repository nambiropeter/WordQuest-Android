package com.mamatiquest.app.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.mamatiquest.app.R
import com.mamatiquest.app.models.GameMode
import com.mamatiquest.app.models.toColorInt
import com.mamatiquest.app.services.ContinueSnapshot
import com.mamatiquest.app.services.ContinueTracker
import com.mamatiquest.app.services.DeepLinks

/**
 * Home screen widget (Android counterpart to iOS's ContinueWidget): one tap
 * back into the level you were on; the wider size adds stats and shortcuts to
 * each mode. The background gradient is drawn in code in the theme's colours.
 */
class ContinueWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            // Read inside the composition: updateAll() recomposes a running
            // session rather than calling provideGlance again.
            val snapshot = ContinueTracker.load(context)
            val background = gradient(snapshot?.colorPrimary ?: "#7209B7", snapshot?.colorSecondary ?: "#EF476F")
            Content(context, snapshot, background)
        }
    }

    @Composable
    private fun Content(context: Context, snapshot: ContinueSnapshot?, background: Bitmap) {
        val wide = LocalSize.current.width >= WIDE.width
        val open = snapshot?.uri ?: DeepLinks.play(GameMode.WORD_SEARCH)
        Box(
            modifier = GlanceModifier.fillMaxSize()
                .background(ImageProvider(background))
                .cornerRadius(24.dp)
                .clickable(actionStartActivity(DeepLinks.intent(context, open)))
                .padding(14.dp),
        ) {
            Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Resume(snapshot, GlanceModifier.defaultWeight())
                if (wide) {
                    Spacer(GlanceModifier.width(12.dp))
                    Side(context, snapshot, GlanceModifier.defaultWeight())
                }
            }
        }
    }

    @Composable
    private fun Resume(snapshot: ContinueSnapshot?, modifier: GlanceModifier) {
        Column(modifier = modifier.fillMaxHeight()) {
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                Spacer(GlanceModifier.defaultWeight())
                Image(ImageProvider(R.drawable.ic_widget_play), contentDescription = "Play", modifier = GlanceModifier.size(28.dp))
            }
            Spacer(GlanceModifier.defaultWeight())
            if (snapshot != null) {
                Text("CONTINUE", style = text(10, bold = true, alpha = 0.8f))
                Text(snapshot.themeName, style = text(17, bold = true), maxLines = 1)
                Text("${snapshot.modeName} · Level ${snapshot.nextLevel}", style = text(12, alpha = 0.9f), maxLines = 1)
            } else {
                Text("WordQuest", style = text(17, bold = true))
                Text("Start your first level", style = text(12, alpha = 0.9f))
            }
        }
    }

    @Composable
    private fun Side(context: Context, snapshot: ContinueSnapshot?, modifier: GlanceModifier) {
        Column(modifier = modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            if (snapshot != null) {
                Row(modifier = GlanceModifier.fillMaxWidth()) {
                    Stat("${snapshot.totalStars}", "STARS", GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(6.dp))
                    Stat("${snapshot.levelsCompleted}", "LEVELS", GlanceModifier.defaultWeight())
                }
                Spacer(GlanceModifier.height(6.dp))
            }
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                ModeButton(context, "Search", R.drawable.ic_widget_grid, DeepLinks.play(GameMode.WORD_SEARCH), GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                ModeButton(context, "Trivia", R.drawable.ic_widget_trivia, DeepLinks.play(GameMode.TRIVIA), GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                ModeButton(context, "Party", R.drawable.ic_widget_party, DeepLinks.multiplayer, GlanceModifier.defaultWeight())
            }
        }
    }

    @Composable
    private fun Stat(value: String, label: String, modifier: GlanceModifier) {
        Column(
            modifier = modifier.background(ColorProvider(Color.White.copy(alpha = 0.18f))).cornerRadius(10.dp).padding(vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, style = text(15, bold = true))
            Text(label, style = text(9, bold = true, alpha = 0.8f))
        }
    }

    @Composable
    private fun ModeButton(context: Context, label: String, icon: Int, uri: Uri, modifier: GlanceModifier) {
        Column(
            modifier = modifier.background(ColorProvider(Color.White.copy(alpha = 0.18f))).cornerRadius(10.dp)
                .padding(vertical = 5.dp)
                .clickable(actionStartActivity(DeepLinks.intent(context, uri))),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Image(ImageProvider(icon), contentDescription = null, modifier = GlanceModifier.size(18.dp))
            Text(label, style = text(9, bold = true))
        }
    }

    private fun text(size: Int, bold: Boolean = false, alpha: Float = 1f) = TextStyle(
        color = ColorProvider(Color.White.copy(alpha = alpha)),
        fontSize = size.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
    )

    private fun gradient(from: String, to: String): Bitmap {
        val bitmap = Bitmap.createBitmap(360, 180, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 360f, 180f, from.toColorInt().toInt(), to.toColorInt().toInt(), Shader.TileMode.CLAMP)
        }
        Canvas(bitmap).drawRect(RectF(0f, 0f, 360f, 180f), paint)
        return bitmap
    }

    companion object {
        private val SMALL = DpSize(120.dp, 120.dp)
        private val WIDE = DpSize(200.dp, 100.dp)
    }
}

class ContinueWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ContinueWidget()
}
