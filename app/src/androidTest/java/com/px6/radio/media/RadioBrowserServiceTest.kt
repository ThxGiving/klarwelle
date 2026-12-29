package com.px6.radio.media

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaBrowserCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Der Browser-Dienst am echten Android, nicht in der Attrappe: Ein `MediaBrowserCompat` verbindet
 * sich genau so, wie es die Medien-Oberfläche des Autos tut, und holt die oberste Ebene.
 *
 * Geprüft wird das, was auf dem Schreibtisch nicht zu haben ist: dass die Verbindung überhaupt
 * zustande kommt (Token sofort da), dass eine Antwort kommt, ohne auf einen Tuner zu warten — und
 * dass das bloße Blättern **nichts** abspielt.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class RadioBrowserServiceTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun die_medien_oberflaeche_bekommt_eine_antwort_und_nichts_faengt_an_zu_spielen() {
        val connected = CountDownLatch(1)
        val loaded = CountDownLatch(1)
        var failed = false
        val children = mutableListOf<MediaBrowserCompat.MediaItem>()
        lateinit var browser: MediaBrowserCompat

        Handler(Looper.getMainLooper()).post {
            browser = MediaBrowserCompat(
                context,
                ComponentName(context, RadioBrowserService::class.java),
                object : MediaBrowserCompat.ConnectionCallback() {
                    override fun onConnected() = connected.countDown()
                    override fun onConnectionFailed() { failed = true; connected.countDown() }
                },
                Bundle(),
            )
            browser.connect()
        }
        assertTrue("keine Verbindung", connected.await(20, TimeUnit.SECONDS))
        assertFalse("Verbindung abgelehnt", failed)

        Handler(Looper.getMainLooper()).post {
            assertNotNull("Token fehlt — das Auto verwirft die Verbindung", browser.sessionToken)
            browser.subscribe(browser.root, object : MediaBrowserCompat.SubscriptionCallback() {
                override fun onChildrenLoaded(parentId: String, items: MutableList<MediaBrowserCompat.MediaItem>) {
                    children += items
                    loaded.countDown()
                }
                override fun onError(parentId: String) = loaded.countDown()
            })
        }
        // Antwort muss auch ohne Tuner und ohne Netz kommen, nicht erst nach Minuten.
        assertTrue("keine Antwort auf die oberste Ebene", loaded.await(20, TimeUnit.SECONDS))

        // Jeder Bereich ist blätterbar und trägt eine ID aus unserem Schema.
        children.forEach {
            assertTrue("kein Bereich: ${it.mediaId}", it.isBrowsable)
            assertTrue("fremde ID: ${it.mediaId}", it.mediaId.orEmpty().startsWith("cat/"))
        }

        // Und: bloßes Blättern spielt nicht.
        val session = android.support.v4.media.session.MediaControllerCompat(context, browser.sessionToken)
        val state = session.playbackState?.state
        assertTrue(
            "Verbinden hat die Wiedergabe gestartet (state=$state)",
            state != android.support.v4.media.session.PlaybackStateCompat.STATE_PLAYING,
        )

        Handler(Looper.getMainLooper()).post { browser.disconnect() }
    }

    /**
     * Im Auto steht als Bild immer das **Senderlogo**, nie die Slideshow (so entschieden). Die
     * Prüfung ist bewusst unbedingt: Was die Session veröffentlicht, muss *genau* die Logo-URI des
     * laufenden Senders sein — oder gar nichts, wenn es kein Logo gibt. Ein „falls ein Bild da ist"
     * hätte die Entscheidung nie wirklich geprüft.
     */
    @Test
    fun das_bild_im_auto_ist_genau_die_logo_uri_des_laufenden_senders() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>()
            .applicationContext as com.px6.radio.RadioApp
        val ready = java.util.concurrent.CountDownLatch(1)
        lateinit var vm: com.px6.radio.vm.RadioViewModel
        Handler(Looper.getMainLooper()).post { vm = app.radioViewModel(autoplay = false); ready.countDown() }
        assertTrue(ready.await(10, TimeUnit.SECONDS))

        // Bis die Session etwas veröffentlicht hat (das Radio fährt beim ersten Start noch hoch).
        val session = android.support.v4.media.session.MediaControllerCompat(app, app.mediaSession.token)
        var meta = session.metadata
        var tries = 0
        while (meta?.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_TITLE) == null && tries++ < 40) {
            Thread.sleep(500)
            meta = session.metadata
        }

        val station = vm.state.value.nowPlaying?.station
        assertNotNull("kein laufender Sender — dann prüft dieser Test nichts", station)

        // Ohne Logo im Cache darf gar keine URI dastehen: Das System zeigt dann seinen Platzhalter,
        // und eine URI ins Leere ließe die Oberfläche auf ein Bild warten, das nie kommt.
        if (LogoProvider.uriFor(vm.logoStore, station!!) == null) {
            assertNull(
                "URI ohne Logo dahinter",
                meta?.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI),
            )
        }

        // Jetzt ein Logo in den Cache legen — genau so, wie es der Download täte — und prüfen, dass
        // es auch ankommt. Das ist der Fall, der im Auto zählt, und er deckt mit ab, dass ein später
        // heruntergeladenes Logo überhaupt noch veröffentlicht wird.
        vm.logoStore.put(vm.logoStore.key(station), PNG_1x1, com.px6.radio.logo.LogoSource.PACK, grade = 1)
        val expected = LogoProvider.uriFor(vm.logoStore, station)?.toString()
        assertNotNull("Logo liegt im Cache, aber uriFor liefert nichts", expected)

        var icon: String? = null
        var tries2 = 0
        while (icon != expected && tries2++ < 40) {
            Thread.sleep(500)
            val m = session.metadata
            icon = m?.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI)
            if (icon == expected) {
                assertEquals(
                    "beide Schlüssel müssen dasselbe Bild nennen", expected,
                    m?.getString(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI),
                )
            }
        }
        assertEquals("das Logo kam nie in den Metadaten an", expected, icon)
        assertFalse("die Slideshow gehört nicht ins Auto: $expected", expected!!.contains("/art/"))
        app.contentResolver.openInputStream(android.net.Uri.parse(expected)).use {
            assertTrue("Logo-URI liefert nichts", (it?.read() ?: -1) >= 0)
        }
    }

    private companion object {
        /** Ein gültiges 1x1-PNG — es geht hier um den Weg, nicht um das Bild. */
        val PNG_1x1: ByteArray = android.util.Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
            android.util.Base64.DEFAULT,
        )
    }
}
