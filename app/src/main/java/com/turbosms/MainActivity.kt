package com.turbosms

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.turbosms.databinding.ActivityMainBinding
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var deviceAdapter: DeviceAdapter
    private val devices = mutableListOf<DeviceInfo>()

    // UPDATED: Include all required permissions for dual SIM
    private val requiredPermissions = mutableListOf(
        Manifest.permission.SEND_SMS,
        Manifest.permission.READ_SMS,
        Manifest.permission.READ_PHONE_STATE,      // CRITICAL for dual SIM
        Manifest.permission.INTERNET,
        Manifest.permission.ACCESS_NETWORK_STATE,
        Manifest.permission.ACCESS_WIFI_STATE,
        Manifest.permission.WAKE_LOCK,
        Manifest.permission.RECEIVE_BOOT_COMPLETED
    ).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            add(Manifest.permission.READ_PHONE_NUMBERS)  // For reading SIM numbers
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.all { it.value }
        if (allGranted) {
            Toast.makeText(this, "All permissions granted! Dual SIM is ready.", Toast.LENGTH_SHORT).show()
            checkBatteryOptimization()
        } else {
            // Check which permissions were denied
            val deniedPermissions = permissions.filter { !it.value }.keys
            val message = buildString {
                append("Some permissions were denied:\n")
                deniedPermissions.forEach { perm ->
                    append("• ${perm.substringAfterLast('.')}\n")
                }
                append("\nDual SIM may not work correctly without these permissions.")
            }

            AlertDialog.Builder(this)
                .setTitle("Permissions Required")
                .setMessage(message)
                .setPositiveButton("Grant in Settings") { _, _ ->
                    openAppSettings()
                }
                .setNegativeButton("Continue Anyway", null)
                .show()
        }
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                SmsServerService.ACTION_STATUS_UPDATE -> {
                    val isRunning = intent.getBooleanExtra("isRunning", false)
                    val port = intent.getIntExtra("port", 9000)
                    updateServerStatus(isRunning, port)
                }
                SmsServerService.ACTION_DEVICE_UPDATE -> {
                    val deviceList = intent.getParcelableArrayListExtra<DeviceInfo>("devices")
                    deviceList?.let { updateDeviceList(it) }
                }
                SmsServerService.ACTION_SMS_STATS_UPDATE -> {
                    val sent = intent.getIntExtra("sent", 0)
                    val failed = intent.getIntExtra("failed", 0)
                    val pending = intent.getIntExtra("pending", 0)
                    updateSmsStats(sent, failed, pending)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupUI()
        checkPermissions()
        registerReceivers()

        if (SmsServerService.isRunning) {
            binding.switchServer.isChecked = true
            val port = getSharedPreferences("TurboSMS", MODE_PRIVATE).getInt("port", 9000)
            updateServerStatus(true, port)
        }
    }

    private fun setupUI() {
        setSupportActionBar(binding.toolbar)

        deviceAdapter = DeviceAdapter(devices)
        binding.rvDevices.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = deviceAdapter
        }

        binding.switchServer.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                // Check permissions before starting
                if (hasAllPermissions()) {
                    startServer()
                } else {
                    binding.switchServer.isChecked = false
                    Toast.makeText(this, "Please grant all permissions first", Toast.LENGTH_SHORT).show()
                    checkPermissions()
                }
            } else {
                stopServer()
            }
        }

        val savedPort = getSharedPreferences("TurboSMS", MODE_PRIVATE).getInt("port", 9000)
        if (savedPort != 9000) {
            binding.etPort.setText(savedPort.toString())
        }
    }

    private fun hasAllPermissions(): Boolean {
        return requiredPermissions.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun checkPermissions() {
        val permissionsToRequest = requiredPermissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (permissionsToRequest.isNotEmpty()) {
            // Show explanation dialog first
            AlertDialog.Builder(this)
                .setTitle("Permissions Required")
                .setMessage("""
                    This app requires the following permissions:
                    
                    • SMS - To send text messages
                    • Phone State - To detect and use dual SIM cards
                    • Network - To run the web interface
                    
                    Without these permissions, dual SIM selection will not work.
                """.trimIndent())
                .setPositiveButton("Grant Permissions") { _, _ ->
                    permissionLauncher.launch(permissionsToRequest.toTypedArray())
                }
                .setNegativeButton("Cancel", null)
                .show()
        } else {
            checkBatteryOptimization()
        }
    }

    private fun openAppSettings() {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            startActivity(this)
        }
    }

    private fun checkBatteryOptimization() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
            AlertDialog.Builder(this)
                .setTitle("Battery Optimization")
                .setMessage("To keep the server running in background, please disable battery optimization for this app.")
                .setPositiveButton("Settings") { _, _ ->
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                }
                .setNegativeButton("Later", null)
                .show()
        }
    }

    private fun registerReceivers() {
        val filter = IntentFilter().apply {
            addAction(SmsServerService.ACTION_STATUS_UPDATE)
            addAction(SmsServerService.ACTION_DEVICE_UPDATE)
            addAction(SmsServerService.ACTION_SMS_STATS_UPDATE)
        }
        LocalBroadcastManager.getInstance(this).registerReceiver(statusReceiver, filter)
    }

    private fun startServer() {
        val portText = binding.etPort.text.toString()
        val port = if (portText.isNotEmpty()) portText.toIntOrNull() ?: 9000 else 9000

        getSharedPreferences("TurboSMS", MODE_PRIVATE).edit()
            .putInt("port", port)
            .apply()

        val intent = Intent(this, SmsServerService::class.java).apply {
            action = SmsServerService.ACTION_START
            putExtra("port", port)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun stopServer() {
        val intent = Intent(this, SmsServerService::class.java).apply {
            action = SmsServerService.ACTION_STOP
        }
        startService(intent)
        updateServerStatus(false, 0)
    }

    private fun updateServerStatus(isRunning: Boolean, port: Int) {
        binding.apply {
            if (isRunning) {
                tvServerStatus.text = "Running on port $port"
                tvServerStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.server_on))
                layoutServerUrl.visibility = View.VISIBLE

                val ipAddress = getLocalIpAddress()
                tvServerUrl.text = "http://$ipAddress:$port"

                etPort.isEnabled = false
            } else {
                tvServerStatus.text = getString(R.string.server_stopped)
                tvServerStatus.setTextColor(ContextCompat.getColor(this@MainActivity, R.color.server_off))
                layoutServerUrl.visibility = View.GONE
                etPort.isEnabled = true
            }
        }
    }

    private fun updateDeviceList(deviceList: List<DeviceInfo>) {
        devices.clear()
        devices.addAll(deviceList)
        deviceAdapter.notifyDataSetChanged()

        binding.tvDeviceCount.text = devices.size.toString()
        binding.tvNoDevices.visibility = if (devices.isEmpty()) View.VISIBLE else View.GONE
        binding.rvDevices.visibility = if (devices.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateSmsStats(sent: Int, failed: Int, pending: Int) {
        binding.tvTotalSent.text = sent.toString()
        binding.tvTotalFailed.text = failed.toString()
        binding.tvTotalPending.text = pending.toString()
    }

    private fun getLocalIpAddress(): String {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is Inet4Address) {
                        return address.hostAddress ?: "0.0.0.0"
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return "0.0.0.0"
    }

    override fun onDestroy() {
        super.onDestroy()
        LocalBroadcastManager.getInstance(this).unregisterReceiver(statusReceiver)
    }
}