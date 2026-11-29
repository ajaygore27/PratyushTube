package com.pratyush.tube

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.pratyush.tube.ui.KioskController
import com.pratyush.tube.ui.PratyushTubeApp
import com.pratyush.tube.ui.PratyushTubeTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private val kiosk = object : KioskController {
        override fun lock() {
            try {
                startLockTask()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Could not pin the screen.", Toast.LENGTH_LONG).show()
            }
        }

        override fun unlock() {
            try {
                stopLockTask()
            } catch (e: Exception) {
                // Not pinned; nothing to do.
            }
        }

        override fun openSecuritySettings() {
            try {
                startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }

        override fun pinningLikelyEnabled(): Boolean = try {
            Settings.System.getInt(contentResolver, "lock_to_app_enabled", 0) == 1
        } catch (e: Exception) {
            false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PratyushTubeTheme {
                PratyushTubeApp(vm = vm, kiosk = kiosk)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onAppResumed()
    }
}
