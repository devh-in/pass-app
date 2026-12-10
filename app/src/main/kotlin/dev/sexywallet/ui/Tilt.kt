package dev.sexywallet.ui

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext

/**
 * Device tilt relative to how the phone is being held, in -1..1 on both axes.
 * The rest pose re-centres slowly, so cards react to movement and settle when you hold still.
 */
@Composable
fun rememberTilt(enabled: Boolean = true): State<Offset> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(Offset.Zero) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled, lifecycle) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            var bx = Float.NaN
            var by = 0f
            var sx = 0f
            var sy = 0f
            override fun onSensorChanged(e: SensorEvent) {
                val gx = e.values[0] / SensorManager.GRAVITY_EARTH
                val gy = e.values[1] / SensorManager.GRAVITY_EARTH
                if (bx.isNaN()) { bx = gx; by = gy }
                bx += (gx - bx) * 0.012f
                by += (gy - by) * 0.012f
                sx += ((gx - bx) - sx) * 0.18f
                sy += ((gy - by) - sy) * 0.18f
                val next = Offset((sx * 2.6f).coerceIn(-1f, 1f), (sy * 2.6f).coerceIn(-1f, 1f))
                // sensor noise never settles; only publish real movement, so a still phone draws no frames
                val cur = state.value
                if (kotlin.math.abs(next.x - cur.x) > 0.006f || kotlin.math.abs(next.y - cur.y) > 0.006f) state.value = next
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        // listen only while the screen is in front
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME ->
                    if (sensor != null && enabled) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> sm?.unregisterListener(listener)
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); sm?.unregisterListener(listener) }
    }
    return state
}
