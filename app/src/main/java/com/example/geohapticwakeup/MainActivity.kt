package com.example.geohapticwakeup

import android.content.*
import android.graphics.Color
import android.location.Geocoder
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import java.util.*

class MainActivity : AppCompatActivity() {

    private lateinit var map: MapView
    private lateinit var etSearch: EditText
    private lateinit var btnPrimary: Button
    private lateinit var btnStop: Button
    private lateinit var tvStatus: TextView
    private var selectedPoint: GeoPoint? = null

    private val alarmReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "ALARM_RINGING") {
                btnStop.visibility = View.VISIBLE //
                tvStatus.text = "Status: ALARM RINGING!"
                tvStatus.setTextColor(Color.RED)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        setContentView(R.layout.activity_main)

        map = findViewById(R.id.map)
        etSearch = findViewById(R.id.etSearch)
        tvStatus = findViewById(R.id.tvStatus)
        btnPrimary = findViewById(R.id.btnStart)
        btnStop = findViewById(R.id.btnStopAlarm)

        setupMap()
        setupSearch()
        setupManualPinning()

        btnPrimary.setOnClickListener {
            when (btnPrimary.text.toString()) {
                "Confirm Destination" -> {
                    selectedPoint?.let {
                        startGeoWakeService(it)
                        btnPrimary.text = "New Destination" //
                        tvStatus.text = "Status: Monitoring..."
                    }
                }
                "New Destination" -> resetToIdle()
            }
        }

        btnStop.setOnClickListener {
            stopService(Intent(this, GeoWakeService::class.java))
            btnStop.visibility = View.GONE //
            tvStatus.text = "Status: Alarm Stopped"
        }

        registerReceiver(alarmReceiver, IntentFilter("ALARM_RINGING"), Context.RECEIVER_NOT_EXPORTED)
    }

    private fun setupMap() {
        map.setMultiTouchControls(true)
        // Sholinganallur Center
        val startPoint = GeoPoint(12.8760, 80.2212)
        map.controller.setZoom(15.0)
        map.controller.setCenter(startPoint)
    }

    private fun updateMapVisuals(point: GeoPoint) {
        map.overlays.removeIf { it is Marker || it is Polygon }

        // 1. ADD THE PIN
        val marker = Marker(map)
        marker.position = point
        marker.icon = ContextCompat.getDrawable(this, R.drawable.ic_location_pin)
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        marker.infoWindow = null
        marker.setOnMarkerClickListener { _, _ -> true }
        map.overlays.add(marker)

        // 2. ADD THE 1KM BLUE FENCE
        val circle = Polygon(map)
        circle.points = Polygon.pointsAsCircle(point, 1000.0) // 1000m = 1km
        circle.fillPaint.color = Color.argb(50, 66, 133, 244) // Transparent Blue
        circle.outlinePaint.color = Color.parseColor("#4285F4") // Solid Blue Border
        circle.outlinePaint.strokeWidth = 3f
        map.overlays.add(circle)

        map.invalidate()
    }

    private fun performSearch(locationName: String) {
        val geocoder = Geocoder(this, Locale.getDefault())
        try {
            val addresses = geocoder.getFromLocationName(locationName, 1)
            if (!addresses.isNullOrEmpty()) {
                val address = addresses[0]
                val targetPoint = GeoPoint(address.latitude, address.longitude)
                selectedPoint = targetPoint
                updateMapVisuals(targetPoint) // Adds pin AND fence
                map.controller.animateTo(targetPoint)
                btnPrimary.text = "Confirm Destination" //
            }
        } catch (e: Exception) { e.printStackTrace() }
    }

    private fun setupManualPinning() {
        val mReceive = object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                if (btnPrimary.text != "New Destination") {
                    selectedPoint = p
                    updateMapVisuals(p) // Adds pin AND fence
                    btnPrimary.text = "Confirm Destination" //
                }
                return true
            }
            override fun longPressHelper(p: GeoPoint): Boolean = false
        }
        map.overlays.add(MapEventsOverlay(mReceive))
    }

    private fun setupSearch() {
        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val locationName = etSearch.text.toString()
                if (locationName.isNotEmpty()) {
                    performSearch(locationName)
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
                }
                true
            } else false
        }
    }

    private fun startGeoWakeService(point: GeoPoint) {
        val serviceIntent = Intent(this, GeoWakeService::class.java)

        // Use the 'point' passed into the function instead of the missing variables
        serviceIntent.putExtra("LAT", point.latitude)
        serviceIntent.putExtra("LON", point.longitude)

        startForegroundService(serviceIntent)
    }

    private fun resetToIdle() {
        map.overlays.removeIf { it is Marker || it is Polygon }
        map.invalidate()
        btnPrimary.text = "Set Home & Start" //
        btnStop.visibility = View.GONE
        selectedPoint = null
        tvStatus.text = "Status: Waiting for Destination"
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(alarmReceiver)
    }
}