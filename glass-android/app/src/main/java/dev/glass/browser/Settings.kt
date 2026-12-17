package dev.glass.browser

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** 검색 엔진. suggest 는 OpenSearch(["q",["a","b"]]) 형식 응답 URL, 없으면 추천 검색어 없음 */
class Engine(val id: String, val name: String, val search: String, val suggest: String?, val ddg: Boolean = false) {
    fun searchUrl(q: String) = search + Uri.encode(q)
    fun suggestUrl(q: String) = suggest?.plus(Uri.encode(q))

    companion object {
        val ALL = listOf(
            Engine("google", "Google", "https://www.google.com/search?q=",
                "https://suggestqueries.google.com/complete/search?client=firefox&hl=ko&ie=UTF-8&oe=UTF-8&q="),
            Engine("naver", "NAVER", "https://m.search.naver.com/search.naver?query=", null),
            Engine("daum", "Daum", "https://m.search.daum.net/search?q=", null),
            Engine("bing", "Bing", "https://www.bing.com/search?q=", "https://api.bing.com/osjson.aspx?query="),
            Engine("yahoo", "Yahoo", "https://search.yahoo.com/search?p=", "https://search.yahoo.com/sugg/os?output=fxjson&command="),
            Engine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=", "https://duckduckgo.com/ac/?type=list&q=", ddg = true),
            Engine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=", "https://ac.ecosia.org/autocomplete?type=list&q="),
        )
        fun byId(id: String) = ALL.find { it.id == id } ?: ALL.first()
    }
}

/** 권한 정책: 묻기 / 거부 / 허용 */
enum class Perm(val label: String) { ASK("묻기"), DENY("거부"), ALLOW("허용") }

/** Safari 설정 + 웹 사이트별 설정 */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("glass_settings", Context.MODE_PRIVATE)
    private val sites: JSONObject = runCatching { JSONObject(p.getString("sites", "{}")!!) }.getOrDefault(JSONObject())

    private fun b(k: String, d: Boolean) = p.getBoolean(k, d)
    private fun setB(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()

    var engine: Engine
        get() = Engine.byId(p.getString("engine", "google")!!)
        set(v) = p.edit().putString("engine", v.id).apply()
    var suggestions: Boolean get() = b("suggest", true); set(v) = setB("suggest", v)
    var blockPopups: Boolean get() = b("popups", true); set(v) = setB("popups", v)
    var preventTracking: Boolean get() = b("tracking", true); set(v) = setB("tracking", v)
    var blockAllCookies: Boolean get() = b("noCookies", false); set(v) = setB("noCookies", v)
    var javascript: Boolean get() = b("js", true); set(v) = setB("js", v)
    var topBar: Boolean get() = b("topBar", false); set(v) = setB("topBar", v)
    var siteColor: Boolean get() = b("siteColor", true); set(v) = setB("siteColor", v)
    var linkPreview: Boolean get() = b("preview", true); set(v) = setB("preview", v)
    var desktopAll: Boolean get() = b("desktopAll", false); set(v) = setB("desktopAll", v)
    var safeBrowsing: Boolean get() = b("safe", true); set(v) = setB("safe", v)
    var blockedTotal: Int get() = p.getInt("blockedTotal", 0); set(v) = p.edit().putInt("blockedTotal", v).apply()
    /** 탭 자동 닫기 (일). 0 = 수동 */
    var autoCloseDays: Int get() = p.getInt("autoClose", 0); set(v) = p.edit().putInt("autoClose", v).apply()
    var defaultZoom: Int get() = p.getInt("zoom", 100); set(v) = p.edit().putInt("zoom", v).apply()
    var readerTheme: Int get() = p.getInt("readerTheme", -1); set(v) = p.edit().putInt("readerTheme", v).apply()
    var readerFont: Int get() = p.getInt("readerFont", 0); set(v) = p.edit().putInt("readerFont", v).apply()
    var readerSize: Int get() = p.getInt("readerSize", 100); set(v) = p.edit().putInt("readerSize", v).apply()

    // ── 시작 페이지 ──
    /** 시작 페이지에 보일 구획 (Safari 시작 페이지 사용자화) */
    fun startShown(section: String) = b("start_$section", true)
    fun setStartShown(section: String, v: Boolean) = setB("start_$section", v)
    /** 배경 이미지: 0 없음, 1..n 기본 배경, -1 사용자 사진 */
    var startBgImage: Int get() = p.getInt("startBgImage", 0); set(v) = p.edit().putInt("startBgImage", v).apply()
    var favExpanded: Boolean get() = b("favExpanded", false); set(v) = setB("favExpanded", v)

    // ── 툴바 ──
    /** 0 = 간결 (주소창 양옆에 버튼), 1 = 클래식 (주소창 + 아래 별도 툴바) */
    var barStyle: Int get() = p.getInt("barStyle", 0); set(v) = p.edit().putInt("barStyle", v).apply()
    var compactItems: List<String>
        get() = items("compactItems", DEFAULT_COMPACT, ADDRESS)
        set(v) = p.edit().putString("compactItems", v.joinToString(",")).apply()
    var classicItems: List<String>
        get() = items("classicItems", DEFAULT_CLASSIC, null)
        set(v) = p.edit().putString("classicItems", v.joinToString(",")).apply()

    /** 저장된 목록을 읽되 모르는 항목은 버리고, 빠질 수 없는 항목(더 보기, 주소창)은 반드시 넣는다 */
    private fun items(key: String, def: List<String>, address: String?): List<String> {
        val raw = p.getString(key, null)?.split(',')?.filter { it.isNotBlank() } ?: return def
        val out = raw.filter { it in TOOL_IDS || it == address }.distinct().toMutableList()
        if (address != null && address !in out) out.add(0, address)
        if (MORE !in out) out.add(MORE)
        return out
    }

    fun perm(kind: String): Perm = runCatching { Perm.valueOf(p.getString("perm_$kind", "ASK")!!) }.getOrDefault(Perm.ASK)
    fun setPerm(kind: String, v: Perm) = p.edit().putString("perm_$kind", v.name).apply()

    // ── 웹 사이트별 ──
    private fun site(host: String, create: Boolean): JSONObject? {
        if (host.isBlank()) return null
        return sites.optJSONObject(host) ?: if (create) JSONObject().also { sites.put(host, it) } else null
    }
    private fun saveSites() = p.edit().putString("sites", sites.toString()).apply()

    fun zoom(host: String): Int = site(host, false)?.optInt("zoom", 0)?.takeIf { it > 0 } ?: defaultZoom
    fun setZoom(host: String, v: Int) { site(host, true)?.put("zoom", v); saveSites() }
    fun desktop(host: String): Boolean = site(host, false)?.let { if (it.has("desktop")) it.optBoolean("desktop") else null } ?: desktopAll
    fun setDesktop(host: String, v: Boolean) { site(host, true)?.put("desktop", v); saveSites() }
    fun autoReader(host: String): Boolean = site(host, false)?.optBoolean("reader") ?: false
    fun setAutoReader(host: String, v: Boolean) { site(host, true)?.put("reader", v); saveSites() }
    fun sitePerm(host: String, kind: String): Perm =
        site(host, false)?.optString("p_$kind")?.let { s -> Perm.values().find { it.name == s } } ?: perm(kind)
    fun setSitePerm(host: String, kind: String, v: Perm) { site(host, true)?.put("p_$kind", v.name); saveSites() }
    fun clearSites() { sites.keys().asSequence().toList().forEach { sites.remove(it) }; saveSites() }

    companion object {
        const val CAMERA = "camera"
        const val MIC = "mic"
        const val LOCATION = "location"

        const val ADDRESS = "address"
        const val MORE = "more"
        val TOOL_IDS = listOf("back", "forward", "share", "bookmarks", "tabs", "newtab", "reload", "reader", "find",
            "favorite", "reading", "history", "downloads", "private", "translate", "listen", "desktop", "settings", MORE)
        val DEFAULT_COMPACT = listOf("back", ADDRESS, MORE)
        val DEFAULT_CLASSIC = listOf("back", "forward", "share", "bookmarks", "tabs", MORE)
        /** 간결: 주소창 옆 버튼 최대 개수, 클래식: 툴바 버튼 최대 개수 */
        const val MAX_COMPACT = 4
        const val MAX_CLASSIC = 7

        fun parseSuggest(body: String, ddg: Boolean): List<String> = runCatching {
            val arr = JSONArray(body)
            if (ddg && arr.optJSONArray(1) == null) (0 until arr.length()).map { arr.getJSONObject(it).getString("phrase") }
            else arr.getJSONArray(1).let { a -> (0 until a.length()).map { a.getString(it) } }
        }.getOrDefault(emptyList())
    }
}
