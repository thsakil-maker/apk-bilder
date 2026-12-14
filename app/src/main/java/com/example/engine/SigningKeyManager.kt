package com.example.engine

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Calendar
import java.util.Date
import java.util.Properties
import java.util.UUID

data class LoadedSigningKey(
  val profile: SigningProfile,
  val privateKey: PrivateKey,
  val certificate: X509Certificate,
)

class SigningKeyManager(storageDir: File) {

  private val keysFolder = File(storageDir, "signing_keys").apply { mkdirs() }
  private val indexFile = File(keysFolder, "profiles.properties")

  fun ensureDefaultKey(): List<SigningProfile> {
    val existing = loadProfiles()
    if (existing.isNotEmpty()) return existing
    createProfile(
      name = "Zip2Apk Release Key",
      commonName = "Zip2Apk Builder",
      organization = "On-Device Studio",
      country = "US",
      validYears = 25,
      isDefault = true,
    )
    return loadProfiles()
  }

  fun loadProfiles(): List<SigningProfile> {
    if (!indexFile.exists()) return emptyList()
    return runCatching {
      val props = Properties()
      FileInputStream(indexFile).use { props.load(it) }
      val count = props.getProperty("count", "0").toIntOrNull() ?: 0
      buildList {
        for (i in 0 until count) {
          val prefix = "key.$i."
          val id = props.getProperty("${prefix}id") ?: continue
          if (File(keysFolder, "$id.pk8").exists() && File(keysFolder, "$id.der").exists()) {
            add(
              SigningProfile(
                id = id,
                name = props.getProperty("${prefix}name", "Signing Key"),
                commonName = props.getProperty("${prefix}commonName", "Developer"),
                organization = props.getProperty("${prefix}organization", "Studio"),
                country = props.getProperty("${prefix}country", "US"),
                createdAtMillis = props.getProperty("${prefix}createdAtMillis", "0").toLongOrNull() ?: 0L,
                validYears = props.getProperty("${prefix}validYears", "25").toIntOrNull() ?: 25,
                sha256Fingerprint = props.getProperty("${prefix}sha256", ""),
                sha1Fingerprint = props.getProperty("${prefix}sha1", ""),
                isDefault = props.getProperty("${prefix}isDefault", "false").toBoolean(),
              )
            )
          }
        }
      }
    }.getOrDefault(emptyList())
  }

  fun loadKeyMaterial(profileId: String): LoadedSigningKey {
    val profile = loadProfiles().firstOrNull { it.id == profileId }
      ?: error("Signing key profile not found: $profileId")
    val pk8Bytes = File(keysFolder, "$profileId.pk8").readBytes()
    val derBytes = File(keysFolder, "$profileId.der").readBytes()
    val privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pk8Bytes))
    val cert =
      CertificateFactory.getInstance("X.509")
        .generateCertificate(ByteArrayInputStream(derBytes)) as X509Certificate
    return LoadedSigningKey(profile = profile, privateKey = privateKey, certificate = cert)
  }

  fun createProfile(
    name: String,
    commonName: String,
    organization: String,
    country: String,
    validYears: Int,
    isDefault: Boolean = false,
  ): SigningProfile {
    val cleanName = name.trim().ifEmpty { "Custom Signing Key" }
    val cleanCn = commonName.trim().ifEmpty { "Zip2Apk User" }
    val cleanOrg = organization.trim().ifEmpty { "Independent" }
    val cleanCountry =
      country.trim().uppercase().take(2).padEnd(2, 'X').replace(Regex("[^A-Z]"), "X")
    val clampedYears = validYears.coerceIn(1, 50)

    val keyPairGenerator = KeyPairGenerator.getInstance("RSA")
    keyPairGenerator.initialize(2048, SecureRandom())
    val keyPair = keyPairGenerator.generateKeyPair()

    val now = Date()
    val cal = Calendar.getInstance().apply {
      time = now
      add(Calendar.YEAR, clampedYears)
    }
    val notAfter = cal.time

    val serial = BigInteger(63, SecureRandom()).abs().max(BigInteger.ONE)
    val certDer = buildSelfSignedX509Der(
      publicKeyEncoded = keyPair.public.encoded,
      privateKey = keyPair.private,
      serial = serial,
      commonName = cleanCn,
      organization = cleanOrg,
      country = cleanCountry,
      notBefore = now,
      notAfter = notAfter,
    )

    val parsedCert =
      CertificateFactory.getInstance("X.509")
        .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate

    val sha256 = fingerprintHex(parsedCert.encoded, "SHA-256")
    val sha1 = fingerprintHex(parsedCert.encoded, "SHA-1")

    val id = UUID.randomUUID().toString().replace("-", "").take(12)
    File(keysFolder, "$id.pk8").writeBytes(keyPair.private.encoded)
    File(keysFolder, "$id.der").writeBytes(parsedCert.encoded)

    val newProfile =
      SigningProfile(
        id = id,
        name = cleanName,
        commonName = cleanCn,
        organization = cleanOrg,
        country = cleanCountry,
        createdAtMillis = now.time,
        validYears = clampedYears,
        sha256Fingerprint = sha256,
        sha1Fingerprint = sha1,
        isDefault = isDefault,
      )

    val updated = loadProfiles() + newProfile
    saveProfiles(updated)
    return newProfile
  }

  fun deleteProfile(profileId: String): List<SigningProfile> {
    val current = loadProfiles()
    if (current.size <= 1) return current
    val remaining = current.filterNot { it.id == profileId }
    File(keysFolder, "$profileId.pk8").delete()
    File(keysFolder, "$profileId.der").delete()
    saveProfiles(remaining)
    return remaining
  }

  private fun saveProfiles(profiles: List<SigningProfile>) {
    val props = Properties()
    props.setProperty("count", profiles.size.toString())
    profiles.forEachIndexed { i, p ->
      val prefix = "key.$i."
      props.setProperty("${prefix}id", p.id)
      props.setProperty("${prefix}name", p.name)
      props.setProperty("${prefix}commonName", p.commonName)
      props.setProperty("${prefix}organization", p.organization)
      props.setProperty("${prefix}country", p.country)
      props.setProperty("${prefix}createdAtMillis", p.createdAtMillis.toString())
      props.setProperty("${prefix}validYears", p.validYears.toString())
      props.setProperty("${prefix}sha256", p.sha256Fingerprint)
      props.setProperty("${prefix}sha1", p.sha1Fingerprint)
      props.setProperty("${prefix}isDefault", p.isDefault.toString())
    }
    FileOutputStream(indexFile).use { props.store(it, "Zip2Apk Signing Profiles") }
  }

  companion object {
    private const val OID_SHA256_WITH_RSA = "1.2.840.113549.1.1.11"
    private const val OID_CN = "2.5.4.3"
    private const val OID_O = "2.5.4.10"
    private const val OID_C = "2.5.4.6"

    fun fingerprintHex(bytes: ByteArray, algorithm: String): String {
      val digest = MessageDigest.getInstance(algorithm).digest(bytes)
      return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun buildDistinguishedName(cn: String, org: String, country: String): ByteArray {
      val rdnC = DerEncoder.set(DerEncoder.sequence(DerEncoder.oid(OID_C), DerEncoder.printableString(country)))
      val rdnO = DerEncoder.set(DerEncoder.sequence(DerEncoder.oid(OID_O), DerEncoder.utf8String(org)))
      val rdnCn = DerEncoder.set(DerEncoder.sequence(DerEncoder.oid(OID_CN), DerEncoder.utf8String(cn)))
      return DerEncoder.sequence(rdnC, rdnO, rdnCn)
    }

    private fun buildSelfSignedX509Der(
      publicKeyEncoded: ByteArray,
      privateKey: PrivateKey,
      serial: BigInteger,
      commonName: String,
      organization: String,
      country: String,
      notBefore: Date,
      notAfter: Date,
    ): ByteArray {
      val sigAlg = DerEncoder.sequence(DerEncoder.oid(OID_SHA256_WITH_RSA), DerEncoder.nullValue())
      val dn = buildDistinguishedName(commonName, organization, country)
      val validity = DerEncoder.sequence(
        DerEncoder.utcOrGeneralizedTime(notBefore),
        DerEncoder.utcOrGeneralizedTime(notAfter),
      )

      val tbsCertificate = DerEncoder.sequence(
        DerEncoder.contextExplicit(0, DerEncoder.integer(2L)),
        DerEncoder.integer(serial),
        sigAlg,
        dn,
        validity,
        dn,
        publicKeyEncoded,
      )

      val signer = Signature.getInstance("SHA256withRSA")
      signer.initSign(privateKey)
      signer.update(tbsCertificate)
      val sigBytes = signer.sign()

      return DerEncoder.sequence(
        tbsCertificate,
        sigAlg,
        DerEncoder.bitString(sigBytes),
      )
    }
  }
}
