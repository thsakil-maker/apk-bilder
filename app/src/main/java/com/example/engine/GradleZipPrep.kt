package com.example.engine

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Patches an exported Android Studio / AI Studio Gradle source ZIP by embedding
 * a zero-config GitHub Actions workflow that compiles a directly installable APK.
 */
object GradleZipPrep {

  private const val WORKFLOW_PATH = ".github/workflows/build-apk.yml"

  private val WORKFLOW_YAML =
    """
    name: Build Installable APK

    on:
      push:
        branches: [ main, master ]
      workflow_dispatch:

    jobs:
      build-apk:
        runs-on: ubuntu-latest
        steps:
          - name: Checkout source
            uses: actions/checkout@v4

          - name: Set up JDK 17
            uses: actions/setup-java@v4
            with:
              distribution: temurin
              java-version: '17'

          - name: Setup Gradle
            uses: gradle/actions/setup-gradle@v4

          - name: Grant execute permission for gradlew
            run: |
              if [ -f "./gradlew" ]; then chmod +x ./gradlew; fi

          - name: Build Debug APK (Directly Installable)
            run: |
              if [ -f "./gradlew" ]; then ./gradlew assembleDebug; else gradle assembleDebug; fi

          - name: Upload Installable APK
            uses: actions/upload-artifact@v4
            with:
              name: app-debug-apk
              path: app/build/outputs/apk/debug/*.apk
    """.trimIndent() + "\n"

  fun prepareAutoBuildZip(
    inspection: ArchiveInspection,
    outputZip: File,
    onProgress: (BuildStage, Float) -> Unit,
  ): BuildResult {
    onProgress(BuildStage.PATCHING_WORKFLOW, 0.35f)
    val sourceZip = File(inspection.cachedFilePath)
    outputZip.parentFile?.mkdirs()

    var prefix = ""
    var alreadyHasWorkflow = false
    val names = ArrayList<String>()

    ZipInputStream(BufferedInputStream(FileInputStream(sourceZip), 65536)).use { zis ->
      while (true) {
        val e = zis.nextEntry ?: break
        if (!e.isDirectory) {
          names.add(e.name)
          if (e.name.endsWith(WORKFLOW_PATH)) {
            alreadyHasWorkflow = true
          }
        }
      }
    }

    // Detect if the ZIP wraps everything under a single root folder (e.g. "MyProject/app/build.gradle.kts")
    if (names.isNotEmpty()) {
      val firstSeg = names.first().substringBefore('/', "")
      if (firstSeg.isNotEmpty() && names.all { it.startsWith("$firstSeg/") }) {
        prefix = "$firstSeg/"
      }
    }

    var copiedEntries = 0
    ZipInputStream(BufferedInputStream(FileInputStream(sourceZip), 65536)).use { zis ->
      ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZip), 65536)).use { zos ->
        val buf = ByteArray(32768)
        while (true) {
          val entry = zis.nextEntry ?: break
          val newEntry = ZipEntry(entry.name)
          zos.putNextEntry(newEntry)
          if (!entry.isDirectory) {
            while (true) {
              val r = zis.read(buf)
              if (r <= 0) break
              zos.write(buf, 0, r)
            }
          }
          zos.closeEntry()
          copiedEntries++
        }

        if (!alreadyHasWorkflow) {
          val wfEntry = ZipEntry("$prefix$WORKFLOW_PATH")
          zos.putNextEntry(wfEntry)
          zos.write(WORKFLOW_YAML.toByteArray(StandardCharsets.UTF_8))
          zos.closeEntry()
          copiedEntries++
        }
      }
    }

    onProgress(BuildStage.DONE, 1.0f)
    return BuildResult(
      outputFilePath = outputZip.absolutePath,
      outputFileName = outputZip.name,
      outputSizeBytes = outputZip.length(),
      kind = ArchiveKind.GRADLE_SOURCE,
      entryCount = copiedEntries,
      alignedEntriesCount = 0,
      v1Signed = false,
      v2Signed = false,
      signingProfileName = "GitHub Actions Auto-Build",
      sha256Fingerprint = "Workflow injected at $prefix$WORKFLOW_PATH",
      timestampMillis = System.currentTimeMillis(),
    )
  }
}
