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

    /** 시작 페이지 사용자화 + 배경 이미지 */
    @Test fun startBg() = runStartBg("")

    @Test @Config(qualifiers = "+night") fun startBgDark() = runStartBg("dark_")

    private fun runStartBg(p: String) {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("glass_settings", 0)
        prefs.edit().putInt("startBgImage", 2).commit()
        val a = launch()
        a.stopEditing(); shot(a, "${p}37_start_bg")
        a.openStartEditor(); shot(a, "${p}38_start_editor")
        a.onBackPressed(); settle()
        prefs.edit().putInt("startBgImage", 1).commit()
        val b = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        settle(); b.stopEditing(); shot(b, "${p}39_start_bg_light")
    }

    @Test fun private_() {
        seedHistory()
        val a = Robolectric.buildActivity(PrivateActivity::class.java).setup().get()
        settle()
        a.stopEditing()
        shot(a, "16_private")
    }

    /** 색이 많은 가짜 페이지를 웹뷰 위에 깔아 유리 굴절을 확인 */
    private fun addBackdrop(a: MainActivity, forceDark: Boolean? = null) {
        val f = MainActivity::class.java.getDeclaredField("content").apply { isAccessible = true }
        val content = f.get(a) as android.widget.FrameLayout
        val dark = forceDark ?: ((a.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES)
        content.addView(SampleBackdrop(a, dark), 1, android.widget.FrameLayout.LayoutParams(-1, -1))
    }

    private fun scrollSheet(a: MainActivity, dy: Int) {
        fun find(v: android.view.View): android.widget.ScrollView? {
            if (v is android.view.ViewGroup) for (i in v.childCount - 1 downTo 0) find(v.getChildAt(i))?.let { return it }
            return if (v is android.widget.ScrollView && v.isShown) v else null
        }
        find(a.window.decorView)?.scrollTo(0, dy)
    }

    @Test fun toolbar() = runToolbar("")

    @Test @Config(qualifiers = "+night") fun toolbarDark() = runToolbar("dark_")

    private fun runToolbar(p: String) {
        val a = launch()
        a.navigate("https://example.com/")
        addBackdrop(a)
        shot(a, "${p}20_glass_compact")

        val s = Settings(a)
        s.compactItems = listOf("back", "forward", Settings.ADDRESS, "tabs", Settings.MORE)
        a.rebuildToolbar(); shot(a, "${p}21_compact_custom")

        a.setBarStyle(1); shot(a, "${p}22_classic_bottom")
        a.setTopBar(true); shot(a, "${p}23_classic_top")
        a.setBarStyle(0); shot(a, "${p}24_compact_top")
        a.setTopBar(false)

        a.openToolbarEditor(); shot(a, "${p}25_editor")
        scrollSheet(a, 2000); shot(a, "${p}26_editor_list")
        a.onBackPressed(); settle()
        a.setBarStyle(1)
        a.openToolbarEditor(); scrollSheet(a, 600); shot(a, "${p}27_editor_classic")
    }

    /** 애니메이션 중간 프레임 (소프트웨어 그리기: 모양·위치 확인용) */
    private fun frames(a: MainActivity, name: String, times: List<Long>) {
        var t = 0L
        val origin = android.os.SystemClock.uptimeMillis()
        val root = a.window.decorView
        val strip = Bitmap.createBitmap(root.width / 2 * times.size, root.height / 2, Bitmap.Config.ARGB_8888)
        val sc = Canvas(strip)
        times.forEachIndexed { i, at ->
            // idle 은 애니메이션이 끝날 때까지 프레임을 몰아서 돌리므로, 작업을 하나씩 실행하며 시계를 확인
            var guard = 0
            while (android.os.SystemClock.uptimeMillis() - origin < at * SLOW && guard++ < 200000) {
                val sl = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                if (sl.isIdle) sl.idleFor(java.time.Duration.ofMillis(4)) else sl.runOneTask()
            }
            t = at
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(root.width, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(root.height, android.view.View.MeasureSpec.EXACTLY))
            root.layout(0, 0, root.width, root.height)
            val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            sc.drawBitmap(Bitmap.createScaledBitmap(bmp, root.width / 2, root.height / 2, true), (i * root.width / 2).toFloat(), 0f, null)
        }
        File(dir, "$name.png").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val SLOW = 20L

    @Test fun motion() {
        val a = launch()
        // 애니메이션을 20배 느리게 해서 중간 프레임을 정확히 찍음 (렌더링 중 시계가 크게 건너뛰는 것 보정)
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, SLOW.toFloat())
        a.navigate("https://example.com/")
        addBackdrop(a)
        settle()
        val ts = listOf(0L, 40L, 90L, 160L, 260L, 600L)
        a.showMoreMenu(); frames(a, "30_menu_open", ts)
        a.onBackPressed(); frames(a, "31_menu_close", ts)
        settle(15000)
        val m = MainActivity::class.java.getDeclaredMethod("setMinimized", Boolean::class.java).apply { isAccessible = true }
        m.invoke(a, true); frames(a, "32_bar_collapse", ts)
        settle(15000)
        m.invoke(a, false); frames(a, "33_bar_expand", ts)
        settle(15000)
        a.openLibrary(0); frames(a, "34_sheet", listOf(0L, 60L, 140L, 250L, 400L, 700L))
        a.onBackPressed(); settle(20000)

        // 주소창을 왼쪽으로 끌어 다음 탭으로: 손가락을 따라 페이지가 움직이고, 놓으면 다음 탭이 활성화
        val first = a.active!!
        val second = a.newTab("https://github.com/", activate = false)
        settle(2000)
        val nb = MainActivity::class.java.getDeclaredField("normalBox").apply { isAccessible = true }.get(a) as android.view.View
        val loc = IntArray(2); nb.getLocationOnScreen(loc)
        val x0 = loc[0] + nb.width * 0.7f; val y0 = loc[1] + nb.height / 2f
        fun ev(action: Int, x: Float, t: Long) = android.view.MotionEvent.obtain(0, t, action, x, y0, 0).apply { setLocation(x - loc[0], y0 - loc[1]) }
        nb.dispatchTouchEvent(ev(0, x0, 0))
        for (i in 1..10) nb.dispatchTouchEvent(ev(2, x0 - i * 30f, i * 16L))
        frames(a, "35_tab_drag", listOf(0L))
        nb.dispatchTouchEvent(ev(1, x0 - 300f, 180L))
        settle(20000)
        org.junit.Assert.assertSame(second, a.active)
        org.junit.Assert.assertNotSame(first, a.active)
        android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
    }

    /** 적응형 유리: 라이트 모드라도 바 뒤가 어두우면 유리가 어두워지고 아이콘이 흰색으로 (반대도 마찬가지) */
    @Test fun tone() = runTone("", true)

    @Test @Config(qualifiers = "+night") fun toneDark() = runTone("dark_", false)

    private fun runTone(p: String, backdropDark: Boolean) {
        val a = launch()
        a.navigate("https://example.com/")
        addBackdrop(a, backdropDark)
        settle()
        a.sampleTone()
        settle(3000)
        shot(a, "${p}36_adaptive_glass")
    }
}
