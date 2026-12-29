package com.px6.radio.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.px6.radio.logo.LogoStore
import com.px6.radio.model.Station
import java.io.File

/**
 * Senderlogos für die Medien-Oberfläche des Autos.
 *
 * Eine Senderliste als `MediaItem`s trägt ihre Bilder entweder als Bitmap oder als URI. Bitmaps
 * sprengen bei 40 Sendern die Binder-Grenze — also URIs, und für URIs braucht es einen Provider.
 *
 * Er ist nach außen offen (`exported="true"`), weil die Medien-App des Autos die Logo-URI selbst
 * öffnet: Ein eigener Prozess, ein fremdes UID, und eine Leseerlaubnis pro URI gibt ihr niemand —
 * mit `exported="false"` stürzte sie mit einer `SecurityException` ab. Preisgegeben werden dabei
 * Senderlogos, also genau die Bilder, die ohnehin öffentlich gesendet werden.
 *
 * Offen heißt aber auch: Jede App darf hier anklopfen. Deshalb liefert er **nur** Dateien aus dem
 * Logo-Cache und nimmt ausschließlich fertige Schlüssel an, keine Pfade — siehe [keyOf]. Nur lesen,
 * nichts anderes.
 */
class LogoProvider : ContentProvider() {

    private val store: LogoStore by lazy { LogoStore(context!!.applicationContext) }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") return null
        val file = resolve(uri) ?: return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /**
     * Zwei Arten von URI, beide ohne Pfade:
     *  - `/<schlüssel>` — ein Senderlogo aus dem Cache,
     *  - `/art/<prüfsumme>` — das Bild der laufenden Wiedergabe (bei DAB die Slideshow).
     */
    private fun resolve(uri: Uri): File? {
        val ctx = context ?: return null
        val segments = uri.pathSegments
        return when {
            segments.size == 2 && segments[0] == NowPlayingArt.PATH ->
                keyOf(segments[1])?.let { NowPlayingArt.file(ctx, it) }
            segments.size == 1 ->
                keyOf(segments[0])?.let { store.fileFor(it.replace('_', ':')) }
            else -> null
        }
    }

    override fun getType(uri: Uri): String = "image/*"

    // Kein Abfragen, kein Schreiben: Dieser Provider ist eine Dateiausgabe, keine Datenbank.
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

    companion object {
        const val AUTHORITY = "io.github.thxgiving.klarwelle.logos"

        /** Kleinbuchstaben, Ziffern, `_`, `-`, `.` — kein Pfadtrenner, keine Großbuchstaben. */
        private val SAFE = Regex("[a-z0-9_.\\-]{1,120}")

        /**
         * Der Schlüssel aus einer URI, oder null, wenn er keiner ist.
         *
         * Ein Name wie `..` wird abgewiesen, obwohl er auf diesem Weg gar nicht aus dem
         * Logo-Verzeichnis herausführen könnte (es kommt immer `.img` dahinter und nie ein `/`
         * hinein). Verlassen wollen wir uns darauf nicht: Wer einen Dateinamen aus einer fremden
         * Eingabe baut, prüft ihn, und nicht die Kette dahinter.
         */
        internal fun keyOf(segment: String?): String? {
            val s = segment ?: return null
            if (!SAFE.matches(s)) return null          // leer, zu lang oder fremde Zeichen
            if (s.startsWith(".") || s.contains("..")) return null
            return s
        }

        /** Die URI zum Logo eines Senders, oder null, wenn keins im Cache liegt. */
        fun uriFor(context: Context, store: LogoStore, station: Station): Uri? {
            val key = store.key(station)
            if (store.fileFor(key) == null) return null
            return Uri.parse("content://$AUTHORITY/${key.replace(':', '_')}")
        }
    }
}
