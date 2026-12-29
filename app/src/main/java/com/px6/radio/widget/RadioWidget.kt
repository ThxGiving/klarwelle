package com.px6.radio.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.support.v4.media.session.MediaControllerCompat
import android.util.Log
import android.widget.RemoteViews
import com.px6.radio.MainActivity
import com.px6.radio.R
import com.px6.radio.RadioApp
import com.px6.radio.media.PlaybackService
import java.io.File
import java.util.concurrent.Executors

/**
 * Das Startbildschirm-Widget.
 *
 * Ohne Widget führt der einzige Weg ins Radio über den App-Launcher — auf einem Gerät, dessen
 * Startseite (z.B. "HCT New" in den Malaysk-ROMs) aus Widgets besteht, ist das ein Umweg pro Fahrt.
 * Das Widget zeigt denselben Stand wie die Benachrichtigung und das Kombiinstrument, denn es hängt
 * an derselben Quelle: der MediaSession, gefüttert aus dem ViewModel über [publish].
 *
 * Zwei Zustände, und der Unterschied ist, ob unser Prozess lebt:
 *
 *  - **Prozess lebt** (Radio spielt oder die App ist offen): die Tasten gehen direkt an die Session,
 *    also an genau die Callbacks, die auch das Lenkrad bedient.
 *  - **Prozess tot**: ein Tastendruck startet die App. Die holt beim Start ohnehin den zuletzt
 *    gespielten Sender zurück (siehe `tryAutoplay`), ein eigener "spiel los"-Pfad wäre ein zweiter
 *    Weg zum selben Ziel. Die Anzeige bleibt derweil auf dem letzten bekannten Stand, der dafür
 *    neben den Texten auch als Bild auf der Platte liegt — ein Widget, das nach einem Neustart leer
 *    ist, sieht aus wie ein Defekt.
 */
open class RadioWidget : AppWidgetProvider() {

    /** Das Aussehen dieser Größe. Der Rest — Zustand, Tasten, Ziele — ist für alle derselbe. */
    protected open val layout: Int get() = R.layout.widget_radio

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = render(context, layout)
        ids.forEach { runCatching { manager.updateAppWidget(it, views) } }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_PLAY, ACTION_STOP, ACTION_NEXT, ACTION_PREV -> command(context, intent.action!!)
            else -> super.onReceive(context, intent)
        }
    }

    /**
     * Eine Taste. Läuft das Radio, geht sie an die Session — dieselben Callbacks wie beim Lenkrad.
     * Läuft es nicht, wird es **ohne Bildschirm** gestartet: Im Fahren will niemand erst die
     * Oberfläche hochziehen, und was läuft, zeigen Benachrichtigung und Widget. Das frische
     * ViewModel holt den zuletzt gehörten Sender von selbst zurück.
     */
    private fun command(context: Context, action: String) {
        val app = context.applicationContext as? RadioApp
        if (app != null && !app.radioRunning) {
            // Nur starten. Die Sendertasten hätten jetzt noch keine Liste, auf der sie blättern
            // könnten — der Sender von zuletzt ist die ehrlichere Antwort auf jede der Tasten.
            runCatching { app.ensureRadio() }
                .onFailure { Log.w(TAG, "Start aus dem Widget: ${it.message}"); openApp(context) }
            return
        }
        val token = PlaybackService.liveSessionToken()
        val controls = token
            ?.let { runCatching { MediaControllerCompat(context, it) }.getOrNull() }
            ?.transportControls
        if (controls == null) {
            openApp(context)
            return
        }
        runCatching {
            when (action) {
                ACTION_PLAY -> controls.play()
                ACTION_STOP -> controls.stop()
                ACTION_NEXT -> controls.skipToNext()
                ACTION_PREV -> controls.skipToPrevious()
            }
        }.onFailure { Log.w(TAG, "$action: ${it.message}") }
    }

    private fun openApp(context: Context) {
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        }.onFailure { Log.w(TAG, "open: ${it.message}") }
    }

    companion object {
        private const val TAG = "RadioWidget"
        private const val ACTION_PLAY = "com.px6.radio.widget.PLAY"
        private const val ACTION_STOP = "com.px6.radio.widget.STOP"
        private const val ACTION_NEXT = "com.px6.radio.widget.NEXT"
        private const val ACTION_PREV = "com.px6.radio.widget.PREV"

        private const val PREFS = "widget"
        private const val KEY_TITLE = "title"
        private const val KEY_SUBTITLE = "subtitle"
        private const val KEY_PLAYING = "playing"
        private const val ART_FILE = "widget_art.png"
        private const val ART_MAX_PX = 192

        /** Bild schreiben und Widgets neu zeichnen gehören nicht auf den Main-Thread. */
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "widget").apply { isDaemon = true } }

        /**
         * Neuer Stand vom ViewModel. Wird nur bei echter Änderung gerufen (das ViewModel hat seinen
         * Änderungs-Wächter), also kostet das Schreiben des Bildes nichts im Dauerbetrieb.
         */
        fun publish(context: Context, title: String, subtitle: String?, playing: Boolean, art: Bitmap?) {
            val app = context.applicationContext
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TITLE, title)
                .putString(KEY_SUBTITLE, subtitle.orEmpty())
                .putBoolean(KEY_PLAYING, playing)
                .apply()
            worker.execute {
                runCatching { writeArt(app, art) }
                refresh(app)
            }
        }

        /**
         * Die vier Größen. Jede ist ein eigener Provider, weil ein Launcher nur so mehrere Einträge
         * in seiner Widget-Auswahl zeigt — und der Launcher, um den es geht (HCT New auf den
         * Malaysk-ROMs), ist zu alt für die größenabhängigen RemoteViews von Android 12.
         */
        private val SIZES: List<Pair<Class<out RadioWidget>, Int>> = listOf(
            RadioWidget::class.java to R.layout.widget_radio,
            RadioWidgetSmall::class.java to R.layout.widget_radio_small,
            RadioWidgetTall::class.java to R.layout.widget_radio_tall,
            RadioWidgetLarge::class.java to R.layout.widget_radio_large,
        )

        /** Alle Instanzen jeder Größe neu zeichnen. */
        fun refresh(context: Context) {
            runCatching {
                val app = context.applicationContext
                val manager = AppWidgetManager.getInstance(app) ?: return
                SIZES.forEach { (provider, layout) ->
                    val ids = manager.getAppWidgetIds(ComponentName(app, provider))
                    if (ids == null || ids.isEmpty()) return@forEach   // diese Größe liegt nirgends
                    val views = render(app, layout)
                    ids.forEach { manager.updateAppWidget(it, views) }
                }
            }.onFailure { Log.w(TAG, "refresh: ${it.message}") }
        }

        private fun writeArt(context: Context, art: Bitmap?) {
            val file = File(context.filesDir, ART_FILE)
            if (art == null) {
                file.delete()
                return
            }
            // Ein Senderlogo kann 600x600 sein; auf dem Widget ist es 52 dp groß. Herunterskalieren
            // spart Platte und, wichtiger, den Transport über den Binder zum Launcher.
            val side = maxOf(art.width, art.height).coerceAtLeast(1)
            val scaled = if (side <= ART_MAX_PX) art else Bitmap.createScaledBitmap(
                art, art.width * ART_MAX_PX / side, art.height * ART_MAX_PX / side, true,
            )
            file.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        private fun render(context: Context, layout: Int): RemoteViews {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val title = prefs.getString(KEY_TITLE, null)?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.app_name)
            val subtitle = prefs.getString(KEY_SUBTITLE, null)?.takeIf { it.isNotBlank() }
                ?: context.getString(R.string.widget_idle)
            // Gespeichert ist der letzte bekannte Stand — der kann überholt sein, wenn der Prozess
            // zwischendurch gestorben ist (Neustart, "App beenden", Speicherdruck). Ohne Session
            // läuft garantiert nichts, dann gehört die Taste auf Play: eine Karte, die nach dem
            // Neustart ein Stopp für die Stille anbietet, ist einfach falsch.
            val playing = prefs.getBoolean(KEY_PLAYING, false) && PlaybackService.liveSessionToken() != null

            // Ein Layout ohne ‹ › (die kleine Größe) ist kein Sonderfall: RemoteViews
            // überspringen stillschweigend, was es in diesem Layout nicht gibt.
            val views = RemoteViews(context.packageName, layout)
            views.setTextViewText(R.id.widget_title, title)
            views.setTextViewText(R.id.widget_subtitle, subtitle)
            views.setImageViewResource(
                R.id.widget_toggle,
                if (playing) R.drawable.ic_widget_stop else R.drawable.ic_widget_play,
            )
            val art = runCatching {
                File(context.filesDir, ART_FILE).takeIf { it.exists() }
                    ?.let { BitmapFactory.decodeFile(it.absolutePath) }
            }.getOrNull()
            if (art != null) views.setImageViewBitmap(R.id.widget_logo, art)
            else views.setImageViewResource(R.id.widget_logo, R.drawable.ic_stat_radio)

            // Auf die Karte tippen öffnet das Radio, die drei Tasten bedienen es, ohne es zu öffnen.
            views.setOnClickPendingIntent(R.id.widget_root, openIntent(context))
            views.setOnClickPendingIntent(R.id.widget_prev, broadcast(context, ACTION_PREV, 1))
            views.setOnClickPendingIntent(
                R.id.widget_toggle,
                broadcast(context, if (playing) ACTION_STOP else ACTION_PLAY, 2),
            )
            views.setOnClickPendingIntent(R.id.widget_next, broadcast(context, ACTION_NEXT, 3))
            return views
        }

        private fun flags(): Int =
            PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

        private fun openIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                flags(),
            )

        private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, code,
                // Immer an die Basisklasse: sie ist der Empfänger, der im Manifest die Aktionen
                // führt — eine Taste auf der kleinen Karte tut dasselbe wie auf der großen.
                Intent(context, RadioWidget::class.java).setAction(action),
                flags(),
            )
    }
}

/** 2x1 — Logo, Sendername, eine Taste. */
class RadioWidgetSmall : RadioWidget() {
    override val layout: Int get() = R.layout.widget_radio_small
}

/** Hochkant, schmal und lang — für eine Startseite mit Spalten. */
class RadioWidgetTall : RadioWidget() {
    override val layout: Int get() = R.layout.widget_radio_tall
}

/** 4x2 — dieselbe Karte mit großem Logo und großen Tasten. */
class RadioWidgetLarge : RadioWidget() {
    override val layout: Int get() = R.layout.widget_radio_large
}
