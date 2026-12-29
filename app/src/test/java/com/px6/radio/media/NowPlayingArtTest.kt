package com.px6.radio.media

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Das Bild der laufenden Wiedergabe. AAOS 11 übergeht Bitmaps und zeigt nur Bilder per URI, und es
 * lädt eine URI nicht neu, die es schon kennt. Beides hängt an dieser Klasse: gleiches Bild =
 * gleiche URI, neues Bild = neue.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class NowPlayingArtTest {

    private val context: Application get() = ApplicationProvider.getApplicationContext()

    private fun bitmap(color: Int, size: Int = 32): Bitmap =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun dir() = File(context.filesDir, "media-art")

    @Test
    fun dasselbe_bild_behaelt_seine_uri() {
        val first = NowPlayingArt.put(context, bitmap(Color.RED))
        val again = NowPlayingArt.put(context, bitmap(Color.RED))
        assertNotNull(first)
        assertEquals("sonst lädt die Oberfläche grundlos neu", first, again)
    }

    @Test
    fun ein_neues_bild_bekommt_eine_neue_uri() {
        val red = NowPlayingArt.put(context, bitmap(Color.RED))
        val blue = NowPlayingArt.put(context, bitmap(Color.BLUE))
        assertNotEquals("bei gleicher URI lädt die Oberfläche das neue Bild nie", red, blue)
    }

    @Test
    fun die_uri_zeigt_auf_unseren_provider() {
        val uri = NowPlayingArt.put(context, bitmap(Color.GREEN))!!
        assertEquals(LogoProvider.AUTHORITY, uri.authority)
        assertEquals(listOf(NowPlayingArt.PATH, uri.lastPathSegment), uri.pathSegments)
    }

    @Test
    fun nur_das_aktuelle_bild_bleibt_liegen() {
        NowPlayingArt.put(context, bitmap(Color.RED))
        NowPlayingArt.put(context, bitmap(Color.BLUE))
        NowPlayingArt.put(context, bitmap(Color.GREEN))
        assertEquals("der Cache darf nicht mit jedem Slideshow-Wechsel wachsen", 1, dir().listFiles()?.size)
    }

    @Test
    fun ohne_bild_bleibt_nichts_liegen_und_es_gibt_keine_uri() {
        NowPlayingArt.put(context, bitmap(Color.RED))
        assertNull(NowPlayingArt.put(context, null))
        assertTrue(dir().listFiles().isNullOrEmpty())
    }

    @Test
    fun das_abgelegte_bild_kommt_durch_den_provider_heraus() {
        val uri = NowPlayingArt.put(context, bitmap(Color.RED))!!
        val provider = Robolectric.buildContentProvider(LogoProvider::class.java)
            .create(LogoProvider.AUTHORITY).get()
        val fd = provider.openFile(uri, "r")
        assertNotNull("ohne das zeigt die Medien-Oberfläche eine Note", fd)
        fd?.close()
    }

    @Test
    fun auch_hier_kommen_pfade_nicht_durch() {
        val provider = Robolectric.buildContentProvider(LogoProvider::class.java)
            .create(LogoProvider.AUTHORITY).get()
        val base = "content://${LogoProvider.AUTHORITY}/${NowPlayingArt.PATH}"
        assertNull(provider.openFile(android.net.Uri.parse("$base/.."), "r"))
        assertNull(provider.openFile(android.net.Uri.parse("$base/gibtsnicht"), "r"))
        assertNull(provider.openFile(android.net.Uri.parse("content://${LogoProvider.AUTHORITY}/a/b/c"), "r"))
    }
}
