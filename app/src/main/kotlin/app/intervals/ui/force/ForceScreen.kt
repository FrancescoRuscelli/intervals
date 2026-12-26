package app.intervals.ui.force

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.intervals.opencrimp.Cmd
import app.intervals.opencrimp.Despiker
import app.intervals.opencrimp.ForceLink
import app.intervals.opencrimp.ForceLink.State
import app.intervals.opencrimp.ForceSample
import app.intervals.opencrimp.ForceStream
import app.intervals.opencrimp.LinkWatch
import app.intervals.opencrimp.RATES
import app.intervals.opencrimp.connectionLog
import app.intervals.opencrimp.decodeCrimpdeqRate
import app.intervals.opencrimp.forceCsv
import app.intervals.ui.AppIcons
import app.intervals.ui.LocalPalette
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The sensor for the Force screen: link, stream, radio filter. Samples come on the Bluetooth thread; the screen reads
 * them under [lock] once per frame. [raw] is what the sensor sent (exported), [shown] what the filter left (drawn).
 */
class ForceSession(context: android.content.Context, private val filter: Boolean) : ForceLink.Listener {
    private val main = Handler(Looper.getMainLooper())
    val link = ForceLink(context, this)
    var state by mutableStateOf(State.IDLE); private set
    var name by mutableStateOf<String?>(null); private set
    var rate by mutableIntStateOf(1000); private set
    var measuring by mutableStateOf(false); private set
    /** Signal of the last hour, kept after a lost link for the log: (phone ms, dBm). Main thread only. */
    val signal = ArrayDeque<Pair<Double, Int>>()
    /** Received, lost and late data of this recording; under [lock]. */
    var watch = LinkWatch(); private set
    val lock = Any()
    val raw = ArrayList<ForceSample>()
    val shown = ArrayList<ForceSample>()
    var maxKg = Float.NaN; private set
    private var stream = ForceStream()
    private var despiker: Despiker? = null

    override fun onState(state: State, name: String?) {
        main.post { this.state = state; this.name = name; if (state != State.CONNECTED) synchronized(lock) { measuring = false; watch.stop(nowMs()) } }
    }

    override fun onRssi(dbm: Int) {
        main.post {
            if (state != State.CONNECTED) return@post
            signal.addLast(nowMs() to dbm)
            if (signal.size > 4 * 3600) signal.removeFirst()
        }
    }

    override fun onPacket(packet: ByteArray) {
        decodeCrimpdeqRate(packet)?.let { r -> main.post { rate = r }; return }
        synchronized(lock) {
            if (!measuring) return
            val s = stream.add(packet)
            watch.add(s, nowMs(), rate)
            raw += s
            val out = despiker?.push(s)?.map { ForceSample(it.us, it.kg) } ?: s
            shown += out
            for (x in out) if (maxKg.isNaN() || x.kg > maxKg) maxKg = x.kg
        }
    }

    fun record() {
        if (measuring) {
            link.send(Cmd.STOP)
            synchronized(lock) { measuring = false; watch.stop(nowMs()); despiker?.flush()?.let { f -> shown += f.map { ForceSample(it.us, it.kg) } } }
        } else {
            synchronized(lock) {
                raw.clear(); shown.clear(); maxKg = Float.NaN; stream = ForceStream(); watch = LinkWatch()
                despiker = if (filter) Despiker(rate) else null
                measuring = true
            }
            link.send(Cmd.START)
        }
    }

    fun changeRate(hz: Int) { if (!measuring) { link.setRate(hz); rate = hz } }
}

@Composable
fun ForceScreen(filter: Boolean, onBack: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val session = remember { ForceSession(ctx, filter) }
    DisposableEffect(Unit) { onDispose { session.link.close() } }
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { frame = it } }

    val perms = if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (session.link.bluetoothOn) session.link.connect() }
    fun connect() = if (!session.link.bluetoothOn) enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) else session.link.connect()
    val askPerms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.all { it }) connect() }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            val text = synchronized(session.lock) { forceCsv(session.raw) } // always the raw samples
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.encodeToByteArray()) } }
        }
    }

    val saveLog = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            val signal = session.signal.toList()
            val text = synchronized(session.lock) { connectionLog(session.watch, signal) }
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.encodeToByteArray()) } }
        }
    }

    val link = rememberConnectionView(session)
    var details by remember { mutableStateOf(false) }
    if (details) {
        BackHandler { details = false }
        val stamp = { LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss")) }
        ConnectionScreen(session, link, onBack = { details = false }, onExport = { saveCsv.launch("open-crimp-${stamp()}.csv") }, onLog = { saveLog.launch("open-crimp-link-${stamp()}.csv") })
        return
    }

    // what the frame shows, read under the lock
    frame
    val (now, max, sps, trace) = synchronized(session.lock) {
        val s = session.shown
        val last = s.lastOrNull()
        val from = (last?.us ?: 0) - 15_000_000
        val i = s.binarySearch { it.us.compareTo(from) }.let { if (it < 0) -it - 1 else it }
        val r = session.raw
        val sps = if (r.size > 2) (r.size - 1) * 1e6 / (r.last().us - r.first().us) else Double.NaN
        Quad(last?.kg, session.maxKg, sps, s.subList(i, s.size).toList())
    }

    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back", tint = p.text) }
            Text("Force", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            val (tag, good) = when (session.state) {
                State.IDLE -> "Not connected" to false
                State.SCANNING -> "Searching…" to false
                State.CONNECTING -> "Connecting…" to false
                State.CONNECTED -> "${session.name ?: "Sensor"} · uncalibrated" to true
                State.NOT_FOUND -> "Not found" to false
                State.LOST -> "Disconnected" to false
            }
            Text(tag, color = if (good) p.restText else p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (good) p.restTint else p.surface).padding(horizontal = 8.dp, vertical = 3.dp))
        }

        Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(16.dp)).background(p.surface).padding(14.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Big("Now", now, Modifier.weight(1f))
                Big("Max", max.takeIf { !it.isNaN() }, Modifier.weight(1f), end = true)
            }
            Trace(trace, Modifier.fillMaxWidth().height(160.dp).padding(top = 10.dp))
            Row(Modifier.fillMaxWidth()) {
                Text("−15 s", color = p.muted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                Text("now", color = p.muted, fontSize = 11.sp)
            }
        }

        if (session.state == State.CONNECTED || link.value.received > 0) ConnectionCard(link.value, Modifier.fillMaxWidth().padding(top = 10.dp)) { details = true }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(p.surface).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Rate", color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            if (!sps.isNaN()) Text("%.0f/s  ".format(sps), color = p.soft, fontSize = 13.sp)
            var open by remember { mutableStateOf(false) }
            Box {
                Chip("${session.rate} Hz ▾", on = true, enabled = !session.measuring && session.state == State.CONNECTED) { open = true }
                DropdownMenu(open, { open = false }) {
                    RATES.forEach { r -> DropdownMenuItem({ Text("$r Hz") }, { open = false; session.changeRate(r) }) }
                }
            }
        }
        Text(if (filter) "Radio spike filter on · the export is always raw" else "Radio spike filter off", color = p.faint, fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp))

        Spacer(Modifier.weight(1f))
        val connected = session.state == State.CONNECTED
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            if (!connected) Chip(if (session.state == State.SCANNING || session.state == State.CONNECTING) "Connecting…" else "Connect", on = true) {
                val missing = perms.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (missing.isEmpty()) connect() else askPerms.launch(missing.toTypedArray())
            } else {
                Chip("Tare", on = false) { session.link.send(Cmd.TARE) }
                Chip(if (session.measuring) "■ Stop" else "● Record", on = true) { session.record() }
                Chip("Export", on = false, enabled = !session.measuring && trace.isNotEmpty()) {
                    saveCsv.launch("open-crimp-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss"))}.csv")
                }
            }
        }
    }
}

internal fun nowMs() = SystemClock.elapsedRealtimeNanos() / 1e6

private data class Quad(val now: Float?, val max: Float, val sps: Double, val trace: List<ForceSample>)

@Composable
private fun Big(label: String, kg: Float?, modifier: Modifier, end: Boolean = false) {
    val p = LocalPalette.current
    Column(modifier, horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Text(label, color = p.muted, fontSize = 12.sp)
        Text(if (kg == null) "–" else "%.1f kg".format(kg), color = p.text, fontSize = 32.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun Chip(text: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(text, color = if (!enabled) p.faint else if (on) p.onAccent else p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(if (on && enabled) p.accent else p.surface)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp))
}

/** The last 15 s: min and max per pixel column, so 15 000 samples draw as fast as 300. */
@Composable
private fun Trace(s: List<ForceSample>, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val top = maxOf(5f, (s.maxOfOrNull { it.kg } ?: 0f) * 1.1f)
        val y = { kg: Float -> size.height * (1 - (kg.coerceAtLeast(0f) / top)) }
        for (kg in listOf(top / 2, top)) drawLine(p.line, Offset(0f, y(kg)), Offset(size.width, y(kg)))
        if (s.size < 2) return@Canvas
        val end = s.last().us
        val cols = size.width.toInt().coerceAtLeast(1)
        val lo = FloatArray(cols) { Float.NaN }
        val hi = FloatArray(cols) { Float.NaN }
        for (x in s) {
            val c = ((1 - (end - x.us) / 15e6) * (cols - 1)).toInt().coerceIn(0, cols - 1)
            if (lo[c].isNaN() || x.kg < lo[c]) lo[c] = x.kg
            if (hi[c].isNaN() || x.kg > hi[c]) hi[c] = x.kg
        }
        var prev: Offset? = null
        for (c in 0 until cols) {
            if (lo[c].isNaN()) continue
            val a = Offset(c.toFloat(), y(lo[c]))
            val b = Offset(c.toFloat(), y(hi[c]))
            prev?.let { drawLine(p.workText, it, a, strokeWidth = 2f) }
            drawLine(p.workText, a, b, strokeWidth = 2f)
            prev = b
        }
    }
}

