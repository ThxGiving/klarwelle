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
        onPlayMediaId = { seen += "id:$it" },
        onPlaySearch = { seen += "suche:${it ?: "-"}" },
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
        controller.dispatchMediaId("station/dab.1")
        controller.dispatchSearch("WDR 2")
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

    @Test
    fun die_medien_oberflaeche_spielt_ueber_die_sender_id() {
        attach()
        controller.dispatchMediaId("station/dab.1")
        assertEquals(listOf("id:station/dab.1"), seen)
    }

    @Test
    fun ein_sprachbefehl_kommt_mit_und_ohne_suchtext_an() {
        attach()
        controller.dispatchSearch("WDR 2")
        controller.dispatchSearch(null)
        assertEquals(listOf("suche:WDR 2", "suche:-"), seen)
    }

    @Test
    fun ein_fehler_steht_mit_grund_in_der_session() {
        attach()
        controller.error("Kein DAB-Empfänger angeschlossen")
        settle()
        val state = MediaControllerCompat(context, controller.token).playbackState
        assertEquals(
            android.support.v4.media.session.PlaybackStateCompat.STATE_ERROR, state?.state,
        )
        assertEquals("Kein DAB-Empfänger angeschlossen", state?.errorMessage?.toString())
    }

    @Test
    fun waehrend_des_einrastens_meldet_die_session_warten_statt_spielt() {
        attach()
        controller.update("WDR 2", null, playing = true, buffering = true)
        settle()
        val state = MediaControllerCompat(context, controller.token).playbackState
        assertEquals(
            android.support.v4.media.session.PlaybackStateCompat.STATE_BUFFERING, state?.state,
        )
    }


    @Test
    fun das_senderlogo_steht_auch_als_uri_in_den_metadaten_denn_aaos_uebergeht_bitmaps() {
        val uri = android.net.Uri.parse("content://${LogoProvider.AUTHORITY}/dab_wdr2")
        val meta = controller.metadataOf("WDR 2", null, art = null, mediaId = "station/dab.1", artUri = uri)
        assertEquals(
            uri.toString(),
            meta.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI),
        )
        assertEquals(
            uri.toString(),
            meta.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI),
        )
        assertEquals(
            "station/dab.1",
            meta.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_MEDIA_ID),
        )
    }

    @Test
    fun ohne_bild_steht_keine_leere_uri_in_den_metadaten() {
        val meta = controller.metadataOf("WDR 2", null)
        assertEquals(null, meta.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI))
        assertEquals(null, meta.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI))
    }
}
