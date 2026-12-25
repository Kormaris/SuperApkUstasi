package com.piwi.apkcopy

import java.io.File
import java.util.zip.ZipFile

object DeepScanEngine {

    data class ScanHit(
        val entryName: String,
        val matchCount: Int,
        val sample: String
    )

    private val TEXT_EXTENSIONS = setOf(
        ".json", ".txt", ".properties", ".xml", ".html", ".htm",
        ".js", ".css", ".csv", ".ini", ".cfg", ".conf", ".md", ".yaml", ".yml"
    )

    fun isEditableTextEntry(entryName: String): Boolean {
        val lower = entryName.lowercase()
        if (lower == "androidmanifest.xml" || lower == "resources.arsc") return false
        if (lower.startsWith("meta-inf/")) return false
        return TEXT_EXTENSIONS.any { lower.endsWith(it) } ||
                (lower.startsWith("assets/") && !isBinaryAsset(lower))
    }

    private fun isBinaryAsset(lower: String): Boolean {
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".mp3") ||
                lower.endsWith(".mp4") || lower.endsWith(".wav") || lower.endsWith(".ttf") ||
                lower.endsWith(".otf") || lower.endsWith(".so") || lower.endsWith(".dex") ||
                lower.endsWith(".zip") || lower.endsWith(".jar") || lower.endsWith(".apk")
    }

    fun deepSearch(apkFile: File, model: BinaryXml.XmlModel?, query: String): List<ScanHit> {
        if (query.isBlank()) return emptyList()
        val hits = mutableListOf<ScanHit>()

        if (model != null) {
            val matched = model.strings.filter { it.contains(query, ignoreCase = true) }
            if (matched.isNotEmpty()) {
                hits.add(ScanHit("AndroidManifest.xml", matched.size, matched.first().take(80)))
            }
        }

        ZipFile(apkFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val e = entries.nextElement()
                if (e.isDirectory || !isEditableTextEntry(e.name)) continue
                if (e.size > 2 * 1024 * 1024) continue

                val content = try {
                    zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) }
                } catch (_: Exception) {
                    continue
                }

                if (content.contains(query, ignoreCase = true)) {
                    val regex = Regex(Regex.escape(query), RegexOption.IGNORE_CASE)
                    val count = regex.findAll(content).count()
                    val idx = content.indexOf(query, ignoreCase = true)
                    val start = (idx - 20).coerceAtLeast(0)
                    val end = (idx + query.length + 40).coerceAtMost(content.length)
                    hits.add(ScanHit(e.name, count, content.substring(start, end).replace("\n", " ")))
                }
            }
        }
        return hits
    }
}
