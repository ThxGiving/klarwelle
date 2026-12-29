package com.px6.radio.media

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import com.px6.radio.logo.LogoStore
import com.px6.radio.model.Band
import com.px6.radio.model.Station
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Der Logo-Provider ist seit 1.0.14 nach außen offen — die Medien-App des Autos öffnet die URI in
 * ihrem eigenen Prozess und stürzte vorher mit einer `SecurityException` ab. Offen heißt: Jede App
 * darf anklopfen, also muss hier geprüft sein, dass nur Schlüssel durchkommen und keine Pfade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class LogoProviderTest {

    private val context: Application get() = ApplicationProvider.getApplicationContext()

    private fun provider(): LogoProvider =
        Robolectric.buildContentProvider(LogoProvider::class.java).create(LogoProvider.AUTHORITY).get()

    private fun uri(segment: String) = Uri.parse("content://${LogoProvider.AUTHORITY}/$segment")

    /** Ein Logo so ablegen, wie der LogoStore es täte. */
    private fun putLogo(key: String): File {
        val dir = File(context.filesDir, "logos").apply { mkdirs() }
        return File(dir, "$key.img").apply { writeBytes(byteArrayOf(0x89.toByte(), 'P'.code.toByte())) }
    }

    @Test
    fun ein_abgelegtes_logo_kommt_heraus() {
        putLogo("dab_wdr2")
        val fd = provider().openFile(uri("dab_wdr2"), "r")
        assertNotNull("Logo nicht ausgeliefert — die Medien-Oberfläche bliebe leer", fd)
        fd?.close()
    }

    @Test
    fun punkt_punkt_wird_abgewiesen() {
        assertNull(LogoProvider.keyOf(".."))
        assertNull(LogoProvider.keyOf("../.."))
        assertNull(LogoProvider.keyOf("dab_..wdr2"))
        assertNull(provider().openFile(uri(".."), "r"))
    }

    @Test
    fun versteckte_namen_und_pfade_kommen_nicht_durch() {
        assertNull("führender Punkt", LogoProvider.keyOf(".index"))
        assertNull("Pfadtrenner", LogoProvider.keyOf("a/b"))
        assertNull("Pfadtrenner rückwärts", LogoProvider.keyOf("a\\b"))
        assertNull("Großbuchstaben gibt es in keinem Schlüssel", LogoProvider.keyOf("DAB_WDR2"))
        assertNull("leer", LogoProvider.keyOf(""))
        assertNull("nichts", LogoProvider.keyOf(null))
        assertNull("absurd lang", LogoProvider.keyOf("a".repeat(121)))
    }

    @Test
    fun ein_echter_schluessel_bleibt_unveraendert() {
        assertEquals("dab_wdr2", LogoProvider.keyOf("dab_wdr2"))
        assertEquals("ip_fluxfm-berlin", LogoProvider.keyOf("ip_fluxfm-berlin"))
    }

    @Test
    fun ein_unbekanntes_logo_ist_null_und_kein_fehler() {
        assertNull(provider().openFile(uri("dab_gibtsnicht"), "r"))
    }

    @Test
    fun geschrieben_wird_hier_nichts() {
        putLogo("dab_wdr2")
        val p = provider()
        assertNull("Schreibzugriff muss abgelehnt werden", p.openFile(uri("dab_wdr2"), "w"))
        assertNull(p.insert(uri("dab_wdr2"), null))
        assertNull(p.query(uri("dab_wdr2"), null, null, null, null))
        assertEquals(0, p.delete(uri("dab_wdr2"), null, null))
        assertEquals(0, p.update(uri("dab_wdr2"), null, null, null))
    }

    // ---- die URI, die im Auto das Bild liefert ------------------------------------------------

    private val wdr2 = Station(
        id = "dab.1", name = "WDR 2", band = Band.DAB, subtitle = "",
        logoInitials = "", logoStart = 0, logoEnd = 0,
    )

    @Test
    fun ohne_logo_gibt_es_keine_uri_und_damit_den_platzhalter_des_systems() {
        assertNull(
            "eine URI ins Leere ließe die Medien-Oberfläche auf ein Bild warten, das nie kommt",
            LogoProvider.uriFor(LogoStore(context), wdr2),
        )
    }

    @Test
    fun mit_logo_zeigt_die_uri_auf_diesen_provider_und_liefert_das_bild() {
        val store = LogoStore(context)
        putLogo(store.key(wdr2).replace(':', '_'))

        val uri = LogoProvider.uriFor(store, wdr2)
        assertNotNull(uri)
        assertEquals(LogoProvider.AUTHORITY, uri!!.authority)

        val fd = provider().openFile(uri, "r")
        assertNotNull("das Auto zeigt sonst den Platzhalter statt des Senderlogos", fd)
        fd?.close()
    }
}
