package mw.app

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import mw.core.ExportOptions
import mw.core.Exporter
import mw.core.FileWorldSource
import mw.core.Format
import mw.core.JavaWorld
import mw.core.Progress
import mw.core.Selection
import mw.core.SelectionGrid
import mw.core.WorldSource
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

class MainActivity : Activity(), MapView.Listener {
    private val REQ_TREE = 1
    private val REQ_ZIP = 2
    private val REQ_SAVE = 3

    private lateinit var map: MapView
    private lateinit var info: TextView
    private lateinit var topLabel: TextView
    private lateinit var bottomLabel: TextView
    private lateinit var topSeek: SeekBar
    private lateinit var bottomSeek: SeekBar
    private lateinit var modeBtn: Button
    private val ui = Handler(Looper.getMainLooper())

    private var world: JavaWorld? = null
    private var source: WorldSource? = null
    private var worldName = "World"
    private var dimension = JavaWorld.OVERWORLD

    private var pendingFormat: Format = Format.JAVA_WORLD
    private var pendingOptions = ExportOptions()
    private var pendingSel: Selection? = null

    private val topY get() = topSeek.progress - 64
    private val bottomY get() = bottomSeek.progress - 64

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------------ UI
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        root.setBackgroundColor(0xFF14171A.toInt())
        root.fitsSystemWindows = true

        map = MapView(this)
        map.listener = this
        root.addView(map, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.setPadding(dp(8), dp(8), dp(8), dp(8))
        top.addView(flat("Открыть мир") { openWorldDialog() })
        top.addView(flat("Измерение") { dimensionDialog() })
        top.addView(flat("К миру") { fitWorld() })
        root.addView(top, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setBackgroundColor(0xE6202428.toInt())
        panel.setPadding(dp(12), dp(8), dp(12), dp(8))

        info = TextView(this)
        info.setTextColor(Color.WHITE); info.textSize = 14f
        info.text = "Откройте мир Java (папка или ZIP)"
        panel.addView(info)

        topLabel = label(); bottomLabel = label()
        topSeek = seek(383) { topChanged() }
        bottomSeek = seek(0) { updateInfo() }
        panel.addView(topLabel); panel.addView(topSeek)
        panel.addView(bottomLabel); panel.addView(bottomSeek)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        modeBtn = Button(this)
        modeBtn.setOnClickListener { toggleMode() }
        row.addView(modeBtn, LinearLayout.LayoutParams(0, -2, 1.4f))
        row.addView(Button(this).apply { text = "Сброс"; setOnClickListener { map.clearSelection() } }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this).apply { text = "Экспорт"; setOnClickListener { exportDialog() } }, LinearLayout.LayoutParams(0, -2, 1.2f))
        panel.addView(row)
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)
        applyMode()
        updateLabels()
    }

    private fun flat(t: String, click: () -> Unit): Button {
        val b = Button(this)
        b.text = t; b.isAllCaps = false
        b.setOnClickListener { click() }
        return b
    }

    private fun label(): TextView {
        val t = TextView(this)
        t.setTextColor(0xFFCCCCCC.toInt()); t.textSize = 12f
        return t
    }

    private fun seek(progress: Int, changed: () -> Unit): SeekBar {
        val s = SeekBar(this)
        s.max = 383
        s.progress = progress
        s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) { updateLabels(); changed() }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        return s
    }

    private val applyTop = Runnable { map.viewYMax = topY }

    private fun topChanged() {
        ui.removeCallbacks(applyTop)
        ui.postDelayed(applyTop, 120)
        if (bottomSeek.progress > topSeek.progress) bottomSeek.progress = topSeek.progress
        updateInfo()
    }

    private fun updateLabels() {
        if (!::topLabel.isInitialized || !::bottomLabel.isInitialized || !::topSeek.isInitialized || !::bottomSeek.isInitialized) return
        topLabel.text = "Верх Y: $topY  (срез карты и верх выделения)"
        bottomLabel.text = "Низ Y: $bottomY  (низ выделения)"
    }

    private fun toggleMode() {
        map.mode = if (map.mode == MapView.Mode.NAVIGATE) MapView.Mode.SELECT else MapView.Mode.NAVIGATE
        applyMode()
    }

    private fun applyMode() {
        modeBtn.text = if (map.mode == MapView.Mode.SELECT) "Режим: выделение" else "Режим: перемещение"
    }

    override fun onSelectionChanged() { updateInfo() }

    private fun currentSelection(): Selection? {
        val s = map.selection ?: return null
        return Selection(s[0], bottomY, s[1], s[2], topY, s[3])
    }

    private fun updateInfo() {
        if (!::info.isInitialized) return
        val sel = currentSelection()
        if (sel == null) {
            info.text = if (world == null) "Откройте мир Java (папка или ZIP)"
            else "«$worldName»: включите режим выделения и обведите область на карте (касание = один чанк)"
        } else {
            info.text = "Выделено ${sel.sizeX()}×${sel.sizeY()}×${sel.sizeZ()} = ${"%,d".format(sel.volume())} блоков, чанков: ${sel.chunkCount()}\n" +
                "X ${sel.x1}…${sel.x2}   Z ${sel.z1}…${sel.z2}"
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun error(t: String) {
        AlertDialog.Builder(this).setTitle("Ошибка").setMessage(t).setPositiveButton("OK", null).show()
    }

    // ------------------------------------------------------------------ opening worlds
    private fun openWorldDialog() {
        AlertDialog.Builder(this).setTitle("Открыть мир Java")
            .setItems(arrayOf("Папка мира (где лежит level.dat)", "ZIP-архив мира")) { _, which ->
                if (which == 0) {
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    startActivityForResult(i, REQ_TREE)
                } else {
                    val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
                    i.addCategory(Intent.CATEGORY_OPENABLE)
                    i.type = "*/*"
                    startActivityForResult(i, REQ_ZIP)
                }
            }.show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            REQ_TREE -> {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
                loadWorld(SafWorldSource(this, uri))
            }
            REQ_ZIP -> importZip(uri)
            REQ_SAVE -> runExport(uri)
        }
    }

    private fun importZip(uri: Uri) {
        val dlg = ProgressDialog(this)
        dlg.setMessage("Распаковка мира…"); dlg.setCancelable(false); dlg.show()
        Thread {
            var err: String? = null
            var rootDir: File? = null
            try {
                val base = File(cacheDir, "imported")
                base.deleteRecursively(); base.mkdirs()
                var best: String? = null
                contentResolver.openInputStream(uri)!!.use { ins ->
                    ZipInputStream(ins.buffered()).use { zin ->
                        while (true) {
                            val e = zin.nextEntry ?: break
                            val n = e.name.replace('\\', '/')
                            val isLevel = n == "level.dat" || n.endsWith("/level.dat")
                            val isRegion = n.endsWith(".mca") && (n.contains("/region/") || n.startsWith("region/"))
                            if (e.isDirectory || !(isLevel || isRegion) || n.contains("..")) continue
                            val f = File(base, n)
                            f.parentFile?.mkdirs()
                            FileOutputStream(f).use { zin.copyTo(it) }
                            if (isLevel && (best == null || n.length < best!!.length)) best = n
                        }
                    }
                }
                if (best == null) err = "В архиве нет level.dat"
                else rootDir = File(base, best!!.removeSuffix("level.dat"))
            } catch (e: Throwable) { err = e.message ?: e.toString() }
            runOnUiThread {
                dlg.dismiss()
                if (err != null) error(err!!) else loadWorld(FileWorldSource(rootDir!!))
            }
        }.start()
    }

    private fun loadWorld(src: WorldSource) {
        val dlg = ProgressDialog(this)
        dlg.setMessage("Чтение мира…"); dlg.setCancelable(false); dlg.show()
        Thread {
            var err: String? = null
            var w: JavaWorld? = null
            var b: IntArray? = null
            try {
                if (!src.exists("level.dat")) throw Exception("В выбранной папке нет level.dat. Выберите папку самого мира, а не папку saves.")
                w = JavaWorld(src, dimension)
                b = w.chunkBounds()
                if (b == null) {
                    val names = try { src.list("").sorted() } catch (e: Exception) { emptyList<String>() }
                    val hint = if (names.contains("db")) "Это мир Bedrock (папка db): чтение Bedrock пока не поддерживается."
                    else "В этом измерении нет сгенерированных чанков."
                    throw Exception(hint + "\n\nИскал в: " + w.regionDir + "\nВ папке мира: " + names.take(30).joinToString(", "))
                }
            } catch (e: Throwable) { err = e.message ?: e.toString() }
            val name = try { w?.levelName() ?: "World" } catch (e: Exception) { "World" }
            runOnUiThread {
                dlg.dismiss()
                if (err != null) { error(err!!); return@runOnUiThread }
                world?.close()
                val bounds = b ?: return@runOnUiThread
                world = w; source = src; worldName = name
                map.setWorld(w)
                map.viewYMax = topY
                map.post { map.fitChunks(bounds[0], bounds[1], bounds[2], bounds[3]) }
                updateInfo()
            }
        }.start()
    }

    private fun fitWorld() {
        val w = world ?: return
        Thread {
            val b = try { w.chunkBounds() } catch (e: Exception) { null }
            if (b != null) runOnUiThread { map.fitChunks(b[0], b[1], b[2], b[3]) }
        }.start()
    }

    private fun dimensionDialog() {
        val src = source ?: return toast("Сначала откройте мир")
        val names = arrayOf("Верхний мир", "Незер", "Энд")
        AlertDialog.Builder(this).setTitle("Измерение").setItems(names) { _, i ->
            dimension = intArrayOf(JavaWorld.OVERWORLD, JavaWorld.NETHER, JavaWorld.END)[i]
            loadWorld(src)
        }.show()
    }

    // ------------------------------------------------------------------ export
    private fun exportDialog() {
        val w = world ?: return toast("Сначала откройте мир")
        val sel = currentSelection() ?: return toast("Сначала выделите область на карте")
        val formats = Format.values()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        val group = RadioGroup(this)
        val buttons = ArrayList<RadioButton>()
        for ((i, f) in formats.withIndex()) {
            val rb = RadioButton(this)
            rb.id = View.generateViewId(); rb.text = f.title
            group.addView(rb); buttons.add(rb)
            if (i == 0) rb.isChecked = true
        }
        col.addView(group)
        val hint = TextView(this)
        hint.text = "Bedrock-мир (.mcworld) — экспериментальный формат; если игра его не примет, используйте .mcstructure."
        hint.textSize = 12f
        col.addView(hint)
        val name = EditText(this)
        name.setText(worldName); name.hint = "Название"
        col.addView(name)
        val shift = CheckBox(this); shift.text = "Сдвинуть область к координатам 0,0 (миры)"; shift.isChecked = true
        val ents = CheckBox(this); ents.text = "Сундуки, таблички и т.п. (только Java)"; ents.isChecked = true
        col.addView(shift); col.addView(ents)

        AlertDialog.Builder(this).setTitle("Экспорт ${sel.sizeX()}×${sel.sizeY()}×${sel.sizeZ()}")
            .setView(ScrollView(this).apply { addView(col) })
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Далее") { _, _ ->
                val f = formats[buttons.indexOfFirst { it.isChecked }.coerceAtLeast(0)]
                val needsGrid = f == Format.SCHEM || f == Format.MCSTRUCTURE || f == Format.OBJ
                if (needsGrid && sel.volume() > SelectionGrid.MAX_BLOCKS) {
                    error("Для этого формата выделение слишком большое (${sel.volume() / 1000000} млн блоков, максимум ${SelectionGrid.MAX_BLOCKS / 1000000} млн). Уменьшите область или выберите экспорт мира.")
                    return@setPositiveButton
                }
                pendingFormat = f
                pendingSel = sel
                pendingOptions = ExportOptions().also {
                    it.name = name.text.toString().ifBlank { worldName }
                    it.shiftToOrigin = shift.isChecked
                    it.blockEntities = ents.isChecked
                    it.dimension = dimension
                }
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = f.mime
                i.putExtra(Intent.EXTRA_TITLE, pendingOptions.safeName() + f.extension)
                startActivityForResult(i, REQ_SAVE)
            }.show()
    }

    private fun runExport(uri: Uri) {
        val w = world ?: return
        val sel = pendingSel ?: return
        val fmt = pendingFormat
        val opts = pendingOptions
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)

        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100
        val text = TextView(this)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(16), dp(20), dp(8))
        box.addView(text); box.addView(bar)
        val dlg = AlertDialog.Builder(this).setTitle("Экспорт").setView(box).setCancelable(false)
            .setNegativeButton("Отмена") { _, _ -> cancelled.set(true) }.create()
        dlg.show()

        Thread {
            var err: String? = null
            try {
                val os = contentResolver.openOutputStream(uri, "wt") ?: throw Exception("Не удалось открыть файл для записи")
                os.use { raw ->
                    val out = BufferedOutputStream(raw, 1 shl 16)
                    Exporter.run(w, sel, fmt, opts, out, object : Progress {
                        override fun update(done: Int, total: Int, stage: String) {
                            runOnUiThread {
                                text.text = "$stage: $done / $total"
                                bar.progress = if (total > 0) (done.toLong() * 100 / total).toInt() else 0
                            }
                        }
                        override fun cancelled(): Boolean = cancelled.get()
                    })
                    out.flush()
                }
            } catch (e: OutOfMemoryError) {
                err = "Недостаточно памяти. Уменьшите область или выберите экспорт мира вместо схемы/модели."
            } catch (e: Throwable) { err = e.message ?: e.toString() }
            if (err != null) try { DocumentsContract.deleteDocument(contentResolver, uri) } catch (e: Exception) {}
            runOnUiThread {
                dlg.dismiss()
                if (err == null) done(uri, fmt) else if (!cancelled.get()) error(err!!) else toast("Экспорт отменён")
            }
        }.start()
    }

    private fun done(uri: Uri, fmt: Format) {
        AlertDialog.Builder(this).setTitle("Готово").setMessage("Файл сохранён.")
            .setPositiveButton("Поделиться") { _, _ ->
                val s = Intent(Intent.ACTION_SEND)
                s.type = fmt.mime
                s.putExtra(Intent.EXTRA_STREAM, uri)
                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(s, "Поделиться"))
            }
            .setNegativeButton("OK", null).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        map.destroy()
        world?.close()
    }
}
