package com.example.engine

enum class ArchiveKind {
  READY_APK,
  ZIP_CONTAINING_APK,
  GRADLE_SOURCE,
  UNKNOWN,
}

data class InnerApkEntry(
  val path: String,
  val compressedSize: Long,
  val uncompressedSize: Long,
)

data class ArchiveEntryPreview(
  val path: String,
  val sizeBytes: Long,
  val isCompressed: Boolean,
)

data class GradleProjectInfo(
  val appName: String?,
  val applicationId: String?,
  val minSdk: String?,
  val targetSdk: String?,
  val kotlinFileCount: Int,
  val hasGradleWrapper: Boolean,
  val hasCompose: Boolean,
  val hasExistingWorkflow: Boolean,
)

data class ArchiveInspection(
  val cachedFilePath: String,
  val sourceName: String,
  val sourceSizeBytes: Long,
  val kind: ArchiveKind,
  val entryCount: Int,
  val dexCount: Int,
  val nativeAbis: List<String>,
  val hasResourcesArsc: Boolean,
  val hasBinaryManifest: Boolean,
  val existingSignatures: List<String>,
  val innerApkEntries: List<InnerApkEntry>,
  val selectedInnerApk: String?,
  val gradleInfo: GradleProjectInfo?,
  val sampleEntries: List<ArchiveEntryPreview>,
)

data class BuildOptions(
  val alignResources: Boolean = true,
  val alignSo16Kb: Boolean = true,
  val stripOldSignatures: Boolean = true,
  val signV1AndV2: Boolean = true,
)

enum class BuildStage(val label: String) {
  IDLE("Idle"),
  EXTRACTING("Extracting archive"),
  ALIGNING("Zipaligning resources & native libs"),
  SIGNING_V1("Writing JAR v1 signature"),
  SIGNING_V2("Applying APK Signature Scheme v2"),
  PATCHING_WORKFLOW("Injecting Auto-Build workflow"),
  DONE("Complete"),
}

data class SigningProfile(
  val id: String,
  val name: String,
  val commonName: String,
  val organization: String,
  val country: String,
  val createdAtMillis: Long,
  val validYears: Int,
  val sha256Fingerprint: String,
  val sha1Fingerprint: String,
  val isDefault: Boolean = false,
)

data class BuildResult(
  val outputFilePath: String,
  val outputFileName: String,
  val outputSizeBytes: Long,
  val kind: ArchiveKind,
  val entryCount: Int,
  val alignedEntriesCount: Int,
  val v1Signed: Boolean,
  val v2Signed: Boolean,
  val signingProfileName: String,
  val sha256Fingerprint: String,
  val timestampMillis: Long,
)

data class BuildHistoryItem(
  val id: String,
  val inputFileName: String,
  val outputFileName: String,
  val outputFilePath: String,
  val outputSizeBytes: Long,
  val kind: ArchiveKind,
  val signingKeyName: String,
  val sha256Fingerprint: String,
  val v1Signed: Boolean,
  val v2Signed: Boolean,
  val aligned: Boolean,
  val timestampMillis: Long,
)
