package com.example.geohapticwakeup

import android.bluetooth.*
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.IBinder
import android.os.Looper
import android.os.Build
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.google.android.gms.location.*
import java.util.UUID

private var locationCallback: LocationCallback? = null
private lateinit var fusedLocationClient: FusedLocationProviderClient
class GeoWakeService : Service() {

    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private var hasTriggered = false
    private val TAG = "GeoWake"

    // SYNC THESE WITH ARDUINO
    private val SERVICE_UUID = UUID.fromString("8e52a601-38a4-4740-9a3d-4c3d82a4d3a1")
    private val CHARACTERISTIC_UUID = UUID.fromString("5c1f018e-6e8d-4f71-8f5a-c63e2b1d9c5a")

    override fun onCreate() {
        super.onCreate()
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // RESET states when a new location is confirmed
        hasTriggered = false

        val lat = intent?.getDoubleExtra("LAT", 0.0) ?: 0.0
        val lon = intent?.getDoubleExtra("LON", 0.0) ?: 0.0

        startForeground(1, createNotification("Monitoring 1000m Fence..."))
        startTracking(lat, lon)
        return START_STICKY
    }

    private fun startTracking(targetLat: Double, targetLon: Double) {
        // CRITICAL: Remove the old callback if it exists
        locationCallback?.let {
            fusedLocationClient.removeLocationUpdates(it)
        }

        // Create the new callback
        locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                val currentLoc = locationResult.lastLocation ?: return

                val results = FloatArray(1)
                Location.distanceBetween(
                    currentLoc.latitude, currentLoc.longitude,
                    targetLat, targetLon,
                    results
                )
                val currentDist = results[0]

                android.util.Log.d("GeoWake", "Distance to Target: $currentDist meters")

                if (currentDist <= 1000.0) {
                    if (!hasTriggered) {
                        hasTriggered = true
                        sendBleSignal("1")
                        updateNotification("WAKE UP! Destination Reached.")
                    }
                } else {
                    updateNotification("Monitoring... Distance: ${currentDist.toInt()}m")
                }
            }
        }

        // Start the new request
        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000).build()
        @SuppressLint("MissingPermission")
        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback!!, Looper.getMainLooper())
    }
    @SuppressLint("MissingPermission")
    private fun sendBleSignal(signal: String) {
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = bluetoothManager.adapter

        // Ensure device is named exactly "Geo-Wake-Band" in Arduino init
        val device = adapter.bondedDevices.find { it.name == "Geo-Wake-Band" }

        if (device == null) {
            Log.e(TAG, "FAIL: Geo-Wake-Band not found in Paired Devices!")
            hasTriggered = false // Reset so it tries again next GPS update
            return
        }

        Log.d(TAG, "Device found. Connecting to GATT...")
        device.connectGatt(this, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    Log.d(TAG, "GATT Connected. Discovering Services...")
                    gatt.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    Log.d(TAG, "GATT Disconnected.")
                    gatt.close()
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val service = gatt.getService(SERVICE_UUID)
                val characteristic = service?.getCharacteristic(CHARACTERISTIC_UUID)

                characteristic?.let { char ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(char, signal.toByteArray(), BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                    } else {
                        @Suppress("DEPRECATION")
                        char.value = signal.toByteArray()
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(char)
                    }
                    Log.d(TAG, "SUCCESS: Signal $signal sent to ESP32")
                } ?: Log.e(TAG, "FAIL: UUID Mismatch. Check Service/Char UUIDs!")
            }
        })
    }

    private fun createNotification(content: String): Notification {
        return NotificationCompat.Builder(this, "GEO_CHANNEL")
            .setContentTitle("Geo-Haptic Wake-Up")
            .setContentText(content)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(content: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(1, createNotification(content))
    }

    private fun createNotificationChannel() {
        val serviceChannel = NotificationChannel(
            "GEO_CHANNEL", "Geo Service", NotificationManager.IMPORTANCE_HIGH
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(serviceChannel)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}