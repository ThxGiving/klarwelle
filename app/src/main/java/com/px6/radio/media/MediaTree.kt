package com.px6.radio.media

import com.px6.radio.model.RadioUiState
import com.px6.radio.model.Station

/**
 * Der Senderbaum für die Medien-Oberfläche des Autos — als reine Funktion über den Zustand, damit
 * er ohne Auto und ohne Dienst prüfbar ist. [RadioBrowserService] macht daraus nur noch
 * `MediaItem`s.
 */
object MediaTree {

    /** Ein Bereich auf der obersten Ebene. Er wird dort zu einem Reiter. */
    data class Category(val id: String, val titleRes: Int, val grid: Boolean)

    /**
     * Höchstens vier Bereiche, leere kommen nicht vor: Ein Reiter, hinter dem nichts liegt, ist im
     * Fahren ein Fehlgriff.
     */
    fun categories(state: RadioUiState): List<Category> {
        val out = mutableListOf<Category>()
        if (favorites(state).isNotEmpty()) {
            // Favoriten als Raster — dort zählt das Logo, nicht der Name.
            out += Category(MediaIds.FAVORITES, com.px6.radio.R.string.media_tab_favorites, grid = true)
        }
        listOf(
            Category(MediaIds.DAB, com.px6.radio.R.string.media_tab_dab, grid = false),
            Category(MediaIds.FM, com.px6.radio.R.string.media_tab_fm, grid = false),
            Category(MediaIds.IP, com.px6.radio.R.string.media_tab_ip, grid = false),
        ).forEach { category ->
            val bands = MediaIds.bandsOf(category.id) ?: return@forEach
            if (state.stations.any { it.band in bands }) out += category
        }
        return out
    }

    /** Die belegten Senderplätze, in der Reihenfolge der Tasten. */
    fun favorites(state: RadioUiState): List<Station> =
        state.presets.sortedBy { it.index }.mapNotNull { slot ->
            slot.stationId?.let { id -> state.stations.firstOrNull { it.id == id } }
        }

    /** Die Sender eines Bereichs. Unbekannter Bereich: leer, nie ein Fehler. */
    fun stations(parentId: String, state: RadioUiState): List<Station> = when (parentId) {
        MediaIds.FAVORITES -> favorites(state)
        else -> MediaIds.bandsOf(parentId)
            ?.let { bands -> state.stations.filter { it.band in bands } }
            ?: emptyList()
    }
}
