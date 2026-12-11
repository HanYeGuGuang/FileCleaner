package com.hanyeguguang.cleaner

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.*
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

enum class Cat(val label: String) {
    INVALID("无效文件"), DUP("重复文件"), ARCHIVE("压缩文件"),
    APK("安装包"), TEXT("文本文件"), IMAGE("图片"), VIDEO("视频")
}

data class Item(
    val file: File,
    val cat: Cat,
    val reason: String,
    val size: Long,
    val defaultChecked: Boolean
) {
    val isDir get() = file.isDirectory
}

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var list: ListView
    private lateinit var filter: Spinner
    private lateinit var scanBtn: Button
    private lateinit var cleanBtn: Button

    private var allItems: List<Item> = emptyList()
    private var shown: List<Item> = emptyList()
    private val checked = HashSet<String>()

    private var blocked = 0              // 系统禁止访问的目录数

    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "z")
    private val apkExt = setOf("apk", "xapk", "apks", "apkm")
    private val textExt = setOf("txt")
    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
    private val videoExt = setOf("mp4", "mkv", "avi", "mov", "3gp", "webm", "flv", "wmv", "m4v", "ts")

    private val junkExt = setOf(
        "tmp", "temp", "log", "bak", "old", "cache", "dmp", "chk", "thumbdata",
        "crdownload", "part", "partial", "download", "opdownload"
    )
    private val partialExt = setOf("crdownload", "part", "partial", "download", "opdownload", "tmp")
    private val baseJunkDirs = setOf("log", "logs", "temp", "tmp")
    private val keepNames = setOf(".nomedia", ".gitkeep")

    private fun catOf(ext: String): Cat? = when (ext) {
        in archiveExt -> Cat.ARCHIVE
        in apkExt -> Cat.APK
        in textExt -> Cat.TEXT
        in imageExt -> Cat.IMAGE
        in videoExt -> Cat.VIDEO
        else -> null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        scanBtn = Button(this).apply { text = "扫描全部存储(含 Android 文件夹)" }
        filter = Spinner(this)
        cleanBtn = Button(this).apply { text = "清理选中项"; isEnabled = false }
        status = TextView(this).apply { text = "点击“扫描”开始"; setPadding(0, 16, 0, 16) }
        list = ListView(this)
        val hint = TextView(this).apply {
            text = "点击文件名:用其他应用/浏览器查看;勾选框:选择要清理的项"
            textSize = 12f
        }
        listOf(scanBtn, filter, cleanBtn, hint, status).forEach { root.addView(it) }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        scanBtn.setOnClickListener { if (ensurePermission()) scan() }
        cleanBtn.setOnClickListener { confirmClean() }
        filter.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                applyFilter(pos)
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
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

    // ---------- 扫描 ----------
    private fun scan() {
        setBusy(true)
        status.text = "扫描中…"
        blocked = 0
        Thread {
            val base = Environment.getExternalStorageDirectory()
            val downloads = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS)
            val out = LinkedHashMap<String, Item>()
            val cands = mutableListOf<File>()

            walk(base, base, downloads, false, out, cands)
            findDuplicates(cands, out)

            val result = out.values.sortedWith(compareBy({ it.cat.ordinal }, { -it.size }))
            runOnUiThread {
                allItems = result
                checked.clear()
                result.filter { it.defaultChecked }.forEach { checked.add(it.file.absolutePath) }
                val names = mutableListOf("全部 (${result.size})")
                Cat.values().forEach { c ->
                    names += "${c.label} (${result.count { it.cat == c }})"
                }
                filter.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
                filter.setSelection(0)
                applyFilter(0)
                setBusy(false)
            }
        }.start()
    }

    private fun isOtherAppData(f: File): Boolean {
        val p = f.absolutePath
        return p.contains("/Android/data/") || p.contains("/Android/obb/")
    }

    // 无效/重复项默认勾选;但其他应用的 data/obb 内容默认不勾(缓存目录除外)
    private fun autoChecked(f: File, cat: Cat): Boolean {
        if (cat != Cat.INVALID && cat != Cat.DUP) return false
        val inCache = (f.absolutePath + "/").contains("/cache/")
        return !isOtherAppData(f) || inCache
    }

    private fun walk(
        base: File, dir: File, downloads: File, inJunkDir: Boolean,
        out: MutableMap<String, Item>, cands: MutableList<File>
    ) {
        val children = dir.listFiles()
        if (children == null) { blocked++; return }
        val dn = dir.name.lowercase()
        // cache 目录只在 Android 文件夹内视为缓存,避免误伤其他位置的同名文件夹
        val junkDir = inJunkDir || dn in baseJunkDirs ||
            (dn == "cache" && dir.absolutePath.contains("/Android/"))
        val inDownloads = dir.absolutePath.startsWith(downloads.absolutePath)

        for (f in children) {
            if (f.isDirectory) {
                walk(base, f, downloads, junkDir, out, cands)
                if (f.listFiles()?.isEmpty() == true) {
                    out[f.absolutePath] = Item(f, Cat.INVALID, "空文件夹", 0,
                        autoChecked(f, Cat.INVALID))
                }
                continue
            }
            if (f.name in keepNames) continue
            val ext = f.extension.lowercase()
            val len = f.length()

            val reason: String? = when {
                len == 0L -> "空文件(0 字节)"
                inDownloads && ext in partialExt -> "下载未完成/残留"
                ext == "log" -> "日志文件"
                ext == "tmp" || ext == "temp" -> "临时文件"
                junkDir -> "日志/临时/缓存目录中的文件"
                ext in junkExt -> "备份/缓存/残留文件"
                f.name.endsWith("~") -> "编辑器临时文件"
                f.parentFile?.name == ".thumbnails" -> "缩略图缓存"
                else -> null
            }
            if (reason != null) {
                out[f.absolutePath] = Item(f, Cat.INVALID, reason, len, autoChecked(f, Cat.INVALID))
                continue
            }

            val cat = catOf(ext) ?: continue
            out[f.absolutePath] = Item(f, cat, cat.label, len, false)
            cands += f
        }
    }

    // ---------- 重复检测:按大小分组 → 头部哈希 → 全文哈希 ----------
    private fun findDuplicates(files: List<File>, out: MutableMap<String, Item>) {
        val bySize = files.groupBy { it.length() }.filter { it.value.size > 1 }
        var done = 0
        val total = bySize.values.sumOf { it.size }
        for ((_, group) in bySize) {
            val byHead = group.groupBy { hash(it, 64 * 1024) ?: it.absolutePath }
                .filter { it.value.size > 1 }
            for ((_, g2) in byHead) {
                val byFull = g2.groupBy { hash(it, Long.MAX_VALUE) ?: it.absolutePath }
                for ((_, same) in byFull) {
                    if (same.size < 2) continue
                    val keep = same.sortedWith(compareBy(
                        { isOtherAppData(it) }, { it.lastModified() }, { it.absolutePath.length })).first()
                    for (f in same) {
                        if (f == keep) continue
                        out[f.absolutePath] = Item(f, Cat.DUP, "重复(保留: ${keep.name})",
                            f.length(), autoChecked(f, Cat.DUP))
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

    // ---------- 展示 ----------
    private fun applyFilter(sel: Int) {
        shown = if (sel <= 0) allItems else allItems.filter { it.cat == Cat.values()[sel - 1] }
        val root = Environment.getExternalStorageDirectory().absolutePath
        val labels = shown.map {
            "[${it.cat.label}] ${it.file.absolutePath.removePrefix(root)}\n" +
            "${it.reason}  ${Formatter.formatFileSize(this, it.size)}"
        }
        list.adapter = RowAdapter(labels)
        updateStatus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // 每行:左侧勾选框(选择清理) + 右侧文字(点击查看)
    private inner class RowAdapter(val labels: List<String>) : BaseAdapter() {
        override fun getCount() = labels.size
        override fun getItem(p: Int) = labels[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(pos: Int, convertView: View?, parent: ViewGroup): View {
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(8), dp(4), dp(8))
                addView(CheckBox(this@MainActivity).apply { isFocusable = false })
                addView(TextView(this@MainActivity).apply {
                    setPadding(dp(8), dp(4), dp(4), dp(4))
                    setTextColor(0xFF1565C0.toInt())
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            val cb = row.getChildAt(0) as CheckBox
            val tv = row.getChildAt(1) as TextView
            val item = shown[pos]
            val path = item.file.absolutePath
            cb.setOnCheckedChangeListener(null)
            cb.isChecked = path in checked
            cb.setOnCheckedChangeListener { _, on ->
                if (on) checked.add(path) else checked.remove(path)
                updateStatus()
            }
            tv.text = labels[pos]
            tv.setOnClickListener { openFile(item) }
            return row
        }
    }

    // ---------- 查看:弹出系统选择器,可选其他应用或浏览器打开 ----------
    private fun openFile(item: Item) {
        val f = item.file
        if (f.isDirectory) {
            Toast.makeText(this, "空文件夹没有可查看的内容", Toast.LENGTH_SHORT).show()
            return
        }
        if (!f.exists()) {
            Toast.makeText(this, "文件已不存在", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
            val view = Intent(Intent.ACTION_VIEW).apply {
                // 安装包用 */*,避免直接触发系统安装器,可选文件管理器等应用查看
                setDataAndType(uri, if (item.cat == Cat.APK) "*/*" else mime)
                clipData = ClipData.newRawUri(f.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(view, "选择应用查看 ${f.name}"))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "没有可以打开此类文件的应用", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "无法打开: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateStatus() {
        val sel = shown.filter { it.file.absolutePath in checked }
        var s = "当前显示 ${shown.size} 项(${Formatter.formatFileSize(this, shown.sumOf { it.size })})," +
                "已选 ${sel.size} 项(${Formatter.formatFileSize(this, sel.sumOf { it.size })})"
        if (blocked > 0) {
            s += "\n有 $blocked 个目录被系统禁止访问(Android 11+ 不允许普通应用读取 Android/data、obb)"
        }
        status.text = s
        cleanBtn.isEnabled = sel.isNotEmpty()
    }

    private fun setBusy(busy: Boolean) {
        scanBtn.isEnabled = !busy
        if (busy) cleanBtn.isEnabled = false
    }

    // ---------- 清理 ----------
    private fun confirmClean() {
        val sel = shown.filter { it.file.absolutePath in checked }
        if (sel.isEmpty()) return
        val risky = sel.count { isOtherAppData(it.file) }
        val msg = buildString {
            append("将永久删除选中的 ${sel.size} 项,无法恢复。")
            if (risky > 0) append("\n\n其中 $risky 项位于其他应用的 Android/data 或 obb 目录,删除可能导致对应应用数据丢失或需要重新下载。")
        }
        AlertDialog.Builder(this)
            .setTitle("确认清理")
            .setMessage(msg)
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ -> clean(sel) }
            .show()
    }

    private fun clean(selected: List<Item>) {
        setBusy(true)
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
