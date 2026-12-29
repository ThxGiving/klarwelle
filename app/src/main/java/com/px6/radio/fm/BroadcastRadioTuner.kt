package com.px6.radio.fm

import android.content.Context
import android.hardware.radio.ProgramList
import android.hardware.radio.ProgramSelector
import android.hardware.radio.RadioManager
import android.hardware.radio.RadioMetadata
import android.hardware.radio.RadioTuner
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * UKW über Android statt über die HCT-Steuerung — der Weg auf unserem eigenen Automotive-Image, wo
 * es keinen `android.microntek.CarManager` gibt.
 *
 * Er liefert denselben [FmState] wie [CarManagerTuner], damit ViewModel, AudioRouter und das
 * Service-Following nichts davon merken. Die Unterschiede stecken in zwei Punkten:
 *
 *  - **Ton.** Die Sitzung mit `withAudio = true` erzeugt nur eine Sitzung, keinen Ton: Das
 *    UKW-Signal läuft an Androids Mixer vorbei. Geschaltet wird über den Herstellerparameter
 *    `com.openhct.audio` (siehe [AnalogAudio]).
 *  - **PI.** Er kommt als Identifier, nicht als Metadatum — siehe [ProgramInfoMapping].
 *
 * Gebaut wird dieser Tuner nur, wenn [AnalogTuners.pick] ihn auswählt; auf einem HCT-Originalsystem
 * und auf einem gewöhnlichen Tablet kommt er nie zum Zug.
 */
class BroadcastRadioTuner private constructor(
    private val manager: RadioManager,
    private val moduleId: Int,
    private val onScanHit: (Int) -> Unit,
    private val onScanEnd: () -> Unit,
) : AnalogTuner {

    override val tunerName: String get() = "Broadcast Radio"

    private val _state = MutableStateFlow(FmState())
    override val state: StateFlow<FmState> = _state.asStateFlow()

    private val thread = HandlerThread("broadcast-radio").apply { start() }
    private val handler = Handler(thread.looper)

    private var tuner: RadioTuner? = null
    private var programList: ProgramList? = null
    private var audio: AnalogAudio? = null

    private val callback = object : RadioTuner.Callback() {
        override fun onProgramInfoChanged(info: RadioManager.ProgramInfo?) {
            if (info == null) return
            _state.update { ProgramInfoMapping.fmStateFrom(info, it) }
        }

        override fun onMetadataChanged(metadata: RadioMetadata?) {
            // Die Metadaten kommen ohnehin mit jedem ProgramInfo; hier nur, wenn sie allein kommen.
            if (metadata == null) return
            _state.update {
                it.copy(
                    ps = metadata.getString(RadioMetadata.METADATA_KEY_RDS_PS)?.trim()?.takeIf { s -> s.isNotEmpty() } ?: it.ps,
                    rt = metadata.getString(RadioMetadata.METADATA_KEY_RDS_RT)?.trim()?.takeIf { s -> s.isNotEmpty() } ?: it.rt,
                    pty = metadata.getInt(RadioMetadata.METADATA_KEY_RDS_PTY).takeIf { p -> p != 0 } ?: it.pty,
                )
            }
        }

        override fun onTrafficAnnouncement(active: Boolean) {
            _state.update { it.copy(ta = active) }
        }

        // Ehrlich bleiben, statt den Suchlauf ewig drehen zu lassen.
        override fun onTuneFailed(result: Int, selector: ProgramSelector?) {
            Log.w(TAG, "tune fehlgeschlagen: $result")
            _state.update { it.copy(seeking = false) }
        }

        override fun onError(status: Int) {
            Log.w(TAG, "Tuner-Fehler: $status")
            _state.update { it.copy(seeking = false) }
        }

        override fun onControlChanged(control: Boolean) {
            // Eine andere App hat die Sitzung übernommen: Wir steuern nichts mehr und sagen das auch.
            if (!control) _state.update { it.copy(seeking = false) }
        }
    }

    /** Ob überhaupt eine Sitzung zustande kam. */
    override val available: Boolean
        get() = tuner != null

    private fun open(context: Context): Boolean {
        // withAudio MUSS true sein: Bei HAL 2.x wirft false eine Ausnahme. Ton macht das trotzdem
        // keinen — dafür ist AnalogAudio da.
        tuner = runCatching {
            manager.openTuner(moduleId, null, true, callback, handler)
        }.onFailure { Log.w(TAG, "openTuner: ${it.message}") }.getOrNull()
        audio = tuner?.let { AnalogAudio(it) }
        if (tuner == null) return false
        _state.update { it.copy(available = true) }
        return true
    }

    override fun tune(khz: Int) {
        // Band aus der Frequenz; die Einheit ist kHz. Die Frequenz sofort optimistisch setzen, wie
        // beim CarManager — die Anzeige soll nicht auf den Rückweg warten.
        _state.update { it.copy(freqKhz = khz, ps = null, rt = null, pi = null, pty = 0, seeking = false) }
        run { ProgramSelector.createAmFmSelector(RadioManager.BAND_INVALID, khz) }
            .let { selector -> runCatching { tuner?.tune(selector) }.onFailure { Log.w(TAG, "tune: ${it.message}") } }
    }

    override fun tuneUp() = step(RadioTuner.DIRECTION_UP)
    override fun tuneDown() = step(RadioTuner.DIRECTION_DOWN)

    private fun step(direction: Int) {
        runCatching { tuner?.step(direction, false) }.onFailure { Log.w(TAG, "step: ${it.message}") }
    }

    override fun seekUp() = scan(RadioTuner.DIRECTION_UP)
    override fun seekDown() = scan(RadioTuner.DIRECTION_DOWN)

    private fun scan(direction: Int) {
        _state.update { it.copy(seeking = true) }
        runCatching { tuner?.scan(direction, false) }
            .onFailure { Log.w(TAG, "scan: ${it.message}"); _state.update { s -> s.copy(seeking = false) } }
    }

    /**
     * Suchlauf über das ganze Band. `startBackgroundScan()` wird bewusst **nicht** benutzt: Es sucht
     * bei HAL 2.x nichts und meldet sofort „fertig".
     */
    override fun autoScan() {
        cancelAutoScan()
        _state.update { it.copy(seeking = true) }
        runCatching {
            programList = tuner?.getDynamicProgramList(null)?.also { list ->
                list.registerListCallback(object : ProgramList.ListCallback() {
                    override fun onItemChanged(id: ProgramSelector.Identifier?) {
                        val khz = id?.takeIf { it.type == ProgramSelector.IDENTIFIER_TYPE_AMFM_FREQUENCY }
                            ?.value?.toInt() ?: return
                        onScanHit(khz)
                    }
                })
                list.addOnCompleteListener {
                    _state.update { s -> s.copy(seeking = false) }
                    onScanEnd()
                }
            }
        }.onFailure {
            Log.w(TAG, "autoScan: ${it.message}")
            _state.update { s -> s.copy(seeking = false) }
            onScanEnd()
        }
    }

    override fun cancelAutoScan() {
        runCatching { programList?.close() }
        programList = null
        runCatching { tuner?.cancel() }
        _state.update { it.copy(seeking = false) }
    }

    override fun enterFm() {
        audio?.on()
    }

    override fun exitFm() {
        audio?.off()
    }

    override fun isFmActive(): Boolean = audio?.isOn() == true

    // RDS, TA und AF führt die HAL selbst; es gibt dafür keine Schalter wie beim CarManager.
    override fun setRds(on: Boolean) = Unit
    override fun setTa(on: Boolean) = Unit
    override fun setAf(on: Boolean) = Unit

    override fun release() {
        runCatching { exitFm() }
        cancelAutoScan()
        runCatching { tuner?.close() }
        tuner = null
        audio = null
        runCatching { thread.quitSafely() }
    }

    private inline fun MutableStateFlow<FmState>.update(block: (FmState) -> FmState) {
        value = block(value)
    }

    companion object {
        private const val TAG = "BroadcastRadioTuner"

        /** Das Feature, ohne das es diesen Weg auf dem Gerät gar nicht gibt. */
        const val FEATURE = "android.hardware.broadcastradio"

        /** Ohne sie antwortet listModules mit PERMISSION_DENIED — signature|privileged. */
        const val PERMISSION = "android.permission.ACCESS_BROADCAST_RADIO"

        /** `Context.RADIO_SERVICE` — die Konstante selbst ist versteckt. */
        private const val SERVICE = "broadcastradio"

        /**
         * Der RadioManager auf zwei Wegen. Normalerweise über `getSystemService`; liefert das null —
         * am Gerät gesehen, obwohl Feature und Berechtigung da waren —, bleibt der öffentliche
         * Konstruktor `RadioManager(Context)`. Er wirft, wenn der Binder-Dienst wirklich fehlt, und
         * genau das ist dann die ehrliche Antwort.
         */
        private fun radioManager(context: Context): RadioManager? {
            runCatching { context.getSystemService(SERVICE) as? RadioManager }
                .getOrNull()?.let { return it }
            return runCatching {
                RadioManager::class.java.getConstructor(Context::class.java).newInstance(context)
            }.onFailure { Log.i(TAG, "RadioManager(Context): ${it.cause?.message ?: it.message}") }
                .getOrNull()
        }

        /**
         * Baut den Tuner, wenn dieses Gerät ihn hat: Feature vorhanden, Berechtigung erteilt und ein
         * AM/FM-Modul gemeldet. Sonst null — ein Tablet ohne Radio ist kein Fehlerfall.
         */
        fun openIfAvailable(
            context: Context,
            onScanHit: (Int) -> Unit = {},
            onScanEnd: () -> Unit = {},
        ): BroadcastRadioTuner? {
            val hasFeature = context.packageManager.hasSystemFeature(FEATURE)
            val granted = context.checkSelfPermission(PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            // Beide Angaben in einer Zeile: Ohne sie ist am Gerät nicht zu unterscheiden, ob das
            // Image keinen Tuner hat oder ob die App nur nicht privilegiert installiert ist.
            Log.i(TAG, "Android-Radio: Feature=$hasFeature Berechtigung=$granted")
            if (!hasFeature) return null
            val manager = radioManager(context)
            if (manager == null) {
                Log.i(TAG, "kein RadioManager — dieses Image veröffentlicht den Dienst nicht")
                return null
            }
            val modules = ArrayList<RadioManager.ModuleProperties>()
            val status = runCatching { manager.listModules(modules) }
                .onFailure { Log.i(TAG, "listModules: ${it.message}") }
                .getOrDefault(RadioManager.STATUS_ERROR)
            if (status != RadioManager.STATUS_OK || modules.isEmpty()) {
                // STATUS_PERMISSION_DENIED heißt schlicht: nicht privilegiert installiert.
                Log.i(TAG, "kein AM/FM-Modul (status=$status, module=${modules.size})")
                return null
            }
            val tuner = BroadcastRadioTuner(manager, modules[0].id, onScanHit, onScanEnd)
            return if (tuner.open(context)) tuner else { tuner.release(); null }
        }
    }
}
