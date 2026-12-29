package com.px6.radio.fm

import android.content.Context
import com.px6.radio.following.FmFollowSource

/**
 * Der analoge Tuner — UKW und Mittelwelle, derselbe Chip auf einer anderen Frequenz.
 *
 * Es gibt zwei Wege zu ihm, und beide liefern denselben [FmState], damit ViewModel, AudioRouter und
 * das Service-Following nichts davon merken:
 *
 *  - [CarManagerTuner] — der Microntek-Weg der HCT-Originalsysteme, über die versteckte
 *    `android.microntek.CarManager`. Das ist der Tuner, der heute auf dem Gerät läuft.
 *  - `BroadcastRadioTuner` — der Android-Weg (`android.hardware.radio`) für unser eigenes
 *    Automotive-Image, auf dem es keinen CarManager gibt. Kommt mit B2/B3.
 *
 * Alles, was nur eine Bauart kann (Lenkradtasten, Fahrzeugdaten, CarManager-Diagnose), bleibt
 * bewusst **außerhalb** dieser Schnittstelle: Sonst müsste die andere Seite Methoden erfinden, die
 * sie nicht hat.
 */
interface AnalogTuner : FmFollowSource {

    /** Kurzname für Diagnose und Anzeige („CarManager", „Broadcast Radio"). */
    val tunerName: String

    fun tuneUp()
    fun tuneDown()
    fun seekUp()
    fun seekDown()

    /** Suchlauf über das ganze Band; Treffer und Ende kommen über die Rückrufe der Umsetzung. */
    fun autoScan()
    fun cancelAutoScan()

    /** Den Verstärker auf den Tuner legen und wieder herunternehmen. */
    fun enterFm()
    fun exitFm()
    fun isFmActive(): Boolean

    fun setRds(on: Boolean)
    fun setTa(on: Boolean)
    fun setAf(on: Boolean)

    fun release()
}

/**
 * Welcher Tuner auf diesem Gerät zuständig ist.
 *
 * Reihenfolge wie in `docs/android-automotive-anbindung.md` (B1) festgelegt:
 * 1. CarManager vorhanden → [CarManagerTuner]. Auf einem HCT-Originalsystem ändert sich damit
 *    nichts.
 * 2. Sonst der Android-Weg, sobald es ihn gibt (B2/B3): Feature `android.hardware.broadcastradio`,
 *    erteilte Berechtigung und ein AM/FM-Modul.
 * 3. Sonst kein UKW — stillschweigend, wie bisher. Ein Tablet ist kein Fehlerfall.
 */
object AnalogTuners {

    private const val TAG = "AnalogTuners"

    fun pick(
        context: Context,
        onSwc: (com.px6.radio.fm.SwcKey) -> Unit = {},
        onScanHit: (Int) -> Unit = {},
        onScanEnd: () -> Unit = {},
        paramSink: ((String) -> Boolean)? = null,
    ): AnalogTuner {
        // 1. Der CarManager zuerst: Auf einem HCT-Originalsystem bleibt alles, wie es ist.
        val carManager = CarManagerTuner(
            context, onSwc = onSwc, onScanHit = onScanHit, onScanEnd = onScanEnd, paramSink = paramSink,
        )
        if (carManager.available) {
            android.util.Log.i(TAG, "UKW über CarManager (${carManager.mode})")
            return carManager
        }
        android.util.Log.i(TAG, "kein CarManager (präsent=${carManager.carManagerPresent}) — Android-Weg prüfen")

        // 2. Sonst der Android-Weg, falls dieses Gerät ihn hat.
        val broadcast = runCatching {
            BroadcastRadioTuner.openIfAvailable(context, onScanHit = onScanHit, onScanEnd = onScanEnd)
        }.onFailure { android.util.Log.w(TAG, "Broadcast Radio: ${it.message}") }.getOrNull()
        if (broadcast != null) {
            // Den ungenutzten CarManager-Tuner wieder freigeben — er hat beim Binden schon einen
            // Thread gestartet.
            runCatching { carManager.release() }
            android.util.Log.i(TAG, "UKW über Broadcast Radio")
            return broadcast
        }

        // 3. Kein UKW. Der CarManager-Tuner wird trotzdem zurückgegeben: Er trägt die Diagnose
        //    (bindError, carManagerPresent), und `available` ist false — wie bisher ohne Meldung.
        return carManager
    }
}
