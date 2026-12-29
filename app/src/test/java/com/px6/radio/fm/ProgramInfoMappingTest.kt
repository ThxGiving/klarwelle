package com.px6.radio.fm

import android.hardware.radio.ProgramSelector
import android.hardware.radio.RadioManager
import android.hardware.radio.RadioMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Was der Android-Tuner meldet, wird hier zu unserem FmState. Geprüft ohne Gerät gegen die
 * Stub-Klassen (`radio-stubs`), und zwar genau die Stellen, an denen der Vertrag mit der
 * System-Seite Fallen hat: der PI ist ein Identifier und kein Metadatum, und wenn er fehlt, ist er
 * `null` und nicht `0`.
 */
class ProgramInfoMappingTest {

    private fun id(type: Int, value: Long) = ProgramSelector.Identifier(type, value)
    private fun freq(khz: Int) = id(ProgramSelector.IDENTIFIER_TYPE_AMFM_FREQUENCY, khz.toLong())
    private fun pi(code: Int) = id(ProgramSelector.IDENTIFIER_TYPE_RDS_PI, code.toLong())

    private fun info(
        primary: ProgramSelector.Identifier = freq(100_400),
        secondary: Array<ProgramSelector.Identifier> = emptyArray(),
        logicallyTunedTo: ProgramSelector.Identifier? = null,
        physicallyTunedTo: ProgramSelector.Identifier? = null,
        stereo: Boolean = true,
        ta: Boolean = false,
        signal: Int = 70,
        metadata: RadioMetadata? = null,
    ) = RadioManager.ProgramInfo(
        ProgramSelector(primary, secondary), logicallyTunedTo, physicallyTunedTo,
        stereo, ta, signal, metadata,
    )

    private fun meta(ps: String? = null, rt: String? = null, pty: Int? = null) = RadioMetadata().apply {
        ps?.let { put(RadioMetadata.METADATA_KEY_RDS_PS, it) }
        rt?.let { put(RadioMetadata.METADATA_KEY_RDS_RT, it) }
        pty?.let { put(RadioMetadata.METADATA_KEY_RDS_PTY, it) }
    }

    @Test
    fun die_wirklich_eingestellte_frequenz_schlaegt_die_gewuenschte() {
        val s = ProgramInfoMapping.fmStateFrom(
            info(primary = freq(100_400), physicallyTunedTo = freq(100_500)), FmState(),
        )
        assertEquals("physicallyTunedTo ist, was der Tuner wirklich tut", 100_500, s.freqKhz)
    }

    @Test
    fun ohne_physische_frequenz_zaehlt_der_selector() {
        assertEquals(100_400, ProgramInfoMapping.fmStateFrom(info(), FmState()).freqKhz)
    }

    @Test
    fun ein_fremder_identifier_gilt_nicht_als_frequenz() {
        val s = ProgramInfoMapping.fmStateFrom(info(primary = pi(0xD3C2)), FmState(freqKhz = 98_800))
        assertEquals("sonst stünde ein PI-Wert als Frequenz in der Anzeige", 98_800, s.freqKhz)
    }

    @Test
    fun der_pi_kommt_aus_logicallyTunedTo() {
        val s = ProgramInfoMapping.fmStateFrom(info(logicallyTunedTo = pi(0xD3C2)), FmState())
        assertEquals(0xD3C2, s.pi)
    }

    @Test
    fun sonst_aus_den_sekundaeren_identifiern() {
        val s = ProgramInfoMapping.fmStateFrom(
            info(primary = freq(100_400), secondary = arrayOf(pi(0x1234))), FmState(),
        )
        assertEquals("ohne diesen Weg fiele das Service-Following still aus", 0x1234, s.pi)
    }

    @Test
    fun ohne_pi_bleibt_er_null_und_wird_nicht_null_komma_null() {
        val s = ProgramInfoMapping.fmStateFrom(info(), FmState())
        assertNull("eine 0 wäre ein gültiger Abgleichwert und träfe irgendwann einen fremden Sender", s.pi)
    }

    @Test
    fun der_pi_steht_nicht_in_den_metadaten_und_wird_dort_auch_nicht_gesucht() {
        // HAL 2.0 kennt keinen Metadatenschlüssel für den PI. Selbst wenn dort etwas stünde:
        // maßgeblich sind die Identifier.
        val s = ProgramInfoMapping.fmStateFrom(info(metadata = meta(ps = "WDR 2")), FmState())
        assertNull(s.pi)
        assertEquals("WDR 2", s.ps)
    }

    @Test
    fun rds_texte_und_programmart_kommen_aus_den_metadaten() {
        val s = ProgramInfoMapping.fmStateFrom(
            info(metadata = meta(ps = "  WDR 2 ", rt = "Element of Crime", pty = 10)), FmState(),
        )
        assertEquals("WDR 2", s.ps)
        assertEquals("Element of Crime", s.rt)
        assertEquals(10, s.pty)
    }

    @Test
    fun bei_neuer_frequenz_werden_die_alten_rds_daten_verworfen() {
        val old = FmState(freqKhz = 100_400, ps = "WDR 2", rt = "irgendwas", pi = 0xD3C2, pty = 10)
        val s = ProgramInfoMapping.fmStateFrom(info(primary = freq(98_800)), old)
        assertEquals(98_800, s.freqKhz)
        assertNull("sonst klebt der alte Name an der neuen Frequenz", s.ps)
        assertNull(s.rt)
        assertNull(s.pi)
        assertEquals(0, s.pty)
    }

    @Test
    fun auf_derselben_frequenz_bleiben_bekannte_daten_stehen() {
        val old = FmState(freqKhz = 100_400, ps = "WDR 2", pi = 0xD3C2)
        val s = ProgramInfoMapping.fmStateFrom(info(primary = freq(100_400)), old)
        assertEquals("WDR 2", s.ps)
        assertEquals(0xD3C2, s.pi)
    }

    @Test
    fun stereo_feldstaerke_und_verkehrsdurchsage_kommen_direkt() {
        val s = ProgramInfoMapping.fmStateFrom(info(stereo = false, ta = true, signal = 42), FmState())
        assertEquals(false, s.stereo)
        assertEquals(true, s.ta)
        assertEquals(42, s.signal)
        assertTrue("eine Meldung heißt: der Tuner steht wieder", !s.seeking)
    }
}
