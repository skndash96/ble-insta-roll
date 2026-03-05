package expo.modules.blemodule.hw

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertisingSet
import android.bluetooth.le.AdvertisingSetCallback
import android.bluetooth.le.AdvertisingSetParameters
import android.os.ParcelUuid
import java.util.UUID

@SuppressLint("MissingPermission")
class BleAdvertiser(
        private val bluetoothAdapter: BluetoothAdapter?,
        private val serviceUuid: UUID,
        private val manufacturerId: Int
) {
    private var advertisingSetCallback: AdvertisingSetCallback? = null
    private var activeAdvertisingSet: AdvertisingSet? = null

    fun startAdvertising(
            payload: ByteArray,
            interval: Int = AdvertisingSetParameters.INTERVAL_LOW,
            onSuccess: () -> Unit,
            onError: (Int) -> Unit
    ) {
        val advertiser = bluetoothAdapter?.bluetoothLeAdvertiser ?: return

        val parameters =
                AdvertisingSetParameters.Builder()
                        .setLegacyMode(false)
                        .setConnectable(false)
                        .setInterval(interval)
                        .setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH)
                        .build()

        advertisingSetCallback =
                object : AdvertisingSetCallback() {
                    override fun onAdvertisingSetStarted(
                            advertisingSet: AdvertisingSet?,
                            txPower: Int,
                            status: Int
                    ) {
                        if (status == AdvertisingSetCallback.ADVERTISE_SUCCESS) {
                            activeAdvertisingSet = advertisingSet
                            onSuccess()
                        } else {
                            onError(status)
                        }
                    }
                }

        advertiser.startAdvertisingSet(
                parameters,
                buildAdvertiseData(payload),
                null,
                null,
                null,
                advertisingSetCallback
        )
    }

    fun updatePayload(payload: ByteArray) {
        activeAdvertisingSet?.setAdvertisingData(buildAdvertiseData(payload))
    }

    fun stopAdvertising() {
        bluetoothAdapter?.bluetoothLeAdvertiser?.let { advertiser ->
            advertisingSetCallback?.let { callback ->
                advertiser.stopAdvertisingSet(callback)
                advertisingSetCallback = null
                activeAdvertisingSet = null
            }
        }
    }

    private fun buildAdvertiseData(payload: ByteArray): AdvertiseData {
        return AdvertiseData.Builder()
                .setIncludeDeviceName(false)
                .addServiceUuid(ParcelUuid(serviceUuid))
                .addManufacturerData(manufacturerId, payload)
                .build()
    }
}
