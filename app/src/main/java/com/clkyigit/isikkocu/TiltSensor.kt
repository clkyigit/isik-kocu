package com.clkyigit.isikkocu

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlin.math.atan2
import kotlin.math.sqrt

/** Telefonun eğimini (su terazisi) yerçekimi sensöründen okur. */
@Composable
fun rememberTilt(): State<Tilt> {
    val context = LocalContext.current
    val state = remember { mutableStateOf(Tilt()) }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(SensorManager::class.java)
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val isGravity = sensor?.type == Sensor.TYPE_GRAVITY
        var gx = 0f; var gy = 9.81f; var gz = 0f

        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val a = if (isGravity) 1f else 0.15f // ivmeölçerde alçak geçiren filtre
                gx += a * (e.values[0] - gx)
                gy += a * (e.values[1] - gy)
                gz += a * (e.values[2] - gz)
                val roll = Math.toDegrees(atan2(gx.toDouble(), gy.toDouble())).toFloat()
                val fromVertical = Math.toDegrees(
                    atan2(gz.toDouble(), sqrt((gx * gx + gy * gy).toDouble()))
                ).toFloat()
                state.value = Tilt(roll, fromVertical)
            }
            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }
    return state
}
