package com.example

import com.example.engine.ApkBuilderEngine
import com.example.engine.ArchiveInspector
import com.example.engine.ArchiveKind
import com.example.engine.BuildOptions
import com.example.engine.GradleZipPrep
import com.example.engine.SigningKeyManager
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.X509EncodedKeySpec
import java.util.jar.JarFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkBuilderEngineTest {

  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `inspects signs zipaligns and cryptographically verifies v1 and v2 APK`() {
    val root = tempFolder.newFolder("apk_test")
    val keyManager = SigningKeyManager(File(root, "keys"))
    val profiles = keyManager.ensureDefaultKey()
    assertTrue(profiles.isNotEmpty())
    val loadedKey = keyManager.loadKeyMaterial(profiles.first().id)

    val inputZip = createSampleUnsignedApk(File(root, "unsigned_app.zip"))

    val inspection = ArchiveInspector.inspect(inputZip, "unsigned_app.zip")
    assertEquals(ArchiveKind.READY_APK, inspection.kind)
    assertTrue(inspection.hasBinaryManifest)
    assertEquals(1, inspection.dexCount)
    assertEquals(listOf("arm64-v8a"), inspection.nativeAbis)

    val outApk = File(root, "signed_output.apk")
    val engine = ApkBuilderEngine(File(root, "work"))
    val result =
      engine.buildAndSignApk(
        inspection = inspection,
        options = BuildOptions(),
        loadedKey = loadedKey,
        outputFile = outApk,
        onProgress = { _, _ -> },
      )

    assertTrue(outApk.exists())
    assertTrue(result.v1Signed)
    assertTrue(result.v2Signed)
    assertTrue(result.alignedEntriesCount >= 2)

    verifyV1AndV2AndAlignment(outApk, loadedKey.certificate)
  }

  @Test
  fun `extracts inner apk from outer zip and signs cleanly`() {
    val root = tempFolder.newFolder("outer_zip_test")
    val keyManager = SigningKeyManager(File(root, "keys"))
    val profiles = keyManager.ensureDefaultKey()
    val loadedKey = keyManager.loadKeyMaterial(profiles.first().id)

    val innerApk = createSampleUnsignedApk(File(root, "app-release-unsigned.apk"))
    val outerZip = File(root, "bundle_download.zip")
    ZipOutputStream(FileOutputStream(outerZip)).use { zos ->
      zos.putNextEntry(ZipEntry("release/app-release-unsigned.apk"))
      zos.write(innerApk.readBytes())
      zos.closeEntry()
    }

    val inspection = ArchiveInspector.inspect(outerZip, "bundle_download.zip")
    assertEquals(ArchiveKind.ZIP_CONTAINING_APK, inspection.kind)
    assertEquals("release/app-release-unsigned.apk", inspection.selectedInnerApk)

    val outApk = File(root, "final_signed.apk")
    ApkBuilderEngine(File(root, "work")).buildAndSignApk(
      inspection = inspection,
      options = BuildOptions(),
      loadedKey = loadedKey,
      outputFile = outApk,
      onProgress = { _, _ -> },
    )

    verifyV1AndV2AndAlignment(outApk, loadedKey.certificate)
  }

  @Test
  fun `detects gradle source zip and embeds autobuild workflow`() {
    val root = tempFolder.newFolder("gradle_test")
    val sourceZip = File(root, "aistudio_project.zip")
    ZipOutputStream(FileOutputStream(sourceZip)).use { zos ->
      zos.putNextEntry(ZipEntry("MyApp/app/build.gradle.kts"))
      zos.write(
        """
        android {
          defaultConfig {
            applicationId = "com.example.demo"
            minSdk = 24
            targetSdk = 36
          }
        }
        dependencies { implementation(libs.androidx.compose.material3) }
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
      )
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("MyApp/app/src/main/res/values/strings.xml"))
      zos.write("<resources><string name=\"app_name\">DemoApp</string></resources>".toByteArray())
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("MyApp/app/src/main/java/MainActivity.kt"))
      zos.write("class MainActivity".toByteArray())
      zos.closeEntry()
    }

    val inspection = ArchiveInspector.inspect(sourceZip, "aistudio_project.zip")
    assertEquals(ArchiveKind.GRADLE_SOURCE, inspection.kind)
    assertEquals("DemoApp", inspection.gradleInfo?.appName)
    assertEquals("com.example.demo", inspection.gradleInfo?.applicationId)
    assertEquals(true, inspection.gradleInfo?.hasCompose)

    val outZip = File(root, "prepared_autobuild.zip")
    GradleZipPrep.prepareAutoBuildZip(inspection, outZip) { _, _ -> }

    java.util.zip.ZipFile(outZip).use { zf ->
      assertNotNull(zf.getEntry("MyApp/.github/workflows/build-apk.yml"))
    }
  }

  @Test
  fun `resigns real compiled debug apk cleanly`() {
    val realApk =
      listOf(
        File("build/outputs/apk/debug/app-debug.apk"),
        File("app/build/outputs/apk/debug/app-debug.apk"),
      ).firstOrNull { it.exists() }
    org.junit.Assume.assumeTrue("app-debug.apk not built yet", realApk != null)

    val root = tempFolder.newFolder("real_apk_test")
    val keyManager = SigningKeyManager(File(root, "keys"))
    val profiles = keyManager.ensureDefaultKey()
    val loadedKey = keyManager.loadKeyMaterial(profiles.first().id)

    val inspection = ArchiveInspector.inspect(realApk!!, realApk.name)
    assertEquals(ArchiveKind.READY_APK, inspection.kind)
    assertTrue(inspection.hasBinaryManifest)
    assertTrue(inspection.hasResourcesArsc)

    val outApk = File(root, "resigned-test.apk")
    val result =
      ApkBuilderEngine(File(root, "work")).buildAndSignApk(
        inspection = inspection,
        options = BuildOptions(),
        loadedKey = loadedKey,
        outputFile = outApk,
        onProgress = { _, _ -> },
      )

    assertTrue(outApk.exists())
    assertTrue(result.v1Signed)
    assertTrue(result.v2Signed)
    verifyV1AndV2AndAlignment(outApk, loadedKey.certificate, expectNativeSo = false)
  }

  @Test
  fun `extracts real compiled apk from outer zip and signs with custom key`() {
    val realApk =
      listOf(
        File("build/outputs/apk/debug/app-debug.apk"),
        File("app/build/outputs/apk/debug/app-debug.apk"),
      ).firstOrNull { it.exists() }
    org.junit.Assume.assumeTrue("app-debug.apk not built yet", realApk != null)

    val root = tempFolder.newFolder("real_zip_to_apk_test")
    val keyManager = SigningKeyManager(File(root, "keys"))
    keyManager.ensureDefaultKey()
    val customProfile =
      keyManager.createProfile(
        name = "Custom Test Key",
        commonName = "Zip2Apk Tester",
        organization = "QA Lab",
        country = "BD",
        validYears = 10,
      )
    val loadedKey = keyManager.loadKeyMaterial(customProfile.id)

    val outerZip = File(root, "exported_apk_bundle.zip")
    ZipOutputStream(FileOutputStream(outerZip)).use { zos ->
      zos.putNextEntry(ZipEntry("output/app-debug.apk"))
      realApk!!.inputStream().use { it.copyTo(zos) }
      zos.closeEntry()
    }

    val inspection = ArchiveInspector.inspect(outerZip, "exported_apk_bundle.zip")
    assertEquals(ArchiveKind.ZIP_CONTAINING_APK, inspection.kind)
    assertEquals("output/app-debug.apk", inspection.selectedInnerApk)

    val outApk = File(root, "from_zip_signed.apk")
    val result =
      ApkBuilderEngine(File(root, "work")).buildAndSignApk(
        inspection = inspection,
        options = BuildOptions(),
        loadedKey = loadedKey,
        outputFile = outApk,
        onProgress = { _, _ -> },
      )

    assertTrue(outApk.exists())
    assertTrue(result.v1Signed)
    assertTrue(result.v2Signed)
    verifyV1AndV2AndAlignment(outApk, loadedKey.certificate, expectNativeSo = false)
  }

  private fun createSampleUnsignedApk(dest: File): File {
    ZipOutputStream(FileOutputStream(dest)).use { zos ->
      zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
      zos.write(byteArrayOf(0x03, 0x00, 0x08, 0x00, 0x20, 0x00, 0x00, 0x00))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("classes.dex"))
      zos.write("dex\n039\u0000payload".toByteArray(StandardCharsets.UTF_8))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("resources.arsc"))
      zos.write(byteArrayOf(0x02, 0x00, 0x0C, 0x00, 1, 2, 3, 4))
      zos.closeEntry()

      zos.putNextEntry(ZipEntry("lib/arm64-v8a/libnative.so"))
      zos.write(ByteArray(128) { it.toByte() })
      zos.closeEntry()
    }
    return dest
  }

  private fun verifyV1AndV2AndAlignment(
    outApk: File,
    expectedCert: X509Certificate,
    expectNativeSo: Boolean = true,
  ) {
    // 1. Verify v1 JAR signatures pass with JarFile(verify = true)
    JarFile(outApk, true).use { jar ->
      assertNotNull(jar.getJarEntry("META-INF/MANIFEST.MF"))
      assertNotNull(jar.getJarEntry("META-INF/CERT.SF"))
      assertNotNull(jar.getJarEntry("META-INF/CERT.RSA"))
      val dexEntry = jar.getJarEntry("classes.dex")
      jar.getInputStream(dexEntry).use { it.readBytes() }
      assertTrue(dexEntry.certificates?.isNotEmpty() == true)
    }

    // 2. Verify 4-byte alignment of resources.arsc and 16KB alignment of .so when present
    assertEquals(0L, findDataOffset(outApk, "resources.arsc") % 4L)
    if (expectNativeSo) {
      assertEquals(0L, findDataOffset(outApk, "lib/arm64-v8a/libnative.so") % 16384L)
    }

    // 3. Full APK Signature Scheme v2 structural + cryptographic verification
    val raw = outApk.readBytes()
    val eocdPos = raw.size - 22
    val eocdBb = ByteBuffer.wrap(raw.copyOfRange(eocdPos, raw.size)).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(0x06054b50, eocdBb.int)
    eocdBb.position(12)
    val cdSize = eocdBb.int
    val cdOffset = eocdBb.int

    val footerMagic = String(raw, cdOffset - 16, 16, StandardCharsets.US_ASCII)
    assertEquals("APK Sig Block 42", footerMagic)

    val sizeInFooter =
      ByteBuffer.wrap(raw.copyOfRange(cdOffset - 24, cdOffset - 16))
        .order(ByteOrder.LITTLE_ENDIAN)
        .long
    val sigBlockStart = cdOffset - (8 + sizeInFooter.toInt())
    val sizeInHeader =
      ByteBuffer.wrap(raw.copyOfRange(sigBlockStart, sigBlockStart + 8))
        .order(ByteOrder.LITTLE_ENDIAN)
        .long
    assertEquals(sizeInFooter, sizeInHeader)

    // Parse ID-value pair 0x7109871a
    val pairBuf =
      ByteBuffer.wrap(raw.copyOfRange(sigBlockStart + 8, cdOffset - 24))
        .order(ByteOrder.LITTLE_ENDIAN)
    val pairLen = pairBuf.long
    val blockId = pairBuf.int
    assertEquals(0x7109871a, blockId)
    val v2Value = ByteArray((pairLen - 4).toInt())
    pairBuf.get(v2Value)

    val v2Buf = ByteBuffer.wrap(v2Value).order(ByteOrder.LITTLE_ENDIAN)
    val signersSlice = readLenSlice(v2Buf)
    val signersBuf = ByteBuffer.wrap(signersSlice).order(ByteOrder.LITTLE_ENDIAN)
    val signerSlice = readLenSlice(signersBuf)
    assertEquals(0, signersBuf.remaining())

    val signerBuf = ByteBuffer.wrap(signerSlice).order(ByteOrder.LITTLE_ENDIAN)
    val signedDataBytes = readLenSlice(signerBuf)
    val signaturesBytes = readLenSlice(signerBuf)
    val publicKeyBytes = readLenSlice(signerBuf)
    assertEquals(0, signerBuf.remaining())
    assertArrayEquals(expectedCert.publicKey.encoded, publicKeyBytes)

    // Verify RSA signature over signedDataBytes
    val sigsBuf = ByteBuffer.wrap(signaturesBytes).order(ByteOrder.LITTLE_ENDIAN)
    val sigEntryBuf = ByteBuffer.wrap(readLenSlice(sigsBuf)).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(0x0103, sigEntryBuf.int)
    val signatureBytes = readLenSlice(sigEntryBuf)

    val parsedPubKey =
      KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKeyBytes))
    val verifier = Signature.getInstance("SHA256withRSA")
    verifier.initVerify(parsedPubKey)
    verifier.update(signedDataBytes)
    assertTrue("APK v2 RSA signature verification failed", verifier.verify(signatureBytes))

    // Parse signedDataBytes: digests, certificates, additionalAttributes (length 0)
    val sdBuf = ByteBuffer.wrap(signedDataBytes).order(ByteOrder.LITTLE_ENDIAN)
    val digestsSlice = readLenSlice(sdBuf)
    val certsSlice = readLenSlice(sdBuf)
    val addlAttrsSlice = readLenSlice(sdBuf)
    assertEquals(0, sdBuf.remaining())
    assertEquals(0, addlAttrsSlice.size)

    val certBuf = ByteBuffer.wrap(certsSlice).order(ByteOrder.LITTLE_ENDIAN)
    val certBytes = readLenSlice(certBuf)
    val parsedCert =
      CertificateFactory.getInstance("X.509")
        .generateCertificate(ByteArrayInputStream(certBytes)) as X509Certificate
    assertArrayEquals(expectedCert.encoded, parsedCert.encoded)

    val dBuf = ByteBuffer.wrap(digestsSlice).order(ByteOrder.LITTLE_ENDIAN)
    val digestEntryBuf = ByteBuffer.wrap(readLenSlice(dBuf)).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(0x0103, digestEntryBuf.int)
    val storedDigest = readLenSlice(digestEntryBuf)

    // Recompute v2 content digest restoring original cdOffset in EOCD
    val patchedEocd = raw.copyOfRange(eocdPos, raw.size)
    ByteBuffer.wrap(patchedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, sigBlockStart)
    val recomputedDigest =
      computeExpectedV2Digest(
        entriesSection = raw.copyOfRange(0, sigBlockStart),
        cdSection = raw.copyOfRange(cdOffset, cdOffset + cdSize),
        eocdSection = patchedEocd,
      )
    assertArrayEquals(recomputedDigest, storedDigest)
  }

  private fun readLenSlice(buf: ByteBuffer): ByteArray {
    val len = buf.int
    val out = ByteArray(len)
    buf.get(out)
    return out
  }

  private fun computeExpectedV2Digest(
    entriesSection: ByteArray,
    cdSection: ByteArray,
    eocdSection: ByteArray,
  ): ByteArray {
    val sha256 = MessageDigest.getInstance("SHA-256")
    val chunkDigests = ArrayList<ByteArray>()
    for (section in listOf(entriesSection, cdSection, eocdSection)) {
      var off = 0
      while (off < section.size) {
        val len = minOf(1024 * 1024, section.size - off)
        val hdr =
          ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(0xa5.toByte()).putInt(len).array()
        sha256.reset()
        sha256.update(hdr)
        sha256.update(section, off, len)
        chunkDigests.add(sha256.digest())
        off += len
      }
    }
    val topHdr =
      ByteBuffer.allocate(5)
        .order(ByteOrder.LITTLE_ENDIAN)
        .put(0x5a.toByte())
        .putInt(chunkDigests.size)
        .array()
    sha256.reset()
    sha256.update(topHdr)
    chunkDigests.forEach { sha256.update(it) }
    return sha256.digest()
  }

  private fun findDataOffset(apkFile: File, targetName: String): Long {
    RandomAccessFile(apkFile, "r").use { raf ->
      val len = raf.length()
      var pos = 0L
      val header = ByteArray(30)
      while (pos + 30 <= len) {
        raf.seek(pos)
        raf.readFully(header)
        val bb = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val sig = bb.int
        if (sig != 0x04034b50) break
        bb.position(18)
        val compSize = bb.int.toLong() and 0xFFFFFFFFL
        bb.position(26)
        val nameLen = bb.short.toInt() and 0xFFFF
        val extraLen = bb.short.toInt() and 0xFFFF
        val nameBytes = ByteArray(nameLen)
        raf.readFully(nameBytes)
        val name = String(nameBytes, StandardCharsets.UTF_8)
        val dataStart = pos + 30L + nameLen + extraLen
        if (name == targetName) return dataStart
        pos = dataStart + compSize
      }
    }
    error("Entry not found: $targetName")
  }
}
