package com.px6.radio.audio

import android.util.Log

/**
 * Der Audiofokus — wer gerade zu hören sein darf.
 *
 * Bis jetzt hat Klarwelle ihn nie angefordert: Eine Navi-Ansage oder ein Anruf lief ungebremst
 * gegen das Radio. Auf Android Automotive ist das Pflicht, auf einem Tablet war es immer schon
 * richtig.
 *
 * Der Knackpunkt sind die zwei ungleichen Tonwege:
 *
 *  - **DAB und Internet** sind für Android gewöhnliche Player. Das System senkt sie bei einer
 *    Ansage von selbst ab und ruft uns dabei gar nicht erst. Deshalb fordern wir für sie
 *    `willPauseWhenDucked = false` an und machen **nichts** selbst — sonst ducken zwei übereinander.
 *  - **UKW** läuft am Mixer vorbei (eigener Tuner, eigener Verstärkerweg). Android kann es nicht
 *    absenken und meldet es auch nicht. Also fordern wir dafür `willPauseWhenDucked = true` an;
 *    dann kommt `CAN_DUCK` oder `LOSS_TRANSIENT` bei uns an, und **beides** heißt für UKW: Ton aus,
 *    bei `GAIN` wieder an.
 *
 * Die Plattform steckt in [platform], damit die ganze Weiche ohne Android prüfbar ist.
 */
class FocusKeeper(
    /** Fokus anfordern; `duckable = false` heißt „wir senken selbst ab, bitte melden". */
    private val acquire: (selfDucking: Boolean) -> Boolean,
    private val release: () -> Unit,
    /** Endgültig verloren — anhalten, wie ein Druck auf Stopp. */
    private val onStop: () -> Unit,
    /** Kurz still (true) und wieder hörbar (false). Die Quelle bleibt stehen, es läuft live weiter. */
    private val onMute: (Boolean) -> Unit,
) {

    /** Ob die laufende Quelle sich selbst stummschalten muss (UKW) oder Android das erledigt. */
    private var selfDucking = false
    private var held = false
    private var mutedByLoss = false

    /**
     * Fokus für diese Quelle sicherstellen. Beim Wechsel UKW ↔ DAB/Internet wird die Anfrage mit
     * dem passenden Kennzeichen **erneuert**, ohne den alten Fokus vorher abzugeben — dazwischen
     * könnte sonst jemand anders zugreifen.
     *
     * @return true, wenn gespielt werden darf. Bei false bleibt es still: Ton erst nach Zusage.
     */
    fun hold(source: AudioSource?): Boolean {
        val needsSelfDucking = source == AudioSource.ANALOG
        if (held && needsSelfDucking == selfDucking) return true
        val granted = runCatching { acquire(needsSelfDucking) }
            .onFailure { Log.w(TAG, "Fokus: ${it.message}") }
            .getOrDefault(false)
        if (granted) {
            held = true
            selfDucking = needsSelfDucking
            if (mutedByLoss) { mutedByLoss = false; onMute(false) }
        }
        return granted
    }

    /** Wir spielen nicht mehr — Fokus zurückgeben, damit andere ihn bekommen. */
    fun abandon() {
        if (!held) return
        held = false
        mutedByLoss = false
        runCatching { release() }.onFailure { Log.w(TAG, "Fokus zurückgeben: ${it.message}") }
    }

    /** Die Meldung der Plattform, auf unsere zwei Tonwege übersetzt. */
    fun onFocusChange(change: Int) {
        when (change) {
            android.media.AudioManager.AUDIOFOCUS_LOSS -> {
                held = false
                mutedByLoss = false
                onStop()
            }
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                mutedByLoss = true
                onMute(true)
            }
            android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Kommt nur an, wenn wir selbst absenken müssen (UKW). Für DAB/Internet meldet das
                // System gar nichts und senkt selbst ab — dann wäre eigenes Absenken doppelt.
                if (selfDucking) {
                    mutedByLoss = true
                    onMute(true)
                }
            }
            android.media.AudioManager.AUDIOFOCUS_GAIN -> {
                held = true
                if (mutedByLoss) {
                    mutedByLoss = false
                    onMute(false)
                }
            }
        }
    }

    private companion object { const val TAG = "FocusKeeper" }
}
