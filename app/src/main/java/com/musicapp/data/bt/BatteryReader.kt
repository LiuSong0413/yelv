package com.musicapp.data.bt

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

data class BtBattery(val name: String, val percent: Int?, val source: String)

object BatteryReader {
    private val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    private val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

    suspend fun read(context: Context, adapter: BluetoothAdapter?): List<BtBattery> = withContext(Dispatchers.IO) {
        if (adapter == null || !adapter.isEnabled) return@withContext emptyList()
        adapter.bondedDevices.orEmpty().map { dev ->
            var pct: Int? = null
            var src = ""
            runCatching {
                val m = dev.javaClass.getMethod("getBatteryLevel")
                val v = m.invoke(dev) as? Int
                if (v != null && v in 0..100) {
                    pct = v
                    src = "HFP"
                }
            }
            if (pct == null) {
                runCatching {
                    pct = readBleBattery(context, dev)
                    if (pct != null) src = "BLE"
                }
            }
            BtBattery(dev.alias ?: dev.name ?: dev.address, pct, src)
        }
    }

    private suspend fun readBleBattery(context: Context, dev: BluetoothDevice): Int? =
        withTimeoutOrNull(6000) {
            suspendCancellableCoroutine { cont ->
                val gatt = dev.connectGatt(
                    context,
                    false,
                    object : BluetoothGattCallback() {
                        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                            if (newState == BluetoothProfile.STATE_CONNECTED) {
                                g.discoverServices()
                            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                                g.close()
                                if (cont.isActive) cont.resume(null)
                            }
                        }

                        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                            val ch = g.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
                            if (ch == null) {
                                g.close()
                                if (cont.isActive) cont.resume(null)
                            } else {
                                g.readCharacteristic(ch)
                            }
                        }

                        override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
                            val v = if (status == BluetoothGatt.GATT_SUCCESS) {
                                ch.value?.firstOrNull()?.toInt()?.and(0xff)
                            } else {
                                null
                            }
                            g.close()
                            if (cont.isActive) cont.resume(v)
                        }
                    },
                )
                cont.invokeOnCancellation { gatt.close() }
            }
        }
}