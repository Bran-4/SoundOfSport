package com.example.soundofsport.engine.model

import kotlin.math.sqrt

/**
 * Pure Kotlin 3D vector (platform-independent for future iOS/Swift port).
 */
data class Vec3(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
) {
    val magnitude: Float
        get() = sqrt((x * x) + (y * y) + (z * z))

    fun dot(other: Vec3): Float = (x * other.x) + (y * other.y) + (z * other.z)

    fun normalized(): Vec3 {
        val mag = magnitude
        return if (mag > 1e-5f) Vec3(x / mag, y / mag, z / mag) else Vec3()
    }
}

/**
 * Reports which hardware/virtual sensors are available on the current device.
 */
data class SensorAvailability(
    val hasAccelerometer: Boolean = false,
    val hasLinearAcceleration: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasBarometer: Boolean = false,
)

/**
 * Single platform-independent sensor frame produced by the device sensor layer.
 */
data class SensorSnapshot(
    val timestampMs: Long = 0L,
    val accelerometer: Vec3 = Vec3(),
    val linearAcceleration: Vec3 = Vec3(),
    val gyroscope: Vec3 = Vec3(),
    val pressureHpa: Float? = null,
    val availability: SensorAvailability = SensorAvailability(),
)
