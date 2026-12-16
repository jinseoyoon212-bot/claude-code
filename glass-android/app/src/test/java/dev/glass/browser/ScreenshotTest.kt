package dev.glass.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/** UI 상태별 화면을 PNG 로 렌더링해 build/shots 에 저장 (에뮬레이터 없이 시각 확인용) */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h900dp-xhdpi")
class ScreenshotTest {

    private val dir = File(System.getProperty("shots.dir") ?: "build/shots").apply { mkdirs() }

    private fun seedHistory() {
        val ctx = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val h = JSONArray()
        listOf(
            Triple("나무위키", "https://namu.wiki/", 0L),
            Triple("YouTube", "https://www.youtube.com/", 1L),
            Triple("GitHub", "https://github.com/", 2L),
            Triple("NAVER", "https://www.naver.com/", 3L),
            Triple("Wikipedia", "https://ko.wikipedia.org/", 26L),
            Triple("Google", "https://www.google.com/", 27L),
        ).forEach { (t, u, hours) -> h.put(JSONObject().put("t", t).put("u", u).put("d", now - hours * 3600_000L)) }
        ctx.getSharedPreferences("glass_store", 0).edit().putString("history", h.toString()).commit()
    }

    private fun settle(ms: Long = 1500) {
        repeat((ms / 100).toInt()) { ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    private fun shot(a: MainActivity, name: String) {
        settle()
        val root = a.window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        var ok = false
        try {
            PixelCopy.request(a.window, bmp, { ok = it == PixelCopy.SUCCESS }, Handler(Looper.getMainLooper()))
            settle(200)
        } catch (_: Throwable) {}
        if (!ok) root.draw(Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("shot $name (pixelcopy=$ok)")
    }

    private fun launch(): MainActivity {
        seedHistory()
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle()
        return a
    }

    @Test fun light() = run("")

    @Test @Config(qualifiers = "+night") fun dark() = run("dark_")

    private fun run(p: String) {
        val a = launch()
        shot(a, "${p}01_start")

        a.startEditing(); shot(a, "${p}02_editing")
        a.edit.setText("claude")
        a.renderSuggestions("claude", listOf("claude ai", "claude code", "claude monet"))
        shot(a, "${p}03_suggest")
        a.stopEditing()

        a.navigate("https://example.com/")
        shot(a, "${p}04_page")
        a.showMoreMenu(); shot(a, "${p}05_more_menu")
        a.onBackPressed()
        settle()
        a.showPageMenu(); shot(a, "${p}06_page_menu")
        a.onBackPressed()
        settle()
        a.openFind(); shot(a, "${p}07_find")
        a.onBackPressed()

        a.newTab("https://github.com/", activate = false)
        a.newTab(null, activate = false)
        a.showOverview(null); shot(a, "${p}08_overview")
        a.onBackPressed()
        settle()

        a.openLibrary(2); shot(a, "${p}09_history")
        a.onBackPressed()
        settle()
        a.openLibrary(0); shot(a, "${p}10_favorites")
        a.onBackPressed(); settle()

        a.openSettings(); shot(a, "${p}11_settings")
        a.onBackPressed(); settle()
        a.showAlert("example.com", "이 페이지의 메시지입니다. 계속하시겠습니까?", listOf(MainActivity.ABtn("취소"), MainActivity.ABtn("확인", 1)))
        shot(a, "${p}12_alert")
        a.onBackPressed(); settle()
        a.showOverview(null); settle(); a.showOverviewMenu(); shot(a, "${p}13_overview_menu")
        a.onBackPressed(); settle(); a.onBackPressed(); settle()
        a.openDownloads(); shot(a, "${p}14_downloads")
        a.onBackPressed(); settle()
        a.setTopBar(true); a.newTab(null); shot(a, "${p}15_top_bar")
        a.setTopBar(false)
    }

    @Test fun private_() {
        seedHistory()
        val a = Robolectric.buildActivity(PrivateActivity::class.java).setup().get()
        settle()
        a.stopEditing()
        shot(a, "16_private")
    }
}
