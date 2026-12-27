package com.example.soundofsport.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.example.soundofsport.engine.TrailEngineCoordinator
import com.example.soundofsport.engine.model.SensorAvailability
import com.example.soundofsport.engine.model.SensorSnapshot
import com.example.soundofsport.engine.model.TrailEngineOutput
import com.example.soundofsport.engine.model.Vec3
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android hardware sensor bridge.
 * Reads accelerometer, linear acceleration, gyroscope, and barometer (if present),
 * feeds every sample at full sensor rate (~50 Hz) into TrailEngineCoordinator,
 * and publishes throttled UI updates (~30 Hz, immediate on phase transitions).
 */
class AndroidSensorSource(
    context: Context,
    private val coordinator: TrailEngineCoordinator = TrailEngineCoordinator(),
) : SensorEventListener {

    private val sensorManager =
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val linearAcceleration: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val barometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)

    val availability = SensorAvailability(
        hasAccelerometer = accelerometer != null,
        hasLinearAcceleration = linearAcceleration != null,
        hasGyroscope = gyroscope != null,
        hasBarometer = barometer != null,
    )

    private var latestAccel = Vec3()
    private var latestLinearAccel = Vec3()
    private var latestGyro = Vec3()
    private var latestPressureHpa: Float? = null

    // High-pass fallback gravity estimate when device lacks virtual TYPE_LINEAR_ACCELERATION
    private val fallbackGravity = FloatArray(3)
    private var hasFallbackGravityInit = false

    private var lastUiEmitMs = 0L
    private var isRegistered = false

    private val _state = MutableStateFlow(
        TrailEngineOutput(
            snapshot = SensorSnapshot(availability = availability),
        ),
    )
    val state: StateFlow<TrailEngineOutput> = _state.asStateFlow()

    fun start() {
        if (isRegistered) return
        val delay = SensorManager.SENSOR_DELAY_GAME
        accelerometer?.let { sensorManager.registerListener(this, it, delay) }
        linearAcceleration?.let { sensorManager.registerListener(this, it, delay) }
        gyroscope?.let { sensorManager.registerListener(this, it, delay) }
        barometer?.let { sensorManager.registerListener(this, it, delay) }
        isRegistered = true
    }

    fun stop() {
        if (!isRegistered) return
        sensorManager.unregisterListener(this)
        isRegistered = false
    }

    fun resetPeaks() {
        coordinator.resetPeaks()
        val current = _state.value
        _state.value = current.copy(
            gravity = current.gravity.copy(
                minAccelSinceReset = null,
                maxAccelSinceReset = null,
                longestFreeFallMsSinceReset = 0L,
                lastJumpDurationMs = 0L,
                lastLandingImpactMps2 = 0f,
                isLandingDropActive = false,
                dropBoost = 0f,
            ),
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        val nowMs = SystemClock.elapsedRealtime()
        var shouldProcessFrame = false

        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                latestAccel = Vec3(x, y, z)

                if (!availability.hasLinearAcceleration) {
                    if (!hasFallbackGravityInit) {
                        fallbackGravity[0] = x
                        fallbackGravity[1] = y
                        fallbackGravity[2] = z
                        hasFallbackGravityInit = true
                    } else {
                        val alpha = 0.8f
                        fallbackGravity[0] = (alpha * fallbackGravity[0]) + ((1f - alpha) * x)
                        fallbackGravity[1] = (alpha * fallbackGravity[1]) + ((1f - alpha) * y)
                        fallbackGravity[2] = (alpha * fallbackGravity[2]) + ((1f - alpha) * z)
                    }
                    latestLinearAccel = Vec3(
                        x = x - fallbackGravity[0],
                        y = y - fallbackGravity[1],
                        z = z - fallbackGravity[2],
                    )
                }
                shouldProcessFrame = true
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                latestLinearAccel = Vec3(event.values[0], event.values[1], event.values[2])
            }

            Sensor.TYPE_GYROSCOPE -> {
                latestGyro = Vec3(event.values[0], event.values[1], event.values[2])
            }

            Sensor.TYPE_PRESSURE -> {
                latestPressureHpa = event.values[0]
            }
        }

        if (shouldProcessFrame) {
            val snapshot = SensorSnapshot(
                timestampMs = nowMs,
                accelerometer = latestAccel,
                linearAcceleration = latestLinearAccel,
                gyroscope = latestGyro,
                pressureHpa = latestPressureHpa,
                availability = availability,
            )
            val output = coordinator.process(snapshot)

            val phaseChanged = output.audioMix.ridePhase != _state.value.audioMix.ridePhase
            if (phaseChanged || (nowMs - lastUiEmitMs) >= 33L) {
                lastUiEmitMs = nowMs
                _state.value = output
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Not needed for current telemetry
    }
}
