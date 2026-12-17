package dev.glass.browser

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Shader
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.PixelFormat
import android.graphics.Paint
import android.graphics.ColorFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** iOS 시스템 색상 (라이트/다크) */
class Palette(val dark: Boolean, blur: Boolean) {
    private fun c(light: Long, dark: Long) = (if (this.dark) dark else light).toInt()

    val bg = c(0xFFFFFFFF, 0xFF000000)
    val grouped = c(0xFFF2F2F7, 0xFF000000)
    val cell = c(0xFFFFFFFF, 0xFF1C1C1E)
    val startBg = c(0xFFF2F2F7, 0xFF1C1C1E)
    val tile = c(0xFFFFFFFF, 0xFF2C2C2E)
    val label = c(0xFF000000, 0xFFFFFFFF)
    val label2 = c(0x993C3C43, 0x99EBEBF5)
    val label3 = c(0x4D3C3C43, 0x4DEBEBF5)
    val sep = c(0x4A3C3C43, 0x99545458)
    val sectionGap = c(0x14000000, 0x33000000)
    val fill = c(0x1F767680, 0x3D767680)
    val segSelected = c(0xFFFFFFFF, 0xFF636366)
    val blue = c(0xFF007AFF, 0xFF0A84FF)
    val red = c(0xFFFF3B30, 0xFFFF453A)
    val ripple = c(0x1A000000, 0x33FFFFFF)
    /** 밝은 내용 위 / 어두운 내용 위 유리 (리퀴드 글래스는 뒤 내용에 따라 둘 사이를 오간다) */
    val glassLight = (if (blur) 0x70F7F7F7 else 0xF0F9F9F9).toInt()
    val glassDark = (if (blur) 0x66222224 else 0xF0252527).toInt()
    val glass = if (dark) glassDark else glassLight
    val menuGlass = if (blur) c(0xBFF7F7F7, 0xB82C2C2E) else c(0xFAF6F6F6, 0xFA2C2C2E)
}

fun Context.dp(v: Number) = v.toFloat() * resources.displayMetrics.density
fun Context.dpi(v: Number) = dp(v).roundToInt()

fun roundRect(color: Int, radius: Float): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = radius }

fun oval(color: Int): GradientDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

fun ripple(color: Int, mask: Drawable?, content: Drawable? = null) =
    RippleDrawable(ColorStateList.valueOf(color), content, mask)

fun hostOf(url: String): String = Uri.parse(url).host?.removePrefix("www.") ?: url

/**
 * 앱 글꼴. iOS 글꼴(SF Pro / Apple SD 산돌고딕 Neo)은 Apple 기기 전용이라,
 * 비율·자간이 가장 가까운 오픈 라이선스 글꼴 Pretendard 를 쓴다. 굵게 = iOS 처럼 SemiBold(600).
 */
object Fonts {
    var regular: Typeface = Typeface.DEFAULT
    var medium: Typeface = Typeface.DEFAULT
    var semibold: Typeface = Typeface.DEFAULT_BOLD
    fun init(ctx: Context) {
        runCatching {
            regular = ctx.resources.getFont(R.font.pretendard_regular)
            medium = ctx.resources.getFont(R.font.pretendard_medium)
            semibold = ctx.resources.getFont(R.font.pretendard_semibold)
        }
    }
}

fun TextView.sp(size: Float, bold: Boolean = false, medium: Boolean = false): TextView {
    textSize = size
    typeface = when { bold -> Fonts.semibold; medium -> Fonts.medium; else -> Fonts.regular }
    // iOS 본문 글자처럼 큰 글자일수록 자간을 살짝 좁힘
    letterSpacing = when { size >= 20f -> -0.02f; size >= 15f -> -0.012f; else -> 0f }
    return this
}

private val TILE_COLORS = intArrayOf(
    0xFF5E5CE6.toInt(), 0xFF0A84FF.toInt(), 0xFF30B0C7.toInt(), 0xFF34C759.toInt(),
    0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFFAF52DE.toInt(), 0xFF8E8E93.toInt()
)

/**
 * 사이트 아이콘 타일. 처음엔 첫 글자 타일을 보여주고, 사이트의 apple-touch-icon / favicon 을 받아오면 교체.
 */
fun siteIcon(ctx: Context, pal: Palette, url: String, title: String, sizePx: Int, radius: Float): FrameLayout {
    val host = hostOf(url)
    val box = FrameLayout(ctx).apply {
        background = roundRect(TILE_COLORS[abs(host.hashCode()) % TILE_COLORS.size], radius)
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        tag = host
    }
    val letter = TextView(ctx).apply {
        text = (title.ifBlank { host }).trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        setTextColor(Color.WHITE)
        typeface = Fonts.semibold
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx * 0.44f)
        gravity = Gravity.CENTER
    }
    box.addView(letter, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    val img = ImageView(ctx).apply { visibility = View.GONE }
    box.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    IconCache.load(ctx, host) { bmp ->
        if (bmp == null || box.tag != host) return@load
        img.setImageBitmap(bmp)
        if (bmp.width >= 96) {
            img.scaleType = ImageView.ScaleType.CENTER_CROP
        } else {
            box.background = roundRect(pal.tile, radius)
            img.scaleType = ImageView.ScaleType.FIT_CENTER
            val p = (sizePx * 0.22f).toInt()
            img.setPadding(p, p, p, p)
        }
        letter.visibility = View.GONE
        img.visibility = View.VISIBLE
        img.alpha = 0f
        img.anim(220).alpha(1f).start()
    }
    return box
}

/** 사이트 아이콘 캐시: 메모리 + 디스크, 사이트 자체의 apple-touch-icon → favicon.ico 순서로 시도 */
object IconCache {
    private val mem = LruCache<String, Bitmap>(80)
    private val failed = HashSet<String>()
    private val pending = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    fun load(ctx: Context, host: String, cb: (Bitmap?) -> Unit) {
        if (host.isBlank()) return cb(null)
        mem.get(host)?.let { return cb(it) }
        if (host in failed) return cb(null)
        pending[host]?.let { it.add(cb); return }
        pending[host] = mutableListOf(cb)
        val file = File(ctx.cacheDir, "icons/${host.replace(Regex("[^a-zA-Z0-9.-]"), "_")}.png")
        try {
            pool.execute {
                var bmp: Bitmap? = if (file.exists()) BitmapFactory.decodeFile(file.path) else null
                if (bmp == null) {
                    for (u in listOf("https://$host/apple-touch-icon.png", "https://$host/apple-touch-icon-precomposed.png", "https://$host/favicon.ico")) {
                        bmp = fetch(u)
                        if (bmp != null && bmp.width >= 16) break
                    }
                    bmp?.let { b ->
                        try { file.parentFile?.mkdirs(); FileOutputStream(file).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } catch (_: Exception) {}
                    }
                }
                main.post {
                    if (bmp != null) mem.put(host, bmp) else failed.add(host)
                    pending.remove(host)?.forEach { it(bmp) }
                }
            }
        } catch (_: Exception) {
            pending.remove(host)
            cb(null)
        }
    }

    private fun fetch(u: String): Bitmap? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Mobile")
        try {
            if (c.responseCode != 200) null else c.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally { c.disconnect() }
    } catch (_: Exception) { null }
}

/** 즐겨찾기 · 방문 기록 저장소 */
class Store(ctx: Context) {
    class Site(var title: String, val url: String)
    class Visit(var title: String, val url: String, var time: Long)
    class ReadItem(var title: String, val url: String, val time: Long, var read: Boolean = false)

    private val prefs = ctx.getSharedPreferences("glass_store", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val saver = Runnable { save() }
    val favorites = mutableListOf<Site>()
    val history = mutableListOf<Visit>()
    val reading = mutableListOf<ReadItem>()
    val downloads = mutableListOf<Long>()
    /** 개인 정보 보호 모드에서는 디스크에 기록하지 않음 */
    var persist = true

    init {
        val fav = prefs.getString("favorites", null)
        if (fav == null) {
            listOf(
                "Google" to "https://www.google.com/", "YouTube" to "https://m.youtube.com/",
                "NAVER" to "https://m.naver.com/", "위키백과" to "https://ko.m.wikipedia.org/",
                "GitHub" to "https://github.com/", "Gmail" to "https://mail.google.com/",
                "지도" to "https://maps.google.com/", "Claude" to "https://claude.ai/",
            ).forEach { favorites += Site(it.first, it.second) }
        } else runCatching {
            val a = JSONArray(fav)
            for (i in 0 until a.length()) a.getJSONObject(i).let { favorites += Site(it.optString("t"), it.optString("u")) }
        }
        runCatching {
            val a = JSONArray(prefs.getString("history", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { history += Visit(it.optString("t"), it.optString("u"), it.optLong("d")) }
        }
        runCatching {
            val a = JSONArray(prefs.getString("reading", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { reading += ReadItem(it.optString("t"), it.optString("u"), it.optLong("d"), it.optBoolean("r")) }
        }
        runCatching {
            val a = JSONArray(prefs.getString("downloads", "[]"))
            for (i in 0 until a.length()) downloads += a.getLong(i)
        }
    }

    private fun scheduleSave() { main.removeCallbacks(saver); main.postDelayed(saver, 600) }

    fun save() {
        if (!persist) return
        val r = JSONArray()
        reading.forEach { r.put(JSONObject().put("t", it.title).put("u", it.url).put("d", it.time).put("r", it.read)) }
        val dl = JSONArray()
        downloads.takeLast(100).forEach { dl.put(it) }
        prefs.edit().putString("reading", r.toString()).putString("downloads", dl.toString()).apply()
        val f = JSONArray()
        favorites.forEach { f.put(JSONObject().put("t", it.title).put("u", it.url)) }
        val h = JSONArray()
        history.take(1000).forEach { h.put(JSONObject().put("t", it.title).put("u", it.url).put("d", it.time)) }
        prefs.edit().putString("favorites", f.toString()).putString("history", h.toString()).apply()
    }

    private fun norm(u: String) = u.removeSuffix("/").replaceFirst(Regex("^https?://(www\\.)?"), "")

    fun isFavorite(url: String) = favorites.any { norm(it.url) == norm(url) }

    fun toggleFavorite(title: String, url: String): Boolean {
        val existing = favorites.find { norm(it.url) == norm(url) }
        if (existing != null) favorites.remove(existing) else favorites += Site(title.ifBlank { hostOf(url) }, url)
        scheduleSave()
        return existing == null
    }

    fun removeFavorite(url: String) { favorites.removeAll { it.url == url }; scheduleSave() }

    fun addVisit(title: String, url: String) {
        if (!url.startsWith("http")) return
        val first = history.firstOrNull()
        if (first != null && first.url == url) {
            if (title.isNotBlank()) first.title = title
            first.time = System.currentTimeMillis()
        } else {
            history.add(0, Visit(title.ifBlank { hostOf(url) }, url, System.currentTimeMillis()))
            if (history.size > 1000) history.removeAt(history.lastIndex)
        }
        scheduleSave()
    }

    fun updateTitle(url: String, title: String) {
        if (title.isBlank()) return
        history.firstOrNull()?.takeIf { it.url == url }?.let { it.title = title; scheduleSave() }
    }

    fun removeVisit(v: Visit) { history.remove(v); scheduleSave() }
    fun clearHistory() { history.clear(); scheduleSave() }
    fun clearHistory(since: Long) { history.removeAll { it.time >= since }; scheduleSave() }

    fun editFavorite(s: Site, title: String, url: String) {
        val i = favorites.indexOf(s)
        if (i < 0) return
        favorites[i] = Site(title.ifBlank { hostOf(url) }, url)
        scheduleSave()
    }

    fun moveFavorite(s: Site, dir: Int) {
        val i = favorites.indexOf(s)
        val j = i + dir
        if (i < 0 || j !in favorites.indices) return
        favorites.removeAt(i); favorites.add(j, s)
        scheduleSave()
    }

    fun inReading(url: String) = reading.any { norm(it.url) == norm(url) }
    fun addReading(title: String, url: String) {
        if (inReading(url)) return
        reading.add(0, ReadItem(title.ifBlank { hostOf(url) }, url, System.currentTimeMillis()))
        scheduleSave()
    }
    fun removeReading(r: ReadItem) { reading.remove(r); scheduleSave() }
    fun markRead(url: String, read: Boolean = true) {
        reading.filter { norm(it.url) == norm(url) }.forEach { it.read = read }
        scheduleSave()
    }
    fun addDownload(id: Long) { downloads += id; scheduleSave() }
    fun removeDownload(id: Long) { downloads.remove(id); scheduleSave() }

    /** 자주 방문한 사이트: 호스트별 방문 횟수 순 (즐겨찾기에 있는 호스트 제외) */
    fun frequent(limit: Int): List<Site> {
        val favHosts = favorites.map { hostOf(it.url) }.toSet()
        return history.groupBy { hostOf(it.url) }
            .filter { it.key.isNotBlank() && it.key !in favHosts && it.value.size >= 2 }
            .entries.sortedByDescending { it.value.size }
            .take(limit)
            .map { e -> val v = e.value.groupBy { it.url }.maxByOrNull { it.value.size }!!.value.first(); Site(v.title, v.url) }
    }

    fun search(q: String, limit: Int = 4): List<Site> {
        val s = q.trim().lowercase()
        if (s.isEmpty()) return emptyList()
        val all = favorites.map { Site(it.title, it.url) } + history.map { Site(it.title, it.url) }
        return all.filter { it.title.lowercase().contains(s) || norm(it.url).lowercase().contains(s) }
            .distinctBy { norm(it.url) }.take(limit)
    }
}

/** iOS 스위치 (51×31, 초록 트랙 + 흰 손잡이, 스프링 이동) */
class IosSwitch(context: Context, initial: Boolean, private val onChange: (Boolean) -> Unit) : View(context) {
    var checked = initial
        private set
    private var pos = if (initial) 1f else 0f
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val d = context.resources.displayMetrics.density
    var offColor = 0x29787880
    var onColor = 0xFF34C759.toInt()

    init {
        isClickable = true
        setOnClickListener { set(!checked, true) }
        elevation = 0f
    }

    fun set(v: Boolean, notify: Boolean) {
        if (v == checked) return
        checked = v
        android.animation.ValueAnimator.ofFloat(pos, if (v) 1f else 0f).apply {
            duration = SPRING_SNAPPY.duration; interpolator = SPRING_SNAPPY
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        }.start()
        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        if (notify) onChange(v)
    }

    /** iOS 26 스위치: 더 넓은 트랙과 가로로 긴 알약 모양 손잡이 */
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((63 * d).toInt(), (28 * d).toInt())

    override fun onDraw(c: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        val p = pos.coerceIn(0f, 1f)
        paint.color = android.animation.ArgbEvaluator().evaluate(p, offColor, onColor) as Int
        c.drawRoundRect(0f, 0f, w, h, r, r, paint)
        val inset = 2 * d
        val kh = h - inset * 2
        val kw = 37 * d
        val left = inset + (w - kw - inset * 2) * pos
        paint.color = 0x1F000000
        c.drawRoundRect(left, inset + 0.8f * d, left + kw, inset + kh + 0.8f * d, kh / 2, kh / 2, paint)
        paint.color = Color.WHITE
        c.drawRoundRect(left, inset, left + kw, inset + kh, kh / 2, kh / 2, paint)
    }
}

/** 홈 화면 바로가기 아이콘용 글자 타일 */
fun letterBitmap(title: String, url: String, size: Int): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val host = hostOf(url)
    val colors = intArrayOf(0xFF007AFF.toInt(), 0xFF34C759.toInt(), 0xFFFF9500.toInt(), 0xFFAF52DE.toInt(), 0xFFFF2D55.toInt(), 0xFF5856D6.toInt(), 0xFF30B0C7.toInt())
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    p.color = colors[abs(host.hashCode()) % colors.size]
    c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), p)
    p.color = Color.WHITE
    p.textSize = size * 0.5f
    p.typeface = Fonts.semibold
    p.textAlign = android.graphics.Paint.Align.CENTER
    val ch = (title.ifBlank { host }.firstOrNull { it.isLetterOrDigit() } ?: '?').uppercase()
    c.drawText(ch, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
    return bmp
}

/** 탭 썸네일: 너비에 맞추고 위쪽 기준으로 잘라냄 */
class TopCropImageView(context: Context) : ImageView(context) {
    init { scaleType = ScaleType.MATRIX }

    override fun setFrame(l: Int, t: Int, r: Int, b: Int): Boolean {
        val changed = super.setFrame(l, t, r, b)
        val d = drawable ?: return changed
        if (d.intrinsicWidth <= 0 || d.intrinsicHeight <= 0) return changed
        val s = max((r - l).toFloat() / d.intrinsicWidth, (b - t).toFloat() / d.intrinsicHeight)
        imageMatrix = Matrix().apply { setScale(s, s) }
        return changed
    }
}

/** 툴바 미리보기용 배경: 유리의 굴절과 색 번짐이 잘 보이도록 색과 글줄이 섞인 가짜 웹페이지 */
class SampleBackdrop(context: Context, private val dark: Boolean) : View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold }

    override fun onDraw(c: android.graphics.Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
        c.drawColor(if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        paint.shader = android.graphics.LinearGradient(0f, 0f, w, h * 0.55f,
            intArrayOf(0xFF34C759.toInt(), 0xFF0A84FF.toInt(), 0xFFAF52DE.toInt(), 0xFFFF9F0A.toInt()), null,
            android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h * 0.42f, paint)
        paint.shader = null
        text.color = Color.WHITE; text.textSize = 26 * d
        c.drawText("Liquid Glass", 18 * d, h * 0.42f - 16 * d, text)
        // 글줄
        paint.color = if (dark) 0xFF3A3A3C.toInt() else 0xFF1C1C1E.toInt()
        var y = h * 0.42f + 18 * d
        var i = 0
        while (y < h) {
            val lw = w * (if (i % 4 == 3) 0.55f else 0.9f) - 18 * d
            c.drawRoundRect(18 * d, y, 18 * d + lw, y + 7 * d, 3 * d, 3 * d, paint)
            if (i % 5 == 1) {
                paint.color = 0xFF0A84FF.toInt()
                c.drawRoundRect(18 * d, y, 18 * d + lw * 0.35f, y + 7 * d, 3 * d, 3 * d, paint)
                paint.color = if (dark) 0xFF3A3A3C.toInt() else 0xFF1C1C1E.toInt()
            }
            y += 15 * d; i++
        }
        // 색 블록 (굴절이 잘 보이게)
        paint.color = 0xFFFF375F.toInt()
        c.drawCircle(w * 0.78f, h * 0.78f, 22 * d, paint)
        paint.color = 0xFFFFD60A.toInt()
        c.drawRoundRect(w * 0.12f, h * 0.7f, w * 0.34f, h * 0.88f, 10 * d, 10 * d, paint)
    }
}


/** 시작 페이지 기본 배경: 직접 만든 메시 그라데이션 (밑색 + 빛 번짐 세 개) */
class MeshBackground(private val base: Int, private val blobs: List<Triple<Float, Float, Int>>) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawColor(base)
        val r = max(b.width(), b.height()) * 0.75f
        for ((fx, fy, col) in blobs) {
            val cx = b.left + b.width() * fx; val cy = b.top + b.height() * fy
            paint.shader = RadialGradient(cx, cy, r, intArrayOf(col, col and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            canvas.drawRect(b, paint)
        }
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE

    companion object {
        /** (이름, 어두운 배경인지, 그리기) */
        val PRESETS: List<Triple<String, Boolean, () -> Drawable>> = listOf(
            Triple("새벽", false) { MeshBackground(0xFFE9E4F7.toInt(), listOf(Triple(0.1f, 0.05f, 0xFFB9D4FF.toInt()), Triple(0.95f, 0.35f, 0xFFF6C8E4.toInt()), Triple(0.3f, 1f, 0xFFD9CCFF.toInt()))) },
            Triple("노을", true) { MeshBackground(0xFF3A1C4A.toInt(), listOf(Triple(0.0f, 0.0f, 0xFFFF7A59.toInt()), Triple(1f, 0.45f, 0xFFB5367A.toInt()), Triple(0.2f, 1f, 0xFF2A1D6B.toInt()))) },
            Triple("바다", true) { MeshBackground(0xFF06294A.toInt(), listOf(Triple(0.9f, 0.0f, 0xFF2AA7C9.toInt()), Triple(0.05f, 0.55f, 0xFF145DA0.toInt()), Triple(0.8f, 1f, 0xFF0B3C5D.toInt()))) },
            Triple("숲", true) { MeshBackground(0xFF0F2E22.toInt(), listOf(Triple(0.1f, 0.1f, 0xFF3E8E5E.toInt()), Triple(0.95f, 0.6f, 0xFF1C5B45.toInt()), Triple(0.4f, 1f, 0xFF7BAA4C.toInt()))) },
            Triple("모래", false) { MeshBackground(0xFFF5EBDD.toInt(), listOf(Triple(0.0f, 0.2f, 0xFFF9D9B5.toInt()), Triple(1f, 0.1f, 0xFFF3E3C8.toInt()), Triple(0.6f, 1f, 0xFFE8C9A6.toInt()))) },
            Triple("밤하늘", true) { MeshBackground(0xFF0B0B1E.toInt(), listOf(Triple(0.85f, 0.1f, 0xFF3B2E7E.toInt()), Triple(0.1f, 0.6f, 0xFF1A2A6C.toInt()), Triple(0.7f, 1f, 0xFF5A2D82.toInt()))) },
        )
    }
}

/** 사진을 가운데 맞춰 꽉 채워 그린다 (센터 크롭) */
class CropDrawable(private val bmp: Bitmap) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    override fun draw(canvas: Canvas) {
        val b = bounds
        val s = max(b.width() / bmp.width.toFloat(), b.height() / bmp.height.toFloat())
        val w = bmp.width * s; val h = bmp.height * s
        val l = b.left + (b.width() - w) / 2f; val t = b.top + (b.height() - h) / 2f
        canvas.drawBitmap(bmp, null, RectF(l, t, l + w, t + h), paint)
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
}
