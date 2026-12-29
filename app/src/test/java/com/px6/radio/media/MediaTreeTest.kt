package com.px6.radio.media

import com.px6.radio.model.Band
import com.px6.radio.model.PresetSlot
import com.px6.radio.model.RadioUiState
import com.px6.radio.model.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Der Senderbaum, den die Medien-Oberfläche des Autos zeigt. Reine Funktion über den Zustand, also
 * ohne Auto prüfbar — und das ist der Punkt: Im Fahrbetrieb ist dieser Baum die einzige Bedienung,
 * die der Nutzer noch hat.
 */
class MediaTreeTest {

    private fun station(id: String, name: String, band: Band) = Station(
        id = id, name = name, band = band, subtitle = "", logoInitials = "", logoStart = 0, logoEnd = 0,
    )

    private val dab1 = station("dab.1", "WDR 2", Band.DAB)
    private val dab2 = station("dab.2", "1LIVE", Band.DAB)
    private val fm = station("fm.100400", "Radio Bob", Band.FM)
    private val am = station("am.1413", "Mittelwelle", Band.AM)
    private val ip = station("ip.1", "FluxFM", Band.IP)

    private fun state(
        stations: List<Station> = listOf(dab1, dab2, fm, am, ip),
        presets: List<PresetSlot> = emptyList(),
    ) = RadioUiState(stations = stations, presets = presets)

    @Test
    fun jedes_band_wird_ein_reiter() {
        val ids = MediaTree.categories(state()).map { it.id }
        assertEquals(listOf(MediaIds.DAB, MediaIds.FM, MediaIds.IP), ids)
    }

    @Test
    fun leere_bereiche_kommen_gar_nicht_vor() {
        val ids = MediaTree.categories(state(stations = listOf(ip))).map { it.id }
        assertEquals("ein Reiter ohne Sender dahinter ist im Fahren ein Fehlgriff", listOf(MediaIds.IP), ids)
    }

    @Test
    fun favoriten_stehen_vorn_und_als_raster() {
        val s = state(presets = listOf(PresetSlot(1, "fm.100400"), PresetSlot(0, "dab.1")))
        val first = MediaTree.categories(s).first()
        assertEquals(MediaIds.FAVORITES, first.id)
        assertTrue("Favoriten gehören als Raster, dort zählt das Logo", first.grid)
    }

    @Test
    fun favoriten_folgen_der_reihenfolge_der_tasten_nicht_der_senderliste() {
        val s = state(presets = listOf(PresetSlot(2, "ip.1"), PresetSlot(0, "fm.100400"), PresetSlot(1, "dab.1")))
        assertEquals(listOf("fm.100400", "dab.1", "ip.1"), MediaTree.favorites(s).map { it.id })
    }

    @Test
    fun ein_leerer_senderplatz_und_eine_tote_id_werden_uebersprungen() {
        val s = state(presets = listOf(PresetSlot(0, null), PresetSlot(1, "dab.weg"), PresetSlot(2, "dab.1")))
        assertEquals(listOf("dab.1"), MediaTree.favorites(s).map { it.id })
    }

    @Test
    fun mittelwelle_laeuft_bei_ukw_mit_denn_es_ist_derselbe_tuner() {
        assertEquals(
            listOf("fm.100400", "am.1413"),
            MediaTree.stations(MediaIds.FM, state()).map { it.id },
        )
    }

    @Test
    fun ein_unbekannter_bereich_ist_leer_und_kein_fehler() {
        assertTrue(MediaTree.stations("cat/gibtsnicht", state()).isEmpty())
        assertTrue(MediaTree.stations("", state()).isEmpty())
    }

    @Test
    fun sender_ids_gehen_hin_und_zurueck() {
        assertEquals("station/dab.1", MediaIds.of(dab1))
        assertEquals("dab.1", MediaIds.stationId("station/dab.1"))
        assertEquals(null, MediaIds.stationId("cat/dab"))
        assertEquals(null, MediaIds.stationId("station/"))
        assertEquals(null, MediaIds.stationId("root"))
    }
}
