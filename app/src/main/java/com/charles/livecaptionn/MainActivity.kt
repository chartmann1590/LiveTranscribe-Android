package com.charles.livecaptionn

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import com.charles.livecaptionn.review.PlayReviewHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.charles.livecaptionn.ads.AdUnits
import com.charles.livecaptionn.ads.BannerAd
import com.charles.livecaptionn.review.ReviewPrompter
import com.charles.livecaptionn.service.CaptionErrors
import com.charles.livecaptionn.service.CaptionForegroundService
import com.charles.livecaptionn.service.MediaProjectionHolder
import com.charles.livecaptionn.settings.AudioSource
import com.charles.livecaptionn.ui.HistoryScreen
import com.charles.livecaptionn.ui.MainScreen
import com.charles.livecaptionn.ui.MainViewModel
import com.charles.livecaptionn.ui.MainViewModelFactory
import com.charles.livecaptionn.ui.OnboardingScreen
import com.charles.livecaptionn.ui.l10n.UiStringsProvider
import kotlinx.coroutines.flow.first

class MainActivity : ComponentActivity() {

    private var showHistory by mutableStateOf(false)

    /** Stripe Checkout session ID carried back by the /checkout/success deep link (github flavor). */
    private var pendingCheckoutSessionId by mutableStateOf<String?>(null)

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCaptioning()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            MediaProjectionHolder.set(result.resultCode, result.data!!.clone() as Intent)
            startCaptionService(AudioSource.SYSTEM)
        } else {
            (application as LiveCaptionApp).container.runtimeStore.update {
                it.copy(
                    status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                    lastError = "System-audio capture permission was not granted."
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Play In-App Review - trigger after 3 launches
        lifecycleScope.launch {
            try {
                val shouldLaunch = withContext(Dispatchers.IO) {
                    val prefs = getSharedPreferences("play_review", MODE_PRIVATE)
                    val count = prefs.getInt("launch_count", 0) + 1
                    prefs.edit().putInt("launch_count", count).apply()
                    count >= 3 && count % 5 == 0
                }
                if (shouldLaunch) {
                    PlayReviewHelper.requestAndLaunch(this@MainActivity)
                }
            } catch (_: Exception) {}
        }

        val app = application as LiveCaptionApp
        pendingCheckoutSessionId = extractCheckoutSessionId(intent)
        setContent {
            val vm: MainViewModel = viewModel(factory = MainViewModelFactory(app.container, application))
            val settings by app.container.settingsRepository.settingsFlow
                .collectAsStateWithLifecycle(initialValue = null)
            val onboardingComplete = settings?.onboardingComplete ?: true
            UiStringsProvider(app.container) {
                MaterialTheme {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        if (!onboardingComplete) {
                            OnboardingScreen(
                                viewModel = vm,
                                onRequestAudioPermission = { requestAudioPermission() },
                                onOpenOverlaySettings = { vm.openOverlayPermissionSettings(this@MainActivity) },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
                                // Main content fills remaining space above the
                                // persistent banner ad at the bottom.
                                if (showHistory) {
                                    HistoryScreen(
                                        historyStore = app.container.transcriptHistory,
                                        onBack = { showHistory = false },
                                        modifier = Modifier.weight(1f)
                                    )
                                } else {
                                    MainScreen(
                                        viewModel = vm,
                                        onRequestAudioPermission = { requestAudioPermission() },
                                        onStart = { startCaptioning() },
                                        onStop = { stopCaptionService() },
                                        onOpenOverlaySettings = { vm.openOverlayPermissionSettings(this@MainActivity) },
                                        onHistory = { showHistory = true },
                                        pendingCheckoutSessionId = pendingCheckoutSessionId,
                                        onCheckoutSessionConsumed = { pendingCheckoutSessionId = null },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (AdUnits.ENABLED && AdUnits.BANNER.isNotBlank()) {
                                    BannerAd()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractCheckoutSessionId(intent)?.let { pendingCheckoutSessionId = it }
    }

    private fun extractCheckoutSessionId(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (data.scheme != "livecaptionn" || data.host != "premium-return") return null
        return data.getQueryParameter("session_id")
    }

    private fun requestAudioPermission() {
        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startCaptioning() {
        val app = application as LiveCaptionApp
        lifecycleScope.launch {
            if (!Settings.canDrawOverlays(this@MainActivity)) {
                app.container.runtimeStore.update {
                    it.copy(
                        status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                        lastError = CaptionErrors.OVERLAY_PERMISSION_REQUIRED
                    )
                }
                return@launch
            }
            val settings = app.container.settingsRepository.settingsFlow.first()
            when (settings.audioSource) {
                AudioSource.SYSTEM -> {
                    val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                    if (mpManager == null) {
                        app.container.runtimeStore.update {
                            it.copy(
                                status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                                lastError = "System audio capture is not supported on this device. Please switch to Microphone mode."
                            )
                        }
                        return@launch
                    }
                    try {
                        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            mpManager.createScreenCaptureIntent(
                                MediaProjectionConfig.createConfigForDefaultDisplay()
                            )
                        } else {
                            mpManager.createScreenCaptureIntent()
                        }
                        mediaProjectionLauncher.launch(captureIntent)
                    } catch (_: ActivityNotFoundException) {
                        app.container.runtimeStore.update {
                            it.copy(
                                status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                                lastError = "System audio capture is not supported on this device. Please switch to Microphone mode."
                            )
                        }
                    } catch (e: RuntimeException) {
                        app.container.runtimeStore.update {
                            it.copy(
                                status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                                lastError = "System audio capture is unavailable: ${e.message ?: e::class.java.simpleName}"
                            )
                        }
                    }
                }
                AudioSource.MIC -> {
                    val hasMic = ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        startCaptionService(AudioSource.MIC)
                    } else {
                        try {
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } catch (_: ActivityNotFoundException) {
                            app.container.runtimeStore.update {
                                it.copy(
                                    status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                                    lastError = "Permission prompt is unavailable on this device."
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun startCaptionService(audioSource: AudioSource) {
        val intent = Intent(this, CaptionForegroundService::class.java).apply {
            action = CaptionForegroundService.ACTION_START
            // Passed eagerly so the service can call startForeground() with the
            // correct service type synchronously inside Android's 5-second
            // post-startForegroundService deadline (DataStore reads were racing
            // it on slow devices, crashing the app).
            putExtra(CaptionForegroundService.EXTRA_AUDIO_SOURCE, audioSource.name)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (t: Throwable) {
            (application as LiveCaptionApp).container.runtimeStore.update {
                it.copy(
                    status = com.charles.livecaptionn.speech.RecognitionStatus.ERROR,
                    lastError = "Could not start caption service: ${t.message ?: t::class.java.simpleName}"
                )
            }
        }
    }

    private fun stopCaptionService() {
        val intent = Intent(this, CaptionForegroundService::class.java).apply {
            action = CaptionForegroundService.ACTION_STOP
        }
        startService(intent)
        ReviewPrompter.onCaptioningSessionCompleted(this)
    }
}
