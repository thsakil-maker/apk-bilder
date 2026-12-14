package com.example.engine

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Properties

class BuildHistoryStore(storageDir: File) {

  private val historyFile = File(storageDir, "build_history.properties")
  val buildsFolder = File(storageDir, "builds").apply { mkdirs() }

  fun loadHistory(): List<BuildHistoryItem> {
    if (!historyFile.exists()) return emptyList()
    return runCatching {
      val props = Properties()
      FileInputStream(historyFile).use { props.load(it) }
      val count = props.getProperty("count", "0").toIntOrNull() ?: 0
      buildList {
        for (i in 0 until count) {
          val p = "item.$i."
          val id = props.getProperty("${p}id") ?: continue
          add(
            BuildHistoryItem(
              id = id,
              inputFileName = props.getProperty("${p}inputFileName", ""),
              outputFileName = props.getProperty("${p}outputFileName", ""),
              outputFilePath = props.getProperty("${p}outputFilePath", ""),
              outputSizeBytes = props.getProperty("${p}outputSizeBytes", "0").toLongOrNull() ?: 0L,
              kind =
                runCatching {
                  ArchiveKind.valueOf(props.getProperty("${p}kind", ArchiveKind.READY_APK.name))
                }.getOrDefault(ArchiveKind.READY_APK),
              signingKeyName = props.getProperty("${p}signingKeyName", ""),
              sha256Fingerprint = props.getProperty("${p}sha256", ""),
              v1Signed = props.getProperty("${p}v1Signed", "false").toBoolean(),
              v2Signed = props.getProperty("${p}v2Signed", "false").toBoolean(),
              aligned = props.getProperty("${p}aligned", "false").toBoolean(),
              timestampMillis = props.getProperty("${p}timestampMillis", "0").toLongOrNull() ?: 0L,
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  fun addItem(item: BuildHistoryItem): List<BuildHistoryItem> {
    val updated = (listOf(item) + loadHistory()).take(30)
    saveHistory(updated)
    return updated
  }

  fun clearAll(): List<BuildHistoryItem> {
    buildsFolder.listFiles()?.forEach { it.delete() }
    if (historyFile.exists()) historyFile.delete()
    return emptyList()
  }

  private fun saveHistory(items: List<BuildHistoryItem>) {
    val props = Properties()
    props.setProperty("count", items.size.toString())
    items.forEachIndexed { i, item ->
      val p = "item.$i."
      props.setProperty("${p}id", item.id)
      props.setProperty("${p}inputFileName", item.inputFileName)
      props.setProperty("${p}outputFileName", item.outputFileName)
      props.setProperty("${p}outputFilePath", item.outputFilePath)
      props.setProperty("${p}outputSizeBytes", item.outputSizeBytes.toString())
      props.setProperty("${p}kind", item.kind.name)
      props.setProperty("${p}signingKeyName", item.signingKeyName)
      props.setProperty("${p}sha256", item.sha256Fingerprint)
      props.setProperty("${p}v1Signed", item.v1Signed.toString())
      props.setProperty("${p}v2Signed", item.v2Signed.toString())
      props.setProperty("${p}aligned", item.aligned.toString())
      props.setProperty("${p}timestampMillis", item.timestampMillis.toString())
    }
    FileOutputStream(historyFile).use { props.store(it, "Zip2Apk Build History") }
  }
}
