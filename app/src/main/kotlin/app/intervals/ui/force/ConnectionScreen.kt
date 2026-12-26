package app.intervals.ui.force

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.intervals.opencrimp.ForceLink.State
import app.intervals.opencrimp.LinkWatch
import app.intervals.opencrimp.smoothSignal
import app.intervals.ui.AppIcons
import app.intervals.ui.LocalPalette
import app.intervals.ui.Palette
import kotlinx.coroutines.delay

private val Received = Color(0xFF22C55E)
private val Lost = Color(0xFFEF4444)
private val Waiting = Color(0xFFFFC107)
private fun dBm(v: Int?) = if (v == null) "–" else if (v < 0) "−${-v} dBm" else "$v dBm"

/** Copy of the link for the charts, 4 times a second. Times are phone ms; [from] < 0 = no data yet. */
@Immutable
internal data class ConnectionView(
    val now: Double = 0.0, val signal: List<Pair<Double, Int>> = emptyList(), val signalNow: Int? = null,
    val from: Double = -1.0, val to: Double = -1.0, val holes: List<Pair<Double, Double>> = emptyList(), val late: List<Pair<Double, Double>> = emptyList(),
    val stopped: Boolean = true, val state: LinkWatch.State = LinkWatch.State.IDLE, val text: String = "", val minute: LinkWatch.Window? = null, val five: LinkWatch.Window? = null,
    val seconds: Double = 0.0, val received: Long = 0, val packets: Long = 0,
)

@Composable
internal fun rememberConnectionView(session: ForceSession) = produceState(ConnectionView(), session) {
    while (true) {
        val now = nowMs()
        val signal = session.signal.takeLast(5 * 60 * 4 + 20).filter { now - it.first <= 300_000 }
        val recent = signal.filter { now - it.first < 1500 }.map { it.second }.sorted()
        value = synchronized(session.lock) {
            val w = session.watch
            val has = w.lastUs >= 0
            val state = w.state(now)
            val ten = w.window(now, 10)
            val behind = w.behindMs(now)
            ConnectionView(
                now, signal, recent.getOrNull(recent.size / 2),
                if (has) w.at(w.firstUs.toDouble()) else -1.0, if (has) w.at(w.lastUs.toDouble()) else -1.0,
                w.holes.takeLastWhile { now - w.at(it.b) <= 300_000 }.map { w.at(it.a) to w.at(it.b) }, w.late.takeLastWhile { now - it.first <= 300_000 },
                w.stopped, state,
                when (state) {
                    LinkWatch.State.IDLE -> "Press Record: the data tells how good it is"
                    LinkWatch.State.OK -> "Good: all the data arrives"
                    LinkWatch.State.LATE -> "Struggling: up to %.1f s late, none lost".format(ten!!.lateMs / 1000)
                    LinkWatch.State.LOST -> if (behind > LinkWatch.SILENT_MS) "No data for %.1f s".format(behind / 1000)
                        else "Losing data: %.1f %% in the last 10 s".format((1 - ten!!.share) * 100)
                },
                w.window(now, 60), w.window(now, 300), w.seconds, w.received, w.packets,
            )
        }
        delay(250)
    }
}

@Composable
private fun Verdict(v: ConnectionView) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        val c = when (v.state) { LinkWatch.State.OK -> Received; LinkWatch.State.LATE -> Waiting; LinkWatch.State.LOST -> Lost; LinkWatch.State.IDLE -> p.faint }
        Box(Modifier.size(12.dp).clip(CircleShape).background(c))
        Text(v.text, color = p.text, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** On the Force screen: state, signal and data of the last minute; a tap opens [ConnectionScreen]. */
@Composable
internal fun ConnectionCard(v: ConnectionView, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(p.surface).clickable(onClickLabel = "Connection details", onClick = onClick).padding(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text("Connection · ${dBm(v.signalNow)}", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("details ›", color = p.muted, fontSize = 13.sp)
        }
        Verdict(v)
        ConnectionChart(v, 60, thin = true, Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}

/** Debug: is the connection good, and why (mockup intervals-force-connection.html). Same charts as the open-crimp web page. */
@Composable
internal fun ConnectionScreen(session: ForceSession, view: androidx.compose.runtime.State<ConnectionView>, onBack: () -> Unit, onExport: () -> Unit, onLog: () -> Unit) {
    val p = LocalPalette.current
    val v = view.value
    var span by remember { mutableIntStateOf(60) }
    val w = if (span == 60) v.minute else v.five
    val connected = session.state == State.CONNECTED
    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(AppIcons.Back, "Back", tint = p.text) }
            Text("Connection", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            val t = v.seconds.toInt()
            Text(if (!connected) "Not connected" else if (session.measuring) "recording %d:%02d".format(t / 60, t % 60) else "Connected",
                color = if (connected) p.restText else p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (connected) p.restTint else p.surface).padding(horizontal = 8.dp, vertical = 3.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Verdict(v)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val bad = (w?.lost ?: 0) > 0
                Row { Value("Data received", w?.let { if (it.lost == 0) "100 %" else "%.2f %%".format(minOf(99.99, it.share * 100)) }, if (bad) p.dangerText else p.text, Modifier.weight(1f))
                    Value("Samples lost", w?.lost?.toString(), if (bad) p.dangerText else p.text, Modifier.weight(1f)) }
                Row { Value("Longest delay", w?.let { "%.2f s".format(it.lateMs / 1000) }, if ((w?.lateMs ?: 0.0) > LinkWatch.LATE_MS) p.recordText else p.text, Modifier.weight(1f))
                    Value("Signal now", dBm(v.signalNow), p.text, Modifier.weight(1f)) }
                val rate = { n: Long, f: String -> if (v.seconds > 1) f.format(n / v.seconds) else null }
                Row { Value("Samples/s", rate(v.received, "%.0f"), p.text, Modifier.weight(1f)); Value("Packets/s", rate(v.packets, "%.1f"), p.text, Modifier.weight(1f)) }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).padding(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Last", color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Chip("1 min", on = span == 60) { span = 60 }
                    Chip("5 min", on = span == 300) { span = 300 }
                }
                ConnectionChart(v, span, thin = false, Modifier.fillMaxWidth())
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            val saved = !session.measuring && v.received > 0
            Chip(if (session.measuring) "■ Stop" else "● Record", on = true, enabled = connected) { session.record() }
            Chip("Export CSV", on = false, enabled = saved, onClick = onExport)
            Chip("Export log", on = false, enabled = saved, onClick = onLog)
        }
    }
}

@Composable
private fun Value(label: String, value: String?, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, color = LocalPalette.current.muted, fontSize = 12.sp)
        Text(value ?: "–", color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

/** One time axis: signal, delay (not when [thin]), data strip (green received, red lost, yellow not arrived yet). */
@Composable
private fun ConnectionChart(v: ConnectionView, seconds: Int, thin: Boolean, modifier: Modifier) {
    val p: Palette = LocalPalette.current
    val measure = rememberTextMeasurer()
    val label = TextStyle(color = p.muted, fontSize = 11.sp)
    val dataTitle = buildAnnotatedString {
        append("Data · ")
        withStyle(SpanStyle(if (p.dark) Received else Color(0xFF15803D))) { append("received") }
        append(" · ")
        withStyle(SpanStyle(p.dangerText)) { append("lost") }
        append(" · ")
        withStyle(SpanStyle(p.recordText)) { append("not arrived yet") }
    }
    Canvas(modifier.height(if (thin) 152.dp else 344.dp)) {
        val left = 36.dp.toPx()
        val right = size.width - 10.dp.toPx()
        val title = 18.dp.toPx()
        val x = { t: Double -> (right - (right - left) * ((v.now - t) / (seconds * 1000.0)).toFloat()) }
        fun tick(y: Float, s: String) { val m = measure.measure(s, label); drawText(m, topLeft = Offset(left - 6.dp.toPx() - m.size.width, y - m.size.height / 2)) }
        fun row(y: Float, strong: Boolean = true) = drawLine(if (strong) p.faint.copy(alpha = .45f) else p.faint.copy(alpha = .18f), Offset(left, y), Offset(right, y))
        fun columns(top: Float, bottom: Float) { for (i in 0..6) { val cx = left + (right - left) * i / 6; drawLine(p.faint.copy(alpha = .3f), Offset(cx, top), Offset(cx, bottom)) } }

        // signal, −100 to −40 dBm
        val sTop = title
        val sBottom = sTop + (if (thin) 64.dp else 168.dp).toPx()
        val sy = { dbm: Int -> sTop + (sBottom - sTop) * (-40 - dbm.coerceIn(-100, -40)) / 60f }
        drawText(measure, "Signal, dBm", Offset(left, 0f), label)
        for (dbm in -40 downTo -100 step (if (thin) 20 else 5)) { row(sy(dbm), dbm % 10 == 0); if (dbm % (if (thin) 20 else 10) == 0) tick(sy(dbm), "−${-dbm}") }
        columns(sTop, sBottom)
        val shown = v.signal.filter { v.now - it.first <= seconds * 1000 }
        if (!thin) for ((t, dbm) in shown) drawCircle(p.soft.copy(alpha = .4f), 1.3.dp.toPx(), Offset(x(t), sy(dbm)))
        for ((a, b) in smoothSignal(shown, 1000.0).zipWithNext())
            if (b.first - a.first <= 1000) drawLine(p.teal, Offset(x(a.first), sy(a.second)), Offset(x(b.first), sy(b.second)), 2.dp.toPx())

        // delay, 0 to 3 s
        var y = sBottom
        if (!thin) {
            val top = sBottom + 26.dp.toPx()
            val bottom = top + 60.dp.toPx()
            val dy = { s: Double -> bottom - (bottom - top) * (s.coerceAtMost(3.0) / 3).toFloat() }
            drawText(measure, "Delay, s · over %.1f s data is lost".format(LinkWatch.MEMORY_S), Offset(left, sBottom + 8.dp.toPx()), label)
            for (s in 0..3) { row(dy(s.toDouble())); tick(dy(s.toDouble()), "$s") }
            columns(top, bottom)
            drawLine(Lost, Offset(left, dy(LinkWatch.MEMORY_S)), Offset(right, dy(LinkWatch.MEMORY_S)), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
            val bar = maxOf(1.5.dp.toPx(), (right - left) * .2f / seconds)
            for ((t, ms) in v.late) if (v.now - t <= seconds * 1000)
                drawRect(if (ms > LinkWatch.LATE_MS) Waiting else p.faint, Offset(x(t), dy(ms / 1000)), Size(bar, bottom - dy(ms / 1000)))
            y = bottom
        }

        // data, placed when it was measured
        drawText(measure, dataTitle, Offset(left, y + 8.dp.toPx()), label)
        val dTop = y + 26.dp.toPx()
        val dSize = (if (thin) 14.dp else 22.dp).toPx()
        drawRect(p.faint.copy(alpha = .25f), Offset(left, dTop), Size(right - left, dSize))
        fun part(a: Double, b: Double, c: Color, least: Float = 0f) {
            val x0 = x(a).coerceIn(left, right)
            val x1 = x(b).coerceIn(left, right)
            if (x(b) > left) drawRect(c, Offset(x0, dTop), Size(maxOf(least, x1 - x0), dSize))
        }
        if (v.from >= 0) {
            part(v.from, v.to, Received)
            for ((a, b) in v.holes) part(a, b, Lost, 1.dp.toPx())
            if (!v.stopped && v.now - v.to > 100) part(v.to, v.now, Waiting)
        }
        for (i in 0..3) {
            val s = seconds - seconds * i / 3
            val m = measure.measure(if (s == 0) "now" else if (seconds > 60) "−%d:%02d".format(s / 60, s % 60) else "−$s s", label)
            val cx = left + (right - left) * i / 3
            drawText(m, topLeft = Offset((cx - m.size.width / 2).coerceAtMost(size.width - m.size.width), dTop + dSize + 4.dp.toPx()))
        }
    }
}
