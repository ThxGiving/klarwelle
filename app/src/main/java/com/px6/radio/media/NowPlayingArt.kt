package com.px6.radio.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import java.io.File
import java.util.zip.CRC32

/**
 * Das Bild der laufenden Wiedergabe als Datei hinter einer URI.
 *
 * AAOS 11 übergeht die Bitmaps in den Metadaten und zeigt **nur** Bilder, die als URI
 * dastehen — sonst steht in Medien-Oberfläche und Startbildschirm eine Note. Das Senderlogo liegt
 * zwar ohnehin im Logo-Cache, das laufende Slideshow-Bild eines DAB-Senders dagegen nicht: Es
 * kommt als Bytes herein und wechselt im Minutentakt. Also wird genau das Bild, das wir gerade
 * zeigen, hier abgelegt und über den [LogoProvider] ausgeliefert.
 *
 * Der Name ist eine **Prüfsumme des Bildes**. Damit stimmt die Zusage „neues Bild = neue URI", auf
 * die sich die Oberfläche verlässt (bei gleicher URI lädt sie nicht neu) — und sie gilt auch über
 * einen Neustart hinweg, anders als bei einem bloßen Zähler.
 */
object NowPlayingArt {

    private const val TAG = "NowPlayingArt"
    private const val DIR = "media-art"
    private const val MAX_PX = 512

    /** Der Pfadabschnitt, unter dem der Provider diese Bilder ausliefert. */
    const val PATH = "art"

    /**
     * Das aktuelle Bild ablegen und seine URI zurückgeben; `null` räumt auf und liefert `null`.
     * Gehört auf einen Hintergrund-Thread: Hier wird ein PNG geschrieben.
     */
    fun put(context: Context, art: Bitmap?): Uri? {
        if (art == null) {
            clear(context)
            return null
        }
        return runCatching {
            val bytes = encode(art)
            val token = checksum(bytes)
            val dir = File(context.filesDir, DIR).apply { mkdirs() }
            val file = File(dir, "$token.img")
            // Dasselbe Bild wie eben: nichts schreiben, dieselbe URI. Genau das will die Oberfläche.
            if (!file.isFile) {
                file.writeBytes(bytes)
                // Nur das aktuelle Bild bleibt liegen — der Cache soll nicht mit jedem
                // Slideshow-Wechsel wachsen.
                dir.listFiles()?.forEach { if (it.name != file.name) it.delete() }
            }
            Uri.parse("content://${LogoProvider.AUTHORITY}/$PATH/$token")
        }.onFailure { Log.w(TAG, "ablegen: ${it.message}") }.getOrNull()
    }

    /** Die Datei zu einer Prüfsumme, falls es sie (noch) gibt — für den [LogoProvider]. */
    fun file(context: Context, token: String): File? =
        File(File(context.filesDir, DIR), "$token.img").takeIf { it.isFile }

    private fun clear(context: Context) {
        runCatching { File(context.filesDir, DIR).listFiles()?.forEach { it.delete() } }
    }

    private fun encode(art: Bitmap): ByteArray {
        // Ein Senderlogo kann 600x600 sein, angezeigt wird es klein. Kleiner heißt auch: schneller
        // über den Binder zur fremden App.
        val side = maxOf(art.width, art.height).coerceAtLeast(1)
        val scaled = if (side <= MAX_PX) art else Bitmap.createScaledBitmap(
            art, art.width * MAX_PX / side, art.height * MAX_PX / side, true,
        )
        return java.io.ByteArrayOutputStream().also { out ->
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()
    }

    private fun checksum(bytes: ByteArray): String =
        CRC32().apply { update(bytes) }.value.toString(16) + "-" + bytes.size
}
