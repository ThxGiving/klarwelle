package com.px6.radio.audio

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Die Fokus-Weiche ohne Android. Entscheidend sind die zwei ungleichen Tonwege: DAB und Internet
 * senkt das System selbst ab (und meldet nichts), UKW muss Klarwelle selbst stumm schalten.
 */
class FocusKeeperTest {

    private val asked = mutableListOf<Boolean>()      // je Anfrage: müssen wir selbst stumm schalten?
    private var released = 0
    private var stops = 0
    private val mutes = mutableListOf<Boolean>()
    private var grant = true

    private fun keeper() = FocusKeeper(
        acquire = { selfDucking -> asked += selfDucking; grant },
        release = { released++ },
        onStop = { stops++ },
        onMute = { mutes += it },
    )

    @Test
    fun ohne_zusage_bleibt_es_still() {
        grant = false
        assertFalse(keeper().hold(AudioSource.DAB))
    }

    @Test
    fun der_fokus_wird_nur_einmal_geholt_solange_die_quelle_gleich_bleibt() {
        val k = keeper()
        k.hold(AudioSource.DAB)
        k.hold(AudioSource.DAB)
        k.hold(AudioSource.IP)          // beide lässt Android selbst absenken
        assertEquals(listOf(false), asked)
    }

    @Test
    fun beim_wechsel_auf_ukw_wird_die_anfrage_erneuert_statt_zurueckgegeben() {
        val k = keeper()
        k.hold(AudioSource.DAB)
        k.hold(AudioSource.ANALOG)
        assertEquals("UKW braucht die Meldung, DAB nicht", listOf(false, true), asked)
        assertEquals("zwischendurch zurückgeben hieße: jemand anders greift zu", 0, released)
    }

    @Test
    fun eine_kurze_ansage_schaltet_still_und_danach_wieder_laut() {
        val k = keeper()
        k.hold(AudioSource.DAB)
        k.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        k.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf(true, false), mutes)
        assertEquals("nichts gestoppt — es läuft live weiter", 0, stops)
    }

    @Test
    fun bei_dab_senkt_das_system_selbst_ab_wir_ruehren_nichts_an() {
        val k = keeper()
        k.hold(AudioSource.DAB)
        k.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertTrue("doppeltes Absenken: einmal das System, einmal wir", mutes.isEmpty())
    }

    @Test
    fun bei_ukw_schalten_wir_selbst_stumm_denn_android_kann_es_nicht() {
        val k = keeper()
        k.hold(AudioSource.ANALOG)
        k.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        k.onFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf(true, false), mutes)
    }

    @Test
    fun endgueltiger_verlust_haelt_an() {
        val k = keeper()
        k.hold(AudioSource.DAB)
        k.onFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, stops)
        // Und danach muss der Fokus neu geholt werden, nicht stillschweigend als gehalten gelten.
        k.hold(AudioSource.DAB)
        assertEquals(listOf(false, false), asked)
    }

    @Test
    fun wer_wieder_anfaengt_waehrend_er_stumm_ist_wird_auch_wieder_hoerbar() {
        val k = keeper()
        k.hold(AudioSource.DAB)
        k.onFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        k.hold(AudioSource.ANALOG)      // Nutzer wechselt während der Ansage das Band
        assertEquals(listOf(true, false), mutes)
    }

    @Test
    fun zurueckgeben_passiert_nur_wenn_wirklich_etwas_gehalten_wird() {
        val k = keeper()
        k.abandon()
        assertEquals(0, released)
        k.hold(AudioSource.DAB)
        k.abandon()
        k.abandon()
        assertEquals(1, released)
    }
}
