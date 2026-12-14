package com.example.engine

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

object ArchiveInspector {

  fun inspect(archiveFile: File, displayName: String): ArchiveInspection {
    val innerApks = ArrayList<InnerApkEntry>()
    val abis = LinkedHashSet<String>()
    val signatures = ArrayList<String>()
    val previews = ArrayList<ArchiveEntryPreview>()

    var entryCount = 0
    var dexCount = 0
    var hasResourcesArsc = false
    var hasBinaryManifest = false
    var hasTextManifest = false
    var hasGradleBuild = false
    var hasGradleWrapper = false
    var hasExistingWorkflow = false
    var kotlinFileCount = 0
    var gradleBuildContent: String? = null
    var stringsXmlContent: String? = null

    ZipInputStream(BufferedInputStream(FileInputStream(archiveFile), 65536)).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        if (entry.isDirectory) continue
        val name = entry.name
        entryCount++

        if (previews.size < 40) {
          previews.add(
            ArchiveEntryPreview(
              path = name,
              sizeBytes = entry.size.coerceAtLeast(0L),
              isCompressed = entry.method != java.util.zip.ZipEntry.STORED,
            )
          )
        }

        val lower = name.lowercase()
        when {
          lower.endsWith(".apk") -> {
            innerApks.add(
              InnerApkEntry(
                path = name,
                compressedSize = entry.compressedSize.coerceAtLeast(0L),
                uncompressedSize = entry.size.coerceAtLeast(0L),
              )
            )
          }
          name == "resources.arsc" -> hasResourcesArsc = true
          Regex("^classes\\d*\\.dex$").matches(name) -> dexCount++
          name.startsWith("lib/") && name.endsWith(".so") -> {
            val parts = name.split("/")
            if (parts.size >= 3) abis.add(parts[1])
          }
          ApkBuilderEngine.isSignatureMetaInf(name) -> signatures.add(name)
          name == "AndroidManifest.xml" -> {
            val head = readHeadBytes(zis, 16)
            if (isBinaryAxml(head)) {
              hasBinaryManifest = true
            } else {
              hasTextManifest = true
            }
          }
          lower.endsWith("/androidmanifest.xml") && !hasBinaryManifest -> {
            val head = readHeadBytes(zis, 16)
            if (!isBinaryAxml(head)) {
              hasTextManifest = true
            }
          }
          lower == "build.gradle.kts" ||
            lower == "build.gradle" ||
            lower.endsWith("/build.gradle.kts") ||
            lower.endsWith("/build.gradle") -> {
            hasGradleBuild = true
            val isAppModule =
              lower == "app/build.gradle.kts" ||
                lower == "app/build.gradle" ||
                lower.endsWith("/app/build.gradle.kts") ||
                lower.endsWith("/app/build.gradle")
            if (isAppModule || gradleBuildContent == null) {
              gradleBuildContent = readSmallText(zis, 64 * 1024)
            }
          }
          lower.endsWith("/res/values/strings.xml") || lower == "res/values/strings.xml" -> {
            if (stringsXmlContent == null) {
              stringsXmlContent = readSmallText(zis, 32 * 1024)
            }
          }
          lower == "gradlew" || lower.endsWith("/gradlew") -> hasGradleWrapper = true
          lower.contains(".github/workflows/") && (lower.endsWith(".yml") || lower.endsWith(".yaml")) ->
            hasExistingWorkflow = true
          lower.endsWith(".kt") || lower.endsWith(".java") -> kotlinFileCount++
        }
      }
    }

    if (entryCount == 0) {
      throw IllegalArgumentException(
        "No archive entries found. Please select a valid .zip, .apk, .apks, or .xapk file."
      )
    }

    val kind =
      when {
        hasBinaryManifest || (dexCount > 0 && hasResourcesArsc) -> ArchiveKind.READY_APK
        innerApks.isNotEmpty() -> ArchiveKind.ZIP_CONTAINING_APK
        hasGradleBuild || (hasTextManifest && kotlinFileCount > 0) -> ArchiveKind.GRADLE_SOURCE
        else -> ArchiveKind.UNKNOWN
      }

    val sortedInnerApks =
      innerApks.sortedWith(
        compareByDescending<InnerApkEntry> { it.path.endsWith("base.apk", ignoreCase = true) }
          .thenByDescending { it.uncompressedSize }
      )

    val gradleInfo =
      if (kind == ArchiveKind.GRADLE_SOURCE) {
        parseGradleInfo(
          buildScript = gradleBuildContent,
          stringsXml = stringsXmlContent,
          kotlinCount = kotlinFileCount,
          hasWrapper = hasGradleWrapper,
          hasWorkflow = hasExistingWorkflow,
        )
      } else {
        null
      }

    return ArchiveInspection(
      cachedFilePath = archiveFile.absolutePath,
      sourceName = displayName,
      sourceSizeBytes = archiveFile.length(),
      kind = kind,
      entryCount = entryCount,
      dexCount = dexCount,
      nativeAbis = abis.toList(),
      hasResourcesArsc = hasResourcesArsc,
      hasBinaryManifest = hasBinaryManifest,
      existingSignatures = signatures,
      innerApkEntries = sortedInnerApks,
      selectedInnerApk = sortedInnerApks.firstOrNull()?.path,
      gradleInfo = gradleInfo,
      sampleEntries = previews,
    )
  }

  private fun isBinaryAxml(head: ByteArray): Boolean {
    // Android Binary XML chunk header starts with RES_XML_TYPE = 0x0003 (LE: 03 00 08 00)
    return head.size >= 4 &&
      head[0] == 0x03.toByte() &&
      head[1] == 0x00.toByte() &&
      head[2] == 0x08.toByte() &&
      head[3] == 0x00.toByte()
  }

  private fun readHeadBytes(zis: ZipInputStream, maxBytes: Int): ByteArray {
    val buf = ByteArray(maxBytes)
    var total = 0
    while (total < maxBytes) {
      val r = zis.read(buf, total, maxBytes - total)
      if (r <= 0) break
      total += r
    }
    return buf.copyOf(total)
  }

  private fun readSmallText(zis: ZipInputStream, maxBytes: Int): String {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(4096)
    var total = 0
    while (total < maxBytes) {
      val r = zis.read(buf, 0, minOf(buf.size, maxBytes - total))
      if (r <= 0) break
      out.write(buf, 0, r)
      total += r
    }
    return out.toString(StandardCharsets.UTF_8.name())
  }

  private fun parseGradleInfo(
    buildScript: String?,
    stringsXml: String?,
    kotlinCount: Int,
    hasWrapper: Boolean,
    hasWorkflow: Boolean,
  ): GradleProjectInfo {
    val appId =
      buildScript?.let {
        Regex("""applicationId\s*[=]?\s*["']([^"']+)["']""").find(it)?.groupValues?.getOrNull(1)
      }
    val minSdk =
      buildScript?.let {
        Regex("""minSdk\s*[=]?\s*(\d+)""").find(it)?.groupValues?.getOrNull(1)
      }
    val targetSdk =
      buildScript?.let {
        Regex("""targetSdk\s*[=]?\s*(\d+)""").find(it)?.groupValues?.getOrNull(1)
      }
    val hasCompose =
      buildScript?.contains("compose", ignoreCase = true) == true
    val appName =
      stringsXml?.let {
        Regex("""<string\s+name=["']app_name["']\s*>([^<]+)</string>""")
          .find(it)
          ?.groupValues
          ?.getOrNull(1)
      }

    return GradleProjectInfo(
      appName = appName,
      applicationId = appId,
      minSdk = minSdk,
      targetSdk = targetSdk,
      kotlinFileCount = kotlinCount,
      hasGradleWrapper = hasWrapper,
      hasCompose = hasCompose,
      hasExistingWorkflow = hasWorkflow,
    )
  }
}
