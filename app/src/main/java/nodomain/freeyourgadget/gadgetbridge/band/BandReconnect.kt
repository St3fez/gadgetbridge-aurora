package nodomain.freeyourgadget.gadgetbridge.band

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.ContextCompat
import nodomain.freeyourgadget.gadgetbridge.GBApplication
import nodomain.freeyourgadget.gadgetbridge.R
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice
import nodomain.freeyourgadget.gadgetbridge.util.GB
import org.slf4j.LoggerFactory

/**
 * One-tap reconnection that needs no restart of the band, the phone or the app.
 *
 * Gadgetbridge normally opens a direct GATT connection and gives up after 5 seconds when the band does not answer;
 * the next try comes a minute or two later. A band that is resting advertises only now and then, so those direct
 * attempts keep missing it. This does what a restart used to do by accident:
 *  1. drops whatever half-open connection or pending retry is left over,
 *  2. listens for the band's own advertisement (a filtered, low-latency BLE scan on its address),
 *  3. opens the connection the moment the band is heard, while its window is open.
 * If the band is not heard within [SCAN_WINDOW_MS] it tells the user and still makes one direct attempt.
 *
 * It only calls the public device service (disconnect/connect); the connection code itself is untouched.
 */
object BandReconnect {
    private val LOG = LoggerFactory.getLogger(BandReconnect::class.java)

    /** How long to listen for the band before giving up and trying a direct connection anyway. */
    private const val SCAN_WINDOW_MS = 20_000L

    /** Gives the Bluetooth stack a moment to release the old connection before the scan starts. */
    private const val SETTLE_MS = 700L

    private val main = Handler(Looper.getMainLooper())
    private var current: Attempt? = null

    /** Starts (or restarts) the reconnection of [device]. Safe to call again while an attempt is running. */
    @JvmStatic
    fun start(context: Context, device: GBDevice) {
        main.post {
            current?.cancel()
            val attempt = Attempt(context.applicationContext, device)
            current = attempt
            attempt.begin()
        }
    }

    /** True for the states in which a new connection attempt makes sense; anything later is already connecting/connected. */
    internal fun isIdle(state: GBDevice.State): Boolean = when (state) {
        GBDevice.State.NOT_CONNECTED,
        GBDevice.State.WAITING_FOR_RECONNECT,
        GBDevice.State.WAITING_FOR_SCAN -> true

        else -> false
    }

    private class Attempt(private val context: Context, private val device: GBDevice) {
        private var scanner: BluetoothLeScanner? = null
        private var callback: ScanCallback? = null
        private var finished = false
        private val onTimeout = Runnable { finish(heard = false) }
        private val onSettled = Runnable { startScan() }

        fun begin() {
            val adapter = adapter()
            if (adapter == null || !adapter.isEnabled) {
                GB.toast(context, context.getString(R.string.bluetooth_is_disabled_), Toast.LENGTH_SHORT, GB.WARN)
                end()
                return
            }
            LOG.info("begin: resetting the connection to {}", device.address)
            // Releases the GATT object and cancels the delayed retry, whatever state the old attempt was left in.
            if (device.state != GBDevice.State.NOT_CONNECTED) {
                GBApplication.deviceService(device).disconnect()
            }
            main.postDelayed(onSettled, SETTLE_MS)
        }

        fun cancel() {
            finished = true
            main.removeCallbacks(onSettled)
            main.removeCallbacks(onTimeout)
            stopScan()
        }

        private fun adapter(): BluetoothAdapter? =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

        private fun canScan(): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED

        private fun startScan() {
            if (finished) return
            val leScanner = adapter()?.bluetoothLeScanner
            if (leScanner == null || !canScan()) {
                LOG.warn("startScan: no scanner or no scan permission, connecting directly")
                finish(heard = true) // nothing to listen with: go straight to the direct attempt
                return
            }
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    main.post { finish(heard = true) }
                }

                override fun onScanFailed(errorCode: Int) {
                    LOG.warn("scan failed: {}", errorCode)
                    main.post { finish(heard = true) }
                }
            }
            try {
                val filter = ScanFilter.Builder().setDeviceAddress(device.address).build()
                val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
                leScanner.startScan(listOf(filter), settings, cb)
                scanner = leScanner
                callback = cb
                main.postDelayed(onTimeout, SCAN_WINDOW_MS)
            } catch (e: SecurityException) {
                LOG.warn("startScan: not allowed to scan", e)
                finish(heard = true)
            } catch (e: IllegalStateException) {
                LOG.warn("startScan: Bluetooth went away", e)
                finish(heard = true)
            }
        }

        private fun stopScan() {
            val s = scanner
            val cb = callback
            scanner = null
            callback = null
            if (s != null && cb != null) {
                try {
                    s.stopScan(cb)
                } catch (e: Exception) {
                    LOG.debug("stopScan: ignored", e)
                }
            }
        }

        private fun finish(heard: Boolean) {
            if (finished) return
            cancel()
            LOG.info("finish: band heard={}, state={}", heard, device.state)
            if (!heard) {
                GB.toast(context, context.getString(R.string.band_reconnect_not_heard), Toast.LENGTH_LONG, GB.WARN)
            }
            // Another path (the periodic retry) may have connected in the meantime: do not disturb it.
            if (isIdle(device.state)) {
                GBApplication.deviceService(device).connect()
            }
            end()
        }

        private fun end() {
            if (current === this) current = null
        }
    }
}
