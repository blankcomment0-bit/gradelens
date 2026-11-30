package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.camera.core.CameraSelector
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.camera.view.PreviewView
import com.example.R
import com.example.camera.CineGradeCameraController
import com.example.camera.GlColorGradeProcessor
import com.example.data.CineGradeDatabase
import com.example.data.CineGradeRepository
import com.example.data.RecordedClipEntity
import com.example.grading.ColorGradeExtractor
import com.example.grading.ColorGradeProfile
import com.example.grading.FineTuneAdjustments
import com.example.grading.LookSourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class StudioSheet {
    NONE,
    INSPECTOR,
    CLIPS_GALLERY
}

data class CineGradeUiState(
    val builtInLooks: List<ColorGradeProfile> = emptyList(),
    val savedLooks: List<ColorGradeProfile> = emptyList(),
    val activeProfile: ColorGradeProfile = ColorGradeExtractor.createOriginalProfile(),
    val adjustments: FineTuneAdjustments = FineTuneAdjustments(),
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val torchEnabled: Boolean = false,
    val micEnabled: Boolean = true,
    val splitCompare: Boolean = false,
    val isRecording: Boolean = false,
    val recordingDurationMs: Long = 0L,
    val isExtractingPhoto: Boolean = false,
    val recordedClips: List<RecordedClipEntity> = emptyList(),
    val activeSheet: StudioSheet = StudioSheet.NONE,
    val playingClip: RecordedClipEntity? = null,
    val statusMessage: String? = null
) {
    val allLooks: List<ColorGradeProfile>
        get() {
            val original = builtInLooks.firstOrNull { it.sourceType == LookSourceType.ORIGINAL }
            val otherBuiltIn = builtInLooks.filter { it.sourceType != LookSourceType.ORIGINAL }
            return buildList {
                if (original != null) add(original)
                addAll(savedLooks)
                addAll(otherBuiltIn)
            }
        }
}

class CineGradeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CineGradeRepository(
        CineGradeDatabase.getInstance(application).cineGradeDao()
    )
    private val glProcessor = GlColorGradeProcessor()
    val cameraController = CineGradeCameraController(application, glProcessor)

    private val internalState = MutableStateFlow(CineGradeUiState())

    val uiState: StateFlow<CineGradeUiState> = combine(
        internalState,
        repository.savedLooks,
        repository.recordedClips
    ) { state, savedLooks, clips ->
        state.copy(
            savedLooks = savedLooks,
            recordedClips = clips
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CineGradeUiState()
    )

    init {
        loadBuiltInLooks()
    }

    private fun loadBuiltInLooks() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val builtIns = withContext(Dispatchers.Default) {
                listOf(
                    ColorGradeExtractor.createOriginalProfile(),
                    ColorGradeExtractor.extractFromResource(
                        context = ctx,
                        id = "builtin_teal_orange",
                        name = "Teal & Orange",
                        resId = R.drawable.img_look_teal_orange
                    ),
                    ColorGradeExtractor.extractFromResource(
                        context = ctx,
                        id = "builtin_golden_film",
                        name = "Golden Film",
                        resId = R.drawable.img_look_golden_film
                    ),
                    ColorGradeExtractor.extractFromResource(
                        context = ctx,
                        id = "builtin_neon_noir",
                        name = "Neon Noir",
                        resId = R.drawable.img_look_neon_noir
                    )
                )
            }
            val defaultLook = builtIns.getOrElse(1) { builtIns.first() }
            glProcessor.updateLut(defaultLook.lutBytes)
            glProcessor.updateAdjustments(internalState.value.adjustments)
            internalState.update {
                it.copy(
                    builtInLooks = builtIns,
                    activeProfile = defaultLook
                )
            }
        }
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        cameraController.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            lensFacing = internalState.value.lensFacing,
            onError = { msg -> showStatus(msg) }
        )
    }

    fun selectLook(profile: ColorGradeProfile) {
        glProcessor.updateLut(profile.lutBytes)
        val newAdj = if (profile.sourceType == LookSourceType.ORIGINAL) {
            FineTuneAdjustments(intensity = 0f)
        } else {
            val prevIntensity = internalState.value.adjustments.intensity
            FineTuneAdjustments(
                intensity = if (prevIntensity < 0.05f) 0.90f else prevIntensity
            )
        }
        glProcessor.updateAdjustments(newAdj)
        internalState.update {
            it.copy(
                activeProfile = profile,
                adjustments = newAdj
            )
        }
    }

    fun onPhotoPicked(uri: Uri) {
        viewModelScope.launch {
            internalState.update { it.copy(isExtractingPhoto = true) }
            val ctx = getApplication<Application>()
            val customCount = uiState.value.savedLooks.size + 1
            val extracted = withContext(Dispatchers.Default) {
                ColorGradeExtractor.extractFromUri(
                    context = ctx,
                    uri = uri,
                    customName = "Photo Look $customCount"
                )
            }
            if (extracted != null) {
                repository.saveLook(extracted, extracted.name)
                val savedVersion = extracted.copy(isSavedPreset = true)
                val newAdj = FineTuneAdjustments(intensity = 0.92f)
                glProcessor.updateLut(savedVersion.lutBytes)
                glProcessor.updateAdjustments(newAdj)
                internalState.update {
                    it.copy(
                        isExtractingPhoto = false,
                        activeProfile = savedVersion,
                        adjustments = newAdj,
                        statusMessage = "Applied grade from photo"
                    )
                }
            } else {
                internalState.update {
                    it.copy(
                        isExtractingPhoto = false,
                        statusMessage = "Could not read selected photo"
                    )
                }
            }
        }
    }

    fun updateAdjustments(adjustments: FineTuneAdjustments) {
        glProcessor.updateAdjustments(adjustments)
        internalState.update { it.copy(adjustments = adjustments) }
    }

    fun resetFineTune() {
        val reset = FineTuneAdjustments(intensity = 0.90f)
        glProcessor.updateAdjustments(reset)
        internalState.update { it.copy(adjustments = reset) }
    }

    fun renameAndSaveActiveLook(newName: String) {
        val current = internalState.value.activeProfile
        if (current.sourceType != LookSourceType.CUSTOM_PHOTO) return
        val cleanName = newName.trim().ifEmpty { current.name }
        viewModelScope.launch {
            repository.saveLook(current, cleanName)
            internalState.update {
                it.copy(
                    activeProfile = current.copy(name = cleanName, isSavedPreset = true),
                    statusMessage = "Saved \"$cleanName\""
                )
            }
        }
    }

    fun deleteSavedLook(look: ColorGradeProfile) {
        if (look.sourceType != LookSourceType.CUSTOM_PHOTO) return
        viewModelScope.launch {
            repository.deleteLook(look.id)
            if (internalState.value.activeProfile.id == look.id) {
                val fallback = internalState.value.builtInLooks.firstOrNull()
                    ?: ColorGradeExtractor.createOriginalProfile()
                selectLook(fallback)
            }
            showStatus("Deleted \"${look.name}\"")
        }
    }

    fun toggleSplitCompare() {
        val next = !internalState.value.splitCompare
        glProcessor.setSplitCompare(next)
        internalState.update { it.copy(splitCompare = next) }
    }

    fun toggleMic() {
        if (internalState.value.isRecording) return
        internalState.update { it.copy(micEnabled = !it.micEnabled) }
    }

    fun toggleTorch() {
        val next = !internalState.value.torchEnabled
        val ok = cameraController.setTorch(next)
        if (ok) {
            internalState.update { it.copy(torchEnabled = next) }
        } else {
            showStatus("Flash unavailable on this lens")
        }
    }

    fun flipCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        if (internalState.value.isRecording) {
            showStatus("Stop recording before switching lens")
            return
        }
        val nextLens = if (internalState.value.lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        internalState.update { it.copy(lensFacing = nextLens, torchEnabled = false) }
        cameraController.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            lensFacing = nextLens,
            onError = { msg -> showStatus(msg) }
        )
    }

    fun focusAt(x: Float, y: Float) {
        cameraController.focusAt(x, y)
    }

    fun toggleRecording(hasAudioPermission: Boolean) {
        if (internalState.value.isRecording) {
            cameraController.stopRecording()
            return
        }
        val withAudio = internalState.value.micEnabled && hasAudioPermission
        val lookName = internalState.value.activeProfile.name
        val started = cameraController.startRecording(
            withAudio = withAudio,
            lookName = lookName,
            onStarted = {
                internalState.update { it.copy(isRecording = true, recordingDurationMs = 0L) }
            },
            onDurationTick = { durationMs ->
                internalState.update { it.copy(recordingDurationMs = durationMs) }
            },
            onFinalized = { uri, displayName, durationMs, error ->
                internalState.update { it.copy(isRecording = false, recordingDurationMs = 0L) }
                if (error != null || uri == null) {
                    showStatus(error ?: "Failed to save video")
                } else {
                    viewModelScope.launch {
                        repository.addRecordedClip(
                            uriString = uri.toString(),
                            displayName = displayName,
                            lookName = lookName,
                            durationMs = durationMs
                        )
                    }
                    showStatus("Graded video saved to Movies/CineGrade")
                }
            }
        )
        if (!started) {
            showStatus("Camera not ready yet")
        }
    }

    fun openSheet(sheet: StudioSheet) {
        internalState.update { it.copy(activeSheet = sheet) }
    }

    fun closeSheet() {
        internalState.update { it.copy(activeSheet = StudioSheet.NONE, playingClip = null) }
    }

    fun playClip(clip: RecordedClipEntity) {
        internalState.update { it.copy(playingClip = clip) }
    }

    fun closePlayer() {
        internalState.update { it.copy(playingClip = null) }
    }

    fun deleteClip(clip: RecordedClipEntity) {
        viewModelScope.launch {
            runCatching {
                val uri = Uri.parse(clip.uriString)
                getApplication<Application>().contentResolver.delete(uri, null, null)
            }
            repository.deleteClip(clip.id)
            if (internalState.value.playingClip?.id == clip.id) {
                internalState.update { it.copy(playingClip = null) }
            }
            showStatus("Clip removed")
        }
    }

    fun clearStatus() {
        internalState.update { it.copy(statusMessage = null) }
    }

    private fun showStatus(msg: String) {
        internalState.update { it.copy(statusMessage = msg) }
    }

    override fun onCleared() {
        super.onCleared()
        cameraController.release()
    }
}
