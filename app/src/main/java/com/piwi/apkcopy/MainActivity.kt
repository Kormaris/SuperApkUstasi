package com.piwi.apkcopy

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.widget.*
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class MainActivity : Activity() {

    private val REQ_PICK_APK = 1001

    private val COLOR_BG = Color.parseColor("#121212")
    private val COLOR_CARD = Color.parseColor("#1E1E1E")
    private val COLOR_ACCENT = Color.parseColor("#00E676")
    private val COLOR_TEXT = Color.parseColor("#FFFFFF")
    private val COLOR_SUBTEXT = Color.parseColor("#B0B0B0")

    private var selectedApkFile: File? = null
    private var currentModel: BinaryXml.XmlModel? = null
    private val customReplacements = mutableMapOf<String, String>()
    private val textFileReplacements = mutableMapOf<String, String>()

    private lateinit var statusText: TextView
    private lateinit var oldPkgEdit: EditText
    private lateinit var newPkgEdit: EditText
    private lateinit var certDnEdit: EditText
    private lateinit var bulkBtn: Button
    private lateinit var buildBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(COLOR_BG)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 48, 36, 48)
        }

        val title = TextView(this).apply {
            text = "Süper APK Ustası v4"
            textSize = 24f
            setTextColor(COLOR_ACCENT)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 8)
        }
        statusText = TextView(this).apply {
            text = "Başlamak için bir APK seçin."
            textSize = 14f
            setTextColor(COLOR_SUBTEXT)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 32)
        }

        val pickBtn = createStyledButton("1. APK Dosyası Seç", "#2979FF") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/vnd.android.package-archive"
            }
            startActivityForResult(intent, REQ_PICK_APK)
        }

        oldPkgEdit = createStyledEditText("Eski paket adı (otomatik veya elle)")
        newPkgEdit = createStyledEditText("Yeni paket adı (ör: com.piwi.klon)")
        certDnEdit = createStyledEditText("Sertifika imzası (CN=ApkUstasi, O=Piwi, C=TR)").apply {
            setText("CN=ApkUstasi, O=Piwi, C=TR")
        }

        bulkBtn = createStyledButton("2. Derin Tarama & İz Temizle (0)", "#FF9100") {
            showBulkReplaceDialog()
        }

        buildBtn = createStyledButton("3. Yeniden Paketle & İmzala", "#00C853") {
            startBuild()
        }

        root.addView(title)
        root.addView(statusText)
        root.addView(pickBtn)
        root.addView(oldPkgEdit)
        root.addView(newPkgEdit)
        root.addView(certDnEdit)
        root.addView(bulkBtn)
        root.addView(buildBtn)

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun createStyledButton(label: String, hexColor: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 15f
            background = GradientDrawable().apply {
                setColor(Color.parseColor(hexColor))
                cornerRadius = 18f
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 14, 0, 14)
            }
            layoutParams = lp
            setPadding(24, 28, 24, 28)
            setOnClickListener { onClick() }
        }
    }

    private fun createStyledEditText(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_SUBTEXT)
            background = GradientDrawable().apply {
                setColor(COLOR_CARD)
                cornerRadius = 14f
                setStroke(2, Color.parseColor("#333333"))
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 10, 0, 10)
            }
            layoutParams = lp
            setPadding(28, 24, 28, 24)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_APK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            loadApkFromUri(uri)
        }
    }

    private fun loadApkFromUri(uri: Uri) {
        statusText.text = "APK okunuyor..."
        Thread {
            try {
                val outFile = File(cacheDir, "input.apk")
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(outFile).use { output -> input.copyTo(output) }
                }
                val manifestBytes = ZipFile(outFile).use { zip ->
                    val entry = zip.getEntry("AndroidManifest.xml")
                        ?: throw IllegalStateException("AndroidManifest.xml bulunamadı.")
                    zip.getInputStream(entry).use { readFully(it) }
                }
                val model = BinaryXml.parse(manifestBytes)
                selectedApkFile = outFile
                currentModel = model
                customReplacements.clear()
                textFileReplacements.clear()

                val name = getDisplayName(uri)
                runOnUiThread {
                    statusText.text = "Seçildi: $name (${model.strings.size} manifest metni)"
                    updateStringButtonText()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Hata: ${e.message}"
                }
            }
        }.start()
    }

    private fun getDisplayName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx)
        }
        return "secili.apk"
    }

    private fun updateStringButtonText() {
        val total = customReplacements.size + textFileReplacements.size
        bulkBtn.text = "2. Derin Tarama & İz Temizle ($total)"
    }

    private fun showBulkReplaceDialog() {
        val apk = selectedApkFile ?: run {
            Toast.makeText(this, "Önce bir APK seçin.", Toast.LENGTH_SHORT).show()
            return
        }
        val m = currentModel ?: return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 20, 28, 12)
            setBackgroundColor(COLOR_CARD)
        }
        val findEdit = createStyledEditText("Aranacak iz / isim / e-posta (ör: com.eski)")
        val replaceEdit = createStyledEditText("Yerine yazılacak (boş bırakılırsa siler)")
        container.addView(findEdit)
        container.addView(replaceEdit)

        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Derin Tarama & İz Temizleyici")
            .setMessage("Manifest + assets/ + JSON/XML/TXT içindeki tüm eşleşmeleri bulur.")
            .setView(container)
            .setNeutralButton("Sadece Tara") { _, _ ->
                val q = findEdit.text.toString().trim()
                if (q.isEmpty()) return@setNeutralButton
                Thread {
                    val hits = DeepScanEngine.deepSearch(apk, m, q)
                    runOnUiThread {
                        val msg = if (hits.isEmpty()) "Hiç eşleşme bulunamadı."
                        else hits.joinToString("\n\n") { "• ${it.entryName} (${it.matchCount} kez)\n  \"${it.sample}\"" }
                        AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                            .setTitle("Tarama Sonucu: ${hits.size} dosya")
                            .setMessage(msg)
                            .setPositiveButton("Tamam", null)
                            .show()
                    }
                }.start()
            }
            .setPositiveButton("Hepsini Değiştir") { _, _ ->
                val findStr = findEdit.text.toString()
                val repStr = replaceEdit.text.toString()
                if (findStr.isEmpty()) return@setPositiveButton

                var manifestCount = 0
                m.strings.distinct().forEach { s ->
                    if (s.contains(findStr, ignoreCase = true)) {
                        customReplacements[s] = s.replace(findStr, repStr, ignoreCase = true)
                        manifestCount++
                    }
                }
                textFileReplacements[findStr] = repStr
                updateStringButtonText()
                Toast.makeText(
                    this,
                    "Manifest: $manifestCount metin + tüm metin dosyaları sıraya alındı.",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun startBuild() {
        val apk = selectedApkFile ?: run {
            Toast.makeText(this, "Önce bir APK seçin.", Toast.LENGTH_SHORT).show()
            return
        }
        val m = currentModel ?: return
        val oldPkg = oldPkgEdit.text.toString().trim()
        val newPkg = newPkgEdit.text.toString().trim()
        val certDn = certDnEdit.text.toString().trim().ifEmpty { "CN=ApkUstasi, O=Piwi, C=TR" }

        buildBtn.isEnabled = false
        statusText.text = "Paket yeniden oluşturuluyor ve imzalanıyor..."

        Thread {
            try {
                if (oldPkg.isNotEmpty() && newPkg.isNotEmpty()) {
                    m.strings.indices.forEach { i ->
                        if (m.strings[i].contains(oldPkg)) {
                            m.strings[i] = m.strings[i].replace(oldPkg, newPkg)
                        }
                    }
                }
                for ((oldS, newS) in customReplacements) {
                    m.replaceAll(oldS, newS)
                }

                val unsignedApk = File(cacheDir, "unsigned_out.apk")
                val signedApk = File(cacheDir, "super_signed_output.apk")

                ZipFile(apk).use { zin ->
                    ZipOutputStream(FileOutputStream(unsignedApk)).use { zout ->
                        val entries = zin.entries()
                        while (entries.hasMoreElements()) {
                            val e = entries.nextElement()
                            if (e.name.startsWith("META-INF/", ignoreCase = true)) continue

                            val shouldStore = e.name == "resources.arsc" || e.name.endsWith(".so")

                            if (e.name == "AndroidManifest.xml") {
                                writeEntry(zout, e.name, m.toByteArray(), false)
                            } else if (textFileReplacements.isNotEmpty() &&
                                DeepScanEngine.isEditableTextEntry(e.name) &&
                                e.size < 2 * 1024 * 1024
                            ) {
                                var txt = zin.getInputStream(e).use { readFully(it) }.toString(Charsets.UTF_8)
                                for ((find, rep) in textFileReplacements) {
                                    txt = txt.replace(find, rep, ignoreCase = true)
                                }
                                writeEntry(zout, e.name, txt.toByteArray(Charsets.UTF_8), false)
                            } else {
                                val data = zin.getInputStream(e).use { readFully(it) }
                                writeEntry(zout, e.name, data, shouldStore)
                            }
                        }
                    }
                }

                ApkSigner.sign(unsignedApk, signedApk, certDn)

                runOnUiThread {
                    buildBtn.isEnabled = true
                    statusText.text = "Tamamlandı! İmza: V1/V2/V3\nBoyut: ${signedApk.length() / 1024} KB"
                    installApk(signedApk)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    buildBtn.isEnabled = true
                    statusText.text = "Derleme/İmza Hatası: ${e.message}"
                }
            }
        }.start()
    }

    private fun writeEntry(zout: ZipOutputStream, name: String, data: ByteArray, stored: Boolean) {
        val entry = ZipEntry(name)
        if (stored) {
            entry.method = ZipEntry.STORED
            entry.size = data.size.toLong()
            entry.compressedSize = data.size.toLong()
            val crc = CRC32()
            crc.update(data)
            entry.crc = crc.value
        }
        zout.putNextEntry(entry)
        zout.write(data)
        zout.closeEntry()
    }

    private fun readFully(input: InputStream): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val r = input.read(buf)
            if (r == -1) break
            bos.write(buf, 0, r)
        }
        return bos.toByteArray()
    }

    private fun installApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.provider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }
}
