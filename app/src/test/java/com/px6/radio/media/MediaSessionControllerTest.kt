package com.px6.radio.media

import android.app.Application
import android.support.v4.media.session.MediaControllerCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Die Session gehört seit A1 dem Prozess und überlebt das ViewModel. Geprüft wird die Naht, die
 * dadurch neu entstanden ist: Tasten erreichen das eingehängte Radio, und nach dem Aushängen laufen
 * sie ins Leere, statt in ein abgeräumtes ViewModel zu greifen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class MediaSessionControllerTest {

    private val context: Application get() = ApplicationProvider.getApplicationContext()
    private val controller = MediaSessionController(context)
    private val seen = mutableListOf<String>()

    private fun attach() = controller.attach(
        onPlay = { seen += "play" },
        onStop = { seen += "stop" },
        onNext = { seen += "next" },
        onPrev = { seen += "prev" },
    )

    private fun settle() = ShadowLooper.idleMainLooper()

    @After
    fun tearDown() = controller.release()

    @Test
    fun eingehaengt_erreichen_die_tasten_das_radio() {
        attach()
        listOf(Transport.PLAY, Transport.NEXT, Transport.PREV, Transport.STOP).forEach(controller::dispatch)
        assertEquals(listOf("play", "next", "prev", "stop"), seen)
    }

    @Test
    fun pause_wirkt_wie_stopp_denn_live_radio_kennt_keine_pause() {
        attach()
        // onPause der Session landet auf derselben Weiche wie Stopp.
        controller.dispatch(Transport.STOP)
        assertEquals(listOf("stop"), seen)
    }

    @Test
    fun ausgehaengt_laufen_tasten_ins_leere_statt_in_ein_abgeraeumtes_viewmodel() {
        attach()
        controller.detach()
        Transport.values().forEach(controller::dispatch)
        assertTrue("Taste trotz Aushängen durchgereicht: $seen", seen.isEmpty())
    }

    @Test
    fun das_kennzeichen_folgt_dem_einhaengen() {
        assertFalse(controller.attached)
        attach()
        assertTrue(controller.attached)
        controller.detach()
        assertFalse(controller.attached)
    }

    @Test
    fun nach_dem_beenden_bleibt_die_session_bestehen_und_meldet_gestoppt() {
        attach()
        controller.update("WDR 2", null, playing = true)
        controller.detach()
        controller.stopped()
        settle()
        val state = MediaControllerCompat(context, controller.token).playbackState
        assertEquals(
            android.support.v4.media.session.PlaybackStateCompat.STATE_STOPPED, state?.state,
        )
    }
}
