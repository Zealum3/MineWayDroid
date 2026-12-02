package mw.app

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import mw.core.AutoDepth
import mw.core.ExportOptions
import mw.core.Exporter
import mw.core.FileWorldSource
import mw.core.Format
import mw.core.JavaWorld
import mw.core.Progress
import mw.core.Selection
import mw.core.SelectionGrid
import mw.core.TextureAtlas
import mw.core.TextureSet
import mw.core.WorldSource
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

class MainActivity : Activity(), MapView.Listener {
    private val REQ_TREE = 1
    private val REQ_ZIP = 2
    private val REQ_SAVE = 3
    private val REQ_TEX = 4

    private lateinit var map: MapView
    private lateinit var info: TextView
    private lateinit var topLabel: TextView
    private lateinit var bottomLabel: TextView
    private lateinit var topSeek: SeekBar
    private lateinit var bottomSeek: SeekBar
    private lateinit var moveBtn: Button
    private lateinit var selectBtn: Button
    private lateinit var autoCheck: CheckBox
    private lateinit var cropCheck: CheckBox
    private val ui = Handler(Looper.getMainLooper())

    private var world: JavaWorld? = null
    private var source: WorldSource? = null
    private var worldName = "World"
    private var dimension = JavaWorld.OVERWORLD
    private var textures: TextureSet? = null
    private var pendingGoto: JavaWorld.Loc? = null

    private var pendingFormat: Format = Format.JAVA_WORLD
    private var pendingOptions = ExportOptions()
    private var pendingSel: Selection? = null

    private val topY get() = topSeek.progress - 64
    private val bottomY get() = bottomSeek.progress - 64

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun icon(id: Int): Drawable = resources.getDrawable(id, theme)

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
        top.setPadding(dp(6), dp(6), dp(6), dp(6))
        top.addView(iconButton("Мир", R.drawable.ic_folder) { openWorldDialog() })
        top.addView(iconButton("Измерение", R.drawable.ic_layers) { dimensionDialog() })
        top.addView(iconButton("Весь мир", R.drawable.ic_fit) { fitWorld() })
        top.addView(iconButton("Перейти", R.drawable.ic_target) { gotoDialog() })
        top.addView(iconButton("Текстуры", R.drawable.ic_texture) { textureDialog() })
        val scroll = HorizontalScrollView(this)
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(top)
        root.addView(scroll, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setBackgroundColor(0xE6202428.toInt())
        panel.setPadding(dp(12), dp(8), dp(12), dp(8))

        info = TextView(this)
        info.setTextColor(Color.WHITE); info.textSize = 14f
        panel.addView(info)

        autoCheck = CheckBox(this)
        autoCheck.text = "Авто-высота: пол Blender по самой низкой поверхности (мир не обрезается, опускается целиком)"
        autoCheck.setTextColor(0xFFCCCCCC.toInt()); autoCheck.textSize = 12f
        autoCheck.isChecked = true
        panel.addView(autoCheck)
        cropCheck = CheckBox(this)
        cropCheck.text = "Обрезать низ выделения по авто-высоте (как в Mineways)"
        cropCheck.setTextColor(0xFFCCCCCC.toInt()); cropCheck.textSize = 12f
        panel.addView(cropCheck)

        topLabel = label(); bottomLabel = label()
        topSeek = seek(383) { topChanged() }
        bottomSeek = seek(0) { updateInfo() }
        panel.addView(topLabel); panel.addView(topSeek)
        panel.addView(bottomLabel); panel.addView(bottomSeek)

        val row1 = LinearLayout(this)
        row1.orientation = LinearLayout.HORIZONTAL
        moveBtn = iconButton("Перемещение", R.drawable.ic_move) { setMode(MapView.Mode.NAVIGATE) }
        selectBtn = iconButton("Выделение", R.drawable.ic_select) { setMode(MapView.Mode.SELECT) }
        row1.addView(moveBtn, LinearLayout.LayoutParams(0, -2, 1f))
        row1.addView(selectBtn, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(row1)

        val row2 = LinearLayout(this)
        row2.orientation = LinearLayout.HORIZONTAL
        row2.addView(iconButton("Сброс", R.drawable.ic_clear) { map.clearSelection() }, LinearLayout.LayoutParams(0, -2, 1f))
        row2.addView(iconButton("Экспорт", R.drawable.ic_export) { exportDialog() }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(row2)
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))

        setContentView(root)
        setMode(MapView.Mode.NAVIGATE)
        updateLabels()
        updateInfo()
        restoreTextures()
        checkTextureUpdate()
    }

    private fun iconButton(text: String, iconRes: Int, click: () -> Unit): Button {
        val b = Button(this)
        b.text = text; b.isAllCaps = false; b.textSize = 11f
        b.setTextColor(Color.WHITE)
        b.minWidth = 0; b.minimumWidth = 0
        b.setPadding(dp(8), dp(6), dp(8), dp(6))
        b.setBackgroundColor(0xFF37474F.toInt())
        b.setCompoundDrawablesWithIntrinsicBounds(null, icon(iconRes), null, null)
        b.setOnClickListener { click() }
        val lp = LinearLayout.LayoutParams(-2, -2)
        lp.setMargins(dp(3), dp(3), dp(3), dp(3))
        b.layoutParams = lp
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

    private fun setMode(m: MapView.Mode) {
        map.mode = m
        val on = 0xFF1E88E5.toInt(); val off = 0xFF37474F.toInt()
        moveBtn.setBackgroundColor(if (m == MapView.Mode.NAVIGATE) on else off)
        selectBtn.setBackgroundColor(if (m == MapView.Mode.SELECT) on else off)
    }

    override fun onSelectionChanged() { updateInfo() }

    /** Mineways' automatic depth: bottom of the selection drops to the lowest visible surface in the area. */
    override fun onSelectionFinished() {
        val w = world ?: return
        val s = map.selection ?: return
        if (!cropCheck.isChecked) return
        val yMax = topY
        Thread {
            val y = AutoDepth.minSurfaceHeight(w, s[0], s[1], s[2], s[3], yMax)
            if (y != AutoDepth.NONE) runOnUiThread {
                bottomSeek.progress = (y + 64).coerceIn(0, topSeek.progress)
            }
        }.start()
    }

    private fun currentSelection(): Selection? {
        val s = map.selection ?: return null
        return Selection(s[0], bottomY, s[1], s[2], topY, s[3])
    }

    private fun updateInfo() {
        if (!::info.isInitialized) return
        val sel = currentSelection()
        if (sel == null) {
            info.text = if (world == null) "Mineways Mobile v${appVersion()}\nОткройте мир Java (папка или ZIP)"
            else "«$worldName»: нажмите «Выделение» и обведите область (касание = один чанк)"
        } else {
            info.text = "Выделено ${sel.sizeX()}×${sel.sizeY()}×${sel.sizeZ()} = ${"%,d".format(sel.volume())} блоков, чанков: ${sel.chunkCount()}\n" +
                "X ${sel.x1}…${sel.x2}   Z ${sel.z1}…${sel.z2}"
        }
    }

    private fun appVersion(): String =
        try { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }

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
                dimension = JavaWorld.OVERWORLD
                loadWorld(SafWorldSource(this, uri))
            }
            REQ_ZIP -> importZip(uri)
            REQ_SAVE -> runExport(uri)
            REQ_TEX -> {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: Exception) {}
                getSharedPreferences("mw", MODE_PRIVATE).edit().putString("tex_uri", uri.toString()).apply()
                loadTextures(uri, true)
            }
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
                            val isPlayer = n.endsWith(".dat") && (n.contains("playerdata/") || n.contains("players/data/"))
                            if (e.isDirectory || !(isLevel || isRegion || isPlayer) || n.contains("..")) continue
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
                if (err != null) error(err!!) else { dimension = JavaWorld.OVERWORLD; loadWorld(FileWorldSource(rootDir!!)) }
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
            var player: JavaWorld.Loc? = null
            var spawn: JavaWorld.Loc? = null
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
                player = w.player(); spawn = w.spawn()
            } catch (e: Throwable) { err = e.message ?: e.toString() }
            val name = try { w?.levelName() ?: "World" } catch (e: Exception) { "World" }
            runOnUiThread {
                dlg.dismiss()
                if (err != null) { error(err!!); return@runOnUiThread }
                val bounds = b ?: return@runOnUiThread
                world?.close()
                world = w; source = src; worldName = name
                map.setWorld(w)
                map.viewYMax = topY
                val marks = ArrayList<DoubleArray>()
                val sp = spawn
                val pl = player
                if (sp != null && sp.dim == dimension) marks.add(doubleArrayOf(sp.x, sp.z, 0xFFFFC107.toDouble()))
                if (pl != null && pl.dim == dimension) marks.add(doubleArrayOf(pl.x, pl.z, 0xFFE53935.toDouble()))
                map.markers = marks
                val g = pendingGoto
                pendingGoto = null
                map.post {
                    if (g != null) map.goTo(g.x, g.z, 6f) else map.fitChunks(bounds[0], bounds[1], bounds[2], bounds[3])
                }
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

    // ------------------------------------------------------------------ teleport
    private fun gotoDialog() {
        val w = world ?: return toast("Сначала откройте мир")
        AlertDialog.Builder(this).setTitle("Перейти")
            .setItems(arrayOf("К игроку", "К точке спавна", "К координатам…")) { _, i ->
                when (i) {
                    0 -> gotoLoc(w, true)
                    1 -> gotoLoc(w, false)
                    else -> coordsDialog()
                }
            }.show()
    }

    private fun gotoLoc(w: JavaWorld, player: Boolean) {
        Thread {
            val l = if (player) w.player() else w.spawn()
            runOnUiThread {
                if (l == null) { toast(if (player) "Позиция игрока в этом мире не найдена" else "Точка спавна не найдена"); return@runOnUiThread }
                if (l.dim != dimension) {
                    val src = source ?: return@runOnUiThread
                    dimension = l.dim
                    pendingGoto = l
                    toast("${l.label} находится в другом измерении — переключаюсь")
                    loadWorld(src)
                } else map.goTo(l.x, l.z, 6f)
            }
        }.start()
    }

    private fun coordsDialog() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        val ex = EditText(this); ex.hint = "X"; ex.setText(map.centerX().toInt().toString())
        val ez = EditText(this); ez.hint = "Z"; ez.setText(map.centerZ().toInt().toString())
        for (e in arrayOf(ex, ez)) e.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
        col.addView(ex); col.addView(ez)
        AlertDialog.Builder(this).setTitle("Координаты").setView(col)
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Перейти") { _, _ ->
                val x = ex.text.toString().toDoubleOrNull()
                val z = ez.text.toString().toDoubleOrNull()
                if (x == null || z == null) toast("Введите числа") else map.goTo(x, z, 6f)
            }.show()
    }

    // ------------------------------------------------------------------ textures
    private val atlasPng get() = File(filesDir, "atlas.png")
    private val atlasIdx get() = File(filesDir, "atlas.txt")

    private fun atlasVersion(): String? =
        if (atlasIdx.exists()) try { atlasIdx.inputStream().use { TextureAtlas.readVersion(it) } } catch (e: Exception) { null } else null

    private fun textureDialog() {
        val n = textures?.size() ?: 0
        val ver = atlasVersion()
        AlertDialog.Builder(this).setTitle(if (n > 0) "Текстуры: загружено $n" else "Текстуры для OBJ")
            .setItems(arrayOf(
                if (ver == null) "Скачать текстуры Minecraft (с серверов Mojang)"
                else if (!File(filesDir, "colormap_grass.png").exists()) "Обновить атлас $ver (добавит палитры биомов)"
                else "Обновить атлас Mojang (сейчас $ver)",
                "Выбрать ресурспак (.zip) или client.jar…",
                "Убрать ресурспак (оставить ванильные)",
                "Удалить все текстуры"
            )) { _, i ->
                when (i) {
                    0 -> downloadVanilla()
                    1 -> {
                        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
                        pick.addCategory(Intent.CATEGORY_OPENABLE)
                        pick.type = "*/*"
                        startActivityForResult(pick, REQ_TEX)
                    }
                    2 -> { getSharedPreferences("mw", MODE_PRIVATE).edit().remove("tex_uri").apply(); restoreTextures() }
                    else -> {
                        getSharedPreferences("mw", MODE_PRIVATE).edit().remove("tex_uri").apply()
                        atlasPng.delete(); atlasIdx.delete(); textures = null
                        for (n in listOf("grass", "foliage")) File(filesDir, "colormap_$n.png").delete()
                    }
                }
            }
            .setNegativeButton("Закрыть", null).show()
    }

    private fun loadCache(): TextureSet? {
        if (!atlasPng.exists() || !atlasIdx.exists()) return null
        return try {
            val ts = atlasPng.inputStream().buffered().use { p -> atlasIdx.inputStream().buffered().use { x -> TextureAtlas.load(p, x).textures } }
            for (n in listOf("grass", "foliage")) {          // biome colour maps live next to the atlas
                val f = File(filesDir, "colormap_$n.png")
                if (f.exists()) ts.putRaw("colormap/$n", f.readBytes())
            }
            ts
        } catch (e: Exception) { null }
    }

    /** Downloads the client jar as a stream (it is never saved), builds one atlas from its block textures and keeps only that. */
    private fun downloadVanilla() {
        val dlg = ProgressDialog(this)
        dlg.setMessage("Подключение к Mojang…"); dlg.setCancelable(false); dlg.show()
        Thread {
            var err: String? = null
            var version: String? = null
            var count = 0
            try {
                val r = TextureDownloader.download { m -> runOnUiThread { dlg.setMessage(m) } }
                runOnUiThread { dlg.setMessage("Сборка атласа…") }
                val pk = TextureAtlas.pack(r.textures, r.textures.names().toList(), null)
                FileOutputStream(atlasPng).use { p -> FileOutputStream(atlasIdx).use { x -> TextureAtlas.save(pk, r.version, p, x) } }
                File(filesDir, "vanilla_textures.zip").delete()
                for (n in listOf("grass", "foliage")) {
                    val f = File(filesDir, "colormap_$n.png")
                    val b = r.textures.raw("colormap/$n")
                    if (b != null) f.writeBytes(b) else f.delete()
                }
                version = r.version; count = pk.names.size
            } catch (e: Throwable) { err = e.message ?: e.toString() }
            runOnUiThread {
                dlg.dismiss()
                if (err != null || version == null) error("Не удалось скачать текстуры: $err")
                else { toast("Атлас Minecraft $version собран: $count текстур"); restoreTextures() }
            }
        }.start()
    }

    /** At start-up: if Mojang has a newer release than the atlas was built from, offer to rebuild it. */
    private fun checkTextureUpdate() {
        val cur = atlasVersion() ?: return
        Thread {
            val latest = try { TextureDownloader.latestVersion() } catch (e: Exception) { return@Thread }
            val prefs = getSharedPreferences("mw", MODE_PRIVATE)
            if (latest != cur && prefs.getString("skip_tex_ver", null) != latest) runOnUiThread {
                AlertDialog.Builder(this).setTitle("Вышла версия Minecraft $latest")
                    .setMessage("Атлас текстур собран для $cur. Скачать текстуры $latest и пересобрать атлас?")
                    .setPositiveButton("Обновить") { _, _ -> downloadVanilla() }
                    .setNegativeButton("Позже") { _, _ -> prefs.edit().putString("skip_tex_ver", latest).apply() }
                    .show()
            }
        }.start()
    }

    /** Loads the chosen resource pack (if any) on top of the cached vanilla textures. */
    private fun restoreTextures() {
        val s = getSharedPreferences("mw", MODE_PRIVATE).getString("tex_uri", null)
        if (s != null) loadTextures(Uri.parse(s), false)
        else Thread {
            val c = loadCache()
            runOnUiThread { textures = c }
        }.start()
    }

    private fun loadTextures(uri: Uri, loud: Boolean) {
        val dlg = if (loud) ProgressDialog(this) else null
        dlg?.setMessage("Чтение текстур…"); dlg?.setCancelable(false); dlg?.show()
        Thread {
            var ts: TextureSet? = null
            var err: String? = null
            try {
                val t = contentResolver.openInputStream(uri)!!.use { TextureSet.fromZip(it.buffered()) }
                t.fillMissing(loadCache())      // blocks the pack does not cover come from vanilla
                ts = t
            } catch (e: Throwable) { err = e.message ?: e.toString() }
            val loaded = ts
            runOnUiThread {
                dlg?.dismiss()
                if (loaded != null && loaded.size() > 0) { textures = loaded; if (loud) toast("Загружено текстур: ${loaded.size()}") }
                else if (loud) error(err ?: "В файле нет текстур блоков (assets/minecraft/textures/block или blocks). Это не клиентский jar? У server.jar текстур нет.")
            }
        }.start()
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
        val shift = CheckBox(this); shift.text = "Миры: сдвинуть область к координатам 0,0"; shift.isChecked = true
        val ents = CheckBox(this); ents.text = "Java: сундуки, таблички и т.п."; ents.isChecked = true
        val tex = CheckBox(this); tex.text = "OBJ: с текстурами" + if (textures == null) " (сначала загрузите текстуры)" else ""
        tex.isEnabled = textures != null; tex.isChecked = textures != null
        val floor = CheckBox(this); floor.text = "OBJ: опустить на пол Blender (мин. высота = 0)"; floor.isChecked = true
        val center = CheckBox(this); center.text = "OBJ: центрировать по X/Z"; center.isChecked = false
        val atlasCb = CheckBox(this); atlasCb.text = "OBJ: один атлас (3 материала вместо сотен)"; atlasCb.isChecked = true
        for (c in arrayOf(shift, ents, tex, atlasCb, floor, center)) col.addView(c)
        val tintLabel = TextView(this); tintLabel.text = "OBJ: окраска травы и листвы"; tintLabel.textSize = 12f
        col.addView(tintLabel)
        val tintGroup = RadioGroup(this)
        val tintNames = arrayOf("По биомам (плавно, как в игре)", "Равнины", "Лес", "Джунгли", "Без окраски (как в текстуре)")
        val tintButtons = ArrayList<RadioButton>()
        for ((i, tn) in tintNames.withIndex()) {
            val rb = RadioButton(this)
            rb.id = View.generateViewId(); rb.text = tn
            tintGroup.addView(rb); tintButtons.add(rb)
            if (i == 0) rb.isChecked = true
        }
        col.addView(tintGroup)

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
                    it.textures = if (tex.isChecked) textures else null
                    it.objFloor = floor.isChecked
                    it.objCenter = center.isChecked
                    it.objAtlas = atlasCb.isChecked
                    it.objAutoFloor = autoCheck.isChecked && floor.isChecked
                    val ti = tintButtons.indexOfFirst { b -> b.isChecked }.coerceAtLeast(0)
                    it.biomeTint = ti == 0
                    it.grassTint = arrayOf("91BD59", "91BD59", "79C05A", "59C93C", null)[ti]
                    it.foliageTint = arrayOf("77AB2F", "77AB2F", "59AE30", "30BB0B", null)[ti]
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
        val cancelled = AtomicBoolean(false)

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
