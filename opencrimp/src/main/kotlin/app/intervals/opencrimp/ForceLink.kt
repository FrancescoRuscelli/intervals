package app.intervals.opencrimp

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.UUID

val SERVICE: UUID = UUID.fromString("7e4e1701-1ea6-40c9-9dcc-13d34ffead57")
val DATA: UUID = UUID.fromString("7e4e1702-1ea6-40c9-9dcc-13d34ffead57")
val CONTROL: UUID = UUID.fromString("7e4e1703-1ea6-40c9-9dcc-13d34ffead57")
private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

object Cmd { const val TARE = 0x64; const val START = 0x65; const val STOP = 0x66; const val SET_RATE = 0x75; const val GET_RATE = 0x76 }
val RATES = listOf(20, 45, 90, 175, 330, 600, 1000)

/** Crimpdeq rate reply: type 0x07, length 2, u16 LE samples/s. */
fun decodeCrimpdeqRate(packet: ByteArray): Int? =
    if (packet.size == 4 && packet[0].toInt() == 0x07 && packet[1].toInt() == 2) (packet[2].toInt() and 0xFF) or ((packet[3].toInt() and 0xFF) shl 8) else null

/**
 * BLE link to an Open-Crimp / Crimpdeq (Tindeq Progressor protocol). One sensor, one connection (the firmware allows one).
 * Callbacks come on the Bluetooth thread. The caller holds BLUETOOTH_SCAN + BLUETOOTH_CONNECT (Android 12+) or location (older).
 */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION") // the pre-Android 13 GATT calls
class ForceLink(context: Context, private val listener: Listener) {
    interface Listener {
        fun onState(state: State, name: String?)
        fun onPacket(packet: ByteArray)
        /** Signal of the open connection in dBm, about 4 times a second. */
        fun onRssi(dbm: Int) {}
    }
    enum class State { IDLE, SCANNING, CONNECTING, CONNECTED, NOT_FOUND, LOST }

    private val app = context.applicationContext
    private val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var control: BluetoothGattCharacteristic? = null
    private var scanning = false
    private val queue = ArrayDeque<ByteArray>()
    private var writing = false
    @Volatile var state = State.IDLE
        private set
    var name: String? = null
        private set

    val bluetoothOn get() = adapter?.isEnabled == true

    private fun set(s: State) { state = s; listener.onState(s, name) }

    fun connect() {
        if (state == State.SCANNING || state == State.CONNECTING || state == State.CONNECTED) return
        val scanner = adapter?.bluetoothLeScanner ?: return set(State.NOT_FOUND)
        set(State.SCANNING)
        scanning = true
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan)
        main.postDelayed({ if (scanning) { stopScan(); set(State.NOT_FOUND) } }, 15_000)
    }

    private fun stopScan() { if (scanning) { scanning = false; runCatching { adapter?.bluetoothLeScanner?.stopScan(scan) } } }

    private val scan = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val n = result.scanRecord?.deviceName ?: result.device.name
            val ours = result.scanRecord?.serviceUuids?.any { it.uuid == SERVICE } == true ||
                n?.startsWith("Progressor") == true || n?.startsWith("Crimpdeq") == true
            if (!ours || !scanning) return
            stopScan()
            name = n
            set(State.CONNECTING)
            gatt = result.device.connectGatt(app, false, callback, BluetoothDevice.TRANSPORT_LE)
        }
        override fun onScanFailed(errorCode: Int) { scanning = false; set(State.NOT_FOUND) }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                g.requestMtu(247) // 30 samples per notification = 242 bytes
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                g.close()
                if (gatt === g) { gatt = null; control = null; synchronized(queue) { queue.clear(); writing = false }; set(if (state == State.IDLE) State.IDLE else State.LOST) }
            }
        }
        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) { g.discoverServices() }
        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val svc = g.getService(SERVICE) ?: return g.disconnect()
            val data = svc.getCharacteristic(DATA) ?: return g.disconnect()
            control = svc.getCharacteristic(CONTROL) ?: return g.disconnect()
            g.setCharacteristicNotification(data, true)
            val d = data.getDescriptor(CCCD) ?: return g.disconnect()
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            else { d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE; g.writeDescriptor(d) }
        }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { set(State.CONNECTED); send(Cmd.GET_RATE); main.post { pollRssi(g) } }
        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) { if (gatt === g && status == BluetoothGatt.GATT_SUCCESS) listener.onRssi(rssi) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            synchronized(queue) { writing = false }
            next()
        }
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) { listener.onPacket(value) }
        @Deprecated("Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < 33) listener.onPacket(c.value)
        }
    }

    /** Asks for the signal 4 times a second until this connection ends. */
    private fun pollRssi(g: BluetoothGatt) {
        if (gatt !== g) return
        g.readRemoteRssi()
        main.postDelayed({ pollRssi(g) }, 250)
    }

    /** A command to the sensor; one write at a time, in order. */
    fun send(vararg bytes: Int) {
        synchronized(queue) { queue += ByteArray(bytes.size) { bytes[it].toByte() } }
        next()
    }
    fun setRate(hz: Int) = send(Cmd.SET_RATE, hz and 0xFF, hz shr 8)

    private fun next() {
        val g = gatt ?: return
        val c = control ?: return
        val bytes = synchronized(queue) { if (writing || queue.isEmpty()) return; writing = true; queue.first() }
        val ok = if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothGatt.GATT_SUCCESS
        else { c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT; c.value = bytes; g.writeCharacteristic(c) }
        synchronized(queue) { if (ok) queue.removeFirstOrNull() else writing = false }
        if (!ok) main.postDelayed(::next, 20) // the stack is busy: the same command again shortly
    }

    fun close() {
        stopScan()
        val g = gatt
        gatt = null
        control = null
        name = null
        set(State.IDLE)
        g?.disconnect()
        g?.close()
    }
}
