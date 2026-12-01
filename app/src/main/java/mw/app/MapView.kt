package mw.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import mw.core.JavaWorld
import mw.core.MapRenderer
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Top-down map with pan / pinch-zoom and a rectangular block selection that can be drawn directly on the map.
 * NAVIGATE: one finger pans. SELECT: one finger draws / resizes the rectangle (tap = select one chunk);
 * two fingers always pan + zoom.
 */
class MapView(context: Context) : View(context) {
    enum class Mode { NAVIGATE, SELECT }

    interface Listener {
        fun onSelectionChanged()
        fun onSelectionFinished() {}
    }

    var listener: Listener? = null
    var mode = Mode.NAVIGATE

    /** Everything above this Y is cut away on the map (Mineways' depth slider). */
    var viewYMax = 319
        set(v) {
            if (v != field) { field = v; gen++; invalidate() }
        }

    /** Selection in block coordinates {x1, z1, x2, z2}, inclusive, or null. */
    var selection: IntArray? = null
        private set

    private class Tile(val bmp: Bitmap?, val gen: Int)

    private val density = resources.displayMetrics.density
    private var world: JavaWorld? = null
    private var gen = 0
    private var scale = 4f
    private var cx = 0.0
    private var cz = 0.0

    private val tiles = object : LinkedHashMap<Long, Tile>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Tile>?): Boolean = size > 7000
    }
    private val pending = HashSet<Long>()
    private val exec = Executors.newFixedThreadPool(2)
    @Volatile private var wantMinX = 0
    @Volatile private var wantMaxX = -1
    @Volatile private var wantMinZ = 0
    @Volatile private var wantMaxZ = -1

    private val bg = Paint().apply { color = 0xFF14171A.toInt() }
    private val tilePaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val gridPaint = Paint().apply { color = 0x26FFFFFF; strokeWidth = 1f }
    private val fillPaint = Paint().apply { color = 0x4033A0FF }
    private val strokePaint = Paint().apply {
        color = 0xFF6CCBFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f * density; isAntiAlias = true
    }
    private val handlePaint = Paint().apply { color = Color.WHITE; isAntiAlias = true }
    private val handleStroke = Paint().apply {
        color = 0xFF1E88E5.toInt(); style = Paint.Style.STROKE; strokeWidth = 2f * density; isAntiAlias = true
    }
    private val textPaint = Paint().apply {
        color = Color.WHITE; textSize = 13f * density; isAntiAlias = true; setShadowLayer(3f * density, 0f, 0f, Color.BLACK)
    }
    private val rect = RectF()

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minScale = 1f
    private val maxScale = 48f

    // ---------------------------------------------------------------- public api
    fun setWorld(w: JavaWorld?) {
        world = w
        tiles.clear(); pending.clear(); gen++
        selection = null
        listener?.onSelectionChanged()
        invalidate()
    }

    fun centerOn(blockX: Double, blockZ: Double) { cx = blockX; cz = blockZ; invalidate() }

    fun fitChunks(minCx: Int, minCz: Int, maxCx: Int, maxCz: Int) {
        centerOn((minCx + maxCx + 1) * 8.0, (minCz + maxCz + 1) * 8.0)
        val w = max(1, width).toFloat(); val h = max(1, height).toFloat()
        val bw = (maxCx - minCx + 1) * 16f; val bh = (maxCz - minCz + 1) * 16f
        scale = min(w / bw, h / bh).coerceIn(minScale, 8f)
        invalidate()
    }

    fun clearSelection() { selection = null; listener?.onSelectionChanged(); invalidate() }

    fun setSelection(x1: Int, z1: Int, x2: Int, z2: Int) {
        selection = intArrayOf(min(x1, x2), min(z1, z2), max(x1, x2), max(z1, z2))
        listener?.onSelectionChanged(); invalidate()
    }

    fun refresh() { gen++; invalidate() }

    /** Markers drawn on the map: {blockX, blockZ, ARGB colour}. */
    var markers: List<DoubleArray> = emptyList()
        set(v) { field = v; invalidate() }

    fun centerX(): Double = cx
    fun centerZ(): Double = cz

    fun goTo(blockX: Double, blockZ: Double, minZoom: Float) {
        cx = blockX; cz = blockZ
        if (scale < minZoom) scale = minZoom
        invalidate()
    }

    fun destroy() { exec.shutdownNow() }

    // ---------------------------------------------------------------- coordinates
    private fun toScreenX(bx: Double): Float = ((bx - cx) * scale + width / 2f).toFloat()
    private fun toScreenY(bz: Double): Float = ((bz - cz) * scale + height / 2f).toFloat()
    private fun toWorldX(sx: Float): Double = cx + (sx - width / 2f) / scale
    private fun toWorldZ(sy: Float): Double = cz + (sy - height / 2f) / scale

    // ---------------------------------------------------------------- drawing
    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
        val w = world ?: return
        val minBx = floor(toWorldX(0f)).toInt() - 16
        val maxBx = floor(toWorldX(width.toFloat())).toInt() + 16
        val minBz = floor(toWorldZ(0f)).toInt() - 16
        val maxBz = floor(toWorldZ(height.toFloat())).toInt() + 16
        val c0x = Math.floorDiv(minBx, 16); val c1x = Math.floorDiv(maxBx, 16)
        val c0z = Math.floorDiv(minBz, 16); val c1z = Math.floorDiv(maxBz, 16)
        wantMinX = c0x; wantMaxX = c1x; wantMinZ = c0z; wantMaxZ = c1z

        val need = ArrayList<Long>()
        val size = 16 * scale
        for (z in c0z..c1z) {
            for (x in c0x..c1x) {
                val key = key(x, z)
                val t = tiles[key]
                if (t == null || t.gen != gen) { if (!pending.contains(key)) need.add(key) }
                val bmp = t?.bmp ?: continue
                val sx = toScreenX(x * 16.0); val sy = toScreenY(z * 16.0)
                rect.set(sx, sy, sx + size + 0.5f, sy + size + 0.5f)
                canvas.drawBitmap(bmp, null, rect, tilePaint)
            }
        }
        if (need.isNotEmpty()) request(w, need)

        if (scale >= 4f) {
            for (x in c0x..c1x) { val sx = toScreenX(x * 16.0); canvas.drawLine(sx, 0f, sx, height.toFloat(), gridPaint) }
            for (z in c0z..c1z) { val sy = toScreenY(z * 16.0); canvas.drawLine(0f, sy, width.toFloat(), sy, gridPaint) }
        }

        val s = selection
        if (s != null) {
            val l = toScreenX(s[0].toDouble()); val t = toScreenY(s[1].toDouble())
            val r = toScreenX(s[2] + 1.0); val b = toScreenY(s[3] + 1.0)
            rect.set(l, t, r, b)
            canvas.drawRect(rect, fillPaint)
            canvas.drawRect(rect, strokePaint)
            val hr = 9f * density
            for (p in arrayOf(floatArrayOf(l, t), floatArrayOf(r, t), floatArrayOf(l, b), floatArrayOf(r, b))) {
                canvas.drawCircle(p[0], p[1], hr, handlePaint)
                canvas.drawCircle(p[0], p[1], hr, handleStroke)
            }
            val label = "${s[2] - s[0] + 1} × ${s[3] - s[1] + 1}"
            canvas.drawText(label, l + 6f * density, t - 6f * density, textPaint)
        }
        for (m in markers) {
            val mx = toScreenX(m[0]); val mz = toScreenY(m[1])
            handlePaint.color = Color.WHITE
            canvas.drawCircle(mx, mz, 8f * density, handlePaint)
            handlePaint.color = m[2].toLong().toInt()
            canvas.drawCircle(mx, mz, 5.5f * density, handlePaint)
        }
        handlePaint.color = Color.WHITE
        canvas.drawText("X ${cx.roundToInt()}  Z ${cz.roundToInt()}", 8f * density, height - 8f * density, textPaint)
    }

    private fun key(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)

    private fun request(w: JavaWorld, need: ArrayList<Long>) {
        val ccx = cx / 16.0; val ccz = cz / 16.0
        need.sortBy { k ->
            val dx = (k shr 32).toInt() + 0.5 - ccx
            val dz = k.toInt() + 0.5 - ccz
            dx * dx + dz * dz
        }
        val myGen = gen
        val yMax = viewYMax
        var n = 0
        for (k in need) {
            if (n++ > 300) break
            pending.add(k)
            val chunkX = (k shr 32).toInt()
            val chunkZ = k.toInt()
            try {
                exec.execute {
                    var tile: Tile? = null
                    val visible = chunkX in wantMinX..wantMaxX && chunkZ in wantMinZ..wantMaxZ
                    if (visible && myGen == gen) {
                        val c = w.chunk(chunkX, chunkZ)
                        if (c == null) tile = Tile(null, myGen) else {
                            val px = IntArray(256)
                            MapRenderer.render(c, yMax, px)
                            tile = Tile(Bitmap.createBitmap(px, 16, 16, Bitmap.Config.ARGB_8888), myGen)
                        }
                    }
                    val done = tile
                    post {
                        pending.remove(k)
                        if (done != null && world === w) tiles[k] = done
                        invalidate()
                    }
                }
            } catch (e: Exception) {
                pending.remove(k)
            }
        }
    }

    // ---------------------------------------------------------------- touch
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val fx = d.focusX; val fy = d.focusY
            val wx = toWorldX(fx); val wz = toWorldZ(fy)
            scale = (scale * d.scaleFactor).coerceIn(minScale, maxScale)
            cx = wx - (fx - width / 2f) / scale
            cz = wz - (fy - height / 2f) / scale
            invalidate()
            return true
        }
    })

    private enum class Drag { NONE, PAN, NEW, RESIZE }
    private var drag = Drag.NONE
    private var multi = false
    private var downX = 0f; private var downY = 0f
    private var lastX = 0f; private var lastY = 0f
    private var moved = false
    private var anchorX = 0; private var anchorZ = 0
    private var handle = -1

    private fun hitHandle(x: Float, y: Float): Int {
        val s = selection ?: return -1
        val pts = arrayOf(
            floatArrayOf(toScreenX(s[0].toDouble()), toScreenY(s[1].toDouble())),
            floatArrayOf(toScreenX(s[2] + 1.0), toScreenY(s[1].toDouble())),
            floatArrayOf(toScreenX(s[0].toDouble()), toScreenY(s[3] + 1.0)),
            floatArrayOf(toScreenX(s[2] + 1.0), toScreenY(s[3] + 1.0))
        )
        var best = -1; var bd = (34f * density) * (34f * density)
        for (i in pts.indices) {
            val dx = pts[i][0] - x; val dy = pts[i][1] - y
            val d = dx * dx + dy * dy
            if (d < bd) { bd = d; best = i }
        }
        return best
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                moved = false; multi = false
                parent?.requestDisallowInterceptTouchEvent(true)
                if (mode == Mode.SELECT && world != null) {
                    handle = hitHandle(e.x, e.y)
                    if (handle >= 0) drag = Drag.RESIZE
                    else {
                        drag = Drag.NEW
                        anchorX = floor(toWorldX(e.x)).toInt(); anchorZ = floor(toWorldZ(e.y)).toInt()
                    }
                } else drag = Drag.PAN
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true; drag = Drag.NONE
                lastX = focusX(e); lastY = focusY(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val fx = focusX(e); val fy = focusY(e)
                    cx -= (fx - lastX) / scale; cz -= (fy - lastY) / scale
                    lastX = fx; lastY = fy
                    invalidate()
                } else if (!multi) {
                    if (!moved && abs(e.x - downX) + abs(e.y - downY) > slop) moved = true
                    when (drag) {
                        Drag.PAN -> { cx -= (e.x - lastX) / scale; cz -= (e.y - lastY) / scale; invalidate() }
                        Drag.NEW -> if (moved) {
                            val px = floor(toWorldX(e.x)).toInt(); val pz = floor(toWorldZ(e.y)).toInt()
                            setSelection(anchorX, anchorZ, px, pz)
                        }
                        Drag.RESIZE -> resize(e.x, e.y)
                        else -> {}
                    }
                    lastX = e.x; lastY = e.y
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && !multi && drag == Drag.NEW) {
                    val bx = Math.floorDiv(floor(toWorldX(e.x)).toInt(), 16) * 16
                    val bz = Math.floorDiv(floor(toWorldZ(e.y)).toInt(), 16) * 16
                    setSelection(bx, bz, bx + 15, bz + 15)
                }
                if (!multi && (drag == Drag.RESIZE || (drag == Drag.NEW && selection != null))) listener?.onSelectionFinished()
                drag = Drag.NONE; multi = false
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> { drag = Drag.NONE; multi = false }
        }
        return true
    }

    override fun performClick(): Boolean { return super.performClick() }

    private fun focusX(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getX(i); return s / e.pointerCount }
    private fun focusY(e: MotionEvent): Float { var s = 0f; for (i in 0 until e.pointerCount) s += e.getY(i); return s / e.pointerCount }

    private fun resize(sx: Float, sy: Float) {
        val s = selection ?: return
        val px = toWorldX(sx).roundToInt(); val pz = toWorldZ(sy).roundToInt()
        val dragRight = (handle and 1) == 1
        val dragBottom = (handle and 2) == 2
        val fixedX = if (dragRight) s[0] else s[2] + 1       // edge opposite to the dragged corner
        val fixedZ = if (dragBottom) s[1] else s[3] + 1
        val lx = min(px, fixedX); var hx = max(px, fixedX)
        val lz = min(pz, fixedZ); var hz = max(pz, fixedZ)
        if (hx == lx) hx = lx + 1
        if (hz == lz) hz = lz + 1
        // the finger may have crossed the fixed edge: remember which physical corner it holds now
        val right = px > fixedX || (px == fixedX && dragRight)
        val bottom = pz > fixedZ || (pz == fixedZ && dragBottom)
        handle = (if (right) 1 else 0) or (if (bottom) 2 else 0)
        selection = intArrayOf(lx, lz, hx - 1, hz - 1)
        listener?.onSelectionChanged()
        invalidate()
    }
}
