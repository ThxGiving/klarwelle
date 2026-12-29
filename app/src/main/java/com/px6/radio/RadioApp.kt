package com.px6.radio

import android.app.Application
import android.os.Looper
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.px6.radio.media.MediaSessionController
import com.px6.radio.vm.RadioViewModel
import com.px6.radio.diag.Diag
import com.px6.radio.diag.DiagFile
import com.px6.radio.diag.HiddenApi
import com.px6.radio.ui.SplitFrontend
import com.px6.radio.ui.frontend.Frontends
import com.px6.radio.ui.frontend.TilesFrontend

/**
 * Crash diagnostics for a device we can't reach with adb.
 *
 * Writes any uncaught exception to the app-specific external dir on every volume (incl. a plugged
 * USB stick: Android/data/com.px6.radio/files/klarwelle-crash.txt) — just pull the stick and read it.
 * A pure native SIGSEGV won't land here; for that the boot-guard safe-mode names the crashing
 * subsystem on the next launch and [com.px6.radio.vm.RadioViewModel] writes klarwelle-diag.txt.
 */
class RadioApp : Application(), ViewModelStoreOwner {

    /**
     * Das Radio gehört dem Prozess, nicht dem Bildschirm.
     *
     * Bis 1.0.12 hing [RadioViewModel] an `MainActivity` (`by viewModels()`): Ohne Activity gab es
     * niemanden, der spielt. Auf Android Automotive startet das System den Mediendienst aber ohne
     * jede Activity, und auch hier soll ein Druck auf ▶ im Widget spielen, statt erst den
     * Bildschirm hochzuziehen. Also lebt das ViewModel in diesem Store — und genau einmal: zwei
     * Instanzen wären zwei Sender gleichzeitig.
     *
     * Aufgeräumt wird deshalb nur noch ausdrücklich, über [shutdownRadio] („Beenden"). Das
     * Wegwischen aus der Übersicht beendet die Wiedergabe bewusst **nicht** — der Vordergrunddienst
     * samt Benachrichtigung und Widget bleibt der Weg zurück.
     */
    override val viewModelStore = ViewModelStore()

    /**
     * Die MediaSession des Prozesses. Sie entsteht beim ersten Zugriff und überlebt das ViewModel:
     * Ein Browser-Dienst muss ihr Token schon in `onCreate` liefern, lange bevor ein Tuner steht.
     * Das ViewModel hängt in [MediaSessionController.attach] nur seine Callbacks ein.
     */
    val mediaSession: MediaSessionController by lazy { MediaSessionController(this) }

    /**
     * Das eine ViewModel. **Nur vom Main-Thread**, wie jeder ViewModelProvider.
     */
    fun radioViewModel(autoplay: Boolean = true): RadioViewModel {
        check(Looper.myLooper() == Looper.getMainLooper()) { "radioViewModel() nur vom Main-Thread" }
        // Gilt nur, falls hier wirklich eines entsteht. Ein laufendes Radio lässt sich davon nicht
        // beirren — der Mediendienst darf nicht stoppen, was schon spielt.
        autoplayOnCreate = autoplay
        return ViewModelProvider(
            this, ViewModelProvider.AndroidViewModelFactory.getInstance(this),
        )[RadioViewModel::class.java]
    }

    /**
     * Startet das Radio, falls es noch nicht läuft — für Wege, die ohne Bildschirm auskommen
     * (Widget-Taste, später der Mediendienst des Autos). Das frische ViewModel holt den zuletzt
     * gehörten Sender von selbst zurück, siehe `tryAutoplay`.
     */
    fun ensureRadio(): RadioViewModel = radioViewModel()

    /**
     * True, solange ein ViewModel lebt. Bewusst ein eigenes Kennzeichen statt eines Blicks in die
     * Session: Die entsteht beim ersten Zugriff, und bloßes Nachfragen soll keine erzeugen.
     * Gesetzt vom ViewModel selbst.
     */
    @Volatile var radioRunning: Boolean = false
        internal set

    /**
     * Darf ein frisch erzeugtes ViewModel den zuletzt gehörten Sender fortsetzen? Beim Start über
     * den Bildschirm und übers Widget ja. Der Mediendienst des Autos dagegen wird auch gebunden,
     * nur um die Liste zu zeigen — dann darf nichts losspielen.
     */
    @Volatile internal var autoplayOnCreate: Boolean = true

    /**
     * „Beenden": das ViewModel wirklich abräumen (löst `onCleared()` aus und gibt Tuner, Stream und
     * USB frei). Ohne das bliebe es mit dem prozessweiten Store ewig am Leben.
     */
    fun shutdownRadio() {
        viewModelStore.clear()
    }

    override fun onCreate() {
        super.onCreate()

        // Must run before any reflection on vendor framework classes (CarManager): Android 9+
        // otherwise reports "NoSuchMethod" for members that do exist.
        HiddenApi.unseal()

        // Available interfaces. The first registered one is the fallback when the persisted
        // choice names a frontend this build no longer has — keep it in sync with the default
        // Settings.frontendId (tiles).
        Frontends.register(TilesFrontend)
        Frontends.register(SplitFrontend)

        // Stamp this run into every diagnostics file it touches, before anything writes. The files
        // are append-only across weeks of driving; without a marker there is no way to tell which
        // lines came from which version, and a diagnosis then rests on guessing where a run began.
        // Until the persisted setting is read, only the debug build writes; the ViewModel applies the
        // user's choice as soon as settings are loaded (RadioViewModel.applyDiagnostics).
        Diag.enabled = BuildConfig.DEBUG
        Diag.startSession(BuildConfig.VERSION_NAME, BuildConfig.DEBUG)

        Diag.write(
            this, DiagFile.ALIVE,
            "Klarwelle ${BuildConfig.VERSION_NAME} (${if (BuildConfig.DEBUG) "debug" else "release"}) " +
                "started at ${System.currentTimeMillis()}\n" +
                "hiddenApi=${HiddenApi.status}\n",
        )

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val text = buildString {
                append("=== Klarwelle crash ts=${System.currentTimeMillis()} thread=${thread.name} ===\n")
                append("app ${BuildConfig.VERSION_NAME} (${if (BuildConfig.DEBUG) "debug" else "release"})\n")
                append(Log.getStackTraceString(error))
                append("\n\n")
            }
            // writeNow, not write: the process is going down, so a queued write would be lost.
            Diag.writeNow(this, DiagFile.CRASH, text, append = true, force = true)
            Log.e(TAG, "uncaught on ${thread.name}", error)
            previous?.uncaughtException(thread, error)
        }
    }

    private companion object {
        const val TAG = "RadioApp"
    }
}
