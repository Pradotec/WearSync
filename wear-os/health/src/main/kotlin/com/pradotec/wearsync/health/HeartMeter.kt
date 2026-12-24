package com.pradotec.wearsync.health

import android.content.Context
import androidx.health.services.client.HealthServices
import androidx.health.services.client.MeasureCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.DeltaDataType
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

sealed interface HeartReading {
    data object Searching : HeartReading
    data object NotWorn : HeartReading
    data object Failed : HeartReading
    data class Beats(val bpm: Int) : HeartReading
}

/** Measures the heart rate for as long as the flow is collected. The sensor uses much power: only on screen. */
fun measureHeart(context: Context): Flow<HeartReading> = callbackFlow {
    trySend(HeartReading.Searching)
    val client = HealthServices.getClient(context).measureClient
    val callback = object : MeasureCallback {
        override fun onAvailabilityChanged(dataType: DeltaDataType<*, *>, availability: Availability) {
            when (availability) {
                DataTypeAvailability.UNAVAILABLE_DEVICE_OFF_BODY -> trySend(HeartReading.NotWorn)
                DataTypeAvailability.ACQUIRING -> trySend(HeartReading.Searching)
            }
        }

        override fun onDataReceived(data: DataPointContainer) {
            data.getData(DataType.HEART_RATE_BPM).lastOrNull { it.value > 0 }?.let { trySend(HeartReading.Beats(it.value.toInt())) }
        }

        override fun onRegistrationFailed(throwable: Throwable) {
            trySend(HeartReading.Failed)
        }
    }
    client.registerMeasureCallback(DataType.HEART_RATE_BPM, callback)
    awaitClose { client.unregisterMeasureCallbackAsync(DataType.HEART_RATE_BPM, callback) }
}.conflate()
