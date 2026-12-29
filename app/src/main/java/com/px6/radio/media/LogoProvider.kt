package com.px6.radio.media

import android.content.ContentProvider
import android.content.ContentValues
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
     * Eine Art von URI, und keine Pfade: `/<schlüssel>` — ein Senderlogo aus dem Cache. Mehr liefert
     * dieser Provider nicht; das laufende Slideshow-Bild bleibt Sache von Klarwelles eigener
     * Oberfläche (so entschieden), das Auto zeigt immer das Logo.
     */
    private fun resolve(uri: Uri): File? {
        if (context == null) return null
        val segments = uri.pathSegments
        if (segments.size != 1) return null
        val key = keyOf(segments[0]) ?: return null
        return store.fileFor(key.replace('_', ':'))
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
        fun uriFor(store: LogoStore, station: Station): Uri? {
            val key = store.key(station)
            if (store.fileFor(key) == null) return null
            return Uri.parse("content://$AUTHORITY/${key.replace(':', '_')}")
        }
    }
}
