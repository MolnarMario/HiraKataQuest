package com.hive.hiragana.presentation.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.util.Log
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import com.hive.hiragana.HiraganaApplication
import com.hive.hiragana.MainActivity
import com.hive.hiragana.R
import com.hive.hiragana.domain.model.AppearanceMode
import com.hive.hiragana.domain.model.DailyKana
import com.hive.hiragana.domain.model.HiraganaCharacter
import com.hive.hiragana.domain.model.ScriptScope
import com.hive.hiragana.domain.model.SpecialKana
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "KanaWidget"
private const val ACTION_NEW_DAY = "com.hive.hiragana.action.NEW_DAY"
private const val KANA_SCHEME = "kana"

/** The shortest window Android accepts for an inexact alarm. */
private const val ALARM_WINDOW_MILLIS = 10 * 60 * 1000L

/** Height of the kana bitmap in px; the layout scales it to the widget. */
private const val GLYPH_BITMAP_HEIGHT = 360

/**
 * The "Kana of the day" home screen widget. Every event (added, removed, resized
 * by a launcher that asks for an update, restart, app update, midnight) runs the
 * same [KanaWidget.refresh].
 */
class KanaWidgetProvider : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_NEW_DAY) refreshInBackground(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        refreshInBackground(context)

    override fun onDisabled(context: Context) = refreshInBackground(context)
}

/**
 * The clock or time zone was changed. Off in the manifest and switched on only
 * while a widget is placed, so the app isn't started for nothing.
 */
class KanaWidgetClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIME_CHANGED ||
            intent.action == Intent.ACTION_TIMEZONE_CHANGED
        ) refreshInBackground(context)
    }
}

private fun BroadcastReceiver.refreshInBackground(context: Context) {
    val result = goAsync()
    KanaWidget.refresh(context).invokeOnCompletion { result.finish() }
}

object KanaWidget {

    // Outlives the screen or broadcast that asked, so a refresh always finishes.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // One refresh at a time, each reading the settings inside the lock, so the
    // last one to draw always used the newest settings.
    private val lock = Mutex()

    /**
     * Draws today's kana on every placed widget and sets the alarm for the next
     * midnight. With no widget placed it only cancels what was set up for them.
     */
    fun refresh(context: Context): Job = scope.launch { lock.withLock { draw(context) } }

    private suspend fun draw(context: Context) {
        try {
            val app = context.applicationContext as HiraganaApplication
            val manager = AppWidgetManager.getInstance(app) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(app, KanaWidgetProvider::class.java))
            listenToClock(app, ids.isNotEmpty())
            if (ids.isEmpty()) {
                app.getSystemService(AlarmManager::class.java).cancel(newDayIntent(app))
                return
            }
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            app.getSystemService(AlarmManager::class.java).setWindow(
                AlarmManager.RTC, DailyKana.nextMidnight(now, zone).toEpochMilli(),
                ALARM_WINDOW_MILLIS, newDayIntent(app),
            )
            val settings = app.container.settingsRepository
            val deck = ScriptScope.scopedCharacters(
                app.container.characterRepository.getCharacters(),
                settings.getActiveScript(),
                settings.isDiacriticsIncluded(),
                settings.isYoonIncluded(),
                settings.isExtendedIncluded(),
            )
            val kana = DailyKana.pick(deck, now, zone) ?: return
            manager.updateAppWidget(ids, views(app, kana, settings.getAppearance()))
        } catch (e: Exception) {
            // Keep yesterday's kana rather than crash a broadcast.
            Log.w(TAG, "Couldn't update the widget", e)
        }
    }

    /** The kana a tap on the widget asked for, or null for any other start. */
    fun kanaFrom(intent: Intent?): String? =
        intent?.data?.takeIf { it.scheme == KANA_SCHEME }?.schemeSpecificPart?.ifBlank { null }

    /** Opens the app on [kana]. In the data URI, because extras don't tell two PendingIntents apart. */
    fun openIntent(context: Context, kana: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.fromParts(KANA_SCHEME, kana, null), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Whether the launcher can place a widget for us. */
    fun canAdd(context: Context): Boolean =
        AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

    /** Asks Android to place the widget; it shows its own confirmation. */
    fun add(context: Context) {
        AppWidgetManager.getInstance(context)
            ?.requestPinAppWidget(ComponentName(context, KanaWidgetProvider::class.java), null, null)
    }

    private fun views(context: Context, kana: HiraganaCharacter, appearance: AppearanceMode): RemoteViews {
        // System leaves every color to the layout's night resources, so the
        // launcher follows the phone by itself. Light and Dark set them on a
        // layout with its own id: a launcher that kept the old views would
        // otherwise keep the fixed colors after a switch back to System.
        val layout =
            if (appearance == AppearanceMode.SYSTEM) R.layout.kana_widget else R.layout.kana_widget_fixed
        return RemoteViews(context.packageName, layout).apply {
            setImageViewBitmap(R.id.widget_kana, glyphBitmap(context, kana.character))
            setContentDescription(R.id.widget_kana, kana.character)
            setTextViewText(
                R.id.widget_reading,
                SpecialKana.readingLabel(kana.character) ?: kana.romaji,
            )
            setOnClickPendingIntent(
                android.R.id.background,
                PendingIntent.getActivity(
                    context, 0, openIntent(context, kana.character),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            if (appearance != AppearanceMode.SYSTEM) {
                val dark = appearance == AppearanceMode.DARK
                fun pick(light: Int, night: Int) = context.getColor(if (dark) night else light)
                setInt(
                    android.R.id.background, "setBackgroundResource",
                    if (dark) R.drawable.widget_card_dark else R.drawable.widget_card_light,
                )
                setTextColor(R.id.widget_caption, pick(R.color.widget_caption_light, R.color.widget_caption_dark))
                setInt(R.id.widget_kana, "setColorFilter", pick(R.color.widget_kana_light, R.color.widget_kana_dark))
                setTextColor(R.id.widget_reading, pick(R.color.widget_reading_light, R.color.widget_reading_dark))
            }
        }
    }

    /**
     * [glyph] in the app's printed form, in one color for the layout to tint.
     * Always at the same text size, so a small っ stays smaller than つ; a wide
     * きゃ gets a wider bitmap, which the layout shrinks to fit.
     */
    internal fun glyphBitmap(context: Context, glyph: String): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = ResourcesCompat.getFont(context, R.font.print_forms)
            textSize = GLYPH_BITMAP_HEIGHT * 0.95f
            color = Color.BLACK
        }
        val ink = Rect().also { paint.getTextBounds(glyph, 0, glyph.length, it) }
        val width = maxOf(GLYPH_BITMAP_HEIGHT, ink.width() + 8)
        val height = maxOf(GLYPH_BITMAP_HEIGHT, ink.height() + 8)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawText(
                glyph, width / 2f - ink.exactCenterX(), height / 2f - ink.exactCenterY(), paint,
            )
        }
    }

    private fun newDayIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(ACTION_NEW_DAY, null, context, KanaWidgetProvider::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun listenToClock(context: Context, on: Boolean) {
        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, KanaWidgetClockReceiver::class.java),
            if (on) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            },
            PackageManager.DONT_KILL_APP,
        )
    }
}
