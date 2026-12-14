package com.example.engine

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Minimal RFC 5280 / PKCS#7 ASN.1 DER encoder for pure-Kotlin X.509 certificate
 * generation and CMS SignedData (META-INF/CERT.RSA) construction.
 */
object DerEncoder {

  fun tlv(tag: Int, value: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(tag)
    writeLength(out, value.size)
    out.write(value)
    return out.toByteArray()
  }

  private fun writeLength(out: ByteArrayOutputStream, len: Int) {
    if (len < 128) {
      out.write(len)
    } else {
      val bytes = ByteArrayOutputStream()
      var v = len
      while (v > 0) {
        bytes.write(v and 0xFF)
        v = v ushr 8
      }
      val raw = bytes.toByteArray().reversedArray()
      out.write(0x80 or raw.size)
      out.write(raw)
    }
  }

  fun sequence(vararg items: ByteArray): ByteArray {
    val body = ByteArrayOutputStream()
    items.forEach { body.write(it) }
    return tlv(0x30, body.toByteArray())
  }

  fun set(vararg items: ByteArray): ByteArray {
    val body = ByteArrayOutputStream()
    items.forEach { body.write(it) }
    return tlv(0x31, body.toByteArray())
  }

  fun integer(value: BigInteger): ByteArray = tlv(0x02, value.toByteArray())

  fun integer(value: Long): ByteArray = integer(BigInteger.valueOf(value))

  fun nullValue(): ByteArray = byteArrayOf(0x05, 0x00)

  fun octetString(bytes: ByteArray): ByteArray = tlv(0x04, bytes)

  fun bitString(bytes: ByteArray, unusedBits: Int = 0): ByteArray {
    val body = ByteArray(bytes.size + 1)
    body[0] = unusedBits.toByte()
    System.arraycopy(bytes, 0, body, 1, bytes.size)
    return tlv(0x03, body)
  }

  fun utf8String(value: String): ByteArray =
    tlv(0x0C, value.toByteArray(StandardCharsets.UTF_8))

  fun printableString(value: String): ByteArray =
    tlv(0x13, value.toByteArray(StandardCharsets.US_ASCII))

  fun oid(oidString: String): ByteArray {
    val parts = oidString.split(".").map { it.toInt() }
    require(parts.size >= 2) { "Invalid OID: $oidString" }
    val out = ByteArrayOutputStream()
    out.write(parts[0] * 40 + parts[1])
    for (i in 2 until parts.size) {
      encodeBase128(out, parts[i])
    }
    return tlv(0x06, out.toByteArray())
  }

  private fun encodeBase128(out: ByteArrayOutputStream, value: Int) {
    if (value < 0x80) {
      out.write(value)
      return
    }
    val stack = ArrayList<Int>(5)
    var v = value
    stack.add(v and 0x7F)
    v = v ushr 7
    while (v > 0) {
      stack.add((v and 0x7F) or 0x80)
      v = v ushr 7
    }
    for (idx in stack.indices.reversed()) {
      out.write(stack[idx])
    }
  }

  fun contextExplicit(tagNumber: Int, inner: ByteArray): ByteArray =
    tlv(0xA0 or tagNumber, inner)

  fun contextImplicitConstructed(tagNumber: Int, inner: ByteArray): ByteArray =
    tlv(0xA0 or tagNumber, inner)

  fun utcOrGeneralizedTime(date: Date): ByteArray {
    val utcFormat = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    val genFormat = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
      timeZone = TimeZone.getTimeZone("UTC")
    }
    val year = genFormat.format(date).substring(0, 4).toInt()
    return if (year in 1950..2049) {
      tlv(0x17, utcFormat.format(date).toByteArray(StandardCharsets.US_ASCII))
    } else {
      tlv(0x18, genFormat.format(date).toByteArray(StandardCharsets.US_ASCII))
    }
  }
}
