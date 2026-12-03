package com.brucewifi.deck.transport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import com.brucewifi.deck.core.Transport
import com.brucewifi.protocol.LinkKind
import com.brucewifi.protocol.LinkState
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import com.hoho.android.usbserial.util.SerialInputOutputManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * USB-OTG serial link via usb-serial-for-android (CDC/CP210x/CH34x), 115200 8N1
 * (BUILD_PLAN §5). Handles the one-shot USB_PERMISSION intent, then streams
 * newline-framed lines. Hardware-verified on device, not in CI.
 */
class UsbSerialTransport(
    private val context: Context,
    private val baud: Int = 115200,
) : Transport {

    private val _state = MutableStateFlow<LinkState>(LinkState.Disconnected)
    override val state: StateFlow<LinkState> = _state

    private val _lines = Channel<String>(Channel.UNLIMITED)
    override val lines: Flow<String> = _lines.receiveAsFlow()

    private var port: UsbSerialPort? = null
    private var ioManager: SerialInputOutputManager? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val buffer = StringBuilder()

    override suspend fun connect() {
        _state.value = LinkState.Connecting(LinkKind.USB)
        val manager = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val driver = UsbSerialProber.getDefaultProber().findAllDrivers(manager).firstOrNull()
            ?: run { _state.value = LinkState.Disconnected; error("no USB serial device") }
        val device = driver.device
        if (!manager.hasPermission(device)) requestPermission(manager, device)
        val connection = manager.openDevice(device)
            ?: run { _state.value = LinkState.Disconnected; error("USB permission denied") }

        val p = driver.ports.first()
        p.open(connection)
        p.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        // Assert DTR (and RTS): the ESP32-S3 native USB-serial-JTAG only flows data
        // once the host raises DTR, so without this the firmware never sees our
        // commands and its replies aren't flushed → "no reply to handshake". Guarded
        // because some drivers don't implement the control lines.
        runCatching { p.setDTR(true) }
        runCatching { p.setRTS(true) }
        port = p
        ioManager = SerialInputOutputManager(p, object : SerialInputOutputManager.Listener {
            override fun onNewData(data: ByteArray) = onBytes(data)
            override fun onRunError(e: Exception) { _state.value = LinkState.Lost }
        }).also { ioExecutor.submit(it) }
        _state.value = LinkState.Up(LinkKind.USB)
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

    override suspend fun send(line: String) = withContext(Dispatchers.IO) {
        port?.write((line + "\n").toByteArray(Charsets.UTF_8), WRITE_TIMEOUT_MS)
        Unit
    }

    override fun close() {
        ioManager?.stop(); ioManager = null
        runCatching { port?.close() }; port = null
        _state.value = LinkState.Disconnected
    }

    private suspend fun requestPermission(manager: UsbManager, device: android.hardware.usb.UsbDevice) =
        suspendCancellableCoroutine { cont ->
            val action = "com.brucewifi.deck.USB_PERMISSION"
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    if (intent.action == action) { context.unregisterReceiver(this); if (cont.isActive) cont.resume(Unit) }
                }
            }
            val flags = if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), flags)
            val filter = IntentFilter(action)
            if (android.os.Build.VERSION.SDK_INT >= 33)
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, filter)
            manager.requestPermission(device, pi)
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }
        }

    private companion object { const val WRITE_TIMEOUT_MS = 2000 }
}
