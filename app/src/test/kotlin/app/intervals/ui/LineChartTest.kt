package app.intervals.ui

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import app.intervals.core.MetricPoint
import app.intervals.ui.gym.LineChart
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class LineChartTest {
    private val series = listOf(listOf(MetricPoint("2026-11-01", 5.0, false), MetricPoint("2026-11-02", 6.0, false)))

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))

    private fun View.tap(x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0))
        dispatchTouchEvent(MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_UP, x, y, 0))
        idle()
    }

    /**
     * Another metric on the same days: the tap must reach the graph shown now, not the first one. Then, with a day picked,
     * dragging picks another. One test with one activity: in Robolectric, Compose stays tied to the first one's main loop.
     */
    @Test
    fun tapReachesTheGraphShownNowAndDragPicksADay() {
        var metric by mutableStateOf("max")
        var picked by mutableStateOf<String?>(null)
        val taps = mutableListOf<String>()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            val m = metric
            Column { LineChart(series, listOf(Color.Red), { it.toString() }, selected = picked) { day -> if (picked == null) taps.add("$m $day") else picked = day } }
        }
        idle()
        val view = controller.get().window.decorView
        val right = view.width - 4f
        view.tap(right, 60f)
        metric = "total"
        Snapshot.sendApplyNotifications()
        idle()
        view.tap(right, 60f)
        assertEquals(listOf("max 2026-11-02", "total 2026-11-02"), taps)

        picked = "2026-11-01"
        Snapshot.sendApplyNotifications()
        idle()
        val t = SystemClock.uptimeMillis()
        val x = view.width - 120f
        view.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, 60f, 0))
        for (i in 1..10) view.dispatchTouchEvent(MotionEvent.obtain(t, t + i * 16L, MotionEvent.ACTION_MOVE, x + i * 11f, 60f, 0))
        idle()
        assertEquals("2026-11-02", picked)
        controller.close()
    }
}
