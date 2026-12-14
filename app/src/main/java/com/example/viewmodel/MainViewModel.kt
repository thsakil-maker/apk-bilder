package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.ApkBuilderEngine
import com.example.engine.ArchiveInspection
import com.example.engine.ArchiveInspector
import com.example.engine.ArchiveKind
import com.example.engine.BuildHistoryItem
import com.example.engine.BuildHistoryStore
import com.example.engine.BuildOptions
import com.example.engine.BuildResult
import com.example.engine.BuildStage
import com.example.engine.GradleZipPrep
import com.example.engine.SigningKeyManager
import com.example.engine.SigningProfile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface InspectionUiState {
  data object Empty : InspectionUiState
  data class Loading(val fileName: String) : InspectionUiState
  data class Ready(val inspection: ArchiveInspection) : InspectionUiState
  data class Error(val message: String) : InspectionUiState
}

data class BuildUiState(
  val inspectionState: InspectionUiState = InspectionUiState.Empty,
  val options: BuildOptions = BuildOptions(),
  val isBuilding: Boolean = false,
  val buildStage: BuildStage = BuildStage.IDLE,
  val buildProgress: Float = 0f,
  val buildResult: BuildResult? = null,
  val buildError: String? = null,
  val signingProfiles: List<SigningProfile> = emptyList(),
  val activeProfileId: String? = null,
  val historyItems: List<BuildHistoryItem> = emptyList(),
  val statusMessage: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

  private val appContext = application.applicationContext
  private val keyManager = SigningKeyManager(appContext.filesDir)
  private val historyStore = BuildHistoryStore(appContext.filesDir)
  private val apkEngine = ApkBuilderEngine(appContext.cacheDir)
  private val importsCacheDir = File(appContext.cacheDir, "imports").apply { mkdirs() }

  private val _uiState = MutableStateFlow(BuildUiState())
  val uiState: StateFlow<BuildUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch(Dispatchers.IO) {
      val profiles = keyManager.ensureDefaultKey()
      val history = historyStore.loadHistory()
      val defaultId = profiles.firstOrNull { it.isDefault }?.id ?: profiles.firstOrNull()?.id
      _uiState.update {
        it.copy(
          signingProfiles = profiles,
          activeProfileId = defaultId,
          historyItems = history,
        )
      }
    }
  }

  fun onArchiveSelected(uri: Uri) {
    val fileName = resolveDisplayName(uri) ?: "archive.zip"
    _uiState.update {
      it.copy(
        inspectionState = InspectionUiState.Loading(fileName),
        buildResult = null,
        buildError = null,
        buildStage = BuildStage.IDLE,
        buildProgress = 0f,
      )
    }

    viewModelScope.launch(Dispatchers.IO) {
      try {
        importsCacheDir.listFiles()?.forEach { it.delete() }
        val cachedFile = File(importsCacheDir, sanitizeFileName(fileName))
        appContext.contentResolver.openInputStream(uri)?.use { input ->
          FileOutputStream(cachedFile).use { output ->
            input.copyTo(output, bufferSize = 65536)
          }
        } ?: error("Could not read selected file.")

        if (cachedFile.length() == 0L) {
          error("Selected file is empty.")
        }

        val inspection = ArchiveInspector.inspect(cachedFile, fileName)
        _uiState.update {
          it.copy(inspectionState = InspectionUiState.Ready(inspection))
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            inspectionState =
              InspectionUiState.Error(
                t.message ?: "Unable to read archive. Make sure it is a valid ZIP or APK file."
              )
          )
        }
      }
    }
  }

  fun selectInnerApk(path: String) {
    val current = _uiState.value.inspectionState
    if (current is InspectionUiState.Ready) {
      _uiState.update {
        it.copy(
          inspectionState =
            InspectionUiState.Ready(current.inspection.copy(selectedInnerApk = path)),
          buildResult = null,
          buildError = null,
        )
      }
    }
  }

  fun updateOptions(transform: (BuildOptions) -> BuildOptions) {
    _uiState.update { it.copy(options = transform(it.options)) }
  }

  fun selectSigningProfile(profileId: String) {
    _uiState.update { it.copy(activeProfileId = profileId) }
  }

  fun createSigningProfile(
    name: String,
    commonName: String,
    organization: String,
    country: String,
    validYears: Int,
  ) {
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val created =
          keyManager.createProfile(
            name = name,
            commonName = commonName,
            organization = organization,
            country = country,
            validYears = validYears,
          )
        val all = keyManager.loadProfiles()
        _uiState.update {
          it.copy(
            signingProfiles = all,
            activeProfileId = created.id,
            statusMessage = "Generated key '${created.name}'",
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(statusMessage = "Failed to generate key: ${t.message}")
        }
      }
    }
  }

  fun deleteSigningProfile(profileId: String) {
    viewModelScope.launch(Dispatchers.IO) {
      val remaining = keyManager.deleteProfile(profileId)
      val activeId =
        if (_uiState.value.activeProfileId == profileId) {
          remaining.firstOrNull()?.id
        } else {
          _uiState.value.activeProfileId
        }
      _uiState.update {
        it.copy(signingProfiles = remaining, activeProfileId = activeId)
      }
    }
  }

  fun buildOutput() {
    val currentInspection = (_uiState.value.inspectionState as? InspectionUiState.Ready)?.inspection
      ?: return
    if (_uiState.value.isBuilding) return

    _uiState.update {
      it.copy(
        isBuilding = true,
        buildStage = BuildStage.EXTRACTING,
        buildProgress = 0.05f,
        buildResult = null,
        buildError = null,
      )
    }

    viewModelScope.launch(Dispatchers.IO) {
      try {
        val baseName =
          currentInspection.sourceName
            .substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifEmpty { "package" }

        val result =
          when (currentInspection.kind) {
            ArchiveKind.READY_APK,
            ArchiveKind.ZIP_CONTAINING_APK -> {
              val keyId =
                _uiState.value.activeProfileId
                  ?: _uiState.value.signingProfiles.firstOrNull()?.id
                  ?: keyManager.ensureDefaultKey().first().id
              val loadedKey = keyManager.loadKeyMaterial(keyId)
              val outName = "${baseName}_signed.apk"
              val outFile = File(historyStore.buildsFolder, "${System.currentTimeMillis()}_$outName")
              apkEngine.buildAndSignApk(
                inspection = currentInspection,
                options = _uiState.value.options,
                loadedKey = loadedKey,
                outputFile = outFile,
                onProgress = { stage, progress ->
                  _uiState.update {
                    it.copy(buildStage = stage, buildProgress = progress)
                  }
                },
              ).copy(outputFileName = outName)
            }
            ArchiveKind.GRADLE_SOURCE -> {
              val outName = "${baseName}_autobuild.zip"
              val outFile = File(historyStore.buildsFolder, "${System.currentTimeMillis()}_$outName")
              GradleZipPrep.prepareAutoBuildZip(
                inspection = currentInspection,
                outputZip = outFile,
                onProgress = { stage, progress ->
                  _uiState.update {
                    it.copy(buildStage = stage, buildProgress = progress)
                  }
                },
              ).copy(outputFileName = outName)
            }
            ArchiveKind.UNKNOWN -> {
              error("This ZIP does not contain an APK, classes.dex, or Android Gradle project.")
            }
          }

        val historyItem =
          BuildHistoryItem(
            id = UUID.randomUUID().toString().take(12),
            inputFileName = currentInspection.sourceName,
            outputFileName = result.outputFileName,
            outputFilePath = result.outputFilePath,
            outputSizeBytes = result.outputSizeBytes,
            kind = result.kind,
            signingKeyName = result.signingProfileName,
            sha256Fingerprint = result.sha256Fingerprint,
            v1Signed = result.v1Signed,
            v2Signed = result.v2Signed,
            aligned = result.alignedEntriesCount > 0,
            timestampMillis = result.timestampMillis,
          )
        val updatedHistory = historyStore.addItem(historyItem)

        _uiState.update {
          it.copy(
            isBuilding = false,
            buildStage = BuildStage.DONE,
            buildProgress = 1f,
            buildResult = result,
            historyItems = updatedHistory,
          )
        }
      } catch (t: Throwable) {
        _uiState.update {
          it.copy(
            isBuilding = false,
            buildStage = BuildStage.IDLE,
            buildProgress = 0f,
            buildError = t.message ?: "Build failed.",
          )
        }
      }
    }
  }

  fun exportFileToUri(sourcePath: String, destinationUri: Uri) {
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val srcFile = File(sourcePath)
        if (!srcFile.exists()) {
          _uiState.update { it.copy(statusMessage = "Output file no longer exists in cache.") }
          return@launch
        }
        appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
          FileInputStream(srcFile).use { input ->
            input.copyTo(out, bufferSize = 65536)
          }
        } ?: error("Cannot write to destination.")
        _uiState.update { it.copy(statusMessage = "Saved successfully!") }
      } catch (t: Throwable) {
        _uiState.update { it.copy(statusMessage = "Save failed: ${t.message}") }
      }
    }
  }

  suspend fun createShareIntent(sourcePath: String, fileName: String, isApk: Boolean): Intent? {
    return withContext(Dispatchers.IO) {
      val srcFile = File(sourcePath)
      if (!srcFile.exists()) return@withContext null
      val authority = "${appContext.packageName}.fileprovider"
      val contentUri = FileProvider.getUriForFile(appContext, authority, srcFile)
      val mime =
        if (isApk) "application/vnd.android.package-archive" else "application/zip"
      Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, contentUri)
        putExtra(Intent.EXTRA_TITLE, fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    }
  }

  fun clearHistory() {
    viewModelScope.launch(Dispatchers.IO) {
      val cleared = historyStore.clearAll()
      _uiState.update { it.copy(historyItems = cleared, statusMessage = "Build history cleared") }
    }
  }

  fun clearStatusMessage() {
    _uiState.update { it.copy(statusMessage = null) }
  }

  private fun resolveDisplayName(uri: Uri): String? {
    if (uri.scheme == "content") {
      appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
          if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return cursor.getString(idx)
          }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')
  }

  private fun sanitizeFileName(name: String): String =
    name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "archive.zip" }
}
