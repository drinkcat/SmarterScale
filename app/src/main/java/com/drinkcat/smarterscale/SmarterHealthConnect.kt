package com.drinkcat.smarterscale

import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.Mass
import androidx.lifecycle.coroutineScope
import kotlinx.coroutines.launch
import java.time.ZonedDateTime

enum class WeightUnit {
    KG, LB;

    override fun toString(): String {
        return when(this) {
            KG -> "kg"
            LB -> "lb"
        }
    }

    companion object {
        fun fromString(s: String): WeightUnit {
            return when(s) {
                "kg" -> KG
                "lb" -> LB
                else -> throw IllegalArgumentException("Invalid weight string $s.")
            }
        }
    }
}

class SmarterHealthConnect(private val context: ComponentActivity) {
    private final val TAG = "SmarterHealthConnect"

    private val healthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    private val permissions = setOf(
        HealthPermission.getWritePermission(WeightRecord::class),
    )

    private var init = false
    private lateinit var requestPermissions: ActivityResultLauncher<Set<String>>

    fun init() {
        val availabilityStatus = HealthConnectClient.getSdkStatus(context)
        if (availabilityStatus != HealthConnectClient.SDK_AVAILABLE) {
            Log.e(TAG, "Health connect not available!")
            Toast.makeText(context, "Health connect not available!", Toast.LENGTH_LONG).show()
            return
        }

        val requestPermissionActivityContract = PermissionController.createRequestPermissionResultContract()

        requestPermissions = context.registerForActivityResult(requestPermissionActivityContract) { granted ->
            if (granted.containsAll(permissions)) {
                Log.d(TAG, "Health connect permissions granted!")
                context.lifecycle.coroutineScope.launch { writeWeightInputCallback() }
            } else {
                Log.d(TAG, "Health connect permissions denied!")
                Toast.makeText(context, "Health connect permissions denied!", Toast.LENGTH_LONG).show()
            }
        }

        init = true;
    }

    private suspend fun checkOrRequestPermissions(): Boolean {
        if (!init)
            return false

        val granted = healthConnectClient.permissionController.getGrantedPermissions()
        if (granted.containsAll(permissions)) {
            Log.d(TAG, "Health connect permissions all good!")
            return true
        } else {
            requestPermissions.launch(permissions)
            return false
        }
    }

    /* Saved weight for callback */
    private var mWeightInput: Mass? = null
    private var mWeightLabel: String? = null
    /**
     * Writes [WeightRecord] to Health Connect.
     */
    private suspend fun writeWeightInputCallback() {
        val weightInput = mWeightInput ?: return
        val label = mWeightLabel ?: "weight"

        val time = ZonedDateTime.now().withNano(0)
        val weightRecord = WeightRecord(
            weight = weightInput,
            time = time.toInstant(),
            zoneOffset = time.offset,
            metadata = Metadata(recordingMethod = Metadata.RECORDING_METHOD_MANUAL_ENTRY)
        )
        val records = listOf(weightRecord)
        try {
            healthConnectClient.insertRecords(records)
            val msg = "Recorded $label to Health Connect!"
            Log.d(TAG, msg)
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Log.d(TAG, "Error inserting record: $e")
            Toast.makeText(context, "Error inserting record: $e", Toast.LENGTH_LONG).show()
        }

        mWeightInput = null
        mWeightLabel = null
    }

    /**
     * Writes [WeightRecord] to Health Connect.
     */
    suspend fun writeWeightInput(weightInput: Double, unit: WeightUnit) {
        if (!init)
            return

        mWeightInput = when(unit) {
            WeightUnit.KG -> Mass.kilograms(weightInput)
            WeightUnit.LB -> Mass.pounds(weightInput)
        }
        mWeightLabel = "$weightInput $unit"
        if (checkOrRequestPermissions()) {
            writeWeightInputCallback()
        } /* else: ActivityResult will launch the callback. */
    }
}