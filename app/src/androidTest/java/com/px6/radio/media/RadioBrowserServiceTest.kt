package com.px6.radio.media

import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.support.v4.media.MediaBrowserCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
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
}
