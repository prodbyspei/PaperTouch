package com.papertouch.reader.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
fun rememberAmbientLux(enabled: Boolean): State<Float> {
    val context = LocalContext.current
    val luxState = remember { mutableFloatStateOf(-1f) }

    DisposableEffect(enabled) {
        if (!enabled) {
            onDispose { }
        } else {
            val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
            val lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)

            if (lightSensor == null) {
                luxState.floatValue = -1f
                onDispose { }
            } else {
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        val value = event?.values?.firstOrNull() ?: return
                        // Ani sıçramaları engelleyen yumuşatma filtresi
                        luxState.floatValue = if (luxState.floatValue < 0f) {
                            value
                        } else {
                            luxState.floatValue * 0.85f + value * 0.15f
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }

                sensorManager.registerListener(
                    listener,
                    lightSensor,
                    SensorManager.SENSOR_DELAY_UI
                )

                onDispose {
                    sensorManager.unregisterListener(listener)
                }
            }
        }
    }

    return luxState
}

/**
 * Lux değerine göre doğal kağıt sıcaklığı (0.0 serin - 1.0 sıcak)
 */
fun computeAdaptiveWarmth(lux: Float, userBaseWarmth: Float): Float {
    if (lux < 0f) return userBaseWarmth
    val target = when {
        lux < 15f -> 0.88f     // Gece / loş oda -> sıcak kitap kağıdı
        lux < 120f -> 0.68f    // İç mekan -> krem roman kağıdı
        lux < 600f -> 0.45f    // Aydınlık oda -> doğal mat beyaz
        else -> 0.25f          // Güneş / dış mekan -> yüksek okunabilirlik
    }
    return (userBaseWarmth * 0.4f + target * 0.6f).coerceIn(0f, 1f)
}

/**
 * Lux değerine göre gözü yormayan, gerçek kitap yansımasına yakın ekran parlaklığı (0.12 - 0.95)
 */
fun computeAdaptiveBrightness(lux: Float): Float {
    if (lux < 0f) return -1f
    return when {
        lux <= 5f -> 0.12f                                          // Karanlık oda: kamaştırmayan kitap ışığı
        lux <= 30f -> 0.12f + ((lux - 5f) / 25f) * 0.13f            // Loş oda: %12 -> %25
        lux <= 150f -> 0.25f + ((lux - 30f) / 120f) * 0.20f         // Normal oda: %25 -> %45
        lux <= 500f -> 0.45f + ((lux - 150f) / 350f) * 0.25f        // Aydınlık oda: %45 -> %70
        else -> (0.70f + ((lux - 500f) / 1500f) * 0.25f).coerceAtMost(0.95f) // Dış mekan: %70 -> %95
    }
}
