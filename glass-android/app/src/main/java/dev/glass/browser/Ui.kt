package dev.glass.browser

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
    val glass = if (blur) c(0xA6FAFAFA, 0x8C252527) else c(0xF0F9F9F9, 0xF0252527)
    val menuGlass = if (blur) c(0xD1F6F6F6, 0xC72C2C2E) else c(0xFAF6F6F6, 0xFA2C2C2E)
}

fun Context.dp(v: Number) = v.toFloat() * resources.displayMetrics.density
fun Context.dpi(v: Number) = dp(v).roundToInt()

fun roundRect(color: Int, radius: Float): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = radius }

fun oval(color: Int): GradientDrawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

fun ripple(color: Int, mask: Drawable?, content: Drawable? = null) =
    RippleDrawable(ColorStateList.valueOf(color), content, mask)

fun hostOf(url: String): String = Uri.parse(url).host?.removePrefix("www.") ?: url

fun TextView.sp(size: Float, bold: Boolean = false, medium: Boolean = false): TextView {
    textSize = size
    if (bold) typeface = Typeface.DEFAULT_BOLD
    else if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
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
        typeface = Typeface.DEFAULT_BOLD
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

    private val prefs = ctx.getSharedPreferences("glass_store", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val saver = Runnable { save() }
    val favorites = mutableListOf<Site>()
    val history = mutableListOf<Visit>()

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
    }

    private fun scheduleSave() { main.removeCallbacks(saver); main.postDelayed(saver, 600) }

    fun save() {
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
