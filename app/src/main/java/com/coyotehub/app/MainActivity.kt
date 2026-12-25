package com.coyotehub.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.coyotehub.app.ui.CoyoteHubRoot
import com.coyotehub.app.ui.MainViewModel
import com.coyotehub.app.ui.theme.CoyoteHubTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val app = application as CoyoteHubApp
        val btGranted = results[Manifest.permission.BLUETOOTH_SCAN] == true ||
            results[Manifest.permission.BLUETOOTH_CONNECT] == true
        if (btGranted && app.groupController.settings.autoDiscoveryEnabled) {
            app.groupController.startDiscovery()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestModernPermissions()
        handleUsbIntent(intent)

        setContent {
            CoyoteHubTheme {
                val vm: MainViewModel = viewModel()
                CoyoteHubRoot(
                    viewModel = vm,
                    onRequestAudioPermission = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                    },
                    onRequestBluetoothPermissions = {
                        requestModernPermissions()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbIntent(intent)
    }

    private fun handleUsbIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val app = application as CoyoteHubApp
            app.groupController.usbTransport.attachIfPermitted(app.groupController.settings.usbBaudRate)
        }
    }

    private fun requestModernPermissions() {
        val required = buildList {
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (required.isNotEmpty()) {
            permissionLauncher.launch(required.toTypedArray())
        }
    }
}
