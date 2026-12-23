// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

import android.annotation.TargetApi
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener

/**
 * Reports that the phone is being carried or driven somewhere. The significant motion sensor runs
 * in the sensor hub while the processor sleeps, so waiting for it costs next to nothing. It fires
 * once and then has to be armed again.
 */
@TargetApi(18)
internal class MovementTrigger(context: Context, private val onMovement: () -> Unit) : TriggerEventListener() {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    private var armed = false

    /** Returns false when the phone has no such sensor or refuses it. */
    fun arm(): Boolean {
        if (!armed && sensor != null) armed = sensorManager.requestTriggerSensor(this, sensor)
        return armed
    }

    fun disarm() {
        if (armed) sensorManager.cancelTriggerSensor(this, sensor)
        armed = false
    }

    override fun onTrigger(event: TriggerEvent?) {
        armed = false
        onMovement()
    }
}
