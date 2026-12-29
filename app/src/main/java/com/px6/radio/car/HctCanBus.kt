package com.px6.radio.car

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import android.util.Log

/**
 * Minimal client for the Microntek `CanBusServer` on HCT/M.I.C. head units.
 *
 * Its one job today: [setCanParameters] is a passthrough to `CarManager.setParameters()`
 * (CanBusServer delegates via BaseApplication straight to the CarManager). That lets the FM tuner
 * be driven (`ctl_radio_*`, `av_channel_enter=fm`, …) **without** hidden-API reflection, which the
 * ROM blocks for non-system apps — so it is the fallback transport [com.px6.radio.fm.CarManagerTuner]
 * uses when the direct CarManager path fails.
 *
 * Binds `android.microntek.canbus.CanBusServer` and talks raw AIDL (`IBinder.transact` with the
 * service descriptor); the transaction code comes from `CanBusServiceInf.Stub`. Absent-safe: if the
 * service isn't there, [available] is false and every call is a no-op.
 */
class HctCanBus(context: Context) {

    private val appContext = context.applicationContext
    @Volatile private var binder: IBinder? = null

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            Log.i(TAG, "CanBusServer connected")
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
        }
    }

    /** True if the CanBusServer service exists and binding was initiated. */
    val available: Boolean = bind()

    private fun bind(): Boolean = try {
        val intent = Intent(ACTION).apply { setPackage(PKG) }
        appContext.bindService(intent, conn, Context.BIND_AUTO_CREATE)
    } catch (t: Throwable) {
        Log.i(TAG, "CanBusServer unavailable: ${t.javaClass.simpleName}")
        false
    }

    /** `CarManager.setParameters(param)` by way of the CanBusServer. True if the transact succeeded. */
    fun setCanParameters(param: String): Boolean {
        val b = binder ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeString(param)
            b.transact(TX_SET_CAN_PARAMETERS, data, reply, 0)
            reply.readException()
            true
        } catch (t: Throwable) {
            Log.w(TAG, "setCanParameters failed: ${t.message}")
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun release() {
        try {
            appContext.unbindService(conn)
        } catch (_: Throwable) {
        }
        binder = null
    }

    private companion object {
        const val TAG = "HctCanBus"
        const val ACTION = "com.microntek.canbusserver"
        const val PKG = "android.microntek.canbus"
        const val DESCRIPTOR = "android.microntek.canbus.aidl.CanBusServiceInf"
        const val TX_SET_CAN_PARAMETERS = 37
    }
}
