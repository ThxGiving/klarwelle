package com.px6.radio.fm

import android.hardware.radio.RadioTuner
import android.util.Log

/**
 * Der Tonschalter für UKW.
 *
 * `RadioTuner.setMute()` hilft nicht: Android 11 reicht es bei HAL 2.x nicht an den Tuner weiter.
 * Das UKW-Signal läuft ohnehin am Mixer vorbei (eigener Verstärkerweg), also schaltet es ein
 * Herstellerparameter an der offenen Tuner-Sitzung — so im Vertrag mit der System-Seite
 * festgelegt (`docs/android-automotive-anbindung.md`, B4).
 *
 * Bewusst eine eigene kleine Klasse: Stellt sich am Gerät heraus, dass Android den Ton doch selbst
 * führen kann, ändert sich nur diese eine Datei.
 */
class AnalogAudio(private val tuner: RadioTuner) {

    /** Ob der Schlüssel überhaupt unterstützt wird — ohne `OK` gilt UKW-Ton als nicht verfügbar. */
    var supported: Boolean = true
        private set

    fun on() = set(ON)
    fun off() = set(OFF)

    /** Was der Tuner selbst sagt; `null`, wenn er dazu nichts meldet. */
    fun isOn(): Boolean? = runCatching {
        tuner.getParameters(listOf(KEY))[KEY]?.let { it == ON }
    }.getOrNull()

    private fun set(value: String) {
        val answer = runCatching { tuner.setParameters(mapOf(KEY to value)) }
            .onFailure { Log.w(TAG, "$KEY=$value: ${it.message}") }
            .getOrNull()
        val ok = answer?.get(KEY) == OK
        if (!ok) {
            // Fehlt der Schlüssel in der Antwort, kann dieses Image den Ton nicht schalten. Einmal
            // merken statt bei jedem Bandwechsel erneut zu versuchen und zu protokollieren.
            if (supported) Log.w(TAG, "Tonschaltung nicht unterstützt (Antwort: ${answer?.get(KEY)})")
            supported = false
        }
    }

    private companion object {
        const val TAG = "AnalogAudio"

        /** Vertrag mit dem Image: Schlüssel, Werte und die Antwort `OK`. */
        const val KEY = "com.openhct.audio"
        const val ON = "on"
        const val OFF = "off"
        const val OK = "OK"
    }
}
