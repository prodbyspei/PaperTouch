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

/**
 * Cihazın ortam ışığı sensörünü (lux) dinler.
 * Karanlık ortamda daha sıcak/yumuşak kağıt, gün ışığında daha ferah/beyaz kağıt önerisi üretir.
 */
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
                        // Ani sıçramaları önlemek için hafif yumuşatma (low-pass filter)
                        luxState.floatValue = if (luxState.floatValue < 0f) {
                            value
                        } else {
                            luxState.floatValue * 0.8f + value * 0.2f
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
 * Lux değerine göre ideal kağıt sıcaklığı (0.0 soğuk - 1.0 sıcak) hesaplar.
 */
fun computeAdaptiveWarmth(lux: Float, userBaseWarmth: Float): Float {
    if (lux < 0f) return userBaseWarmth
    val target = when {
        lux < 15f -> 0.88f     // Gece / loş oda -> sıcak sarımsı kitap kağıdı
        lux < 120f -> 0.68f    // İç mekan -> dengeli krem kağıt
        lux < 600f -> 0.45f    // Aydınlık oda -> doğal mat beyaz
        else -> 0.25f          // Güneş / dış mekan -> yüksek okunabilirlikli serin kağıt
    }
    return (userBaseWarmth * 0.4f + target * 0.6f).coerceIn(0f, 1f)
}
