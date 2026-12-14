package com.example.engine

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

/**
 * Pure-Kotlin on-device APK builder:
 * 1. Extracts inner APK when input is a ZIP/APKS/XAPK bundle.
 * 2. Strips stale META-INF signatures and zipaligns STORED resources.arsc (4-byte) & .so (16 KB).
 * 3. Writes v1 JAR signature (MANIFEST.MF, CERT.SF, PKCS#7 CERT.RSA).
 * 4. Computes and embeds APK Signature Scheme v2 ("APK Sig Block 42") before Central Directory.
 */
class ApkBuilderEngine(private val workDir: File) {

  private data class WrittenEntryMeta(
    val name: String,
    val nameBytes: ByteArray,
    val flags: Int,
    val method: Int,
    val dosTime: Int,
    val dosDate: Int,
    val crc32: Long,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val localHeaderOffset: Long,
    val sha256Base64: String,
  )

  fun buildAndSignApk(
    inspection: ArchiveInspection,
    options: BuildOptions,
    loadedKey: LoadedSigningKey,
    outputFile: File,
    onProgress: (BuildStage, Float) -> Unit,
  ): BuildResult {
    val tempDir = File(workDir, "tmp_build_${System.currentTimeMillis()}").apply { mkdirs() }
    try {
      val sourceApkFile =
        when (inspection.kind) {
          ArchiveKind.READY_APK -> File(inspection.cachedFilePath)
          ArchiveKind.ZIP_CONTAINING_APK -> {
            onProgress(BuildStage.EXTRACTING, 0.12f)
            val targetPath =
              inspection.selectedInnerApk
                ?: inspection.innerApkEntries.firstOrNull()?.path
                ?: error("No APK entry found inside archive.")
            val extracted = File(tempDir, "inner_source.apk")
            extractSingleEntry(File(inspection.cachedFilePath), targetPath, extracted)
            extracted
          }
          else -> error("Selected archive does not contain an Android APK structure.")
        }

      onProgress(BuildStage.ALIGNING, 0.30f)
      val partEntriesFile = File(tempDir, "entries_part.bin")
      val entryTempFile = File(tempDir, "entry_payload.bin")

      val writtenNonMetaEntries = ArrayList<WrittenEntryMeta>()
      var alignedCount = 0
      var currentOffset = 0L

      ZipFile(sourceApkFile).use { zip ->
        BufferedOutputStream(FileOutputStream(partEntriesFile), 65536).use { out ->
          val entriesEnum = zip.entries()
          val allEntries = ArrayList<ZipEntry>()
          while (entriesEnum.hasMoreElements()) {
            val e = entriesEnum.nextElement()
            if (!e.isDirectory) {
              allEntries.add(e)
            }
          }

          val total = allEntries.size.coerceAtLeast(1)
          allEntries.forEachIndexed { index, entry ->
            val name = entry.name
            if ((options.stripOldSignatures || options.signV1AndV2) && isSignatureMetaInf(name)) {
              return@forEachIndexed
            }

            val isResources = name == "resources.arsc"
            val isNativeLib = name.endsWith(".so", ignoreCase = true)
            val forceStored =
              (isResources && options.alignResources) ||
                (isNativeLib && options.alignSo16Kb) ||
                entry.method == ZipEntry.STORED

            val alignment =
              when {
                isNativeLib && options.alignSo16Kb -> 16384
                isResources && options.alignResources -> 4
                forceStored -> 4
                else -> 1
              }

            val targetMethod = if (forceStored) ZipEntry.STORED else ZipEntry.DEFLATED

            // Read uncompressed entry bytes once to compute CRC32, SHA-256, and optional Deflate
            val crc = CRC32()
            val sha256 = MessageDigest.getInstance("SHA-256")
            var uncompressedSize = 0L
            var compressedSize = 0L

            val deflater =
              if (targetMethod == ZipEntry.DEFLATED) {
                Deflater(Deflater.DEFAULT_COMPRESSION, true)
              } else {
                null
              }

            FileOutputStream(entryTempFile).use { payloadOut ->
              val buf = ByteArray(32768)
              val deflateBuf = if (deflater != null) ByteArray(32768) else ByteArray(0)
              BufferedInputStream(zip.getInputStream(entry), 32768).use { input ->
                while (true) {
                  val read = input.read(buf)
                  if (read <= 0) break
                  crc.update(buf, 0, read)
                  sha256.update(buf, 0, read)
                  uncompressedSize += read

                  if (deflater != null) {
                    deflater.setInput(buf, 0, read)
                    while (!deflater.needsInput()) {
                      val cLen = deflater.deflate(deflateBuf)
                      if (cLen > 0) {
                        payloadOut.write(deflateBuf, 0, cLen)
                        compressedSize += cLen
                      }
                    }
                  } else {
                    payloadOut.write(buf, 0, read)
                    compressedSize += read
                  }
                }
              }
              if (deflater != null) {
                deflater.finish()
                while (!deflater.finished()) {
                  val cLen = deflater.deflate(deflateBuf)
                  if (cLen > 0) {
                    payloadOut.write(deflateBuf, 0, cLen)
                    compressedSize += cLen
                  }
                }
                deflater.end()
              }
            }

            val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
            val unpaddedDataStart = currentOffset + 30L + nameBytes.size
            val padLen =
              if (targetMethod == ZipEntry.STORED && alignment > 1) {
                ((alignment - (unpaddedDataStart % alignment)) % alignment).toInt()
              } else {
                0
              }
            if (targetMethod == ZipEntry.STORED && alignment > 1) {
              alignedCount++
            }
            val extraBytes = ByteArray(padLen)
            val dosTime = 0x0000
            val dosDate = 0x5421 // Deterministic 2022-01-01 DOS timestamp for reproducible builds
            val flags = 0x0800 // UTF-8 filename encoding, no data descriptor

            val localHeader =
              buildLocalFileHeader(
                flags = flags,
                method = targetMethod,
                dosTime = dosTime,
                dosDate = dosDate,
                crc32 = crc.value,
                compressedSize = compressedSize,
                uncompressedSize = uncompressedSize,
                nameBytes = nameBytes,
                extraBytes = extraBytes,
              )

            out.write(localHeader)
            out.write(nameBytes)
            if (extraBytes.isNotEmpty()) out.write(extraBytes)

            FileInputStream(entryTempFile).use { payloadIn ->
              val copyBuf = ByteArray(32768)
              while (true) {
                val read = payloadIn.read(copyBuf)
                if (read <= 0) break
                out.write(copyBuf, 0, read)
              }
            }

            writtenNonMetaEntries.add(
              WrittenEntryMeta(
                name = name,
                nameBytes = nameBytes,
                flags = flags,
                method = targetMethod,
                dosTime = dosTime,
                dosDate = dosDate,
                crc32 = crc.value,
                compressedSize = compressedSize,
                uncompressedSize = uncompressedSize,
                localHeaderOffset = currentOffset,
                sha256Base64 = encodeBase64NoWrap(sha256.digest()),
              )
            )

            currentOffset += localHeader.size + nameBytes.size + extraBytes.size + compressedSize
            if (index % 25 == 0) {
              val frac = 0.30f + 0.35f * (index.toFloat() / total.toFloat())
              onProgress(BuildStage.ALIGNING, frac)
            }
          }

          val allWrittenEntries = ArrayList<WrittenEntryMeta>(writtenNonMetaEntries.size + 3)
          allWrittenEntries.addAll(writtenNonMetaEntries)

          if (options.signV1AndV2) {
            onProgress(BuildStage.SIGNING_V1, 0.72f)
            val v1Files = buildV1SignatureFiles(writtenNonMetaEntries, loadedKey)
            for ((metaName, metaBytes) in v1Files) {
              val writtenMeta = writeInMemoryDeflatedEntry(out, metaName, metaBytes, currentOffset)
              allWrittenEntries.add(writtenMeta)
              currentOffset += 30L + writtenMeta.nameBytes.size + writtenMeta.compressedSize
            }
          }

          out.flush()

          // Write Central Directory to bytes
          val cdOffset = currentOffset
          val cdOut = ByteArrayOutputStream()
          for (meta in allWrittenEntries) {
            cdOut.write(buildCentralDirRecord(meta))
          }
          val cdBytes = cdOut.toByteArray()
          val originalEocd =
            buildEocd(
              entryCount = allWrittenEntries.size,
              cdSize = cdBytes.size.toLong(),
              cdOffset = cdOffset,
            )

          if (options.signV1AndV2) {
            onProgress(BuildStage.SIGNING_V2, 0.88f)
            val contentDigest =
              computeApkV2ContentDigest(
                entriesPartFile = partEntriesFile,
                entriesLen = cdOffset,
                centralDirBytes = cdBytes,
                originalEocdBytes = originalEocd,
              )
            val signingBlock = buildApkSigningBlockV2(contentDigest, loadedKey)
            val shiftedEocd =
              buildEocd(
                entryCount = allWrittenEntries.size,
                cdSize = cdBytes.size.toLong(),
                cdOffset = cdOffset + signingBlock.size,
              )

            assembleFinalFile(
              entriesPartFile = partEntriesFile,
              signingBlock = signingBlock,
              centralDirBytes = cdBytes,
              eocdBytes = shiftedEocd,
              outputFile = outputFile,
            )
          } else {
            assembleFinalFile(
              entriesPartFile = partEntriesFile,
              signingBlock = null,
              centralDirBytes = cdBytes,
              eocdBytes = originalEocd,
              outputFile = outputFile,
            )
          }

          onProgress(BuildStage.DONE, 1.0f)
          return BuildResult(
            outputFilePath = outputFile.absolutePath,
            outputFileName = outputFile.name,
            outputSizeBytes = outputFile.length(),
            kind = inspection.kind,
            entryCount = allWrittenEntries.size,
            alignedEntriesCount = alignedCount,
            v1Signed = options.signV1AndV2,
            v2Signed = options.signV1AndV2,
            signingProfileName = loadedKey.profile.name,
            sha256Fingerprint = loadedKey.profile.sha256Fingerprint,
            timestampMillis = System.currentTimeMillis(),
          )
        }
      }
    } finally {
      tempDir.deleteRecursively()
    }
  }

  private fun assembleFinalFile(
    entriesPartFile: File,
    signingBlock: ByteArray?,
    centralDirBytes: ByteArray,
    eocdBytes: ByteArray,
    outputFile: File,
  ) {
    outputFile.parentFile?.mkdirs()
    BufferedOutputStream(FileOutputStream(outputFile), 65536).use { finalOut ->
      FileInputStream(entriesPartFile).use { entriesIn ->
        val buf = ByteArray(65536)
        while (true) {
          val read = entriesIn.read(buf)
          if (read <= 0) break
          finalOut.write(buf, 0, read)
        }
      }
      if (signingBlock != null) {
        finalOut.write(signingBlock)
      }
      finalOut.write(centralDirBytes)
      finalOut.write(eocdBytes)
    }
  }

  private fun extractSingleEntry(outerZipFile: File, entryPath: String, destFile: File) {
    ZipInputStream(BufferedInputStream(FileInputStream(outerZipFile), 65536)).use { zis ->
      while (true) {
        val entry = zis.nextEntry ?: break
        if (entry.name == entryPath) {
          BufferedOutputStream(FileOutputStream(destFile), 65536).use { out ->
            val buf = ByteArray(65536)
            while (true) {
              val r = zis.read(buf)
              if (r <= 0) break
              out.write(buf, 0, r)
            }
          }
          return
        }
      }
    }
    error("Could not find entry '$entryPath' inside archive.")
  }

  private fun writeInMemoryDeflatedEntry(
    out: BufferedOutputStream,
    name: String,
    rawBytes: ByteArray,
    localHeaderOffset: Long,
  ): WrittenEntryMeta {
    val crc = CRC32().apply { update(rawBytes) }.value
    val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
    deflater.setInput(rawBytes)
    deflater.finish()
    val compressedOut = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (!deflater.finished()) {
      val len = deflater.deflate(buf)
      if (len > 0) compressedOut.write(buf, 0, len)
    }
    deflater.end()
    val compressedBytes = compressedOut.toByteArray()
    val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
    val dosTime = 0x0000
    val dosDate = 0x5421
    val flags = 0x0800

    val header =
      buildLocalFileHeader(
        flags = flags,
        method = ZipEntry.DEFLATED,
        dosTime = dosTime,
        dosDate = dosDate,
        crc32 = crc,
        compressedSize = compressedBytes.size.toLong(),
        uncompressedSize = rawBytes.size.toLong(),
        nameBytes = nameBytes,
        extraBytes = ByteArray(0),
      )
    out.write(header)
    out.write(nameBytes)
    out.write(compressedBytes)

    return WrittenEntryMeta(
      name = name,
      nameBytes = nameBytes,
      flags = flags,
      method = ZipEntry.DEFLATED,
      dosTime = dosTime,
      dosDate = dosDate,
      crc32 = crc,
      compressedSize = compressedBytes.size.toLong(),
      uncompressedSize = rawBytes.size.toLong(),
      localHeaderOffset = localHeaderOffset,
      sha256Base64 = "",
    )
  }

  private fun buildV1SignatureFiles(
    entries: List<WrittenEntryMeta>,
    loadedKey: LoadedSigningKey,
  ): List<Pair<String, ByteArray>> {
    val manifestBuf = ByteArrayOutputStream()
    manifestBuf.write(
      "Manifest-Version: 1.0\r\nCreated-By: Zip2Apk On-Device Signer\r\n\r\n"
        .toByteArray(StandardCharsets.UTF_8)
    )

    val sfEntriesBuf = ByteArrayOutputStream()
    val sha256 = MessageDigest.getInstance("SHA-256")

    for (entry in entries) {
      val sectionSb = StringBuilder()
      appendJarManifestHeader(sectionSb, "Name", entry.name)
      appendJarManifestHeader(sectionSb, "SHA-256-Digest", entry.sha256Base64)
      sectionSb.append("\r\n")
      val sectionBytes = sectionSb.toString().toByteArray(StandardCharsets.UTF_8)
      manifestBuf.write(sectionBytes)

      val sectionDigestB64 = encodeBase64NoWrap(sha256.digest(sectionBytes))
      val sfSectionSb = StringBuilder()
      appendJarManifestHeader(sfSectionSb, "Name", entry.name)
      appendJarManifestHeader(sfSectionSb, "SHA-256-Digest", sectionDigestB64)
      sfSectionSb.append("\r\n")
      sfEntriesBuf.write(sfSectionSb.toString().toByteArray(StandardCharsets.UTF_8))
    }

    val manifestBytes = manifestBuf.toByteArray()
    val manifestDigestB64 = encodeBase64NoWrap(sha256.digest(manifestBytes))

    val sfHeaderSb = StringBuilder()
    sfHeaderSb.append("Signature-Version: 1.0\r\n")
    sfHeaderSb.append("Created-By: Zip2Apk On-Device Signer\r\n")
    appendJarManifestHeader(sfHeaderSb, "SHA-256-Digest-Manifest", manifestDigestB64)
    sfHeaderSb.append("X-Android-APK-Signed: 2\r\n")
    sfHeaderSb.append("\r\n")

    val sfOut = ByteArrayOutputStream()
    sfOut.write(sfHeaderSb.toString().toByteArray(StandardCharsets.UTF_8))
    sfOut.write(sfEntriesBuf.toByteArray())
    val sfBytes = sfOut.toByteArray()

    val sig = Signature.getInstance("SHA256withRSA")
    sig.initSign(loadedKey.privateKey)
    sig.update(sfBytes)
    val signatureBytes = sig.sign()

    val certRsaBytes = buildPkcs7SignedData(loadedKey.certificate, signatureBytes)

    return listOf(
      "META-INF/MANIFEST.MF" to manifestBytes,
      "META-INF/CERT.SF" to sfBytes,
      "META-INF/CERT.RSA" to certRsaBytes,
    )
  }

  private fun appendJarManifestHeader(sb: StringBuilder, key: String, value: String) {
    val fullLine = "$key: $value"
    val bytes = fullLine.toByteArray(StandardCharsets.UTF_8)
    if (bytes.size <= 70) {
      sb.append(fullLine).append("\r\n")
      return
    }
    var pos = 0
    var first = true
    while (pos < fullLine.length) {
      val maxBytes = if (first) 70 else 69
      var end = pos
      var byteCount = 0
      while (end < fullLine.length) {
        val chLen = fullLine.substring(end, end + 1).toByteArray(StandardCharsets.UTF_8).size
        if (byteCount + chLen > maxBytes) break
        byteCount += chLen
        end++
      }
      if (end == pos) end = pos + 1
      if (!first) sb.append(' ')
      sb.append(fullLine, pos, end).append("\r\n")
      pos = end
      first = false
    }
  }

  private fun buildPkcs7SignedData(
    certificate: X509Certificate,
    signatureBytes: ByteArray,
  ): ByteArray {
    val oidSignedData = DerEncoder.oid("1.2.840.113549.1.7.2")
    val oidData = DerEncoder.oid("1.2.840.113549.1.7.1")
    val oidSha256 = DerEncoder.oid("2.16.840.1.101.3.4.2.1")
    val oidRsa = DerEncoder.oid("1.2.840.113549.1.1.1")

    val sha256AlgId = DerEncoder.sequence(oidSha256, DerEncoder.nullValue())
    val rsaAlgId = DerEncoder.sequence(oidRsa, DerEncoder.nullValue())

    val digestAlgs = DerEncoder.set(sha256AlgId)
    val encapContentInfo = DerEncoder.sequence(oidData)
    val certificatesImplicit = DerEncoder.contextImplicitConstructed(0, certificate.encoded)

    val issuerAndSerial =
      DerEncoder.sequence(
        certificate.issuerX500Principal.encoded,
        DerEncoder.integer(certificate.serialNumber),
      )

    val signerInfo =
      DerEncoder.sequence(
        DerEncoder.integer(1L),
        issuerAndSerial,
        sha256AlgId,
        rsaAlgId,
        DerEncoder.octetString(signatureBytes),
      )

    val signedData =
      DerEncoder.sequence(
        DerEncoder.integer(1L),
        digestAlgs,
        encapContentInfo,
        certificatesImplicit,
        DerEncoder.set(signerInfo),
      )

    return DerEncoder.sequence(oidSignedData, DerEncoder.contextExplicit(0, signedData))
  }

  companion object {
    private const val CHUNK_SIZE_BYTES = 1024 * 1024
    private const val APK_SIG_SCHEME_V2_BLOCK_ID = 0x7109871a
    private const val SIG_ALG_RSA_PKCS1_V1_5_SHA256 = 0x0103
    private val APK_SIG_BLOCK_MAGIC =
      "APK Sig Block 42".toByteArray(StandardCharsets.US_ASCII)
    private const val BASE64_ALPHABET =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encodeBase64NoWrap(input: ByteArray): String {
      if (input.isEmpty()) return ""
      val out = StringBuilder(((input.size + 2) / 3) * 4)
      var i = 0
      while (i < input.size) {
        val b0 = input[i].toInt() and 0xFF
        val b1 = if (i + 1 < input.size) input[i + 1].toInt() and 0xFF else -1
        val b2 = if (i + 2 < input.size) input[i + 2].toInt() and 0xFF else -1
        out.append(BASE64_ALPHABET[b0 ushr 2])
        out.append(BASE64_ALPHABET[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
        out.append(
          if (b1 >= 0) BASE64_ALPHABET[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)]
          else '='
        )
        out.append(if (b2 >= 0) BASE64_ALPHABET[b2 and 0x3F] else '=')
        i += 3
      }
      return out.toString()
    }

    fun isSignatureMetaInf(name: String): Boolean {
      if (!name.startsWith("META-INF/")) return false
      val upper = name.uppercase()
      return upper == "META-INF/MANIFEST.MF" ||
        upper.startsWith("META-INF/SIG-") ||
        upper.endsWith(".SF") ||
        upper.endsWith(".RSA") ||
        upper.endsWith(".DSA") ||
        upper.endsWith(".EC")
    }

    /**
     * Computes APK Signature Scheme v2 top-level SHA-256 content digest across:
     * 1) Contents of ZIP entries [0, entriesLen)
     * 2) Central Directory
     * 3) End of Central Directory (with original cdOffset)
     */
    fun computeApkV2ContentDigest(
      entriesPartFile: File,
      entriesLen: Long,
      centralDirBytes: ByteArray,
      originalEocdBytes: ByteArray,
    ): ByteArray {
      val chunkDigests = ArrayList<ByteArray>()
      val chunkHeader = ByteArray(5)
      chunkHeader[0] = 0xa5.toByte()
      val sha256 = MessageDigest.getInstance("SHA-256")

      // Section 1: ZIP entries
      RandomAccessFile(entriesPartFile, "r").use { raf ->
        var remaining = entriesLen
        val buf = ByteArray(CHUNK_SIZE_BYTES)
        while (remaining > 0) {
          val toRead = minOf(remaining, CHUNK_SIZE_BYTES.toLong()).toInt()
          raf.readFully(buf, 0, toRead)
          putInt32Le(chunkHeader, 1, toRead)
          sha256.reset()
          sha256.update(chunkHeader)
          sha256.update(buf, 0, toRead)
          chunkDigests.add(sha256.digest())
          remaining -= toRead
        }
      }

      // Section 2: Central Directory
      appendByteArrayChunks(centralDirBytes, sha256, chunkHeader, chunkDigests)

      // Section 3: EOCD (with original cdOffset)
      appendByteArrayChunks(originalEocdBytes, sha256, chunkHeader, chunkDigests)

      val topHeader = ByteArray(5)
      topHeader[0] = 0x5a.toByte()
      putInt32Le(topHeader, 1, chunkDigests.size)

      sha256.reset()
      sha256.update(topHeader)
      for (cd in chunkDigests) {
        sha256.update(cd)
      }
      return sha256.digest()
    }

    private fun appendByteArrayChunks(
      data: ByteArray,
      sha256: MessageDigest,
      chunkHeader: ByteArray,
      out: MutableList<ByteArray>,
    ) {
      var offset = 0
      while (offset < data.size) {
        val chunkLen = minOf(CHUNK_SIZE_BYTES, data.size - offset)
        putInt32Le(chunkHeader, 1, chunkLen)
        sha256.reset()
        sha256.update(chunkHeader)
        sha256.update(data, offset, chunkLen)
        out.add(sha256.digest())
        offset += chunkLen
      }
    }

    fun buildApkSigningBlockV2(contentDigest: ByteArray, loadedKey: LoadedSigningKey): ByteArray {
      val certEncoded = loadedKey.certificate.encoded
      val pubKeyEncoded = loadedKey.certificate.publicKey.encoded

      // 1. digests: length-prefixed sequence of (uint32 sigAlgId, length-prefixed digest)
      val digestEntry = lengthPrefixed(
        int32Le(SIG_ALG_RSA_PKCS1_V1_5_SHA256) + lengthPrefixed(contentDigest)
      )
      val digests = lengthPrefixed(digestEntry)

      // 2. certificates: length-prefixed sequence of (length-prefixed X.509 cert)
      val certificates = lengthPrefixed(lengthPrefixed(certEncoded))

      // 3. additional attributes: empty (uint32 length 0)
      val additionalAttrs = lengthPrefixed(ByteArray(0))

      val signedData = digests + certificates + additionalAttrs

      val sig = Signature.getInstance("SHA256withRSA")
      sig.initSign(loadedKey.privateKey)
      sig.update(signedData)
      val sigBytes = sig.sign()

      val signatureEntry = lengthPrefixed(
        int32Le(SIG_ALG_RSA_PKCS1_V1_5_SHA256) + lengthPrefixed(sigBytes)
      )
      val signatures = lengthPrefixed(signatureEntry)

      val signer =
        lengthPrefixed(signedData) + signatures + lengthPrefixed(pubKeyEncoded)
      val signers = lengthPrefixed(lengthPrefixed(signer))
      val v2BlockValue = signers

      // ID-value pair: uint64_le (4 + value.size) + uint32_le ID + value
      val pairLen = 4L + v2BlockValue.size.toLong()
      val pairBytes =
        ByteBuffer.allocate(8 + 4 + v2BlockValue.size).order(ByteOrder.LITTLE_ENDIAN).apply {
          putLong(pairLen)
          putInt(APK_SIG_SCHEME_V2_BLOCK_ID)
          put(v2BlockValue)
        }.array()

      // APK Signing Block:
      // uint64 size_of_block (excluding first 8 bytes) = pairs + 8 (trailing size) + 16 (magic)
      val sizeOfBlock = pairBytes.size.toLong() + 8L + 16L
      return ByteBuffer.allocate(8 + pairBytes.size + 8 + 16).order(ByteOrder.LITTLE_ENDIAN).apply {
        putLong(sizeOfBlock)
        put(pairBytes)
        putLong(sizeOfBlock)
        put(APK_SIG_BLOCK_MAGIC)
      }.array()
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
      return ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(data.size)
        put(data)
      }.array()
    }

    private fun int32Le(value: Int): ByteArray {
      return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
    }

    private fun putInt32Le(buf: ByteArray, offset: Int, value: Int) {
      buf[offset] = (value and 0xFF).toByte()
      buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
      buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
      buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }

    private fun buildLocalFileHeader(
      flags: Int,
      method: Int,
      dosTime: Int,
      dosDate: Int,
      crc32: Long,
      compressedSize: Long,
      uncompressedSize: Long,
      nameBytes: ByteArray,
      extraBytes: ByteArray,
    ): ByteArray {
      return ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(0x04034b50)
        putShort(20.toShort())
        putShort(flags.toShort())
        putShort(method.toShort())
        putShort(dosTime.toShort())
        putShort(dosDate.toShort())
        putInt(crc32.toInt())
        putInt(compressedSize.toInt())
        putInt(uncompressedSize.toInt())
        putShort(nameBytes.size.toShort())
        putShort(extraBytes.size.toShort())
      }.array()
    }

    private fun buildCentralDirRecord(meta: WrittenEntryMeta): ByteArray {
      return ByteBuffer.allocate(46 + meta.nameBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(0x02014b50)
        putShort(20.toShort())
        putShort(20.toShort())
        putShort(meta.flags.toShort())
        putShort(meta.method.toShort())
        putShort(meta.dosTime.toShort())
        putShort(meta.dosDate.toShort())
        putInt(meta.crc32.toInt())
        putInt(meta.compressedSize.toInt())
        putInt(meta.uncompressedSize.toInt())
        putShort(meta.nameBytes.size.toShort())
        putShort(0.toShort()) // extra len
        putShort(0.toShort()) // comment len
        putShort(0.toShort()) // disk start
        putShort(0.toShort()) // internal attrs
        putInt(0) // external attrs
        putInt(meta.localHeaderOffset.toInt())
        put(meta.nameBytes)
      }.array()
    }

    private fun buildEocd(entryCount: Int, cdSize: Long, cdOffset: Long): ByteArray {
      return ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
        putInt(0x06054b50)
        putShort(0.toShort())
        putShort(0.toShort())
        putShort(entryCount.toShort())
        putShort(entryCount.toShort())
        putInt(cdSize.toInt())
        putInt(cdOffset.toInt())
        putShort(0.toShort())
      }.array()
    }
  }
}
