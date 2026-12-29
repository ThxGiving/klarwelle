package com.px6.radio.widget

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.support.v4.media.session.MediaSessionCompat
import androidx.test.core.app.ApplicationProvider
import com.px6.radio.media.PlaybackService
import org.junit.After
import com.px6.radio.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Das Widget ohne Startbildschirm prüfen: [RadioWidget.publish] schreibt den Stand, und die
 * RemoteViews, die der Launcher bekommt, müssen ihn zeigen. Geprüft wird genau das, was am Gerät
 * schiefgehen kann — falscher Text, Play-Taste obwohl es läuft, und eine Karte, die nirgends
 * hinführt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class RadioWidgetTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext<Application>()

    /** Die RemoteViews aufgeblasen, wie der Launcher es täte. */
    private fun inflate(layout: Int = R.layout.widget_radio): View =
        render(layout).apply(context, null)

    private fun render(layout: Int): android.widget.RemoteViews {
        // render() ist privat im Companion — über die öffentliche Seite gehen: refresh() braucht
        // einen gebundenen Launcher, also hier direkt per Reflection auf den Companion.
        val companion = RadioWidget.Companion
        val fn = companion.javaClass.getDeclaredMethod("render", Context::class.java, Int::class.javaPrimitiveType)
        fn.isAccessible = true
        return fn.invoke(companion, context, layout) as android.widget.RemoteViews
    }

    /** Die vier Größen aus der Widget-Auswahl. */
    private val sizes = listOf(
        R.layout.widget_radio, R.layout.widget_radio_small,
        R.layout.widget_radio_tall, R.layout.widget_radio_large,
    )

    private var session: MediaSessionCompat? = null

    /** Tut so, als liefe das Radio: eine echte Session, wie das ViewModel sie anmeldet. */
    private fun liveSession() {
        session = MediaSessionCompat(context, "test").also {
            PlaybackService.sync(context, it.sessionToken, playing = true)
        }
    }

    @After
    fun tearDown() {
        PlaybackService.sync(context, null, playing = false)
        session?.release()
        session = null
    }

    private fun publish(title: String, subtitle: String?, playing: Boolean, art: Bitmap? = null) {
        RadioWidget.publish(context, title, subtitle, playing, art)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        // publish() schreibt das Bild auf einem Arbeits-Thread; die Texte stehen sofort.
        Thread.sleep(80)
    }

    @Test
    fun ohne_stand_zeigt_das_widget_den_app_namen_und_den_hinweis() {
        val v = inflate()
        assertEquals(context.getString(R.string.app_name), (v.findViewById<TextView>(R.id.widget_title)).text)
        assertEquals(context.getString(R.string.widget_idle), (v.findViewById<TextView>(R.id.widget_subtitle)).text)
    }

    @Test
    fun der_gespielte_sender_steht_im_widget() {
        liveSession()
        publish("WDR 2", "Element of Crime — Delmenhorst", playing = true)
        val v = inflate()
        assertEquals("WDR 2", v.findViewById<TextView>(R.id.widget_title).text)
        assertEquals("Element of Crime — Delmenhorst", v.findViewById<TextView>(R.id.widget_subtitle).text)
    }

    @Test
    fun leere_metadaten_fallen_auf_den_hinweis_zurueck_statt_auf_eine_leere_zeile() {
        publish("Radio Bob", null, playing = true)
        val v = inflate()
        assertEquals("Radio Bob", v.findViewById<TextView>(R.id.widget_title).text)
        assertEquals(context.getString(R.string.widget_idle), v.findViewById<TextView>(R.id.widget_subtitle).text)
    }

    @Test
    fun die_taste_folgt_dem_zustand() {
        liveSession()
        publish("WDR 2", null, playing = true)
        val playingIcon = shadowOf(inflate().findViewById<ImageView>(R.id.widget_toggle).drawable).createdFromResId
        publish("WDR 2", null, playing = false)
        val stoppedIcon = shadowOf(inflate().findViewById<ImageView>(R.id.widget_toggle).drawable).createdFromResId
        assertEquals(R.drawable.ic_widget_stop, playingIcon)
        assertEquals(R.drawable.ic_widget_play, stoppedIcon)
    }

    @Test
    fun jede_flaeche_hat_ein_ziel() {
        publish("WDR 2", null, playing = true)
        val v = inflate()
        listOf(R.id.widget_root, R.id.widget_prev, R.id.widget_toggle, R.id.widget_next).forEach { id ->
            assertTrue("kein Klickziel auf ${context.resources.getResourceEntryName(id)}",
                v.findViewById<View>(id).hasOnClickListeners())
        }
    }

    @Test
    fun ein_logo_wird_uebernommen_und_fuer_den_launcher_verkleinert() {
        val big = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        publish("WDR 2", null, playing = true, art = big)
        val art = inflate().findViewById<ImageView>(R.id.widget_logo).drawable
        assertNotNull("Logo nicht im Widget angekommen", art)
        assertTrue("Logo nicht verkleinert: ${art.intrinsicWidth}px", art.intrinsicWidth <= 192)
    }

    @Test
    fun jede_groesse_zeigt_denselben_stand_und_bedient_dasselbe() {
        liveSession()
        publish("WDR 2", "Element of Crime — Delmenhorst", playing = true)
        sizes.forEach { layout ->
            val name = context.resources.getResourceEntryName(layout)
            val v = inflate(layout)
            assertEquals("$name: falscher Sender", "WDR 2", v.findViewById<TextView>(R.id.widget_title).text)
            // Die Taste gibt es in jeder Größe, und sie muss überall etwas auslösen.
            val toggle = v.findViewById<ImageView>(R.id.widget_toggle)
            assertNotNull("$name: keine Taste", toggle)
            assertTrue("$name: Taste ohne Ziel", toggle.hasOnClickListeners())
            assertTrue("$name: Karte ohne Ziel", v.findViewById<View>(R.id.widget_root).hasOnClickListeners())
            assertEquals(
                "$name: falsches Tastensymbol",
                R.drawable.ic_widget_stop, shadowOf(toggle.drawable).createdFromResId,
            )
        }
    }

    @Test
    fun ohne_session_steht_die_taste_auf_play_auch_wenn_zuletzt_gespielt_wurde() {
        // Im Test gibt es nie eine echte MediaSession — das ist genau die Lage nach einem Neustart
        // oder einem "App beenden": gespeichert ist "läuft", tatsächlich läuft nichts.
        publish("WDR 2", null, playing = true)
        val toggle = inflate().findViewById<ImageView>(R.id.widget_toggle)
        assertEquals(R.drawable.ic_widget_play, shadowOf(toggle.drawable).createdFromResId)
    }

    @Test
    fun die_kleine_groesse_kommt_ohne_die_sendertasten_aus() {
        publish("WDR 2", null, playing = true)
        val v = inflate(R.layout.widget_radio_small)
        // Kein ‹ › auf zwei Kacheln — und das darf das Zeichnen nicht stören.
        assertEquals(null, v.findViewById<View>(R.id.widget_prev))
        assertEquals("WDR 2", v.findViewById<TextView>(R.id.widget_title).text)
    }
}
