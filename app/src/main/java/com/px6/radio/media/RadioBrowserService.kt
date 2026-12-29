package com.px6.radio.media

import android.os.Bundle
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat
import android.util.Log
import androidx.media.MediaBrowserServiceCompat
import com.px6.radio.R
import com.px6.radio.RadioApp
import com.px6.radio.model.RadioUiState
import com.px6.radio.model.Station
import com.px6.radio.vm.RadioViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Klarwelle in der Medien-Oberfläche des Autos.
 *
 * Auf Android Automotive gibt es keine App-Liste im Fahrbetrieb: Der Nutzer wählt eine Medienquelle,
 * und das System zeigt deren Baum selbst an — ablenkungsarm, auch während der Fahrt. Dieser Dienst
 * liefert diesen Baum. Gespielt wird weiter im [RadioViewModel]; hier wird nichts dupliziert.
 *
 * Zwei Dinge sind heikel und deshalb ausdrücklich geregelt:
 *
 *  - **Das Token kommt sofort.** Das System verbindet sich, bevor irgendein Tuner steht. Deshalb
 *    gehört die Session dem Prozess ([RadioApp.mediaSession]) und nicht dem ViewModel.
 *  - **Verbinden spielt nicht.** Das Auto bindet den Dienst auch nur, um die Liste zu zeigen. Das
 *    ViewModel wird deshalb ohne das sonst übliche Fortsetzen des letzten Senders erzeugt.
 */
class RadioBrowserService : MediaBrowserServiceCompat() {

    private var vm: RadioViewModel? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var notifyJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val app = application as? RadioApp ?: return
        // Erst das Token — ohne es verwirft der Client die Verbindung.
        sessionToken = app.mediaSession.token
        // Dann das Radio, aber still: Das bloße Anzeigen der Liste darf nichts abspielen.
        vm = runCatching { app.radioViewModel(autoplay = false) }
            .onFailure { Log.w(TAG, "ViewModel: ${it.message}") }
            .getOrNull()
        watchForChanges()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Wer darf den Baum sehen. Eigenes Paket und Systemdienste ja; alles andere nur mit dem Recht,
     * fremde Medien zu steuern. Ein `null` heißt für den Aufrufer schlicht „diese Quelle hat nichts
     * für dich" — kein Absturz, keine Fehlermeldung.
     */
    override fun onGetRoot(clientPackage: String, clientUid: Int, hints: Bundle?): BrowserRoot? {
        val own = clientPackage == packageName
        val system = clientUid == android.os.Process.SYSTEM_UID
        val allowed = own || system || packageManager.checkPermission(
            android.Manifest.permission.MEDIA_CONTENT_CONTROL, clientPackage,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!allowed) {
            Log.i(TAG, "Baum verweigert für $clientPackage")
            return null
        }
        return BrowserRoot(MediaIds.ROOT, null)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        val model = vm
        if (model == null) {
            result.sendResult(mutableListOf())
            return
        }
        val ready = model.state.value.settingsLoaded
        if (ready) {
            result.sendResult(children(parentId, model.state.value))
            return
        }
        // Noch am Hochfahren: antworten, sobald der gespeicherte Zustand da ist — aber nie auf den
        // DAB-Stick oder einen USB-Dialog warten. Nach ein paar Sekunden lieber leer antworten als
        // die Medien-Oberfläche hängen lassen.
        result.detach()
        scope.launch {
            val state = withTimeoutOrNull(WAIT_MS) { model.state.first { it.settingsLoaded } }
            result.sendResult(state?.let { children(parentId, it) } ?: mutableListOf())
        }
    }

    private fun children(parentId: String, state: RadioUiState): MutableList<MediaItem> =
        if (parentId == MediaIds.ROOT) {
            MediaTree.categories(state)
                .map { browsable(it.id, getString(it.titleRes), it.grid) }
                .toMutableList()
        } else {
            MediaTree.stations(parentId, state).map { item(it, state) }.toMutableList()
        }

    private fun browsable(id: String, title: String, grid: Boolean): MediaItem {
        val extras = Bundle().apply {
            // 1 = Liste, 2 = Raster. Favoriten als Raster, denn dort zählt das Logo, nicht der Name.
            putInt(CONTENT_STYLE_PLAYABLE_HINT, if (grid) 2 else 1)
            putInt(CONTENT_STYLE_BROWSABLE_HINT, 1)
        }
        val description = MediaDescriptionCompat.Builder()
            .setMediaId(id)
            .setTitle(title)
            .setExtras(extras)
            .build()
        return MediaItem(description, MediaItem.FLAG_BROWSABLE)
    }

    private fun item(station: Station, state: RadioUiState): MediaItem {
        val builder = MediaDescriptionCompat.Builder()
            .setMediaId(MediaIds.of(station))
            .setTitle(state.displayName(station))
        // Untertitel nur, wenn es wirklich einen gibt — nichts erfinden.
        station.subtitle.takeIf { it.isNotBlank() }?.let { builder.setSubtitle(it) }
        // Logo als URI, nicht als Bitmap: 40 Bitmaps in einer Liste sprengen den Binder.
        vm?.logoStore?.let { store ->
            runCatching { LogoProvider.uriFor(this, store, station) }.getOrNull()
                ?.let { builder.setIconUri(it) }
        }
        return MediaItem(builder.build(), MediaItem.FLAG_PLAYABLE)
    }

    /**
     * Ändert sich die Senderliste oder ein Favorit, muss die Medien-Oberfläche neu laden. Gebündelt:
     * Der Zustand meldet sich bei jeder DLS-Zeile, und ein Neuladen pro Liedtitel wäre absurd.
     */
    private fun watchForChanges() {
        val model = vm ?: return
        var last = ""
        scope.launch {
            model.state.collect { s ->
                val signature = s.stations.joinToString(",") { it.id + it.name } +
                    "|" + s.presets.joinToString(",") { "${it.index}:${it.stationId}" }
                if (signature == last) return@collect
                last = signature
                notifyJob?.cancel()
                notifyJob = scope.launch {
                    delay(BUNDLE_MS)
                    listOf(MediaIds.ROOT, MediaIds.FAVORITES, MediaIds.DAB, MediaIds.FM, MediaIds.IP)
                        .forEach { runCatching { notifyChildrenChanged(it) } }
                }
            }
        }
    }

    private companion object {
        const val TAG = "RadioBrowser"
        const val WAIT_MS = 4_000L
        const val BUNDLE_MS = 500L
        const val CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        const val CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    }
}
