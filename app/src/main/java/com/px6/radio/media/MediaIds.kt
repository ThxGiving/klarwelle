package com.px6.radio.media

import com.px6.radio.model.Band
import com.px6.radio.model.Station

/**
 * Die IDs, unter denen die Medien-Oberfläche des Autos unsere Sender kennt. Eigene Datei, weil
 * Browser-Dienst, Session und Tests sich auf dieselbe Schreibweise verlassen müssen — ein Tippfehler
 * hier ist ein Sender, der sich nicht abspielen lässt.
 */
object MediaIds {
    const val ROOT = "root"
    const val FAVORITES = "cat/favorites"
    const val DAB = "cat/dab"
    const val FM = "cat/fm"
    const val IP = "cat/ip"

    private const val STATION = "station/"

    fun of(station: Station): String = STATION + station.id

    /** Die Sender-ID aus einer Medien-ID, oder null, wenn es keine Sender-ID ist. */
    fun stationId(mediaId: String): String? =
        if (mediaId.startsWith(STATION)) mediaId.removePrefix(STATION).takeIf { it.isNotBlank() } else null

    /** Welches Band hinter einem Bereich steckt. AM läuft bei UKW mit, es ist derselbe Tuner. */
    fun bandsOf(category: String): Set<Band>? = when (category) {
        DAB -> setOf(Band.DAB)
        FM -> setOf(Band.FM, Band.AM)
        IP -> setOf(Band.IP)
        else -> null
    }
}
