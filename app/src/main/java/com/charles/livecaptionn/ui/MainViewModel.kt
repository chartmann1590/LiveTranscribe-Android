package com.charles.livecaptionn.ui

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.charles.livecaptionn.BuildConfig
import com.charles.livecaptionn.compatibility.CompatibilityTier
import com.charles.livecaptionn.compatibility.DeviceCompatibilityChecker
import com.charles.livecaptionn.compatibility.DeviceSpecs
import com.charles.livecaptionn.di.AppContainer
import com.charles.livecaptionn.service.CaptionErrors
import com.charles.livecaptionn.settings.AudioSource
import com.charles.livecaptionn.settings.SttBackend
import com.charles.livecaptionn.settings.TranslationBackend
import com.charles.livecaptionn.speech.VoskModelInfo
import com.charles.livecaptionn.data.CaptionProfile
import com.charles.livecaptionn.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(
    private val container: AppContainer,
    application: Application
) : AndroidViewModel(application) {

    private val mutableState = MutableStateFlow(
        MainUiState(installedFromPlayStore = detectPlayStoreInstall())
    )
    val state: StateFlow<MainUiState> = mutableState.asStateFlow()

    private var hasInspectedSpecs = false
    private var cachedSpecsTier: CompatibilityTier? = null
    private var cachedSpecs: DeviceSpecs? = null

    init {
        viewModelScope.launch {
            container.settingsRepository.settingsFlow.collectLatest { settings ->
                val simulatedTier = settings.simulatedCompatibilityTier?.let { name ->
                    try { CompatibilityTier.valueOf(name) } catch (_: Throwable) { null }
                }
                val specs = if (hasInspectedSpecs && simulatedTier == cachedSpecsTier && cachedSpecs != null) {
                    cachedSpecs!!
                } else {
                    val inspected = withContext(Dispatchers.IO) {
                        DeviceCompatibilityChecker.inspect(getApplication(), simulatedTier)
                    }
                    cachedSpecsTier = simulatedTier
                    cachedSpecs = inspected
                    hasInspectedSpecs = true
                    inspected
                }
                var shouldShowUnsupported = mutableState.value.showUnsupportedModal

                if (specs.tier == CompatibilityTier.UNSUPPORTED) {
                    if (settings.sttBackend == SttBackend.LOCAL_VOSK || settings.translationBackend == TranslationBackend.ML_KIT) {
                        shouldShowUnsupported = true
                        viewModelScope.launch {
                            container.settingsRepository.update { curr ->
                                curr.copy(
                                    sttBackend = SttBackend.REMOTE_WHISPER,
                                    translationBackend = TranslationBackend.LIBRE_TRANSLATE
                                )
                            }
                        }
                    }
                }

                mutableState.value = mutableState.value.copy(
                    settings = settings,
                    uiLanguageCode = settings.uiLanguageCode,
                    onboardingComplete = settings.onboardingComplete,
                    micPermissionGranted = hasMicPermission(),
                    overlayPermissionGranted = hasOverlayPermission(),
                    deviceSpecs = specs,
                    showUnsupportedModal = shouldShowUnsupported
                )
            }
        }
        viewModelScope.launch {
            container.uiLocalization.state.collectLatest { l10n ->
                mutableState.value = mutableState.value.copy(
                    uiLanguageCode = l10n.languageCode,
                    uiLocalizationBusy = l10n.modelBusy,
                    uiLocalizationError = l10n.error,
                    uiLocalizationStage = l10n.stage,
                    uiLocalizationTranslated = l10n.translatedCount,
                    uiLocalizationTotal = l10n.translatedTotal
                )
            }
        }
        viewModelScope.launch { container.uiLocalization.restore() }
        viewModelScope.launch {
            container.runtimeStore.state.collectLatest { runtime ->
                mutableState.value = mutableState.value.copy(
                    runtime = runtime,
                    micPermissionGranted = hasMicPermission(),
                    overlayPermissionGranted = hasOverlayPermission()
                )
            }
        }
        viewModelScope.launch {
            container.languageCatalogStore.state.collectLatest { catalog ->
                mutableState.value = mutableState.value.copy(
                    libreLanguages = catalog.languages,
                    libreLoading = catalog.loading,
                    libreError = catalog.error
                )
            }
        }
        viewModelScope.launch {
            container.voskRegistry.models.collectLatest { models ->
                mutableState.value = mutableState.value.copy(voskModels = models)
            }
        }
        viewModelScope.launch {
            container.voskRegistry.downloadProgress.collectLatest { progress ->
                mutableState.value = mutableState.value.copy(voskDownloadProgress = progress)
            }
        }
        viewModelScope.launch {
            container.voskRegistry.downloadErrors.collectLatest { errors ->
                mutableState.value = mutableState.value.copy(voskDownloadErrors = errors)
            }
        }
        if (BuildConfig.GITHUB_SELF_UPDATE_ENABLED) {
            viewModelScope.launch {
                container.updateChecker.available.collectLatest { info ->
                    mutableState.value = mutableState.value.copy(availableUpdate = info)
                    if (info != null) container.updateNotifier.notifyIfNew(info)
                }
            }
            // One-shot check on launch so users see an update even before the periodic worker runs.
            viewModelScope.launch { container.updateChecker.check() }
        }
    }

    fun dismissUpdate() {
        container.updateChecker.dismiss()
    }

    fun openUpdateUrl(context: Context, info: UpdateInfo) {
        val target = info.apkDownloadUrl ?: info.releasePageUrl
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
        } catch (_: RuntimeException) {
        }
    }

    /**
     * Re-read both permissions — MainScreen calls this on every ON_RESUME,
     * which is exactly when the user returns from system settings. A fresh
     * overlay grant also clears the stale "overlay permission is required"
     * runtime error, so the control card stops contradicting the checked
     * permission rows under it.
     */
    fun refreshPermissionState() {
        val overlayGranted = hasOverlayPermission()
        container.runtimeStore.update {
            CaptionErrors.clearOverlayPermissionError(it, overlayGranted)
        }
        mutableState.value = mutableState.value.copy(
            micPermissionGranted = hasMicPermission(),
            overlayPermissionGranted = overlayGranted
        )
    }

    fun updateSource(code: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(sourceLanguageCode = code) } }
    }

    fun updateTarget(code: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(targetLanguageCode = code) } }
    }

    fun swapLanguages() {
        viewModelScope.launch {
            container.settingsRepository.update {
                it.copy(
                    sourceLanguageCode = it.targetLanguageCode,
                    targetLanguageCode = it.sourceLanguageCode
                )
            }
        }
    }

    fun updateAutoDetect(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(autoDetectSource = enabled) } }
    }

    fun updateTextSize(size: Float) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(textSizeSp = size) } }
    }

    fun updateOpacity(opacity: Float) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(overlayOpacity = opacity) } }
    }

    fun updateShowOriginal(show: Boolean) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(showOriginal = show) } }
    }

    fun updateSaveHistory(save: Boolean) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(saveHistory = save) } }
    }

    fun applyProfile(profile: CaptionProfile) {
        viewModelScope.launch {
            container.settingsRepository.update {
                it.copy(
                    sourceLanguageCode = profile.sourceLanguage,
                    targetLanguageCode = profile.targetLanguage,
                    textSizeSp = profile.textSizeSp,
                    showOriginal = profile.showOriginal
                )
            }
        }
    }

    fun updateOverlayTheme(themeId: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(overlayThemeId = themeId) } }
    }

    fun updateOverlayFont(fontId: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(overlayFontId = fontId) } }
    }

    fun updateBaseUrl(url: String) {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(serverBaseUrl = url) }
            container.languageCatalogStore.refresh()
        }
    }

    fun refreshLibreCatalog() {
        container.languageCatalogStore.refresh()
    }

    fun updateAudioSource(source: AudioSource) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(audioSource = source) } }
    }

    fun updateSttBackend(backend: SttBackend) {
        val specs = mutableState.value.deviceSpecs
        if (specs?.tier == CompatibilityTier.UNSUPPORTED && backend == SttBackend.LOCAL_VOSK) {
            mutableState.value = mutableState.value.copy(showUnsupportedModal = true)
            return
        }
        viewModelScope.launch { container.settingsRepository.update { it.copy(sttBackend = backend) } }
    }

    fun updateTranslationBackend(backend: TranslationBackend) {
        val specs = mutableState.value.deviceSpecs
        if (specs?.tier == CompatibilityTier.UNSUPPORTED && backend == TranslationBackend.ML_KIT) {
            mutableState.value = mutableState.value.copy(showUnsupportedModal = true)
            return
        }
        viewModelScope.launch { container.settingsRepository.update { it.copy(translationBackend = backend) } }
    }

    fun dismissUnsupportedModal() {
        mutableState.value = mutableState.value.copy(showUnsupportedModal = false)
    }

    fun dismissBorderlineWarning() {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(borderlineWarningDismissed = true) }
        }
    }

    fun resetBorderlineWarning() {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(borderlineWarningDismissed = false) }
        }
    }

    fun setSimulatedTier(tier: CompatibilityTier?) {
        viewModelScope.launch {
            container.settingsRepository.update {
                it.copy(
                    simulatedCompatibilityTier = tier?.name,
                    borderlineWarningDismissed = false
                )
            }
        }
    }

    fun openTutorial() {
        mutableState.value = mutableState.value.copy(showTutorial = true)
    }

    fun closeTutorial() {
        mutableState.value = mutableState.value.copy(showTutorial = false)
    }

    fun updateSttUrl(url: String) {
        viewModelScope.launch { container.settingsRepository.update { it.copy(sttBaseUrl = url) } }
    }

    /** Switches the on-device UI language (downloads ML Kit model + translates). */
    fun updateUiLanguage(code: String) {
        container.uiLocalization.select(code)
    }

    /** Completes first-launch onboarding, choosing the interface language. */
    fun completeOnboarding(languageCode: String) {
        viewModelScope.launch {
            container.settingsRepository.update { it.copy(onboardingComplete = true) }
            container.uiLocalization.select(languageCode)
        }
    }

    fun downloadVoskModel(model: VoskModelInfo) {
        viewModelScope.launch { container.voskRegistry.downloadAndInstall(model) }
    }

    fun deleteVoskModel(model: VoskModelInfo) {
        if (model.isBundled) return
        viewModelScope.launch { container.voskRegistry.uninstall(model.modelName) }
    }

    fun openOverlayPermissionSettings(context: Context) {
        // The package URI is worth sending, but it can't do what the UI
        // sweep hoped: since Android 11 the platform deliberately ignores
        // `package:` data on this action and always opens the top-level
        // "Display over other apps" list, so no intent lands a Pixel user
        // on LiveCaptionN's own toggle (developer.android.com, "Permissions
        // updates in Android 11"). It still helps on Android 9/10, which
        // minSdk 28 covers, and the permissions card now tells everyone
        // else to find the app in the list instead of leaving them to guess.
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        // Some OEM builds / Android Go devices ship no activity for the per-app overlay
        // screen (Crashlytics #154). Fall back to the generic overlay list, then to the
        // app's details page, then to Settings itself, instead of crashing.
        val fallbacks = listOf(
            intent,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (candidate in fallbacks) {
            try {
                context.startActivity(candidate)
                return
            } catch (_: ActivityNotFoundException) {
                // try the next one
            } catch (e: RuntimeException) {
                // Some OEM builds throw SecurityException / IllegalArgumentException
                // for restricted settings screens instead; a missing settings
                // page must never crash the app.
                Log.w("MainViewModel", "Overlay settings intent rejected: $candidate", e)
            }
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(getApplication())

    /**
     * Detects whether the current install came from the Play Store. Used to warn
     * those users before they switch to a GitHub release (which would break Play
     * auto-update and may run pre-release code). Sideloaded users see the normal
     * update banner with no warning.
     */
    private fun detectPlayStoreInstall(): Boolean {
        val context: Context = getApplication()
        val pm = context.packageManager
        val pkg = context.packageName
        return try {
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(pkg).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(pkg)
            }
            installer == PLAY_STORE_INSTALLER
        } catch (_: Throwable) {
            false
        }
    }

    private companion object {
        const val PLAY_STORE_INSTALLER = "com.android.vending"
    }
}
