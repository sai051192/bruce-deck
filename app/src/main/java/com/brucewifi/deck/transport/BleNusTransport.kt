package com.brucewifi.deck.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.brucewifi.deck.core.Transport
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.UUID

/**
 * BLE Nordic UART Service link (BUILD_PLAN §5). Requires the device-side toggle
 * Config → Advanced → Toggle BLE API. Capture features (sniffer/handshake) are
 * lossy over BLE because WiFi + BLE share the radio — the app steers those to USB.
 * Hardware-verified on device, not in CI.
 */
@SuppressLint("MissingPermission") // runtime perms gated in MainActivity
class BleNusTransport(private val context: Context) : Transport {

    private val _state = MutableStateFlow<LinkState>(LinkState.Disconnected)
    override val state: StateFlow<LinkState> = _state

    private val _lines = Channel<String>(Channel.UNLIMITED)
    override val lines: Flow<String> = _lines.receiveAsFlow()

    private var gatt: BluetoothGatt? = null
    private var rxChar: BluetoothGattCharacteristic? = null
    private val buffer = StringBuilder()
    private var closing = false

    override suspend fun connect() {
        _state.value = LinkState.Connecting(LinkKind.BLE)
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val scanner = manager.adapter?.bluetoothLeScanner
            ?: run { _state.value = LinkState.Disconnected; error("Bluetooth off") }
        // Match in software, NOT via a ScanFilter: the Bruce's adv packet is full, so it
        // carries the NUS UUID in the scan response, which many Android chipsets' offloaded
        // UUID filters ignore (→ the device is never reported). The merged ScanRecord here
        // does include scan-response data, so check the UUID or the advertised "Bruce" name.
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) {
                val rec = result.scanRecord
                val isBruce = rec?.serviceUuids?.any { it.uuid == NUS_SERVICE } == true ||
                    rec?.deviceName == "Bruce" || result.device.name == "Bruce"
                if (!isBruce) return
                scanner.stopScan(this)
                result.device.connectGatt(context, false, gattCallback)
            }
        })
    }

    private val gattCallback = object : android.bluetooth.BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> { gatt = g; g.requestMtu(247) }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    // Release the client only now the link is actually down, so the
                    // Bruce frees its single connection slot before we let go.
                    runCatching { g.close() }
                    gatt = null; rxChar = null
                    _state.value =
                        if (!closing && _state.value is LinkState.Up) LinkState.Lost else LinkState.Disconnected
                    closing = false
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { g.discoverServices() }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(NUS_SERVICE) ?: run { _state.value = LinkState.Lost; return }
            rxChar = svc.getCharacteristic(NUS_RX)
            val tx = svc.getCharacteristic(NUS_TX) ?: run { _state.value = LinkState.Lost; return }
            g.setCharacteristicNotification(tx, true)
            val cccd = tx.getDescriptor(CCCD) ?: run { _state.value = LinkState.Lost; return }
            // The Bruce drops every reply until it sees the subscription (firmware
            // queueTx: !txSubscribed → return), so enable notifications and wait for
            // onDescriptorWrite before reporting Up — otherwise the first command is
            // sent while unsubscribed and its response is lost. Use the non-deprecated
            // write on API 33+, where the old setValue()+writeDescriptor path is unreliable.
            val v = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(cccd, v)
            } else {
                @Suppress("DEPRECATION") cccd.value = v
                @Suppress("DEPRECATION") g.writeDescriptor(cccd)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == CCCD) _state.value =
                if (status == BluetoothGatt.GATT_SUCCESS) LinkState.Up(LinkKind.BLE) else LinkState.Lost
        }

        @Deprecated("pre-33 callback")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            onBytes(ch.value ?: return)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            onBytes(value)
        }
    }

    private fun onBytes(data: ByteArray) {
        buffer.append(String(data, Charsets.UTF_8))
        var nl = buffer.indexOf("\n")
        while (nl >= 0) {
            val line = buffer.substring(0, nl).trimEnd('\r')
            buffer.delete(0, nl + 1)
            if (line.isNotEmpty()) _lines.trySend(line)
            nl = buffer.indexOf("\n")
        }
    }

    override suspend fun send(line: String) {
        val g = gatt ?: return
        val ch = rxChar ?: return
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        // NUS writes are chunked to the negotiated MTU (≈20 bytes without MTU bump).
        bytes.toList().chunked(180).forEach { chunk ->
            val arr = chunk.toByteArray()
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(ch, arr, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            } else {
                @Suppress("DEPRECATION")
                ch.value = arr
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
        }
    }

    override fun close() {
        val g = gatt
        if (g == null) { _state.value = LinkState.Disconnected; return }
        // Graceful teardown: disconnect() first so the Bruce sees a clean LL terminate
        // and releases its single connection slot. gatt.close() alone skips that, and
        // repeated ungraceful drops wedge the device's NUS subscription until it reboots.
        // onConnectionStateChange(DISCONNECTED) does the actual close() + state.
        closing = true
        runCatching { g.disconnect() }
    }

    private companion object {
        val NUS_SERVICE: UUID = UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E")
        val NUS_RX: UUID = UUID.fromString("6E400002-B5A3-F393-E0A9-E50E24DCCA9E")
        val NUS_TX: UUID = UUID.fromString("6E400003-B5A3-F393-E0A9-E50E24DCCA9E")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
    }
}
