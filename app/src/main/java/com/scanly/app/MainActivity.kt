package com.scanly.app

import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.scanly.app.data.Prefs
import com.scanly.app.ui.CameraScreen
import com.scanly.app.ui.CropScreen
import com.scanly.app.ui.DocScreen
import com.scanly.app.ui.EditorScreen
import com.scanly.app.ui.HomeScreen
import com.scanly.app.ui.MarkupScreen
import com.scanly.app.ui.OcrScreen
import com.scanly.app.ui.ScanlyTheme

class MainActivity : FragmentActivity() {
    private var unlocked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ScanlyTheme {
                if (Prefs.appLock && !unlocked) {
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Text("Scanly is locked") }
                        Button(onClick = { authenticate() }, modifier = Modifier.padding(bottom = 64.dp)) { Text("Unlock") }
                    }
                } else AppNav()
            }
        }
    }

    override fun onStart() { super.onStart(); if (Prefs.appLock && !unlocked) authenticate() }
    override fun onStop() { super.onStop(); if (Prefs.appLock) unlocked = false }

    private fun authenticate() {
        val strong = if (Build.VERSION.SDK_INT >= 30)
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        else BiometricManager.Authenticators.BIOMETRIC_WEAK
        if (BiometricManager.from(this).canAuthenticate(strong) != BiometricManager.BIOMETRIC_SUCCESS) { unlocked = true; return }
        val info = BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Scanly").setAllowedAuthenticators(strong)
            .apply { if (Build.VERSION.SDK_INT < 30) setNegativeButtonText("Cancel") }.build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { unlocked = true }
        }).authenticate(info)
    }
}

@androidx.compose.runtime.Composable
private fun AppNav() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = "home") {
        composable("home") { HomeScreen(nav) }
        composable("camera/{mode}?doc={doc}", listOf(
            navArgument("mode") { type = NavType.StringType },
            navArgument("doc") { type = NavType.StringType; nullable = true; defaultValue = null },
        )) { CameraScreen(nav, it.arguments?.getString("doc"), it.arguments?.getString("mode") ?: "batch") }
        composable("doc/{id}") { DocScreen(nav, it.arguments!!.getString("id")!!) }
        composable("edit/{doc}/{page}") { EditorScreen(nav, it.arguments!!.getString("doc")!!, it.arguments!!.getString("page")!!) }
        composable("crop/{doc}/{page}") { CropScreen(nav, it.arguments!!.getString("doc")!!, it.arguments!!.getString("page")!!) }
        composable("markup/{doc}/{page}") { MarkupScreen(nav, it.arguments!!.getString("doc")!!, it.arguments!!.getString("page")!!) }
        composable("ocr/{doc}/{page}") { OcrScreen(nav, it.arguments!!.getString("doc")!!, it.arguments!!.getString("page")!!) }
    }
}
