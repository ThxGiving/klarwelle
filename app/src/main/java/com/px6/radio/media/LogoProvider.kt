package com.px6.radio.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.px6.radio.logo.LogoStore
import com.px6.radio.model.Station

/**
 * Senderlogos für die Medien-Oberfläche des Autos.
 *
 * Eine Senderliste als `MediaItem`s trägt ihre Bilder entweder als Bitmap oder als URI. Bitmaps
 * sprengen bei 40 Sendern die Binder-Grenze — also URIs, und für URIs braucht es einen Provider.
 *
 * Er liefert **nur** Dateien aus dem Logo-Cache und nimmt dafür ausschließlich fertige Schlüssel an,
 * keine Pfade: Alles, was nicht aus Kleinbuchstaben, Ziffern, `_`, `-` und `.` besteht, wird
 * abgelehnt. Damit kann aus einer URI kein `../` werden. Nur lesen, nichts anderes.
 */
class LogoProvider : ContentProvider() {

    private val store: LogoStore by lazy { LogoStore(context!!.applicationContext) }

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") return null
        val key = uri.lastPathSegment?.takeIf { SAFE.matches(it) } ?: return null
        val file = store.fileFor(key.replace('_', ':')) ?: return null
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/*"

    // Kein Abfragen, kein Schreiben: Dieser Provider ist eine Dateiausgabe, keine Datenbank.
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

    companion object {
        const val AUTHORITY = "io.github.thxgiving.klarwelle.logos"
        private val SAFE = Regex("[a-z0-9_.-]{1,120}")

        /** Die URI zum Logo eines Senders, oder null, wenn keins im Cache liegt. */
        fun uriFor(context: Context, store: LogoStore, station: Station): Uri? {
            val key = store.key(station)
            if (store.fileFor(key) == null) return null
            return Uri.parse("content://$AUTHORITY/${key.replace(':', '_')}")
        }
    }
}
