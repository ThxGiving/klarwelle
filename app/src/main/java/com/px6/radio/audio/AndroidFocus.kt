package com.px6.radio.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat

/**
 * Die Plattformseite von [FocusKeeper]: baut die Fokus-Anfrage und reicht die Meldungen weiter.
 * Getrennt, damit die Weiche selbst ohne Android prüfbar bleibt.
 */
object AndroidFocus {

    /**
     * @param selfDucking true für UKW: Wir wollen `CAN_DUCK` gemeldet bekommen, weil Android diesen
     *   Tonweg nicht kennt und ihn nicht absenken kann. Für DAB/Internet false — dann senkt das
     *   System selbst ab und ruft uns nicht.
     */
    fun keeper(context: Context, onStop: () -> Unit, onMute: (Boolean) -> Unit): FocusKeeper {
        val manager = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var request: AudioFocusRequestCompat? = null
        lateinit var keeper: FocusKeeper
        val listener = AudioManager.OnAudioFocusChangeListener { change -> keeper.onFocusChange(change) }
        keeper = FocusKeeper(
            acquire = { selfDucking ->
                if (manager == null) true else {        // kein AudioManager: nicht am Ton hindern
                    val next = AudioFocusRequestCompat
                        .Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(
                            AudioAttributesCompat.Builder()
                                .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                                .setContentType(AudioAttributesCompat.CONTENT_TYPE_MUSIC)
                                .build()
                        )
                        .setWillPauseWhenDucked(selfDucking)
                        .setOnAudioFocusChangeListener(listener)
                        .build()
                    val result = AudioManagerCompat.requestAudioFocus(manager, next)
                    if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                        // Erst nach der Zusage merken; eine abgelehnte Anfrage darf die alte,
                        // gültige nicht verdrängen.
                        request = next
                        true
                    } else false
                }
            },
            release = {
                val held = request
                if (manager != null && held != null) AudioManagerCompat.abandonAudioFocusRequest(manager, held)
                request = null
            },
            onStop = onStop,
            onMute = onMute,
        )
        return keeper
    }

    /** Nur zur Dokumentation des Vertrags; die Attribute oben müssen dazu passen. */
    internal val MEDIA_ATTRIBUTES: AudioAttributes
        get() = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
}
