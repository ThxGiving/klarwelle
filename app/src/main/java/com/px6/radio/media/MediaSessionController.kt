package com.px6.radio.media

import android.content.Context
import android.graphics.Bitmap
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat

/**
 * The app's MediaSession: what is playing, published the standard Android way.
 *
 * Two things ride on it, and both are plain platform behaviour, not anything vendor-specific:
 *
 *  - **Media keys in.** The session's callback receives play/pause/stop/next/previous from wherever
 *    the platform routes them — a steering wheel, a Bluetooth headset, a launcher widget.
 *  - **Now-playing out.** Anything that reads the active session (a launcher widget, Android Auto, a
 *    navigation app's mini-player, and on Microntek/HCT head units the instrument cluster's media
 *    page) shows our station, subtitle and artwork.
 *
 * This used to be called "ClusterController" and sat behind a "show station in the cluster" switch,
 * as if the cluster were a feature of ours. It never was: the head unit mirrors the active session
 * by itself, the way it does for Bluetooth music, and the switch was literally `session.isActive`.
 * Turning it off also turned the media keys off. So the session is simply always active now, and
 * the class is named for what it is.
 */
class MediaSessionController(context: Context) {

    /**
     * Wer die Tasten bekommt. Die Session gehört dem Prozess und lebt länger als das ViewModel —
     * ein Browser-Dienst muss das Token schon in `onCreate` liefern können, lange bevor irgendein
     * Radio-Backend steht. Deshalb hängt sich das ViewModel nur ein und wieder aus.
     */
    private class Handlers(
        val onPlay: () -> Unit,
        val onStop: () -> Unit,
        val onNext: () -> Unit,
        val onPrev: () -> Unit,
        val onPlayMediaId: (String) -> Unit,
        val onPlaySearch: (String?) -> Unit,
    )

    @Volatile private var handlers: Handlers? = null

    private val session = MediaSessionCompat(context.applicationContext, "Klarwelle").apply {
        setCallback(object : MediaSessionCompat.Callback() {
            // Kommt eine Taste an, während niemand eingehängt ist (Radio beendet, Prozess frisch),
            // wird sie verworfen statt zu stürzen. Wer sie trotzdem bedient haben will, startet das
            // Radio vorher — siehe RadioApp.ensureRadio().
            override fun onPlay() = dispatch(Transport.PLAY)
            // Live radio has no pause — a hardware play/pause key maps its "pause" to stop, so it
            // behaves sensibly whatever the source sends.
            override fun onStop() = dispatch(Transport.STOP)
            override fun onPause() = dispatch(Transport.STOP)
            override fun onSkipToNext() = dispatch(Transport.NEXT)
            override fun onSkipToPrevious() = dispatch(Transport.PREV)

            /** Ein Sender aus der Medien-Oberfläche des Autos. */
            override fun onPlayFromMediaId(mediaId: String?, extras: android.os.Bundle?) {
                mediaId?.let { dispatchMediaId(it) }
            }

            /** Sprachbefehl („spiel WDR 2"). Leere Suche = weiter wie zuletzt. */
            override fun onPlayFromSearch(query: String?, extras: android.os.Bundle?) {
                dispatchSearch(query)
            }
        })
        isActive = true
    }

    /**
     * Eine Taste an das eingehängte Radio weiterreichen — oder verwerfen, wenn keins da ist. Eigene
     * Methode, damit genau diese Weiche prüfbar ist, ohne eine echte Session zu bedienen.
     */
    internal fun dispatch(key: Transport) {
        val h = handlers ?: return
        when (key) {
            Transport.PLAY -> h.onPlay()
            Transport.STOP -> h.onStop()
            Transport.NEXT -> h.onNext()
            Transport.PREV -> h.onPrev()
        }
    }

    /** Ein Sender aus der Medien-Oberfläche — dieselbe Weiche wie [dispatch]. */
    internal fun dispatchMediaId(mediaId: String) { handlers?.onPlayMediaId?.invoke(mediaId) }

    /** Ein Sprachbefehl. Ohne Suchtext heißt das „weiter wie zuletzt". */
    internal fun dispatchSearch(query: String?) { handlers?.onPlaySearch?.invoke(query) }

    /** Das ViewModel übernimmt die Tasten. */
    fun attach(
        onPlay: () -> Unit,
        onStop: () -> Unit,
        onNext: () -> Unit,
        onPrev: () -> Unit,
        onPlayMediaId: (String) -> Unit = {},
        onPlaySearch: (String?) -> Unit = {},
    ) {
        handlers = Handlers(onPlay, onStop, onNext, onPrev, onPlayMediaId, onPlaySearch)
    }

    /** Das ViewModel ist weg — Tasten laufen ins Leere, die Session bleibt. */
    fun detach() { handlers = null }

    /** True, solange ein Radio hinter der Session steht. */
    val attached: Boolean get() = handlers != null

    /** The session's token — the notification of [PlaybackService] mirrors this one session. */
    val token: MediaSessionCompat.Token get() = session.sessionToken

    /**
     * Die Metadaten als eigene Funktion, damit prüfbar ist, was wirklich darin steht — die Session
     * selbst gibt sie im Test nicht wieder her.
     */
    internal fun metadataOf(
        stationName: String,
        subtitle: String?,
        art: Bitmap? = null,
        mediaId: String? = null,
        artUri: android.net.Uri? = null,
    ): MediaMetadataCompat =
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, stationName)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, subtitle.orEmpty())
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, stationName)
                .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, subtitle.orEmpty())
                // Damit die Medien-Oberfläche den laufenden Sender in ihrer Liste markieren kann.
                .apply { if (mediaId != null) putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, mediaId) }
                .apply {
                    // Station logo (or the live DAB slideshow) as album art — so a launcher widget,
                    // Android Auto and a cluster media page show our artwork instead of the generic
                    // vinyl disc. All three art keys are set because different renderers read
                    // different ones.
                    if (art != null) {
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art)
                        putBitmap(MediaMetadataCompat.METADATA_KEY_ART, art)
                        putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, art)
                    }
                }
                .apply {
                    // AAOS 11 übergeht Bitmaps und zeigt **nur** Bilder per URI — ohne diese beiden
                    // Schlüssel steht in Medien-Oberfläche und Startbildschirm eine Note statt des
                    // Senderlogos. Die URI zeigt auf den LogoProvider und trägt die Prüfsumme des
                    // Bildes: neues Bild, neue URI, sonst lädt die Oberfläche nicht neu.
                    if (artUri != null) {
                        val uri = artUri.toString()
                        putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, uri)
                        putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, uri)
                    }
                }
                .build()

    fun update(
        stationName: String,
        subtitle: String?,
        playing: Boolean,
        art: Bitmap? = null,
        mediaId: String? = null,
        buffering: Boolean = false,
        artUri: android.net.Uri? = null,
    ) {
        session.setMetadata(metadataOf(stationName, subtitle, art, mediaId, artUri))
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(
                    // Live radio: playing vs STOPPED (not PAUSED) — the widget shows Play/Stop, no pause.
                    // BUFFERING, solange ein Sender noch einrastet: Die Medien-Oberfläche zeigt dann
                    // einen Wartezustand statt "spielt" für etwas, das noch stumm ist.
                    when {
                        buffering -> PlaybackStateCompat.STATE_BUFFERING
                        playing -> PlaybackStateCompat.STATE_PLAYING
                        else -> PlaybackStateCompat.STATE_STOPPED
                    },
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f,
                )
                .setActions(
                    // PAUSE/PLAY_PAUSE are advertised even though live radio cannot resume where it
                    // left off: the single play/pause key is what a steering wheel and a Bluetooth
                    // headset actually send, and without these bits the framework drops the press
                    // outright (verified — KEYCODE_MEDIA_PLAY_PAUSE did nothing while STOP worked).
                    // Both land on onStop(), so the effect is "silence now", which is what the user
                    // wants from that button.
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        // Medien-Oberfläche und Sprachbefehl.
                        PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
                        PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH
                )
                .build()
        )
    }

    /**
     * Es läuft nichts mehr, aber die Session bleibt bestehen: Sie gehört dem Prozess. Nur wenn der
     * Prozess selbst geht, wird sie freigegeben ([release]).
     */
    fun stopped() {
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_STOPPED, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_PAUSE)
                .build()
        )
    }

    /**
     * Etwas ist schiefgegangen und der Nutzer sieht nur die Medien-Oberfläche — dort gehört der
     * Grund hin, kurz und übersetzt („Kein DAB-Empfänger angeschlossen"), sonst wartet er vor einer
     * Liste, die nichts tut.
     */
    fun error(message: String) {
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(PlaybackStateCompat.STATE_ERROR, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, message)
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID)
                .build()
        )
    }

    fun release() {
        session.isActive = false
        session.release()
    }
}

/** Die vier Tasten, die von außen kommen können (Lenkrad, Bluetooth, Widget, Mediendienst). */
internal enum class Transport { PLAY, STOP, NEXT, PREV }
