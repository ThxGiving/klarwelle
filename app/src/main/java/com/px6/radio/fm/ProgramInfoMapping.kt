package com.px6.radio.fm

import android.hardware.radio.ProgramSelector
import android.hardware.radio.RadioManager
import android.hardware.radio.RadioMetadata

/**
 * Was der Android-Tuner meldet, in unseren [FmState] übersetzt — als reine Funktion, damit sie ohne
 * Auto und ohne Tuner prüfbar ist.
 *
 * Zwei Fallen stecken hier drin, beide aus dem Vertrag mit der System-Seite:
 *
 *  - **PI ist kein Metadatum.** `METADATA_KEY_RDS_PI` gibt es zwar in der Java-API, HAL 2.0 kennt
 *    aber keinen solchen Schlüssel. Der PI kommt als *Identifier*: erst `logicallyTunedTo`, dann der
 *    primäre, dann die sekundären des Selectors. Wer nur in den Metadaten nachsieht, bekommt nie
 *    einen — und das Service-Following DAB→UKW fiele still aus, denn es lebt vom PI-Abgleich.
 *  - **Fehlt der PI, bleibt er `null`, nicht `0`.** Eine 0 wäre ein gültiger Abgleichwert und würde
 *    irgendwann auf einen fremden Sender passen.
 */
internal object ProgramInfoMapping {

    /**
     * @param previous der bisherige Zustand — bei einer neuen Frequenz werden die alten RDS-Daten
     *   verworfen, sonst klebt der Name des vorherigen Senders an der neuen Frequenz.
     */
    fun fmStateFrom(info: RadioManager.ProgramInfo, previous: FmState): FmState {
        val freq = frequencyKhz(info) ?: previous.freqKhz
        val fresh = freq != previous.freqKhz
        val metadata: RadioMetadata? = info.metadata
        return previous.copy(
            available = true,
            freqKhz = freq,
            ps = metadata?.getString(RadioMetadata.METADATA_KEY_RDS_PS)?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (fresh) null else previous.ps,
            rt = metadata?.getString(RadioMetadata.METADATA_KEY_RDS_RT)?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (fresh) null else previous.rt,
            pi = piCode(info) ?: if (fresh) null else previous.pi,
            pty = metadata?.getInt(RadioMetadata.METADATA_KEY_RDS_PTY) ?: if (fresh) 0 else previous.pty,
            ta = info.isTrafficAnnouncementActive,
            stereo = info.isStereo,
            signal = info.signalStrength,
            seeking = false,        // eine Meldung heißt: der Tuner steht wieder
        )
    }

    /** Die wirklich eingestellte Frequenz; nur ein AM/FM-Identifier zählt. */
    fun frequencyKhz(info: RadioManager.ProgramInfo): Int? {
        val tuned = info.physicallyTunedTo?.takeIf { it.type == ProgramSelector.IDENTIFIER_TYPE_AMFM_FREQUENCY }
        val primary = info.selector?.primaryId?.takeIf { it.type == ProgramSelector.IDENTIFIER_TYPE_AMFM_FREQUENCY }
        return (tuned ?: primary)?.value?.toInt()
    }

    /** Der RDS-PI, oder null — nie 0. */
    fun piCode(info: RadioManager.ProgramInfo): Int? {
        val type = ProgramSelector.IDENTIFIER_TYPE_RDS_PI
        info.logicallyTunedTo?.takeIf { it.type == type }?.let { return it.value.toInt() }
        val selector = info.selector ?: return null
        selector.primaryId?.takeIf { it.type == type }?.let { return it.value.toInt() }
        return selector.getAllIds(type).firstOrNull()?.value?.toInt()
    }
}
