package com.motorolatweaks.app.compass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.sqrt

data class CompassReading(
    val magneticAzimuthDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val accuracy: Int,
    val magneticFieldUt: Float?,
    val sourceName: String
)

class CompassSensorEngine(private val context: Context) {

    companion object {
        fun hasMagnetometer(context: Context): Boolean {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return false
            return sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null ||
                sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null ||
                sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) != null
        }

        fun smoothAngleDeg(previous: Float?, target: Float, alpha: Float): Float {
            if (previous == null) return CompassManager.normalizeDegrees(target)
            var delta = target - previous
            while (delta > 180f) delta -= 360f
            while (delta < -180f) delta += 360f
            return CompassManager.normalizeDegrees(previous + alpha * delta)
        }

        suspend fun sampleSingleHeading(
            context: Context,
            timeoutMs: Long = 1600L
        ): CompassReading? {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return null
            val rotationSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
            val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            val magSensor = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

            if (rotationSensor == null && (accelSensor == null || magSensor == null)) {
                return null
            }

            var fallbackReading: CompassReading? = null
            val result = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont: CancellableContinuation<CompassReading?> ->
                    var sampleCount = 0
                    val accel = FloatArray(3)
                    val mag = FloatArray(3)
                    var hasAccel = false
                    var hasMag = false
                    val rMatrix = FloatArray(9)
                    val outMatrix = FloatArray(9)
                    val orientation = FloatArray(3)

                    val listener = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            when (event.sensor.type) {
                                Sensor.TYPE_ROTATION_VECTOR,
                                Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                                    SensorManager.getRotationMatrixFromVector(rMatrix, event.values)
                                    val reading = extractReading(
                                        context = context,
                                        rotationMatrix = rMatrix,
                                        outMatrix = outMatrix,
                                        orientation = orientation,
                                        accuracy = event.accuracy,
                                        magneticFieldUt = null,
                                        sourceName = event.sensor.name
                                    )
                                    fallbackReading = reading
                                    sampleCount++
                                    if (sampleCount >= 8 && event.accuracy >= SensorManager.SENSOR_STATUS_ACCURACY_LOW) {
                                        sm.unregisterListener(this)
                                        if (cont.isActive) cont.resume(reading)
                                    }
                                }

                                Sensor.TYPE_ACCELEROMETER -> {
                                    System.arraycopy(event.values, 0, accel, 0, 3)
                                    hasAccel = true
                                }

                                Sensor.TYPE_MAGNETIC_FIELD -> {
                                    System.arraycopy(event.values, 0, mag, 0, 3)
                                    hasMag = true
                                    if (hasAccel && SensorManager.getRotationMatrix(rMatrix, null, accel, mag)) {
                                        val magUt = sqrt(mag[0] * mag[0] + mag[1] * mag[1] + mag[2] * mag[2])
                                        val reading = extractReading(
                                            context = context,
                                            rotationMatrix = rMatrix,
                                            outMatrix = outMatrix,
                                            orientation = orientation,
                                            accuracy = event.accuracy,
                                            magneticFieldUt = magUt,
                                            sourceName = event.sensor.name
                                        )
                                        fallbackReading = reading
                                        sampleCount++
                                        if (sampleCount >= 8) {
                                            sm.unregisterListener(this)
                                            if (cont.isActive) cont.resume(reading)
                                        }
                                    }
                                }
                            }
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }

                    if (rotationSensor != null) {
                        sm.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
                    } else {
                        sm.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_GAME)
                        sm.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_GAME)
                    }

                    cont.invokeOnCancellation {
                        sm.unregisterListener(listener)
                    }
                }
            }
            return result ?: fallbackReading
        }

        private fun extractReading(
            context: Context,
            rotationMatrix: FloatArray,
            outMatrix: FloatArray,
            orientation: FloatArray,
            accuracy: Int,
            magneticFieldUt: Float?,
            sourceName: String
        ): CompassReading {
            val rotation = currentDisplayRotation(context)
            val (axisX, axisY) = when (rotation) {
                Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
            }
            SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, outMatrix)
            SensorManager.getOrientation(outMatrix, orientation)

            val azimuthDeg = CompassManager.normalizeDegrees((orientation[0] * 180f / PI.toFloat()))
            val pitchDeg = orientation[1] * 180f / PI.toFloat()
            val rollDeg = orientation[2] * 180f / PI.toFloat()

            return CompassReading(
                magneticAzimuthDeg = azimuthDeg,
                pitchDeg = pitchDeg,
                rollDeg = rollDeg,
                accuracy = accuracy,
                magneticFieldUt = magneticFieldUt,
                sourceName = sourceName
            )
        }

        @Suppress("DEPRECATION")
        private fun currentDisplayRotation(context: Context): Int {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val dm = context.getSystemService(DisplayManager::class.java)
                dm?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
            } else {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
            }
        }
    }

    fun observeReadings(): Flow<CompassReading> = callbackFlow {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        if (sm == null) {
            close()
            return@callbackFlow
        }

        val rotationSensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magSensor = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        if (rotationSensor == null && (accelSensor == null || magSensor == null)) {
            close()
            return@callbackFlow
        }

        val accel = FloatArray(3)
        val mag = FloatArray(3)
        var hasAccel = false
        var hasMag = false
        var lastMagUt: Float? = null
        var lastMagAccuracy: Int = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        val rMatrix = FloatArray(9)
        val outMatrix = FloatArray(9)
        val orientation = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        System.arraycopy(event.values, 0, mag, 0, 3)
                        hasMag = true
                        lastMagUt = sqrt(mag[0] * mag[0] + mag[1] * mag[1] + mag[2] * mag[2])
                        lastMagAccuracy = event.accuracy

                        if (rotationSensor == null && hasAccel &&
                            SensorManager.getRotationMatrix(rMatrix, null, accel, mag)
                        ) {
                            trySend(
                                extractReading(
                                    context = context,
                                    rotationMatrix = rMatrix,
                                    outMatrix = outMatrix,
                                    orientation = orientation,
                                    accuracy = event.accuracy,
                                    magneticFieldUt = lastMagUt,
                                    sourceName = event.sensor.name
                                )
                            )
                        }
                    }

                    Sensor.TYPE_ACCELEROMETER -> {
                        System.arraycopy(event.values, 0, accel, 0, 3)
                        hasAccel = true
                    }

                    Sensor.TYPE_ROTATION_VECTOR,
                    Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rMatrix, event.values)
                        val effectiveAccuracy = minOf(event.accuracy, lastMagAccuracy)
                        trySend(
                            extractReading(
                                context = context,
                                rotationMatrix = rMatrix,
                                outMatrix = outMatrix,
                                orientation = orientation,
                                accuracy = effectiveAccuracy,
                                magneticFieldUt = lastMagUt,
                                sourceName = event.sensor.name
                            )
                        )
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD) {
                    lastMagAccuracy = accuracy
                }
            }
        }

        if (rotationSensor != null) {
            sm.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        } else if (accelSensor != null) {
            sm.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
        }
        if (magSensor != null) {
            // Also observe magnetic field so we can report µT field strength & magnetometer accuracy
            sm.registerListener(listener, magSensor, SensorManager.SENSOR_DELAY_UI)
        }

        awaitClose {
            sm.unregisterListener(listener)
        }
    }
}
