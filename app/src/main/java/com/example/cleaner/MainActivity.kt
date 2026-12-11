package com.example.cleaner

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.view.ViewGroup
import android.widget.*
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class Junk(
    val file: File,
    val reason: String,
    val size: Long,
    val defaultChecked: Boolean = true
) {
    val isDir get() = file.isDirectory
}

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var list: ListView
    private lateinit var scanBtn: Button
    private lateinit var cleanBtn: Button
    private var items: List<Junk> = emptyList()

    // 临时/日志/备份/未完成下载
    private val junkExt = setOf(
        "tmp", "temp", "log", "bak", "old", "cache", "dmp", "chk", "thumbdata",
        "crdownload", "part", "partial", "download", "opdownload"
    )
    // 参与重复检测的图片/视频
    private val mediaExt = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif",
        "mp4", "mkv", "avi", "mov", "3gp", "webm", "flv", "wmv", "m4v", "ts"
    )
    // 目录名为这些时,其中的文件视为日志/临时文件
    private val junkDirNames = setOf("log", "logs", "temp", "tmp")
    private val keepNames = setOf(".nomedia", ".gitkeep")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        scanBtn = Button(this).apply { text = "扫描无效/重复文件" }
        cleanBtn = Button(this).apply { text = "清理选中项"; isEnabled = false }
        status = TextView(this).apply { text = "点击“扫描”开始"; setPadding(0, 16, 0, 16) }
        list = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        root.addView(scanBtn)
        root.addView(cleanBtn)
        root.addView(status)
        root.addView(list, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        scanBtn.setOnClickListener { if (ensurePermission()) scan() }
        cleanBtn.setOnClickListener { confirmClean() }
    }

    private fun ensurePermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                Toast.makeText(this, "请授予“所有文件访问”权限后返回再点扫描", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")))
                return false
            }
        } else if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
            return false
        }
        return true
    }

    private fun scan() {
        scanBtn.isEnabled = false
        cleanBtn.isEnabled = false
        status.text = "扫描中…"
        Thread {
            val found = LinkedHashMap<String, Junk>()
            val media = mutableListOf<File>()
            val root = Environment.getExternalStorageDirectory()
            val downloads = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS)
            walk(root, root, downloads, false, found, media)

            // 重复图片/视频
            findDuplicates(media, found)

            runOnUiThread {
                items = found.values.toList()
                showResults()
                scanBtn.isEnabled = true
            }
        }.start()
    }

    private fun walk(
        root: File, dir: File, downloads: File, inJunkDir: Boolean,
        out: MutableMap<String, Junk>, media: MutableList<File>
    ) {
        val children = dir.listFiles() ?: return
        val junkDir = inJunkDir || dir.name.lowercase() in junkDirNames
        val inDownloads = dir.absolutePath.startsWith(downloads.absolutePath)
        for (f in children) {
            if (dir == root && f.name == "Android") continue
            if (f.isDirectory) {
                walk(root, f, downloads, junkDir, out, media)
                if (f.listFiles()?.isEmpty() == true) {
                    out[f.absolutePath] = Junk(f, "空文件夹", 0)
                }
                continue
            }
            if (f.name in keepNames) continue
            val ext = f.extension.lowercase()
            val len = f.length()
            val junk: Junk? = when {
                len == 0L -> Junk(f, "空文件(0 字节)", 0)
                inDownloads && ext in setOf("crdownload", "part", "partial",
                    "download", "opdownload", "tmp") ->
                    Junk(f, "下载未完成/残留", len)
                inDownloads && ext == "apk" ->
                    Junk(f, "下载的安装包(默认不选)", len, defaultChecked = false)
                ext == "log" -> Junk(f, "日志文件", len)
                ext in setOf("tmp", "temp") -> Junk(f, "临时文件", len)
                junkDir -> Junk(f, "日志/临时目录中的文件", len)
                ext in junkExt -> Junk(f, "备份/缓存/残留文件", len)
                f.name.endsWith("~") -> Junk(f, "编辑器临时文件", len)
                f.parentFile?.name == ".thumbnails" -> Junk(f, "缩略图缓存", len)
                else -> null
            }
            if (junk != null) out[f.absolutePath] = junk
            else if (ext in mediaExt) media += f
        }
    }

    // ---------- 重复图片/视频:按大小分组 → 头部哈希 → 全文哈希 ----------
    private fun findDuplicates(media: List<File>, out: MutableMap<String, Junk>) {
        val bySize = media.groupBy { it.length() }.filter { it.value.size > 1 }
        var done = 0
        val total = bySize.values.sumOf { it.size }
        for ((_, group) in bySize) {
            val byHead = group.groupBy { hash(it, 64 * 1024) ?: it.absolutePath }
                .filter { it.value.size > 1 }
            for ((_, g2) in byHead) {
                val byFull = g2.groupBy { hash(it, Long.MAX_VALUE) ?: it.absolutePath }
                for ((_, same) in byFull) {
                    if (same.size < 2) continue
                    // 保留修改时间最早、路径最短的一份,其余视为重复
                    val keep = same.sortedWith(
                        compareBy({ it.lastModified() }, { it.absolutePath.length })).first()
                    for (f in same) {
                        if (f == keep) continue
                        out[f.absolutePath] = Junk(f,
                            "重复文件(保留: ${keep.name})", f.length())
                    }
                }
            }
            done += group.size
            runOnUiThread { status.text = "比对重复文件… $done/$total" }
        }
    }

    private fun hash(f: File, limit: Long): String? = try {
        val md = MessageDigest.getInstance("SHA-1")
        FileInputStream(f).use { ins ->
            val buf = ByteArray(64 * 1024)
            var read = 0L
            while (read < limit) {
                val n = ins.read(buf, 0, minOf(buf.size.toLong(), limit - read).toInt())
                if (n <= 0) break
                md.update(buf, 0, n)
                read += n
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { null }

    // ---------- 展示与清理 ----------
    private fun showResults() {
        val root = Environment.getExternalStorageDirectory().absolutePath
        val labels = items.map {
            val p = it.file.absolutePath.removePrefix(root)
            "$p\n${it.reason}  ${Formatter.formatFileSize(this, it.size)}"
        }
        list.adapter = ArrayAdapter(this,
            android.R.layout.simple_list_item_multiple_choice, labels)
        items.forEachIndexed { i, j -> list.setItemChecked(i, j.defaultChecked) }
        val total = items.sumOf { it.size }
        status.text = "发现 ${items.size} 项,共 ${Formatter.formatFileSize(this, total)}"
        cleanBtn.isEnabled = items.isNotEmpty()
    }

    private fun confirmClean() {
        val checked = items.indices.filter { list.isItemChecked(it) }.map { items[it] }
        if (checked.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("确认清理")
            .setMessage("将永久删除选中的 ${checked.size} 项,无法恢复。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> clean(checked) }
            .show()
    }

    private fun clean(selected: List<Junk>) {
        cleanBtn.isEnabled = false
        Thread {
            var ok = 0
            var freed = 0L
            val files = selected.filter { !it.isDir }
            val dirs = selected.filter { it.isDir }
                .sortedByDescending { it.file.absolutePath.length }
            for (j in files + dirs) {
                if (j.file.delete()) { ok++; freed += j.size }
            }
            runOnUiThread {
                Toast.makeText(this,
                    "已删除 $ok 项,释放 ${Formatter.formatFileSize(this, freed)}",
                    Toast.LENGTH_LONG).show()
                scan()
            }
        }.start()
    }
}
