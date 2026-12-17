package dev.glass.browser

import android.Manifest
import android.animation.Animator
import android.animation.ArgbEvaluator
import android.animation.AnimatorListenerAdapter
import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.app.PictureInPictureParams
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Rational
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewConfiguration
import android.view.VelocityTracker
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowInsetsController
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * iOS 26 Safari 와 같은 구조·동작의 UI. 페이지 렌더링만 Android System WebView(Chromium).
 * 개인 정보 보호 브라우징은 별도 프로세스의 [PrivateActivity] 가 같은 코드를 독립된 쿠키/저장소로 실행.
 */
open class MainActivity : Activity() {

    companion object {
        private const val REQ_FILE = 41
        private const val REQ_PERM = 42
        private const val REQ_BG = 43
        private const val SSL_ERROR = -1000
        const val EXTRA_NEW_TAB = "glass.newTab"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private val TEXT_ZOOMS = intArrayOf(50, 75, 85, 100, 115, 125, 150, 175, 200, 250, 300)
        private const val PLACEHOLDER = "검색 또는 웹 사이트 이름 입력"
        private const val THEME_JS = "(function(){var m=document.querySelector('meta[name=\"theme-color\"]');" +
            "var c=m&&m.content;if(!c){var b=document.body||document.documentElement;c=getComputedStyle(b).backgroundColor;}return c;})()"
    }

    protected open val isPrivate = false

    inner class Tab(val webView: WebView) {
        var url = ""
        var title = ""
        var showStart = true      // 시작 페이지(즐겨찾기)를 보여주는 중
        var hasStart = true       // 뒤로 가면 시작 페이지로 돌아갈 수 있음
        var favicon: Bitmap? = null
        var thumb: Bitmap? = null
        var progress = 100
        var loading = false
        var loaded = false
        var errorCode: Int? = null
        var errorDesc = ""
        var desktop = false
        var textZoom = 100
        var themeColor: Int? = null
        var group = ""
        var lastViewed = System.currentTimeMillis()
        @Volatile var pageHost = ""
        val blocked = AtomicInteger()
        var readerAvailable = false
        var reader = false
        var readerJson: JSONObject? = null
        var ssl: SslErrorHandler? = null
        var sslDetail = ""
    }

    private class MItem(val label: String, val icon: Int, val enabled: Boolean = true,
                        val destructive: Boolean = false, val action: () -> Unit)

    /** iOS 알림 버튼. style: 0 = 기본, 1 = 굵게(선호), 2 = 파괴적 */
    internal class ABtn(val label: String, val style: Int = 0, val action: (List<String>) -> Unit = {})

    private class SheetUi(val layer: FrameLayout, val head: LinearLayout, val title: TextView,
                          val left: TextView, val body: LinearLayout, val scroll: ScrollView)

    private lateinit var pal: Palette
    private lateinit var store: Store
    private lateinit var settings: Settings
    internal val tabs = mutableListOf<Tab>()
    internal var active: Tab? = null
    private val groups = mutableListOf<String>()
    private var currentGroup = ""
    private val closedTabs = ArrayList<Store.Site>()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var blockTrackers = true
    private val blockedSession = AtomicInteger()

    // ── 뷰 ──
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var pages: FrameLayout
    private lateinit var readerView: WebView
    private var readerFor: Tab? = null
    private lateinit var statusStrip: View
    private lateinit var startPage: ScrollView
    private lateinit var startList: LinearLayout
    /** 시작 페이지 배경 이미지가 어두운지 (null = 배경 이미지 없음) */
    private var startBgDark: Boolean? = null
    private val startInk get() = when (startBgDark) { true -> Color.WHITE; false -> Color.BLACK; null -> pal.label }
    private val startCard get() = when (startBgDark) { true -> 0x8C1C1C1E.toInt(); false -> 0xB3FFFFFF.toInt(); null -> pal.cell }
    /** iOS 26 스크롤 가장자리 효과: 떠 있는 바 뒤 내용이 부드럽게 흐려진다 */
    private lateinit var edgeFade: View
    private lateinit var suggestScroll: ScrollView
    private lateinit var suggestList: LinearLayout
    private lateinit var errorView: LinearLayout
    private lateinit var errorIcon: ImageView
    private lateinit var errorTitle: TextView
    private lateinit var errorDescText: TextView
    private lateinit var errorButtons: LinearLayout
    private lateinit var ptr: GlassView
    private lateinit var ptrIcon: ImageView

    private lateinit var barHolder: FrameLayout
    private lateinit var fullRow: LinearLayout
    private lateinit var capsule: GlassView
    private lateinit var normalBox: LinearLayout
    private lateinit var pageMenuBtn: ImageView
    private lateinit var domainIcon: ImageView
    private lateinit var domainText: TextView
    private lateinit var reloadBtn: ImageView
    private lateinit var editBox: LinearLayout
    internal lateinit var edit: EditText
    private lateinit var clearBtn: View
    private lateinit var progress: View
    /** 더 보기(···) 버튼. 툴바 구성에 따라 주소창 옆 유리 버튼이거나 클래식 툴바의 아이콘 */
    private lateinit var moreBtn: View
    private var backView: View? = null
    private val toolIcons = HashMap<String, MutableList<ImageView>>()
    private lateinit var toolHolder: FrameLayout
    private lateinit var toolBar: GlassView
    private lateinit var toolInner: LinearLayout
    private var toolShown = false
    /** 탭 개요가 열려 있는(또는 열리는 중인) 동안 true. 닫힘 애니메이션 중에는 이미 false */
    private var overviewShowing = false
    private lateinit var cancelBtn: GlassView
    private lateinit var miniBar: GlassView
    private lateinit var miniText: TextView
    private lateinit var findRow: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView

    private lateinit var overview: FrameLayout
    private lateinit var overviewScroll: ScrollView
    private lateinit var overviewGrid: LinearLayout
    private lateinit var overviewCards: LinearLayout
    private lateinit var overviewSearch: EditText
    private lateinit var overviewBar: LinearLayout
    private lateinit var overviewTitle: TextView
    private lateinit var overviewPlus: GlassView
    private val cardThumbs = LinkedHashMap<Tab, View>()

    private var menuLayer: FrameLayout? = null
    private var sheetLayer: FrameLayout? = null
    private var alertLayer: FrameLayout? = null
    private var alertCard: View? = null
    private var alertCancel: (() -> Unit)? = null

    // ── 상태 ──
    private var editing = false
    private var userTyped = false
    private var suppressWatcher = false
    private var minimized = false
    private var finding = false
    private var insetTop = 0
    private var navBottom = 0
    private var imeBottom = 0
    private var scrollAcc = 0
    private val lastTouch = PointF()
    private val overlayWanted = HashMap<View, Boolean>()
    private var suggestTask: Runnable? = null
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var permCallback: ((Boolean) -> Unit)? = null
    private var mobileUA = ""
    private var desktopUA = ""
    private var chromeVersion = ""
    private var tts: TextToSpeech? = null
    private var speaking = false
    private var refreshing = false
    private var spin: ObjectAnimator? = null
    private val imm by lazy { getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager }

    private fun flp(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)
    private fun llp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun haptic() = root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    private val overviewOpen get() = overview.visibility == View.VISIBLE
    private val topBar get() = settings.topBar
    private val barArea get() = dpi(66)
    private val classic get() = settings.barStyle == 1
    /** 클래식 + 하단일 때 주소창이 툴바 위로 올라가는 높이 */
    private val toolShift get() = if (classic && !topBar) dpi(58) else 0
    private fun groupTabs() = tabs.filter { it.group == currentGroup }
    private fun defaultGroupName() = if (isPrivate) "개인 정보 보호" else "${tabs.count { it.group.isEmpty() }}개의 탭"
    private fun groupLabel(g: String = currentGroup) = if (g.isEmpty()) defaultGroupName() else g

    // ════════════════════════════════ 생명주기 ════════════════════════════════

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Fonts.init(this)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        pal = Palette(dark || isPrivate, Build.VERSION.SDK_INT >= 31)
        barDark = pal.dark
        store = Store(this).apply { persist = !isPrivate }
        settings = Settings(this)
        blockTrackers = settings.preventTracking
        if (isPrivate && Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)

        val defaultUA = runCatching { WebSettings.getDefaultUserAgent(this) }.getOrNull().orEmpty()
        mobileUA = defaultUA.replace("; wv", "").replace(Regex(" Version/[\\d.]+"), "")
        chromeVersion = Regex("Chrome/([\\d.]+)").find(defaultUA)?.groupValues?.get(1) ?: ""
        desktopUA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" +
            chromeVersion.ifEmpty { "131.0.0.0" } + " Safari/537.36"
        runCatching { CookieManager.getInstance().setAcceptCookie(!settings.blockAllCookies) }

        buildUi()
        setupWindow()
        if (!isPrivate) restoreTabs()
        handleIntent(intent, fresh = true)
        if (tabs.isEmpty()) newTab(focus = isPrivate)
        if (active == null) activate(groupTabs().firstOrNull() ?: tabs.first())
        applyLayout()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, fresh = false)
    }

    private fun handleIntent(intent: Intent?, fresh: Boolean) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_NEW_TAB, false) && !fresh) {
            if (overviewOpen) closeOverview(null, animate = false)
            if (active?.showStart != true) newTab(focus = true) else root.post { startEditing() }
            return
        }
        val data = intent.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme in listOf("http", "https")) {
            if (overviewOpen) closeOverview(null, animate = false)
            newTab(data.toString())
        }
    }

    override fun onPause() {
        super.onPause()
        saveTabs()
        store.save()
        settings.blockedTotal = settings.blockedTotal + blockedSession.getAndSet(0)
        CookieManager.getInstance().flush()
        tabs.forEach { it.webView.onPause() }
    }

    override fun onResume() {
        super.onResume()
        tabs.forEach { it.webView.onResume() }
    }

    override fun onDestroy() {
        tts?.shutdown()
        tabs.forEach { it.webView.destroy() }
        if (::readerView.isInitialized) readerView.destroy()
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 전체화면 동영상 재생 중 홈으로 나가면 PIP
        if (customView != null) runCatching {
            enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val t = active
        when {
            alertLayer != null -> dismissAlert(false)
            customView != null -> hideCustomView()
            menuLayer != null -> dismissMenu()
            sheetLayer != null -> dismissSheet()
            finding -> closeFind()
            overviewOpen -> closeOverview(active)
            editing -> stopEditing()
            t != null && t.reader -> exitReader(t)
            minimized -> setMinimized(false)
            t != null && canBack(t) -> goBack()
            else -> moveTaskToBack(true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_BG) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) setStartPhoto(uri)
        } else if (requestCode == REQ_FILE) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
        } else super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_PERM) {
            val ok = grantResults.isNotEmpty() && grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            permCallback?.invoke(ok)
            permCallback = null
        } else super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        root.post {
            if (overviewOpen) buildGrid()
            if (startPage.visibility == View.VISIBLE) renderStartPage(false)
        }
    }

    /** 하드웨어 키보드 단축키 (Safari 와 동일한 조합) */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && e.isCtrlPressed) {
            val t = active
            val handled = when (e.keyCode) {
                KeyEvent.KEYCODE_T -> { if (e.isShiftPressed) reopenClosed() else newTab(focus = true); true }
                KeyEvent.KEYCODE_W -> { t?.let { closeTab(it) }; true }
                KeyEvent.KEYCODE_L -> { startEditing(); true }
                KeyEvent.KEYCODE_R -> { reloadOrStop(); true }
                KeyEvent.KEYCODE_F -> { openFind(); true }
                KeyEvent.KEYCODE_D -> { t?.let { toggleFavorite(it) }; true }
                KeyEvent.KEYCODE_TAB -> { swipeTab(if (e.isShiftPressed) -1 else 1); true }
                KeyEvent.KEYCODE_LEFT_BRACKET -> { goBack(); true }
                KeyEvent.KEYCODE_RIGHT_BRACKET -> { goForward(); true }
                KeyEvent.KEYCODE_BACKSLASH -> { if (overviewOpen) closeOverview(active) else openOverview(); true }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(e)
    }

    // ════════════════════════════════ 창 / 인셋 / 배치 ════════════════════════════════

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.setSystemBarsAppearance(
                if (pal.dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
            root.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                override fun onProgress(insets: WindowInsets, running: MutableList<WindowInsetsAnimation>): WindowInsets {
                    imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                    applyImeOffset()
                    return insets
                }
            })
        } else {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!pal.dark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = flags
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val sys = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                insetTop = sys.top
                navBottom = sys.bottom
                imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                insetTop = insets.systemWindowInsetTop
                navBottom = insets.stableInsetBottom
                imeBottom = max(0, insets.systemWindowInsetBottom - insets.stableInsetBottom)
            }
            applyInsets()
            insets
        }
        applyStatusColor()
    }

    @Suppress("DEPRECATION")
    private fun setLightStatusBar(light: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.setSystemBarsAppearance(
                if (light) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0,
                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        } else {
            val v = window.decorView
            v.systemUiVisibility = if (light) v.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                                   else v.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        }
    }

    /** 탭 막대 위치(하단 / 상단) 적용 */
    internal fun applyLayout() {
        val g = if (topBar) Gravity.TOP else Gravity.BOTTOM
        (barHolder.layoutParams as FrameLayout.LayoutParams).gravity = g
        (fullRow.layoutParams as FrameLayout.LayoutParams).gravity = g
        (findRow.layoutParams as FrameLayout.LayoutParams).gravity = g
        (miniBar.layoutParams as FrameLayout.LayoutParams).gravity = g or Gravity.CENTER_HORIZONTAL
        fullRow.pivotY = if (topBar) 0f else fullRow.height.toFloat()
        barHolder.requestLayout()
        applyInsets()
    }

    private fun applyInsets() {
        statusStrip.layoutParams.height = insetTop
        statusStrip.requestLayout()
        val kb = max(0, imeBottom - navBottom)
        val top = insetTop + if (topBar) barArea else 0
        val bottomPad = if (topBar || editing || finding) 0 else kb
        pages.setPadding(0, top, 0, bottomPad)
        readerView.setPadding(0, 0, 0, 0)
        (readerView.layoutParams as FrameLayout.LayoutParams).apply { topMargin = top; bottomMargin = bottomPad }
        readerView.requestLayout()
        val classicExtra = if (classic) dpi(58) else 0
        val overlayBottom = max(navBottom, imeBottom) + (if (topBar) dpi(16) else dpi(84)) + classicExtra
        startList.setPadding(0, top + dpi(8), 0, overlayBottom)
        suggestList.setPadding(0, top + dpi(8), 0, overlayBottom)
        errorView.setPadding(dpi(36), top, dpi(36), navBottom + dpi(80) + classicExtra)
        val bl = barHolder.layoutParams as FrameLayout.LayoutParams
        if (topBar) { bl.topMargin = insetTop + dpi(8); bl.bottomMargin = 0 } else { bl.topMargin = 0; bl.bottomMargin = navBottom + dpi(8) + toolShift }
        barHolder.requestLayout()
        (toolHolder.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBottom + dpi(8)
        toolHolder.requestLayout()
        (ptr.layoutParams as FrameLayout.LayoutParams).topMargin = top + dpi(10)
        ptr.requestLayout()
        (overviewBar.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBottom + dpi(8)
        overviewBar.requestLayout()
        overviewGrid.setPadding(0, insetTop + dpi(12), 0, navBottom + dpi(90))
        applyImeOffset()
    }

    /** 주소창 줄의 세로 이동: 키보드 위로 올리거나, 클래식 하단에서 축소되면 툴바 자리로 내려감 */
    private fun barTy(): Float {
        if (topBar) return 0f
        val kb = max(0, imeBottom - navBottom)
        if (minimized) return toolShift.toFloat()
        return -max(0, kb - toolShift).toFloat()
    }

    /** 클래식 툴바는 키보드·편집·찾기·축소·탭 개요 중에는 숨김 (Safari 와 동일) */
    private fun updateToolRow() {
        val kb = max(0, imeBottom - navBottom)
        setToolRowShown(classic && !overviewShowing && !editing && !finding && !minimized && kb <= dpi(80))
    }

    private fun setToolRowShown(show: Boolean) {
        if (show == toolShown) return
        toolShown = show
        if (show) {
            toolHolder.visibility = View.VISIBLE
            if (toolHolder.alpha >= 1f) { toolHolder.alpha = 0f; toolHolder.translationY = dp(40) }
            toolHolder.spring(SPRING_SNAPPY).alpha(1f).translationY(0f).start()
        } else {
            toolHolder.anim(200).alpha(0f).translationY(dp(40)).withEndAction { if (!toolShown) toolHolder.visibility = View.INVISIBLE }.start()
        }
    }

    private fun applyImeOffset() {
        val kb = max(0, imeBottom - navBottom)
        alertCard?.translationY = -kb / 2f
        updateToolRow()
        if (overviewOpen) return
        if (topBar) {
            barHolder.translationY = 0f
            barHolder.visibility = View.VISIBLE
            return
        }
        barHolder.translationY = barTy()
        // 웹페이지 입력창에 타이핑 중이면 바가 입력창을 가리지 않도록 숨김 (Safari 와 동일)
        val typingInPage = kb > dpi(80) && !editing && !finding && alertLayer == null
        barHolder.visibility = if (typingInPage) View.INVISIBLE else View.VISIBLE
    }

    private fun readerTheme() = settings.readerTheme.let { if (it < 0) (if (pal.dark) 3 else 0) else it }

    private fun applyStatusColor() {
        val t = active
        val color = when {
            overviewOpen -> pal.grouped
            t == null -> pal.bg
            editing && userTyped && edit.text.isNotEmpty() -> pal.bg
            editing || t.showStart -> pal.startBg
            t.errorCode != null -> pal.bg
            t.reader -> Color.parseColor(Reader.THEMES[readerTheme()].second)
            topBar -> pal.startBg
            else -> (if (settings.siteColor) t.themeColor else null) ?: Color.WHITE
        }
        val onStart = !overviewOpen && t != null && !(editing && userTyped && edit.text.isNotEmpty()) && (editing || t.showStart)
        val bgDark = startBgDark
        if (onStart && bgDark != null) {
            statusStrip.setBackgroundColor(Color.TRANSPARENT)
            setLightStatusBar(!bgDark)
        } else {
            statusStrip.setBackgroundColor(color)
            setLightStatusBar(Color.luminance(color) > 0.5f)
        }
        updateEdgeFade()
    }

    // ════════════════════════════════ UI 구성 ════════════════════════════════

    /** 유리 버튼: 누르면 iOS 26 처럼 커지면서 빛나고 손가락을 따라 늘어난다 */
    private fun glassButton(radius: Float, backdropView: View = content, grow: Float = 0.1f, onClick: () -> Unit) = GlassView(this).apply {
        cornerRadius = radius
        tint = pal.glass
        dark = pal.dark
        backdrop = backdropView
        elevation = dp(14)
        liquidPress = grow
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun glassCircle(icon: Int, backdropView: View = content, size: Int = 50, onClick: () -> Unit): GlassView =
        glassButton(dp(size / 2f), backdropView, 0.16f, onClick).apply {
            addView(ImageView(context).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(pal.label)
                scaleType = ImageView.ScaleType.CENTER
            }, flp(MATCH, MATCH))
        }

    private fun smallIcon(icon: Int, tint: Int = pal.label, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER
        background = ripple(pal.ripple, oval(Color.WHITE))
        setOnClickListener { onClick() }
        pressable(0.84f)
    }

    private fun icon(res: Int, tint: Int, size: Int) = ImageView(this).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(tint); scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = llp(size, size)
    }

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(pal.grouped); clipChildren = false }
        content = FrameLayout(this)
        root.addView(content, flp(MATCH, MATCH))

        pages = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        content.addView(pages, flp(MATCH, MATCH))

        readerView = WebView(this).apply {
            visibility = View.GONE
            settings.javaScriptEnabled = true
            setBackgroundColor(Color.TRANSPARENT)
            webViewClient = object : WebViewClient() {
                // 읽기 화면의 글꼴(Pretendard)을 앱 리소스에서 제공
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (request.url.host != "glass.fonts") return null
                    val res = when (request.url.lastPathSegment) {
                        "pretendard_regular.otf" -> R.font.pretendard_regular
                        "pretendard_semibold.otf" -> R.font.pretendard_semibold
                        else -> return null
                    }
                    return WebResourceResponse("font/otf", null, 200, "OK",
                        mapOf("Access-Control-Allow-Origin" to "*"), resources.openRawResource(res))
                }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val t = active ?: return true
                    exitReader(t)
                    navigate(request.url.toString())
                    return true
                }
            }
        }
        content.addView(readerView, flp(MATCH, MATCH))

        edgeFade = View(this).apply { visibility = View.GONE }
        content.addView(edgeFade, flp(MATCH, dpi(120), Gravity.BOTTOM))

        buildErrorView()
        content.addView(errorView, flp(MATCH, MATCH))

        startPage = ScrollView(this).apply { setBackgroundColor(pal.startBg); clipToPadding = false; isVerticalScrollBarEnabled = false; visibility = View.GONE }
        startList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        startPage.addView(startList, flp(MATCH, WRAP))
        applyStartBackground()
        content.addView(startPage, flp(MATCH, MATCH))

        suggestScroll = ScrollView(this).apply { setBackgroundColor(pal.bg); visibility = View.GONE; isVerticalScrollBarEnabled = false }
        suggestList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        suggestScroll.addView(suggestList, flp(MATCH, WRAP))
        content.addView(suggestScroll, flp(MATCH, MATCH))

        buildOverview()
        content.addView(overview, flp(MATCH, MATCH))

        statusStrip = View(this)
        content.addView(statusStrip, flp(MATCH, 0, Gravity.TOP))

        // 당겨서 새로고침 표시
        ptr = GlassView(this).apply { cornerRadius = dp(20); tint = pal.menuGlass; dark = pal.dark; backdrop = content; elevation = dp(10); alpha = 0f; visibility = View.GONE }
        ptrIcon = ImageView(this).apply { setImageResource(R.drawable.ic_reload); imageTintList = ColorStateList.valueOf(pal.label); scaleType = ImageView.ScaleType.CENTER }
        ptr.addView(ptrIcon, flp(MATCH, MATCH))
        root.addView(ptr, flp(dpi(40), dpi(40), Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        buildBar()
        root.addView(toolHolder, flp(MATCH, WRAP, Gravity.BOTTOM))
        root.addView(barHolder, flp(MATCH, WRAP, Gravity.BOTTOM))
        rebuildToolbar()
        setContentView(root)
    }

    private fun buildErrorView() {
        errorView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(pal.bg)
            visibility = View.GONE
            isClickable = true
        }
        errorIcon = ImageView(this).apply { setImageResource(R.drawable.ic_warning); imageTintList = ColorStateList.valueOf(pal.label2); scaleType = ImageView.ScaleType.FIT_CENTER }
        errorView.addView(errorIcon, llp(dpi(56), dpi(56)).apply { bottomMargin = dpi(14) })
        errorTitle = TextView(this).apply { sp(24f, bold = true); setTextColor(pal.label); gravity = Gravity.CENTER }
        errorView.addView(errorTitle)
        errorDescText = TextView(this).apply { sp(16f); setTextColor(pal.label2); gravity = Gravity.CENTER; setPadding(0, dpi(10), 0, 0); setLineSpacing(0f, 1.15f) }
        errorView.addView(errorDescText)
        errorButtons = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(0, dpi(26), 0, 0) }
        errorView.addView(errorButtons, llp(MATCH, WRAP))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildBar() {
        barHolder = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }

        // ─── 기본 바: [‹] [ 가가  도메인  ↻ ] [···] ───
        fullRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(12), 0, dpi(12), 0)
            clipChildren = false
            clipToPadding = false
            layoutTransition = LayoutTransition().apply {
                setDuration(260)
                setInterpolator(LayoutTransition.CHANGE_APPEARING, SMOOTH)
                setInterpolator(LayoutTransition.CHANGE_DISAPPEARING, SMOOTH)
            }
        }
        capsule = GlassView(this).apply {
            cornerRadius = dp(25); tint = pal.glass; dark = pal.dark; backdrop = content; elevation = dp(14); liquidPress = 0.025f
        }
        normalBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(4), 0, dpi(4), 0) }
        pageMenuBtn = smallIcon(R.drawable.ic_textformat) { showPageMenu() }
        val domainBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        domainIcon = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; imageTintList = ColorStateList.valueOf(pal.label2) }
        domainText = TextView(this).apply {
            sp(16f, medium = true); setTextColor(pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        domainBox.addView(domainIcon, llp(dpi(15), dpi(15)).apply { marginEnd = dpi(6) })
        domainBox.addView(domainText, llp(WRAP, WRAP))
        reloadBtn = smallIcon(R.drawable.ic_reload) { reloadOrStop() }
        normalBox.addView(pageMenuBtn, llp(dpi(42), dpi(42)))
        normalBox.addView(domainBox, llp(0, MATCH, 1f))
        normalBox.addView(reloadBtn, llp(dpi(42), dpi(42)))

        // 주소창 제스처: 탭 = 입력, 좌우 = 탭 전환, 바깥쪽 = 모든 탭, 길게 = 복사/붙여넣기
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { startEditing(); return true }
            override fun onLongPress(e: MotionEvent) { haptic(); showAddressMenu() }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) > abs(vy) * 1.2f && abs(vx) > dp(350)) { swipeTab(if (vx < 0) 1 else -1); return true }
                val outward = if (topBar) vy > dp(500) else vy < -dp(500)
                if (outward && abs(vy) > abs(vx)) { openOverview(); return true }
                return false
            }
        })
        normalBoxGesture = gd
        normalBox.setOnTouchListener { _, e -> if (!tabDrag(e)) gd.onTouchEvent(e); true }

        editBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), 0, dpi(8), 0); visibility = View.GONE
        }
        editBox.addView(icon(R.drawable.ic_search, pal.label2, dpi(17)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(8) })
        clearBtn = FrameLayout(this).apply {
            addView(View(context).apply { background = oval(pal.label3) }, flp(dpi(18), dpi(18), Gravity.CENTER))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_close); imageTintList = ColorStateList.valueOf(if (pal.dark) Color.BLACK else Color.WHITE)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, flp(dpi(10), dpi(10), Gravity.CENTER))
            visibility = View.GONE
        }
        edit = EditText(this).apply {
            background = null
            setSingleLine()
            textSize = 16f
            setTextColor(pal.label)
            setHintTextColor(pal.label2)
            hint = PLACEHOLDER
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                (if (isPrivate) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(0, 0, 0, 0)
            isFocusableInTouchMode = false
            highlightColor = (pal.blue and 0x00FFFFFF) or 0x55000000
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { navigate(text.toString()); true } else false
            }
            setOnFocusChangeListener { _, has -> if (!has && editing) stopEditing() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    clearBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                    if (suppressWatcher) return
                    userTyped = true
                    onQueryChanged(s?.toString().orEmpty())
                }
            })
        }
        clearBtn.setOnClickListener { edit.setText(""); edit.requestFocus() }
        editBox.addView(edit, llp(0, MATCH, 1f))
        editBox.addView(clearBtn, llp(dpi(36), dpi(36)))

        progress = View(this).apply {
            background = roundRect(pal.blue, dp(2))
            pivotX = 0f; scaleX = 0f; alpha = 0f
        }
        capsule.addView(normalBox, flp(MATCH, MATCH))
        capsule.addView(editBox, flp(MATCH, MATCH))
        capsule.addView(progress, flp(MATCH, dpi(2.5f), Gravity.BOTTOM).apply { leftMargin = dpi(18); rightMargin = dpi(18); bottomMargin = dpi(1) })

        cancelBtn = glassCircle(R.drawable.ic_close) { stopEditing() }.apply { visibility = View.GONE }

        // 버튼 구성은 rebuildToolbar() 가 설정에 따라 채움
        fullRow.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width / 2f; v.pivotY = if (topBar) 0f else v.height.toFloat() }
        barHolder.addView(fullRow, flp(MATCH, dpi(50), Gravity.BOTTOM))

        // ─── 스크롤 시 축소된 주소 알약 ───
        miniBar = glassButton(dp(17), grow = 0.08f) { setMinimized(false) }.apply { visibility = View.GONE; elevation = dp(12) }
        miniText = TextView(this).apply { sp(13f, medium = true); setTextColor(pal.label); maxLines = 1; gravity = Gravity.CENTER; setPadding(dpi(18), 0, dpi(18), 0) }
        miniBar.addView(miniText, flp(WRAP, MATCH, Gravity.CENTER))
        barHolder.addView(miniBar, flp(WRAP, dpi(34), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        // ─── 페이지에서 찾기 (키보드 바로 위) ───
        findRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(12), 0, dpi(12), 0); visibility = View.GONE; clipChildren = false; clipToPadding = false
        }
        val findCapsule = GlassView(this).apply { cornerRadius = dp(25); tint = pal.glass; dark = pal.dark; backdrop = content; elevation = dp(8) }
        val findInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(16), 0, dpi(4), 0) }
        findInner.addView(icon(R.drawable.ic_search, pal.label2, dpi(17)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(8) })
        findCount = TextView(this).apply { sp(13f); setTextColor(pal.label2); setPadding(dpi(4), 0, dpi(2), 0) }
        findInput = EditText(this).apply {
            background = null; setSingleLine(); textSize = 16f; setTextColor(pal.label); setHintTextColor(pal.label2)
            hint = "페이지에서 찾기"; setPadding(0, 0, 0, 0)
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString().orEmpty()
                    if (q.isEmpty()) { findTarget()?.clearMatches(); findCount.text = "" } else findTarget()?.findAllAsync(q)
                }
            })
            setOnEditorActionListener { _, _, _ -> findTarget()?.findNext(true); true }
        }
        findInner.addView(findInput, llp(0, MATCH, 1f))
        findInner.addView(findCount)
        findInner.addView(smallIcon(R.drawable.ic_up) { findTarget()?.findNext(false) }, llp(dpi(40), dpi(40)))
        findInner.addView(smallIcon(R.drawable.ic_down) { findTarget()?.findNext(true) }, llp(dpi(40), dpi(40)))
        findCapsule.addView(findInner, flp(MATCH, MATCH))
        val findDone = glassButton(dp(25), grow = 0.08f) { closeFind() }.apply {
            addView(TextView(context).apply { text = "완료"; sp(16f, bold = true); setTextColor(pal.blue); gravity = Gravity.CENTER; setPadding(dpi(20), 0, dpi(20), 0) }, flp(WRAP, MATCH))
        }
        findRow.addView(findCapsule, llp(0, dpi(50), 1f))
        findRow.addView(findDone, llp(WRAP, dpi(50)).apply { marginStart = dpi(8) })
        barHolder.addView(findRow, flp(MATCH, dpi(50), Gravity.BOTTOM))

        // ─── 클래식 툴바 (주소창과 분리된 아이콘 줄, 항상 화면 아래) ───
        toolHolder = FrameLayout(this).apply { clipChildren = false; clipToPadding = false; setPadding(dpi(12), 0, dpi(12), 0); visibility = View.GONE }
        toolBar = GlassView(this).apply { cornerRadius = dp(25); tint = pal.glass; dark = pal.dark; backdrop = content; elevation = dp(14) }
        toolInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(6), 0, dpi(6), 0) }
        toolBar.addView(toolInner, flp(MATCH, MATCH))
        toolHolder.addView(toolBar, flp(MATCH, dpi(50)))
    }

    // ════════════════════════════════ 툴바 구성 ════════════════════════════════

    private class Tool(val id: String, val label: String, val icon: Int)

    private val toolCatalog = listOf(
        Tool("back", "뒤로", R.drawable.ic_back),
        Tool("forward", "앞으로", R.drawable.ic_forward),
        Tool("share", "공유", R.drawable.ic_share),
        Tool("bookmarks", "즐겨찾기 목록", R.drawable.ic_book),
        Tool("tabs", "탭", R.drawable.ic_tabs),
        Tool("newtab", "새로운 탭", R.drawable.ic_plus),
        Tool("reload", "새로고침", R.drawable.ic_reload),
        Tool("reader", "읽기 도구", R.drawable.ic_reader),
        Tool("find", "페이지에서 찾기", R.drawable.ic_search),
        Tool("favorite", "즐겨찾기에 추가", R.drawable.ic_star),
        Tool("reading", "읽기 목록", R.drawable.ic_glasses),
        Tool("history", "방문 기록", R.drawable.ic_clock),
        Tool("downloads", "다운로드", R.drawable.ic_download),
        Tool("private", "개인 정보 보호", R.drawable.ic_hand),
        Tool("translate", "번역", R.drawable.ic_translate),
        Tool("listen", "페이지 듣기", R.drawable.ic_speaker),
        Tool("desktop", "데스크탑 사이트", R.drawable.ic_desktop),
        Tool("settings", "설정", R.drawable.ic_gear),
        Tool(Settings.MORE, "더 보기", R.drawable.ic_ellipsis),
        Tool(Settings.ADDRESS, "주소창", R.drawable.ic_search),
    )

    private fun toolOf(id: String) = toolCatalog.first { it.id == id }

    /** 설정의 툴바 구성대로 주소창 줄과 클래식 툴바를 다시 만든다 */
    internal fun rebuildToolbar() {
        toolIcons.clear()
        backView = null
        val lt = fullRow.layoutTransition
        fullRow.layoutTransition = null
        fullRow.removeAllViews()
        toolInner.removeAllViews()
        if (classic) {
            fullRow.addView(capsule, llp(0, dpi(50), 1f))
            settings.classicItems.forEach { id -> toolInner.addView(toolIconButton(id), llp(0, dpi(44), 1f)) }
        } else {
            val items = settings.compactItems
            val n = items.count { it != Settings.ADDRESS }
            val size = when { n <= 2 -> 50; n == 3 -> 46; else -> 44 }
            val gap = if (n <= 2) 8 else 6
            items.forEachIndexed { i, id ->
                val lp = if (id == Settings.ADDRESS) llp(0, dpi(50), 1f) else llp(dpi(size), dpi(size))
                if (i > 0) lp.marginStart = dpi(gap)
                fullRow.addView(if (id == Settings.ADDRESS) capsule else toolCircle(id, size), lp)
            }
        }
        fullRow.addView(cancelBtn, llp(dpi(50), dpi(50)).apply { marginStart = dpi(8) })
        if (editing) setRowButtons(false)
        fullRow.layoutTransition = lt
        toolShown = false
        toolHolder.visibility = View.GONE
        if (::statusStrip.isInitialized) { setBarTone(barDark, animate = false); applyLayout() }
    }

    private fun registerTool(id: String, v: View, img: ImageView) {
        toolIcons.getOrPut(id) { mutableListOf() }.add(img)
        when (id) {
            Settings.MORE -> moreBtn = v
            "back" -> { backView = v; v.setOnLongClickListener { showBackHistory(); true } }
            "forward" -> v.setOnLongClickListener { showForwardHistory(); true }
            "tabs" -> v.setOnLongClickListener { haptic(); showTabsButtonMenu(v); true }
        }
        v.contentDescription = toolOf(id).label
    }

    private fun toolCircle(id: String, size: Int): GlassView {
        lateinit var v: GlassView
        v = glassCircle(toolOf(id).icon, size = size) { runTool(id, v) }
        registerTool(id, v, v.getChildAt(0) as ImageView)
        return v
    }

    private fun toolIconButton(id: String): View {
        lateinit var v: ImageView
        v = smallIcon(toolOf(id).icon) { runTool(id, v) }
        registerTool(id, v, v)
        return v
    }

    private fun runTool(id: String, anchor: View) {
        val t = active ?: return
        val page = !t.showStart && t.url.isNotEmpty() && t.errorCode == null
        when (id) {
            "back" -> goBack()
            "forward" -> goForward()
            "share" -> if (page) share(t.url)
            "bookmarks" -> openLibrary(0)
            "tabs" -> openOverview()
            "newtab" -> newTab(focus = true)
            "reload" -> if (!t.showStart) reloadOrStop()
            "reader" -> when {
                t.reader -> exitReader(t)
                t.readerAvailable -> enterReader(t)
                else -> toast("이 페이지는 읽기 도구를 지원하지 않습니다")
            }
            "find" -> if (page) openFind()
            "favorite" -> if (page) { toggleFavorite(t); syncUi() }
            "reading" -> openLibrary(1)
            "history" -> openLibrary(2)
            "downloads" -> openDownloads()
            "private" -> if (isPrivate) openNormal() else openPrivate()
            "translate" -> if (page) translate(t)
            "listen" -> if (page || t.reader) listen(t)
            "desktop" -> if (page) toggleDesktop(t)
            "settings" -> openSettings()
            Settings.MORE -> showMoreMenu()
        }
        haptic()
        anchor.isPressed = false
    }

    /** 편집 중에는 주소창 옆 버튼을 숨기고 취소 버튼만 */
    private fun setRowButtons(visible: Boolean) {
        for (i in 0 until fullRow.childCount) {
            val c = fullRow.getChildAt(i)
            if (c !== capsule && c !== cancelBtn) c.visibility = if (visible) View.VISIBLE else View.GONE
        }
    }

    private fun syncTools(t: Tab) {
        val page = !t.showStart && t.url.isNotEmpty() && t.errorCode == null
        fun each(id: String, f: (ImageView) -> Unit) = toolIcons[id]?.forEach(f)
        each("back") { it.alpha = if (canBack(t) || t.reader) 1f else 0.3f }
        each("forward") { it.alpha = if (canForward(t)) 1f else 0.3f }
        each("reload") {
            it.alpha = if (t.showStart) 0.3f else 1f
            it.setImageResource(if (t.loading) R.drawable.ic_close else R.drawable.ic_reload)
        }
        each("reader") {
            it.alpha = if (t.readerAvailable || t.reader) 1f else 0.3f
            it.imageTintList = ColorStateList.valueOf(if (t.reader) barBlue else barLabel)
        }
        each("favorite") {
            val fav = page && store.isFavorite(t.url)
            it.alpha = if (page) 1f else 0.3f
            it.setImageResource(if (fav) R.drawable.ic_star_fill else R.drawable.ic_star)
            it.imageTintList = ColorStateList.valueOf(if (fav) barBlue else barLabel)
        }
        listOf("share", "find", "translate", "desktop").forEach { id -> each(id) { it.alpha = if (page) 1f else 0.3f } }
        each("listen") { it.alpha = if (page || t.reader) 1f else 0.3f; it.imageTintList = ColorStateList.valueOf(if (speaking) barBlue else barLabel) }
        each("desktop") { it.setImageResource(if (t.desktop) R.drawable.ic_phone else R.drawable.ic_desktop) }
    }

    private fun showForwardHistory() {
        val t = active ?: return
        val list = t.webView.copyBackForwardList()
        val cur = list.currentIndex
        val items = (cur + 1..min(list.size - 1, cur + 12)).map { i ->
            val h = list.getItemAtIndex(i)
            item(h.title?.ifBlank { null } ?: hostOf(h.url), 0) { t.webView.goBackOrForward(i - cur) }
        }
        if (items.isEmpty()) return
        haptic()
        showMenu(toolIcons["forward"]?.firstOrNull()?.let { if (it.parent is GlassView) it.parent as View else it } ?: capsule, listOf(items))
    }

    private fun showTabsButtonMenu(anchor: View) {
        val t = active ?: return
        showMenu(anchor, listOf(
            listOf(
                item("새로운 탭", R.drawable.ic_plus) { newTab(focus = true) },
                if (isPrivate) item("일반 탭으로 돌아가기", R.drawable.ic_tabs) { openNormal() }
                else item("새로운 개인 정보 보호 탭", R.drawable.ic_hand) { openPrivate() },
            ),
            listOf(item("이 탭 닫기", R.drawable.ic_close, destructive = true) { closeTab(t) }),
        ))
    }

    private fun findTarget(): WebView? = active?.let { if (it.reader) readerView else it.webView }

    private fun searchField(hintText: String, onChange: (String) -> Unit): Pair<LinearLayout, EditText> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = roundRect(pal.fill, dp(22)); setPadding(dpi(14), 0, dpi(12), 0)
        }
        box.addView(icon(R.drawable.ic_search, pal.label2, dpi(16)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(8) })
        val e = EditText(this).apply {
            background = null; setSingleLine(); textSize = 16f; setTextColor(pal.label); setHintTextColor(pal.label2)
            hint = hintText; setPadding(0, 0, 0, 0)
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { v, _, _ -> imm.hideSoftInputFromWindow(v.windowToken, 0); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { onChange(s?.toString().orEmpty().trim()) }
            })
        }
        box.addView(e, llp(0, MATCH, 1f))
        return box to e
    }

    private fun buildOverview() {
        overview = FrameLayout(this).apply { setBackgroundColor(pal.grouped); visibility = View.GONE; isClickable = true }
        overviewScroll = ScrollView(this).apply { clipToPadding = false; isVerticalScrollBarEnabled = false }
        overviewGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val (searchBox, searchEdit) = searchField("탭 검색") { buildGrid() }
        overviewSearch = searchEdit
        overviewGrid.addView(searchBox, llp(MATCH, dpi(38)).apply { leftMargin = dpi(18); rightMargin = dpi(18); bottomMargin = dpi(16) })
        overviewCards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        overviewGrid.addView(overviewCards, llp(MATCH, WRAP))
        overviewScroll.addView(overviewGrid, flp(MATCH, WRAP))
        overview.addView(overviewScroll, flp(MATCH, MATCH))

        // 개요의 유리 버튼은 카드 스크롤 영역을 배경으로 굴절 (자기 자신을 포함하지 않음)
        overviewBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(12), 0, dpi(12), 0); clipChildren = false; clipToPadding = false }
        overviewPlus = glassCircle(R.drawable.ic_plus, overviewScroll) { newTabFromOverview() }
        overviewPlus.setOnLongClickListener { haptic(); showRecentlyClosed(overviewPlus); true }
        overviewTitle = TextView(this).apply { sp(16f, bold = true); setTextColor(pal.label); gravity = Gravity.CENTER; setPadding(dpi(18), 0, dpi(6), 0); maxLines = 1 }
        val titleBtn = glassButton(dp(25), overviewScroll) { showOverviewMenu() }
        val titleInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dpi(16), 0) }
        titleInner.addView(overviewTitle, llp(WRAP, MATCH))
        titleInner.addView(icon(R.drawable.ic_down, pal.label2, dpi(14)))
        titleBtn.addView(titleInner, flp(WRAP, MATCH))
        val done = glassButton(dp(25), overviewScroll) { closeOverview(active) }.apply {
            addView(TextView(context).apply { text = "완료"; sp(16f, bold = true); setTextColor(pal.blue); gravity = Gravity.CENTER; setPadding(dpi(20), 0, dpi(20), 0) }, flp(WRAP, MATCH))
        }
        overviewBar.addView(overviewPlus, llp(dpi(50), dpi(50)))
        overviewBar.addView(View(this), llp(0, 1, 1f))
        overviewBar.addView(titleBtn, llp(WRAP, dpi(50)))
        overviewBar.addView(View(this), llp(0, 1, 1f))
        overviewBar.addView(done, llp(WRAP, dpi(50)))
        overview.addView(overviewBar, flp(MATCH, dpi(50), Gravity.BOTTOM))
    }

    // ════════════════════════════════ 탭 ════════════════════════════════

    internal fun newTab(url: String? = null, activate: Boolean = true, focus: Boolean = false,
                        index: Int = tabs.size, lazy: Boolean = false, popup: Boolean = false, group: String = currentGroup): Tab {
        val t = Tab(WebView(this))
        t.group = group
        configureWebView(t)
        tabs.add(index.coerceIn(0, tabs.size), t)
        t.webView.visibility = View.GONE
        pages.addView(t.webView, flp(MATCH, MATCH))
        when {
            url != null -> {
                t.url = url; t.showStart = false; t.hasStart = false; t.title = hostOf(url)
                if (!lazy) { applySiteSettings(t, url); t.webView.loadUrl(url); t.loaded = true }
            }
            popup -> { t.showStart = false; t.hasStart = false; t.loaded = true }
            else -> t.loaded = true
        }
        if (activate) activate(t) else syncUi()
        if (focus) root.post { startEditing() }
        return t
    }

    /** dir: 0 = 즉시, ±1 = 좌우로 미끄러지며 전환 (주소창 스와이프) */
    private fun activate(t: Tab, dir: Int = 0) {
        val prev = active
        t.lastViewed = System.currentTimeMillis()
        if (t.group != currentGroup) currentGroup = t.group
        if (prev === t) { syncUi(); updateOverlays(); return }
        active = t
        if (!t.loaded && t.url.isNotEmpty()) { applySiteSettings(t, t.url); t.webView.loadUrl(t.url); t.loaded = true }
        val wv = t.webView
        wv.visibility = if (t.showStart) View.INVISIBLE else View.VISIBLE
        wv.bringToFront()
        val w = pages.width.toFloat()
        if (dir != 0 && prev != null && w > 0 && !t.showStart && !prev.showStart) {
            wv.translationX = dir * w
            wv.spring(SPRING_SMOOTH).translationX(0f).start()
            prev.webView.anim(420).translationX(-dir * w * 0.3f).withEndAction {
                if (active !== prev) prev.webView.visibility = View.GONE
                prev.webView.translationX = 0f
            }.start()
        } else {
            wv.translationX = 0f
            if (dir != 0) { content.alpha = 0.4f; content.anim(260).alpha(1f).start() }
            prev?.webView?.visibility = View.GONE
        }
        if (finding) closeFind()
        setMinimized(false)
        syncUi()
        updateOverlays()
        scheduleTone(250)
    }

    private fun closeTab(t: Tab) {
        val list = groupTabs()
        val i = list.indexOf(t)
        if (!tabs.contains(t)) return
        if (!t.showStart && t.url.isNotEmpty()) closedTabs.add(Store.Site(t.title.ifBlank { hostOf(t.url) }, t.url))
        if (closedTabs.size > 20) closedTabs.removeAt(0)
        t.ssl?.cancel()
        tabs.remove(t)
        if (t === active) {
            active = null
            val rest = list.filter { it !== t }
            val next = rest.getOrNull(i) ?: rest.getOrNull(i - 1)
            if (next != null) activate(next) else newTab()
        }
        pages.removeView(t.webView)
        t.webView.destroy()
        syncUi()
    }

    private fun reopenClosed() {
        if (closedTabs.isEmpty()) return
        val s = closedTabs.removeAt(closedTabs.lastIndex)
        newTab(s.url)
    }

    // ── 주소창을 좌우로 끌어 탭 전환: 페이지가 손가락을 그대로 따라온다 ──
    private var normalBoxGesture: GestureDetector? = null
    private var dragX = 0f
    private var dragY = 0f
    private var dragging = false
    private var dragNext: Tab? = null
    private var dragDir = 0
    private var velocity: VelocityTracker? = null

    /** true 를 돌려주면 이 터치는 탭 끌기가 처리함 (제스처 감지기로 보내지 않음) */
    private fun tabDrag(e: MotionEvent): Boolean {
        val cur = active ?: return false
        val w = pages.width.toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragX = e.rawX; dragY = e.rawY; dragging = false; dragNext = null; dragDir = 0
                velocity?.recycle(); velocity = VelocityTracker.obtain().also { it.addMovement(e) }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                velocity?.addMovement(e)
                val dx = e.rawX - dragX
                val dy = e.rawY - dragY
                if (!dragging) {
                    if (abs(dx) < dp(10) || abs(dx) < abs(dy) * 1.3f || w <= 0f) return false
                    val dir = if (dx < 0) 1 else -1
                    val list = groupTabs()
                    val next = list.getOrNull(list.indexOf(cur) + dir)
                    // 양쪽 모두 웹페이지일 때만 손가락 추적 (시작 페이지·새 탭은 기존 플릭 동작)
                    if (next == null || next.showStart || cur.showStart || cur.reader) return false
                    dragging = true; dragNext = next; dragDir = dir
                    if (!next.loaded && next.url.isNotEmpty()) { applySiteSettings(next, next.url); next.webView.loadUrl(next.url); next.loaded = true }
                    next.webView.visibility = View.VISIBLE
                    next.webView.bringToFront()
                    // 제스처 감지기의 길게 누르기/탭 취소
                    val c = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }
                    normalBoxGesture?.onTouchEvent(c); c.recycle()
                    haptic()
                }
                val next = dragNext ?: return true
                val d = if ((dragDir > 0 && dx > 0) || (dragDir < 0 && dx < 0)) dx * 0.2f else dx
                cur.webView.translationX = d * 0.3f   // Safari: 현재 페이지는 덜 움직이고
                next.webView.translationX = d + dragDir * w   // 다음 페이지가 덮으며 들어옴
                normalBox.translationX = d * 0.35f
                normalBox.alpha = 1f - (abs(d) / w).coerceIn(0f, 0.6f)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!dragging) { velocity?.recycle(); velocity = null; return false }
                dragging = false
                val next = dragNext!!
                val dx = e.rawX - dragX
                val vx = velocity?.let { it.computeCurrentVelocity(1000); it.xVelocity } ?: 0f
                velocity?.recycle(); velocity = null
                val commit = e.actionMasked == MotionEvent.ACTION_UP &&
                    (abs(dx) > w * 0.33f || abs(vx) > dp(600)) && (dx < 0) == (dragDir > 0) && (vx == 0f || (vx < 0) == (dragDir > 0))
                if (commit) {
                    cur.webView.spring(SPRING_SMOOTH).translationX(-dragDir * w * 0.3f).start()
                    normalBox.anim(120).alpha(0f).translationX(-dragDir * dp(40)).withEndAction {
                        normalBox.translationX = dragDir * dp(40)
                        normalBox.spring(SPRING_SNAPPY).alpha(1f).translationX(0f).start()
                    }.start()
                    next.webView.spring(SPRING_SMOOTH).translationX(0f).withEndAction {
                        cur.webView.translationX = 0f
                        activate(next)
                    }.start()
                } else {
                    cur.webView.spring(SPRING_SNAPPY).translationX(0f).start()
                    normalBox.spring(SPRING_SNAPPY).translationX(0f).alpha(1f).start()
                    next.webView.spring(SPRING_SNAPPY).translationX(dragDir * w).withEndAction {
                        if (active !== next) { next.webView.visibility = View.GONE; next.webView.translationX = 0f }
                        cur.webView.bringToFront()
                    }.start()
                }
                return true
            }
        }
        return dragging
    }

    private fun swipeTab(dir: Int) {
        val list = groupTabs()
        val j = list.indexOf(active) + dir
        haptic()
        when {
            j in list.indices -> activate(list[j], dir)
            dir > 0 -> { val t = newTab(activate = false); activate(t, dir) }   // 마지막 탭에서 왼쪽 → 새 탭
            else -> fullRow.anim(120).translationX(dp(16)).withEndAction { fullRow.spring(SPRING_BOUNCY).translationX(0f).start() }.start()
        }
    }

    private fun saveTabs() {
        if (isPrivate) return
        val arr = JSONArray()
        tabs.forEach { arr.put(JSONObject().put("u", if (it.showStart) "" else it.url).put("g", it.group).put("v", it.lastViewed).put("t", it.title)) }
        val gs = JSONArray(); groups.forEach { gs.put(it) }
        getSharedPreferences("glass", MODE_PRIVATE).edit()
            .putString("tabs", arr.toString()).putInt("active", tabs.indexOf(active))
            .putString("groups", gs.toString()).putString("group", currentGroup).apply()
    }

    private fun restoreTabs() {
        val p = getSharedPreferences("glass", MODE_PRIVATE)
        runCatching { JSONArray(p.getString("groups", "[]")) }.getOrNull()?.let { a -> for (i in 0 until a.length()) groups += a.getString(i) }
        currentGroup = p.getString("group", "")!!.takeIf { it in groups } ?: ""
        val raw = p.getString("tabs", null) ?: return
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val activeIdx = p.getInt("active", 0)
        val days = settings.autoCloseDays
        val cutoff = if (days > 0) System.currentTimeMillis() - days * 86_400_000L else 0L
        var restoredActive: Tab? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            val u = o?.optString("u") ?: arr.optString(i)
            val g = o?.optString("g").orEmpty().takeIf { it in groups } ?: ""
            val v = o?.optLong("v") ?: System.currentTimeMillis()
            if (i != activeIdx && v < cutoff) continue   // 탭 자동 닫기
            val t = newTab(if (u.isEmpty()) null else u, activate = false, lazy = true, group = g)
            t.lastViewed = v
            o?.optString("t")?.takeIf { it.isNotBlank() }?.let { t.title = it }
            if (i == activeIdx) restoredActive = t
        }
        (restoredActive ?: groupTabs().firstOrNull() ?: tabs.firstOrNull())?.let { activate(it) }
    }

    private fun canBack(t: Tab) = t.webView.canGoBack() || (t.hasStart && !t.showStart)
    private fun canForward(t: Tab) = (!t.showStart && t.webView.canGoForward()) || (t.showStart && t.url.isNotEmpty())

    private fun goBack() {
        val t = active ?: return
        if (t.reader) { exitReader(t); return }
        when {
            t.showStart -> {}
            t.ssl != null -> { t.ssl?.cancel(); t.ssl = null; t.errorCode = null; if (t.webView.canGoBack()) t.webView.goBack() else if (t.hasStart) t.showStart = true; syncUi(); updateOverlays() }
            t.webView.canGoBack() -> t.webView.goBack()
            t.hasStart -> { t.showStart = true; t.errorCode = null; syncUi(); updateOverlays() }
        }
    }

    private fun goForward() {
        val t = active ?: return
        if (t.showStart && t.url.isNotEmpty()) { t.showStart = false; syncUi(); updateOverlays() }
        else if (t.webView.canGoForward()) t.webView.goForward()
    }

    private fun reloadOrStop() {
        val t = active ?: return
        if (t.loading) t.webView.stopLoading() else { t.errorCode = null; t.webView.reload() }
    }

    // ════════════════════════════════ WebView ════════════════════════════════

    /** 웹 사이트별 설정(페이지 확대/축소, 데스크탑 요청) 을 로드 전에 적용 */
    private fun applySiteSettings(t: Tab, url: String): Boolean {
        val host = hostOf(url)
        val z = settings.zoom(host)
        if (z != t.textZoom) { t.textZoom = z; t.webView.settings.textZoom = z }
        val d = settings.desktop(host)
        if (d != t.desktop) {
            t.desktop = d
            t.webView.settings.userAgentString = if (d) desktopUA else mobileUA
            return true
        }
        return false
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun configureWebView(t: Tab) {
        val wv = t.webView
        wv.setBackgroundColor(Color.WHITE)
        with(wv.settings) {
            javaScriptEnabled = settings.javascript
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = !settings.blockPopups
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            setGeolocationEnabled(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (mobileUA.isNotEmpty()) userAgentString = mobileUA
            textZoom = settings.defaultZoom
            if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = settings.safeBrowsing
            if (isPrivate) { cacheMode = WebSettings.LOAD_NO_CACHE }
        }
        t.textZoom = settings.defaultZoom
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(wv, !settings.preventTracking) }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme in listOf("http", "https", "about", "data", "javascript", "blob")) {
                    if (request.isForMainFrame && applySiteSettings(t, uri.toString())) { view.loadUrl(uri.toString()); return true }
                    return false
                }
                openExternal(uri, view)
                return true
            }
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val host = request.url.host ?: return null
                if (request.isForMainFrame) { t.pageHost = host; t.blocked.set(0); return null }
                if (blockTrackers && Blocker.blocks(host, t.pageHost)) {
                    t.blocked.incrementAndGet()
                    blockedSession.incrementAndGet()
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                return null
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (t.url != url) { t.reader = false; t.readerJson = null; t.readerAvailable = false }
                t.url = url; t.loading = true; t.errorCode = null; t.themeColor = null
                if (favicon != null) t.favicon = favicon
                if (t === active) { syncUi(); updateOverlays() }
            }
            override fun onPageFinished(view: WebView, url: String) {
                t.loading = false
                if (t.errorCode == null) {
                    if (!isPrivate) store.addVisit(view.title.orEmpty(), url)
                    view.evaluateJavascript(THEME_JS) { r -> t.themeColor = parseCssColor(r); if (t === active) applyStatusColor() }
                    checkReader(t)
                }
                if (t === active) { syncUi(); endRefresh(); scheduleTone(350) }
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                t.url = url
                if (t === active) syncUi()
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                t.errorCode = error.errorCode
                t.errorDesc = error.description?.toString().orEmpty()
                t.url = request.url.toString()
                t.title = "페이지를 열 수 없음"
                if (t === active) { syncUi(); updateOverlays(); endRefresh() }
            }
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                // Safari 처럼 경고 화면을 보여주고 사용자가 "이 웹 사이트 방문" 을 고른 경우에만 진행
                t.ssl?.cancel()
                t.ssl = handler
                t.sslDetail = when (error.primaryError) {
                    SslError.SSL_EXPIRED -> "인증서가 만료되었습니다."
                    SslError.SSL_IDMISMATCH -> "인증서가 다른 웹 사이트용입니다."
                    SslError.SSL_UNTRUSTED -> "인증서를 발급한 기관을 신뢰할 수 없습니다."
                    SslError.SSL_NOTYETVALID -> "인증서가 아직 유효하지 않습니다."
                    SslError.SSL_DATE_INVALID -> "인증서 날짜가 유효하지 않습니다."
                    else -> "인증서가 유효하지 않습니다."
                }
                t.url = error.url
                t.loading = false
                t.errorCode = SSL_ERROR
                if (t === active) { syncUi(); updateOverlays() }
            }
            override fun onReceivedHttpAuthRequest(view: WebView, handler: HttpAuthHandler, host: String, realm: String?) {
                showAlert("로그인", "$host 웹 사이트에 로그인하려면 사용자 이름과 암호를 입력하십시오.",
                    listOf(ABtn("취소") { handler.cancel() }, ABtn("로그인", 1) { f -> handler.proceed(f[0], f[1]) }),
                    fields = listOf(Triple("사용자 이름", "", false), Triple("암호", "", true)),
                    onCancel = { handler.cancel() })
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                t.progress = newProgress
                if (t === active) updateProgress()
            }
            override fun onReceivedTitle(view: WebView, title: String?) {
                t.title = title.orEmpty()
                if (!isPrivate) store.updateTitle(view.url.orEmpty(), t.title)
            }
            override fun onReceivedIcon(view: WebView, icon: Bitmap?) { t.favicon = icon }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (settings.blockPopups && !isUserGesture) return false   // 사용자 동작 없는 팝업 차단
                val nt = newTab(index = tabs.indexOf(t) + 1, popup = true, group = t.group)
                (resultMsg.obj as WebView.WebViewTransport).webView = nt.webView
                resultMsg.sendToTarget()
                return true
            }
            override fun onCloseWindow(window: WebView) { tabs.find { it.webView === window }?.let { closeTab(it) } }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) { showCustomView(view, callback) }
            override fun onHideCustomView() { hideCustomView() }
            override fun onShowFileChooser(webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try {
                    @Suppress("DEPRECATION") startActivityForResult(params.createIntent(), REQ_FILE); true
                } catch (_: Exception) { fileCallback = null; false }
            }
            // ── 자바스크립트 대화상자를 iOS 알림 형태로 ──
            override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
                showAlert(hostOf(url), message, listOf(ABtn("닫기", 1) { result.confirm() }), onCancel = { result.cancel() })
                return true
            }
            override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
                showAlert(hostOf(url), message, listOf(ABtn("취소") { result.cancel() }, ABtn("확인", 1) { result.confirm() }), onCancel = { result.cancel() })
                return true
            }
            override fun onJsPrompt(view: WebView, url: String, message: String, defaultValue: String?, result: JsPromptResult): Boolean {
                showAlert(hostOf(url), message, listOf(ABtn("취소") { result.cancel() }, ABtn("확인", 1) { f -> result.confirm(f[0]) }),
                    fields = listOf(Triple("", defaultValue.orEmpty(), false)), onCancel = { result.cancel() })
                return true
            }
            override fun onJsBeforeUnload(view: WebView, url: String, message: String?, result: JsResult): Boolean {
                showAlert("이 페이지를 떠나시겠습니까?", "입력한 정보가 저장되지 않을 수 있습니다.",
                    listOf(ABtn("머무르기") { result.cancel() }, ABtn("떠나기", 2) { result.confirm() }), onCancel = { result.cancel() })
                return true
            }
            // ── 카메라 · 마이크 · 위치 ──
            override fun onPermissionRequest(request: PermissionRequest) {
                val kinds = request.resources.mapNotNull {
                    when (it) {
                        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Settings.CAMERA
                        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Settings.MIC
                        else -> null
                    }
                }
                val res = request.resources.filter { it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE }
                if (kinds.isEmpty()) { request.deny(); return }
                runOnUiThread {
                    askSitePermission(request.origin.host.orEmpty(), kinds) { ok -> if (ok) request.grant(res.toTypedArray()) else request.deny() }
                }
            }
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                askSitePermission(Uri.parse(origin).host.orEmpty(), listOf(Settings.LOCATION)) { ok -> callback.invoke(origin, ok, false) }
            }
        }

        wv.setFindListener { ord, n, done ->
            if (t !== active || !finding) return@setFindListener
            findCount.text = if (n == 0) (if (findInput.text.isEmpty()) "" else "0/0") else "${ord + 1}/$n"
            if (done && n == 0 && findInput.text.isNotEmpty()) findRow.shake()
        }
        wv.setDownloadListener { url, ua, cd, mime, _ -> download(url, ua, cd, mime) }

        // 당겨서 새로고침
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var ptrStart = -1f
        var ptrActive = false
        var pulled = 0f
        wv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val loc = IntArray(2); v.getLocationInWindow(loc)
                    lastTouch.set(loc[0] + e.x, loc[1] + e.y)
                    ptrStart = if (wv.scrollY == 0 && !refreshing && t.progress >= 100) e.rawY else -1f
                    ptrActive = false
                }
                MotionEvent.ACTION_MOVE -> if (ptrStart >= 0) {
                    val dy = e.rawY - ptrStart
                    if (!ptrActive && (wv.scrollY > 0 || dy < -slop)) ptrStart = -1f
                    else if (dy > slop) {
                        ptrActive = true
                        pulled = min((dy - slop) * 0.55f, dp(140))
                        pullTo(pulled)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (ptrActive) {
                        if (e.actionMasked == MotionEvent.ACTION_UP && pulled >= dp(80)) startRefresh() else resetPull()
                    }
                    ptrStart = -1f; ptrActive = false; pulled = 0f
                }
            }
            false
        }
        wv.setOnLongClickListener {
            val r = wv.hitTestResult
            val extra = r.extra ?: return@setOnLongClickListener false
            when (r.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> { haptic(); showLinkMenu(extra, null); true }
                WebView.HitTestResult.IMAGE_TYPE -> { haptic(); showLinkMenu(null, extra); true }
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    haptic()
                    val msg = Handler(Looper.getMainLooper()) { m -> showLinkMenu(m.data.getString("url") ?: extra, extra); true }.obtainMessage()
                    wv.requestFocusNodeHref(msg)
                    true
                }
                else -> false
            }
        }
        // 아래로 스크롤 → 바 축소, 위로 → 펼침
        wv.setOnScrollChangeListener { _, _, y, _, oldY -> onPageScroll(t, y, oldY) }
    }

    private fun onPageScroll(t: Tab, y: Int, oldY: Int) {
        if (t !== active || editing || finding) return
        val dy = y - oldY
        if ((dy > 0) != (scrollAcc > 0)) scrollAcc = 0
        scrollAcc += dy
        if (scrollAcc > dpi(30) && y > dpi(80)) setMinimized(true)
        else if (scrollAcc < -dpi(40) || y <= 0) setMinimized(false)
        scheduleTone(140)
    }

    // ════════════════════════════════ 적응형 유리 (밝은/어두운 내용) ════════════════════════════════

    /** 바 유리가 지금 어두운 톤인지. 리퀴드 글래스처럼 뒤 내용이 어두우면 유리도 어두워지고 아이콘은 흰색이 된다 */
    private var barDark = false
    private val barLabel get() = if (barDark) Color.WHITE else Color.BLACK
    private val barLabel2 get() = if (barDark) 0x99EBEBF5.toInt() else 0x993C3C43.toInt()
    private val barBlue get() = if (barDark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt()
    private val toneSampler = Runnable { sampleTone() }
    private var toneAnim: ValueAnimator? = null

    private fun scheduleTone(delay: Long = 150) {
        main.removeCallbacks(toneSampler)
        main.postDelayed(toneSampler, delay)
    }

    private fun barGlasses(): List<GlassView> {
        val out = mutableListOf(capsule, miniBar, toolBar, cancelBtn)
        for (i in 0 until fullRow.childCount) (fullRow.getChildAt(i) as? GlassView)?.let { out += it }
        return out.distinct()
    }

    /** 바 바로 바깥(곧 바 뒤로 들어올 내용)의 띠를 화면에서 읽어 평균 밝기를 잰다 */
    internal fun sampleTone() {
        if (overviewShowing || editing || alertLayer != null || !root.isAttachedToWindow || barHolder.height == 0 || root.width == 0) return
        val loc = IntArray(2)
        barHolder.getLocationInWindow(loc)
        val band = dpi(26)
        val y0 = if (topBar) loc[1] + barHolder.height + dpi(2) else loc[1] - band - dpi(2)
        val src = Rect(0, max(0, y0), root.width, min(window.decorView.height, max(0, y0) + band))
        if (src.height() <= 0) return
        val bmp = Bitmap.createBitmap(max(1, src.width() / 8), max(1, src.height() / 4), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, src, bmp, { res ->
                if (res != PixelCopy.SUCCESS) return@request
                val px = IntArray(bmp.width * bmp.height)
                bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                var sum = 0.0
                for (c in px) sum += (0.2126 * Color.red(c) + 0.7152 * Color.green(c) + 0.0722 * Color.blue(c)) / 255.0
                val lum = sum / px.size
                // 경계에서 깜빡이지 않도록 두 문턱값 사이에서는 그대로 유지
                if (lum < 0.36) setBarTone(true) else if (lum > 0.56) setBarTone(false)
            }, main)
        } catch (_: Throwable) {}
    }

    /** 유리 틴트는 부드럽게 바뀌고, 아이콘·글자 색은 유리가 중간 톤일 때 바뀐다 */
    internal fun setBarTone(dark: Boolean, animate: Boolean = true) {
        if (dark == barDark && animate) return
        barDark = dark
        toneAnim?.cancel()
        val glasses = barGlasses()
        val target = if (dark) pal.glassDark else pal.glassLight
        if (!animate) {
            glasses.forEach { it.tint = target; it.dark = dark; it.invalidate() }
            applyBarColors()
            return
        }
        val from = glasses.map { it.tint }
        var swapped = false
        val ev = ArgbEvaluator()
        toneAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SPRING_SMOOTH.duration; interpolator = SPRING_SMOOTH
            addUpdateListener { a ->
                val f = (a.animatedValue as Float).coerceIn(0f, 1f)
                glasses.forEachIndexed { i, g -> g.tint = ev.evaluate(f, from[i], target) as Int; g.invalidate() }
                if (!swapped && f >= 0.45f) { swapped = true; glasses.forEach { it.dark = dark }; applyBarColors() }
            }
            start()
        }
    }

    private fun applyBarColors() {
        updateEdgeFade()
        val c = ColorStateList.valueOf(barLabel)
        toolIcons.values.flatten().forEach { it.imageTintList = c }
        (cancelBtn.getChildAt(0) as? ImageView)?.imageTintList = c
        reloadBtn.imageTintList = c
        domainIcon.imageTintList = ColorStateList.valueOf(barLabel2)
        miniText.setTextColor(barLabel)
        if (active != null) syncUi()
    }

    private var pullArmed = false

    private fun pullTo(d: Float) {
        if (ptr.visibility != View.VISIBLE) { ptr.visibility = View.VISIBLE; ptr.translationY = -dp(50) }
        ptr.translationY = d - dp(50)
        ptr.alpha = min(1f, d / dp(60))
        ptrIcon.rotation = d * 2.2f
        val armed = d >= dp(80)
        if (armed != pullArmed) {
            pullArmed = armed
            if (armed) haptic()
            ptrIcon.imageTintList = ColorStateList.valueOf(if (armed) pal.blue else pal.label)
            ptr.spring(SPRING_BOUNCY).scaleX(if (armed) 1.12f else 1f).scaleY(if (armed) 1.12f else 1f).start()
        }
    }

    private fun resetPull() {
        pullArmed = false
        ptr.anim(260).translationY(-dp(50)).alpha(0f).scaleX(1f).scaleY(1f).withEndAction { if (!refreshing) ptr.visibility = View.GONE }.start()
    }

    private fun startRefresh() {
        val t = active ?: return resetPull()
        refreshing = true
        pullArmed = false
        ptr.spring(SPRING_SNAPPY).translationY(dp(6)).alpha(1f).scaleX(1f).scaleY(1f).start()
        spin?.cancel()
        spin = ObjectAnimator.ofFloat(ptrIcon, View.ROTATION, ptrIcon.rotation, ptrIcon.rotation + 360f).apply {
            duration = 700; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator(); start()
        }
        t.errorCode = null
        t.webView.reload()
        main.postDelayed({ endRefresh() }, 15_000)
    }

    private fun endRefresh() {
        if (!refreshing) return
        refreshing = false
        spin?.cancel(); spin = null
        ptrIcon.imageTintList = ColorStateList.valueOf(pal.label)
        resetPull()
    }

    private fun parseJsString(r: String?): String {
        if (r == null || r == "null") return ""
        return runCatching { JSONArray("[$r]").optString(0) }.getOrDefault("")
    }

    private fun parseCssColor(raw: String?): Int? {
        val s = raw?.trim()?.removeSurrounding("\"")?.trim() ?: return null
        if (s.isEmpty() || s == "null") return null
        return try {
            when {
                s.startsWith("#") -> {
                    val h = s.substring(1)
                    when (h.length) {
                        3 -> Color.parseColor("#" + h.map { "$it$it" }.joinToString(""))
                        6 -> Color.parseColor(s)
                        8 -> Color.parseColor("#" + h.substring(6) + h.substring(0, 6)).takeIf { Color.alpha(it) > 128 }
                        else -> null
                    }
                }
                s.startsWith("rgb") -> {
                    val n = Regex("[\\d.]+").findAll(s).map { it.value.toFloat() }.toList()
                    if (n.size < 3 || (n.size >= 4 && n[3] < 0.5f)) null else Color.rgb(n[0].toInt(), n[1].toInt(), n[2].toInt())
                }
                else -> Color.parseColor(s)
            }
        } catch (_: Exception) { null }
    }

    private fun openExternal(uri: Uri, view: WebView) {
        try {
            val intent = if (uri.scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, uri)
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            startActivity(intent)
        } catch (_: Exception) {
            val fallback = if (uri.scheme == "intent") runCatching {
                Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
            }.getOrNull() else null
            if (fallback != null) view.loadUrl(fallback)
        }
    }

    private fun download(url: String, ua: String, cd: String?, mime: String?) {
        try {
            val name = URLUtil.guessFileName(url, cd, mime)
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mime)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                addRequestHeader("User-Agent", ua)
                setTitle(name)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            val id = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            store.addDownload(id)
            toast("다운로드 중 · $name")
            moreBtn.bounce(1.2f)
        } catch (_: Exception) {
            toast("다운로드할 수 없습니다")
        }
    }

    @Suppress("DEPRECATION")
    private fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) { callback.onCustomViewHidden(); return }
        customView = view
        customCallback = callback
        view.setBackgroundColor(Color.BLACK)
        root.addView(view, flp(MATCH, MATCH))
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.systemBars())
        else window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    private fun hideCustomView() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.show(WindowInsets.Type.systemBars()) else setupWindow()
    }

    // ════════════════════════════════ 권한 ════════════════════════════════

    private fun askSitePermission(host: String, kinds: List<String>, cb: (Boolean) -> Unit) {
        val policies = kinds.map { settings.sitePerm(host, it) }
        val proceed = { withAndroidPerms(kinds, cb) }
        when {
            policies.any { it == Perm.DENY } -> cb(false)
            policies.all { it == Perm.ALLOW } -> proceed()
            else -> {
                val what = when {
                    Settings.LOCATION in kinds -> "현재 위치"
                    Settings.CAMERA in kinds && Settings.MIC in kinds -> "카메라 및 마이크"
                    Settings.CAMERA in kinds -> "카메라"
                    else -> "마이크"
                }
                showAlert("‘$host’이(가) $what 에 접근하려고 합니다.", null,
                    listOf(ABtn("허용 안 함") { cb(false) }, ABtn("허용", 1) { proceed() }), onCancel = { cb(false) })
            }
        }
    }

    private fun withAndroidPerms(kinds: List<String>, cb: (Boolean) -> Unit) {
        val perms = kinds.flatMap {
            when (it) {
                Settings.CAMERA -> listOf(Manifest.permission.CAMERA)
                Settings.MIC -> listOf(Manifest.permission.RECORD_AUDIO)
                else -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        if (perms.any { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } &&
            kinds.none { it != Settings.LOCATION && checkSelfPermission(if (it == Settings.CAMERA) Manifest.permission.CAMERA else Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED }) {
            cb(true); return
        }
        permCallback?.invoke(false)
        permCallback = cb
        requestPermissions(perms.toTypedArray(), REQ_PERM)
    }

    // ════════════════════════════════ 바 상태 ════════════════════════════════

    private fun syncUi() {
        val t = active ?: return
        syncTools(t)
        if (t.showStart) {
            domainIcon.visibility = View.VISIBLE
            domainIcon.setImageResource(if (isPrivate) R.drawable.ic_hand else R.drawable.ic_search)
            domainText.text = if (isPrivate) "개인 정보 보호 검색" else PLACEHOLDER
            domainText.setTextColor(barLabel2)
            pageMenuBtn.visibility = View.GONE
            reloadBtn.visibility = View.GONE
            miniText.text = "검색"
        } else {
            val host = hostOf(t.url)
            val insecure = t.url.startsWith("http://")
            domainIcon.visibility = if (insecure || t.errorCode == SSL_ERROR) View.VISIBLE else View.GONE
            domainIcon.setImageResource(R.drawable.ic_warning)
            domainText.text = if (insecure || t.errorCode == SSL_ERROR) "안전하지 않음 — $host" else host
            domainText.setTextColor(barLabel)
            pageMenuBtn.visibility = View.VISIBLE
            pageMenuBtn.setImageResource(if (t.readerAvailable || t.reader) R.drawable.ic_reader else R.drawable.ic_textformat)
            pageMenuBtn.imageTintList = ColorStateList.valueOf(if (t.reader) barBlue else barLabel)
            reloadBtn.visibility = View.VISIBLE
            reloadBtn.setImageResource(if (t.loading) R.drawable.ic_close else R.drawable.ic_reload)
            miniText.text = host
        }
        updateProgress()
        applyStatusColor()
    }

    private fun updateProgress() {
        val t = active ?: return
        if (t.loading && t.progress < 100 && !t.showStart) {
            progress.alpha = 1f
            progress.anim(250).scaleX(max(t.progress, 10) / 100f).start()
        } else if (progress.alpha > 0f) {
            progress.anim(150).scaleX(1f).withEndAction {
                progress.anim(300).alpha(0f).withEndAction { if (active?.loading != true) progress.scaleX = 0f }.start()
            }.start()
        }
    }

    private var morph: ValueAnimator? = null

    /**
     * Safari 처럼 주소창 알약이 그대로 줄어들어 작은 도메인 알약이 된다 (크로스페이드가 아니라 모양 변형).
     * 0 = 펼친 주소창 크기/위치, 1 = 축소 알약. 옆 버튼은 가운데로 모이며 사라진다.
     */
    private fun morphBar(collapse: Boolean) {
        morph?.cancel()
        val barW = barHolder.width
        if (barW == 0 || capsule.width == 0) {
            fullRow.alpha = if (collapse) 0f else 1f
            fullRow.visibility = if (collapse) View.INVISIBLE else View.VISIBLE
            miniBar.visibility = if (collapse) View.VISIBLE else View.GONE
            return
        }
        val capW = capsule.width.toFloat()
        val capH = capsule.height.toFloat()
        val capCx = fullRow.left + capsule.left + capW / 2f - barW / 2f
        miniText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        miniText.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val miniW = min(miniText.measuredWidth.toFloat(), barW * 0.7f)
        val miniH = dp(34)
        val lp = miniBar.layoutParams as FrameLayout.LayoutParams
        miniBar.visibility = View.VISIBLE
        fullRow.visibility = View.VISIBLE
        miniBar.scaleX = 1f; miniBar.scaleY = 1f; miniBar.translationY = 0f
        // 옆 버튼: 알약 쪽으로 모이며 작아짐
        for (i in 0 until fullRow.childCount) {
            val c = fullRow.getChildAt(i)
            if (c === capsule || c.visibility != View.VISIBLE) continue
            val toward = (capCx + barW / 2f) - (c.left + c.width / 2f)
            if (collapse) c.spring(SPRING_SNAPPY).alpha(0f).scaleX(0.4f).scaleY(0.4f).translationX(toward * 0.35f).start()
            else c.spring(SPRING_SNAPPY).alpha(1f).scaleX(1f).scaleY(1f).translationX(0f).start()
        }
        fun apply(p: Float) {
            val q = p.coerceIn(0f, 1.05f)
            val w = capW + (miniW - capW) * q
            val h = capH + (miniH - capH) * q
            lp.width = w.toInt().coerceAtLeast(1); lp.height = h.toInt().coerceAtLeast(1)
            miniBar.layoutParams = lp
            miniBar.cornerRadius = h / 2f
            miniBar.translationX = capCx * (1f - q)
            miniText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f + (13f - 16f) * q.coerceIn(0f, 1f))
            // 처음 30% 동안 주소창 → 알약 교차 (같은 모양이라 이음새가 보이지 않음)
            val x = (p / 0.3f).coerceIn(0f, 1f)
            capsule.alpha = 1f - x
            miniBar.alpha = x
        }
        val from = if (collapse) 0f else 1f
        apply(from)
        morph = ValueAnimator.ofFloat(from, 1f - from).apply {
            duration = SPRING_SNAPPY.duration
            interpolator = SPRING_SNAPPY
            addUpdateListener { apply(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled) return
                    lp.width = FrameLayout.LayoutParams.WRAP_CONTENT; lp.height = miniH.toInt()
                    miniBar.layoutParams = lp
                    miniBar.cornerRadius = miniH / 2f
                    miniBar.translationX = 0f
                    if (collapse) { fullRow.visibility = View.INVISIBLE; capsule.alpha = 1f }
                    else { miniBar.visibility = View.GONE; capsule.alpha = 1f }
                }
            })
            start()
        }
    }

    private fun setMinimized(m: Boolean) {
        if (minimized == m) return
        if (m && (editing || finding || menuLayer != null || sheetLayer != null || overviewOpen)) return
        minimized = m
        updateToolRow()
        if (toolShift > 0) barHolder.spring(SPRING_SNAPPY).translationY(barTy()).start()
        morphBar(m)
    }

    // ════════════════════════════════ 주소 입력 ════════════════════════════════

    private fun toUrl(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(s) || Regex("^(about|data|view-source):.*").matches(s)) return s
        if (Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE).matches(s)) return "http://$s"
        if (!s.contains(' ') && Regex("^[^\\s/?#]+\\.[a-zA-Z\\u00a1-\\uffff]{2,}(:\\d+)?([/?#].*)?$").matches(s)) return "https://$s"
        return settings.engine.searchUrl(s)
    }

    internal fun navigate(input: String) {
        val url = toUrl(input) ?: return
        val t = active ?: return
        stopEditing()
        if (t.reader) exitReader(t)
        t.ssl?.cancel(); t.ssl = null
        t.showStart = false
        t.errorCode = null
        t.url = url
        t.loaded = true
        applySiteSettings(t, url)
        t.webView.loadUrl(url)
        t.webView.requestFocus()
        syncUi()
        updateOverlays()
    }

    internal fun startEditing() {
        if (editing || overviewOpen) return
        val t = active ?: return
        if (finding) closeFind()
        dismissMenu()
        setMinimized(false)
        editing = true
        userTyped = false
        setRowButtons(false)
        capsule.liquidPress = 0f
        // 입력 중에는 뒤가 시작 페이지(앱 테마 색)이므로 유리도 앱 테마 톤으로
        main.removeCallbacks(toneSampler)
        setBarTone(pal.dark)
        cancelBtn.visibility = View.VISIBLE
        normalBox.anim(100).alpha(0f).withEndAction { if (editing) normalBox.visibility = View.GONE }.start()
        editBox.visibility = View.VISIBLE
        editBox.alpha = 0f
        editBox.anim(220).alpha(1f).start()
        suppressWatcher = true
        edit.setText(if (t.showStart) "" else t.url)
        suppressWatcher = false
        edit.isFocusableInTouchMode = true
        edit.requestFocus()
        edit.selectAll()
        edit.post { imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT) }
        updateOverlays()
        applyStatusColor()
        applyInsets()
    }

    internal fun stopEditing() {
        if (!editing) return
        editing = false
        imm.hideSoftInputFromWindow(edit.windowToken, 0)
        edit.clearFocus()
        edit.isFocusableInTouchMode = false
        setRowButtons(true)
        capsule.liquidPress = 0.025f
        cancelBtn.visibility = View.GONE
        editBox.anim(100).alpha(0f).withEndAction { if (!editing) editBox.visibility = View.GONE }.start()
        normalBox.visibility = View.VISIBLE
        normalBox.anim(220).alpha(1f).start()
        suggestTask?.let { main.removeCallbacks(it) }
        syncUi()
        scheduleTone(300)
        updateOverlays()
        applyInsets()
    }

    private fun onQueryChanged(q: String) {
        updateOverlays()
        applyStatusColor()
        if (q.isBlank()) return
        renderSuggestions(q, emptyList())
        suggestTask?.let { main.removeCallbacks(it) }
        val engine = settings.engine
        if (!settings.suggestions || engine.suggest == null) return
        val task = Runnable {
            io.execute {
                val list = fetchSuggestions(engine, q)
                main.post { if (editing && edit.text.toString() == q) renderSuggestions(q, list) }
            }
        }
        suggestTask = task
        main.postDelayed(task, 120)
    }

    private fun fetchSuggestions(engine: Engine, q: String): List<String> = try {
        val c = URL(engine.suggestUrl(q)).openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 3000
        val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        c.disconnect()
        Settings.parseSuggest(body, engine.ddg).filter { !it.equals(q.trim(), ignoreCase = true) }.take(4)
    } catch (_: Exception) { emptyList() }

    internal fun renderSuggestions(q: String, remote: List<String>) {
        suggestList.removeAllViews()
        fun header(text: String) = suggestList.addView(TextView(this).apply {
            this.text = text; sp(14f, bold = true); setTextColor(pal.label)
            setPadding(dpi(20), dpi(18), dpi(20), dpi(6))
        })
        val sites = store.search(q)
        if (sites.isNotEmpty()) {
            header("즐겨찾기 및 방문 기록")
            sites.forEachIndexed { i, s ->
                suggestList.addView(siteRow(s.title, s.url, separator = i > 0) { navigate(s.url) })
            }
        }
        header("${settings.engine.name} 검색")
        (listOf(q.trim()) + remote).forEachIndexed { i, s ->
            if (i > 0) suggestList.addView(separator(dpi(54)))
            suggestList.addView(plainRow(R.drawable.ic_search, s) { navigate(s) }, llp(MATCH, dpi(48)))
        }
        val t = active
        if (t != null && !t.showStart) {
            header("이 페이지에서")
            suggestList.addView(plainRow(R.drawable.ic_search, "‘${q.trim()}’ 찾기") {
                stopEditing(); openFind(); findInput.setText(q.trim()); findInput.setSelection(findInput.text.length)
            }, llp(MATCH, dpi(48)))
        }
    }

    private fun plainRow(iconRes: Int, label: String, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dpi(20), 0, dpi(20), 0)
        background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
        setOnClickListener { onClick() }
        addView(icon(iconRes, pal.label2, dpi(18)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(16) })
        addView(TextView(context).apply { text = label; sp(16f); setTextColor(pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, llp(0, WRAP, 1f))
    }

    private fun separator(inset: Int) = View(this).apply {
        setBackgroundColor(pal.sep)
        layoutParams = llp(MATCH, max(1, dpi(0.5f))).apply { marginStart = inset }
    }

    private fun siteRow(title: String, url: String, separator: Boolean, subtitle: String? = null, dim: Boolean = false,
                        onLong: (() -> Unit)? = null, onClick: () -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (separator) wrap.addView(separator(dpi(64)))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), 0, dpi(16), 0)
            background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
            setOnClickListener { onClick() }
            onLong?.let { l -> setOnLongClickListener { haptic(); l(); true } }
        }
        row.addView(siteIcon(this, pal, url, title, dpi(34), dp(8)).apply { alpha = if (dim) 0.5f else 1f }, llp(dpi(34), dpi(34)).apply { marginEnd = dpi(14) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = title.ifBlank { hostOf(url) }; sp(16f); setTextColor(if (dim) pal.label2 else pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        texts.addView(TextView(this).apply {
            text = subtitle ?: url.removePrefix("https://").removePrefix("http://").removeSuffix("/")
            sp(13f); setTextColor(pal.label2); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(texts, llp(0, WRAP, 1f))
        wrap.addView(row, llp(MATCH, dpi(58)))
        return wrap
    }

    // ════════════════════════════════ 오버레이 (시작 페이지 · 제안 · 오류 · 읽기 도구) ════════════════════════════════

    private fun updateOverlays() {
        val t = active
        val showSuggest = editing && userTyped && edit.text.isNotEmpty()
        val showStart = !showSuggest && (editing || t?.showStart == true)
        val showError = !showStart && !showSuggest && t?.errorCode != null
        val showReader = !showStart && !showSuggest && !showError && t?.reader == true
        if (showStart && startPage.visibility != View.VISIBLE) renderStartPage(true)
        fade(startPage, showStart)
        fade(suggestScroll, showSuggest)
        if (showError && t != null) renderError(t)
        fade(errorView, showError)
        if (showReader && t != null && readerFor !== t) renderReader(t)
        fade(readerView, showReader)
        if (t != null) t.webView.visibility = if (t.showStart) View.INVISIBLE else View.VISIBLE
    }

    private fun fade(v: View, show: Boolean) {
        if (overlayWanted[v] == show && (show == (v.visibility == View.VISIBLE))) return
        overlayWanted[v] = show
        if (show) {
            if (v.visibility != View.VISIBLE) { v.visibility = View.VISIBLE; v.alpha = 0f }
            v.anim(200).alpha(1f).start()
        } else if (v.visibility == View.VISIBLE) {
            v.anim(180).alpha(0f).withEndAction { if (overlayWanted[v] == false) v.visibility = View.GONE }.start()
        }
    }

    private fun renderError(t: Tab) {
        errorButtons.removeAllViews()
        if (t.errorCode == SSL_ERROR) {
            errorIcon.visibility = View.VISIBLE
            errorTitle.text = "이 연결은 비공개 연결이 아닙니다"
            errorDescText.text = "이 웹 사이트는 ‘${hostOf(t.url)}’을(를) 가장하여 사용자의 개인 정보나 금융 정보를 훔칠 수 있습니다. 이전 페이지로 돌아가야 합니다."
            errorButtons.addView(TextView(this).apply {
                text = "뒤로 가기"; sp(17f, bold = true); setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = ripple(0x33FFFFFF, null, roundRect(pal.blue, dp(12)))
                setPadding(dpi(28), 0, dpi(28), 0)
                setOnClickListener { goBack() }
            }, llp(WRAP, dpi(48)))
            val detail = TextView(this).apply {
                sp(14f); setTextColor(pal.label2); gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, dpi(18), 0, 0)
                text = "${t.sslDetail}\n위험을 알고 있다면 이 웹 사이트를 방문할 수 있습니다."
            }
            val visit = TextView(this).apply {
                text = "이 웹 사이트 방문"; sp(15f); setTextColor(pal.blue); gravity = Gravity.CENTER; visibility = View.GONE
                setPadding(dpi(12), dpi(10), dpi(12), dpi(10))
                setOnClickListener {
                    t.ssl?.proceed(); t.ssl = null; t.errorCode = null; t.loading = true
                    syncUi(); updateOverlays()
                }
            }
            errorButtons.addView(TextView(this).apply {
                text = "세부사항 보기"; sp(15f); setTextColor(pal.blue); gravity = Gravity.CENTER
                setPadding(dpi(12), dpi(14), dpi(12), dpi(4))
                setOnClickListener { visibility = View.GONE; detail.visibility = View.VISIBLE; visit.visibility = View.VISIBLE }
            })
            errorButtons.addView(detail)
            errorButtons.addView(visit)
        } else {
            errorIcon.visibility = View.GONE
            errorTitle.text = "페이지를 열 수 없음"
            errorDescText.text = errorMessage(t)
        }
    }

    private fun errorMessage(t: Tab): String {
        val online = runCatching {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        }.getOrDefault(true)
        return when {
            !online -> "기기가 인터넷에 연결되어 있지 않기 때문에 페이지를 열 수 없습니다."
            t.errorCode == WebViewClient.ERROR_HOST_LOOKUP -> "서버를 찾을 수 없기 때문에 페이지를 열 수 없습니다."
            t.errorCode == WebViewClient.ERROR_CONNECT || t.errorCode == WebViewClient.ERROR_TIMEOUT ->
                "서버가 응답하지 않기 때문에 페이지를 열 수 없습니다."
            else -> "페이지를 열 수 없습니다.\n${t.errorDesc}"
        }
    }

    private fun renderStartPage(animate: Boolean) {
        startList.removeAllViews()
        if (isPrivate) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                background = roundRect(pal.cell, dp(14)); setPadding(dpi(20), dpi(20), dpi(20), dpi(20))
            }
            card.addView(icon(R.drawable.ic_hand, pal.label, dpi(34)))
            card.addView(TextView(this).apply { text = "개인 정보 보호 브라우징"; sp(17f, bold = true); setTextColor(pal.label); setPadding(0, dpi(10), 0, dpi(4)) })
            card.addView(TextView(this).apply {
                text = "Glass는 방문한 페이지, 검색 기록 또는 자동 완성 정보를 기억하지 않으며, 이 탭들을 닫으면 쿠키와 웹 사이트 데이터가 모두 지워집니다."
                sp(14f); setTextColor(pal.label2); gravity = Gravity.CENTER; setLineSpacing(0f, 1.15f)
            })
            startList.addView(card, llp(MATCH, WRAP).apply { leftMargin = dpi(16); rightMargin = dpi(16); topMargin = dpi(8) })
        }
        if (settings.startShown("favorites")) startSection("즐겨찾기", store.favorites, favorites = true, animate = animate)
        if (!isPrivate) {
            val freq = store.frequent(8)
            if (freq.isNotEmpty() && settings.startShown("frequent")) startSection("자주 방문한 사이트", freq, favorites = false, animate = animate)
            if (settings.preventTracking && settings.startShown("privacy")) privacyCard()
            val unread = store.reading.filter { !it.read }.take(3)
            if (unread.isNotEmpty() && settings.startShown("reading")) {
                sectionTitle("읽기 목록", "모두 보기") { openLibrary(1) }
                startList.addView(groupBox(unread.mapIndexed { i, r ->
                    siteRow(r.title, r.url, i > 0) { store.markRead(r.url); navigate(r.url) }
                }, startCard))
            }
        }
        if (closedTabs.isNotEmpty() && settings.startShown("closed")) {
            sectionTitle("최근 닫은 탭")
            startList.addView(groupBox(closedTabs.takeLast(3).reversed().mapIndexed { i, s ->
                siteRow(s.title, s.url, i > 0) { closedTabs.remove(s); navigate(s.url) }
            }, startCard))
        }
        // Safari 시작 페이지 맨 아래의 '편집' 캡슐 버튼
        startList.addView(TextView(this).apply {
            text = "편집"; sp(16f, medium = true); setTextColor(startInk); gravity = Gravity.CENTER
            background = ripple(pal.ripple, null, roundRect(if (startBgDark == null) pal.fill else startCard, dp(22)))
            setPadding(dpi(26), 0, dpi(26), 0)
            setOnClickListener { openStartEditor() }
            pressable(0.94f)
        }, llp(WRAP, dpi(44)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dpi(30); bottomMargin = dpi(10) })
    }

    private fun sectionTitle(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            setPadding(dpi(20), dpi(22), dpi(20), dpi(12))
        }
        row.addView(TextView(this).apply {
            this.text = text; sp(22f, bold = true); setTextColor(startInk)
            if (startBgDark == true) setShadowLayer(dp(6), 0f, dp(1), 0x59000000)
        }, llp(0, WRAP, 1f))
        if (action != null) row.addView(TextView(this).apply {
            this.text = action; sp(16f); setTextColor(if (startBgDark == true) Color.WHITE else pal.blue)
            setPadding(dpi(8), dpi(4), 0, dpi(3))
            setOnClickListener { onAction?.invoke() }
        })
        startList.addView(row, llp(MATCH, WRAP))
    }

    private fun privacyCard() {
        sectionTitle("개인 정보 보호 리포트")
        val n = settings.blockedTotal + blockedSession.get()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ripple(pal.ripple, null, roundRect(startCard, dp(24))); setPadding(dpi(16), dpi(16), dpi(16), dpi(16))
            setOnClickListener {
                showAlert("개인 정보 보호 리포트", if (n > 0) "Glass가 지금까지 알려진 추적기 ${n}개를 차단했습니다." else "아직 차단한 추적기가 없습니다.", listOf(ABtn("확인")))
            }
        }
        // Safari처럼 방패 + 큰 숫자
        card.addView(icon(R.drawable.ic_shield, startInk, dpi(26)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(8) })
        if (n > 0) card.addView(TextView(this).apply {
            text = "$n"; sp(28f, bold = true); setTextColor(startInk); setPadding(0, 0, dpi(14), 0)
        }) else (card.getChildAt(0).layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(14)
        card.addView(TextView(this).apply {
            text = if (n > 0) "지금까지 Glass가 ${n}개의 추적기가 사용자를 프로파일링하지 못하도록 방지했습니다."
                   else "Glass는 알려진 추적기가 웹 사이트 간에 사용자를 추적하지 못하도록 방지합니다."
            sp(14f); setTextColor(startInk); setLineSpacing(0f, 1.1f)
        }, llp(0, WRAP, 1f))
        startList.addView(card, llp(MATCH, WRAP).apply { leftMargin = dpi(16); rightMargin = dpi(16) })
    }

    private fun startSection(title: String, all: List<Store.Site>, favorites: Boolean, animate: Boolean) {
        val w = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val cols = if (w > dpi(600)) 6 else 4
        // Safari: 두 줄까지만 보이고 머리글 오른쪽 '더 보기' / '간략히'
        val more = favorites && all.size > cols * 2
        if (more) sectionTitle(title, if (settings.favExpanded) "간략히" else "더 보기") {
            settings.favExpanded = !settings.favExpanded; renderStartPage(false)
        } else sectionTitle(title)
        val sites = if (more && !settings.favExpanded) all.take(cols * 2) else all
        if (sites.isEmpty()) {
            startList.addView(TextView(this).apply {
                text = "즐겨찾기가 없습니다"; sp(15f); setTextColor(if (startBgDark == null) pal.label2 else startInk); setPadding(dpi(20), 0, dpi(20), dpi(10))
            })
            return
        }
        val tile = dpi(64)
        var n = 0
        sites.chunked(cols).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dpi(10), 0, dpi(10), 0); clipChildren = false; clipToPadding = false }
            chunk.forEach { s ->
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, 0, 0, dpi(16)); clipChildren = false; clipToPadding = false
                    setOnClickListener { navigate(s.url) }
                    setOnLongClickListener { v ->
                        haptic()
                        val items = mutableListOf(
                            listOf(MItem("새로운 탭에서 열기", R.drawable.ic_tabs) { newTab(s.url) },
                                MItem("링크 복사", R.drawable.ic_copy) { copy(s.url) },
                                MItem("공유…", R.drawable.ic_share) { share(s.url) }))
                        if (favorites) items += listOf(
                            MItem("편집", R.drawable.ic_pencil) { editFavorite(s) { renderStartPage(false) } },
                            MItem("즐겨찾기에서 삭제", R.drawable.ic_trash, destructive = true) { store.removeFavorite(s.url); renderStartPage(false) })
                        showMenu(v, items, header = s.title)
                        true
                    }
                    pressable(0.9f)
                }
                val icon = siteIcon(this, pal, s.url, s.title, tile, dp(15)).apply { elevation = if (pal.dark) 0f else dp(1.5f) }
                cell.addView(icon, llp(tile, tile))
                cell.addView(TextView(this).apply {
                    text = s.title.ifBlank { hostOf(s.url) }; sp(12f); setTextColor(startInk)
                    if (startBgDark == true) setShadowLayer(dp(4), 0f, dp(1), 0x66000000)
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dpi(2), dpi(7), dpi(2), 0)
                }, llp(MATCH, WRAP))
                row.addView(cell, llp(0, WRAP, 1f))
                if (animate) {
                    cell.alpha = 0f; cell.scaleX = 0.86f; cell.scaleY = 0.86f
                    cell.spring(SPRING_SNAPPY).alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(20L * n).start()
                }
                n++
            }
            repeat(cols - chunk.size) { row.addView(View(this), llp(0, 1, 1f)) }
            startList.addView(row, llp(MATCH, WRAP))
        }
    }

    // ════════════════════════════════ 시작 페이지 배경 · 사용자화 ════════════════════════════════

    private val startPhotoFile get() = java.io.File(filesDir, "start_bg.jpg")

    private fun applyStartBackground() {
        val id = settings.startBgImage
        val presets = MeshBackground.PRESETS
        when {
            id in 1..presets.size -> {
                startPage.background = presets[id - 1].third()
                startBgDark = presets[id - 1].second
            }
            id == -1 && startPhotoFile.exists() -> {
                val bmp = runCatching { android.graphics.BitmapFactory.decodeFile(startPhotoFile.path) }.getOrNull()
                if (bmp == null) { startPage.setBackgroundColor(pal.startBg); startBgDark = null }
                else {
                    startPage.background = CropDrawable(bmp)
                    val px = Bitmap.createScaledBitmap(bmp, 1, 1, true).getPixel(0, 0)
                    startBgDark = Color.luminance(px) < 0.5f
                }
            }
            else -> { startPage.setBackgroundColor(pal.startBg); startBgDark = null }
        }
    }

    private fun setStartPhoto(uri: Uri) {
        Thread {
            val ok = runCatching {
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (max(o.outWidth, o.outHeight) / (sample * 2) >= 1600) sample *= 2
                val bmp = contentResolver.openInputStream(uri)!!.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                }!!
                java.io.FileOutputStream(startPhotoFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            }.isSuccess
            main.post {
                if (!ok) { toast("사진을 불러올 수 없습니다"); return@post }
                settings.startBgImage = -1
                refreshStart()
            }
        }.start()
    }

    private fun refreshStart() {
        applyStartBackground()
        renderStartPage(false)
        applyStatusColor()
        startEditorRender?.invoke()
    }

    private var startEditorRender: (() -> Unit)? = null

    /** Safari '시작 페이지 사용자화': 구획 켜기/끄기 + 배경 이미지 */
    internal fun openStartEditor() {
        val s = openSheet("시작 페이지 사용자화")
        lateinit var render: () -> Unit
        render = {
            val y = s.scroll.scrollY
            val b = s.body
            b.removeAllViews()
            fun sec(id: String, label: String, iconRes: Int): View {
                val row = switchRow(label, settings.startShown(id)) { settings.setStartShown(id, it); renderStartPage(false) } as LinearLayout
                row.addView(icon(iconRes, pal.label, dpi(20)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(14) }, 0)
                return row
            }
            settingsGroup(b, null, null,
                sec("favorites", "즐겨찾기", R.drawable.ic_star),
                sec("frequent", "자주 방문한 사이트", R.drawable.ic_clock),
                sec("privacy", "개인 정보 보호 리포트", R.drawable.ic_shield),
                sec("reading", "읽기 목록", R.drawable.ic_glasses),
                sec("closed", "최근 닫은 탭", R.drawable.ic_tabs))
            settingsGroup(b, null, null,
                switchRow("배경 이미지", settings.startBgImage != 0) { on ->
                    settings.startBgImage = if (on) 1 else 0; refreshStart()
                })
            if (settings.startBgImage != 0) {
                val grid = android.widget.GridLayout(this).apply { columnCount = 4; setPadding(dpi(12), dpi(14), dpi(12), dpi(4)) }
                val cw = ((if (root.width > 0) root.width else resources.displayMetrics.widthPixels) - dpi(24)) / 4
                fun tile(sel: Boolean, bg: android.graphics.drawable.Drawable, onClick: () -> Unit, content: View? = null) = FrameLayout(this).apply {
                    val inner = FrameLayout(context).apply {
                        background = bg; outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(12)) }
                        }; clipToOutline = true
                        if (content != null) addView(content, content.layoutParams ?: flp(MATCH, MATCH))
                    }
                    addView(inner, flp(MATCH, MATCH).apply { setMargins(dpi(4), dpi(4), dpi(4), dpi(4)) })
                    if (sel) foreground = GradientDrawable().apply { setStroke(dpi(3), pal.blue); cornerRadius = dp(15) }
                    setOnClickListener { haptic(); onClick() }
                    pressable(0.94f)
                    layoutParams = android.widget.GridLayout.LayoutParams().apply { width = cw; height = (cw * 1.35f).toInt() }
                }
                grid.addView(tile(false, roundRect(pal.fill, dp(12)), {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), REQ_BG)
                }, icon(R.drawable.ic_plus, pal.label2, dpi(26)).apply { layoutParams = flp(dpi(26), dpi(26), Gravity.CENTER) }))
                if (startPhotoFile.exists()) {
                    val bmp = runCatching { android.graphics.BitmapFactory.decodeFile(startPhotoFile.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) }.getOrNull()
                    if (bmp != null) grid.addView(tile(settings.startBgImage == -1, CropDrawable(bmp), { settings.startBgImage = -1; refreshStart() }))
                }
                MeshBackground.PRESETS.forEachIndexed { i, p ->
                    grid.addView(tile(settings.startBgImage == i + 1, p.third(), { settings.startBgImage = i + 1; refreshStart() }))
                }
                b.addView(grid, llp(MATCH, WRAP))
            }
            s.scroll.post { s.scroll.scrollTo(0, y) }
        }
        startEditorRender = render
        render()
    }

    /** iOS 26 스크롤 가장자리 효과: 아래쪽 떠 있는 바 뒤 웹 페이지를 바 톤 색으로 부드럽게 덮는다 */
    private fun updateEdgeFade() {
        if (!::edgeFade.isInitialized) return
        val t = active
        val show = t != null && !t.showStart && !topBar && !overviewOpen && t.errorCode == null
        edgeFade.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return
        val base = if (barDark) 0x000000 else 0xFFFFFF
        edgeFade.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(base, (0x14 shl 24) or base, (0x47 shl 24) or base, (0x80 shl 24) or base))
        val h = navBottom + dpi(84) + (if (classic) dpi(58) else 0)
        if (edgeFade.layoutParams.height != h) { edgeFade.layoutParams.height = h; edgeFade.requestLayout() }
    }

    // ════════════════════════════════ 읽기 도구 · 듣기 · 번역 ════════════════════════════════

    private fun checkReader(t: Tab) {
        t.webView.evaluateJavascript(Reader.EXTRACT_JS) { r ->
            val j = runCatching { JSONObject(parseJsString(r)) }.getOrNull()
            t.readerAvailable = j?.optBoolean("ok") == true
            t.readerJson = if (t.readerAvailable) j else null
            if (t.readerAvailable && settings.autoReader(hostOf(t.url)) && !t.reader) { t.reader = true; readerFor = null }
            if (t === active) { syncUi(); updateOverlays() }
        }
    }

    internal fun enterReader(t: Tab) {
        if (t.readerJson == null) { toast("이 페이지에서는 읽기 도구를 사용할 수 없습니다"); return }
        t.reader = true
        readerFor = null
        setMinimized(false)
        syncUi(); updateOverlays()
    }

    private fun exitReader(t: Tab) {
        if (!t.reader) return
        t.reader = false
        if (finding) closeFind()
        syncUi(); updateOverlays()
    }

    private fun renderReader(t: Tab) {
        val j = t.readerJson ?: return
        readerFor = t
        val html = Reader.page(j.optString("title"), j.optString("site"), j.optString("byline"), j.optString("html"),
            readerTheme(), settings.readerFont, settings.readerSize)
        readerView.loadDataWithBaseURL(t.url, html, "text/html", "utf-8", null)
        readerView.scrollTo(0, 0)
    }

    private fun applyReaderStyle() {
        val (_, bg, fg) = Reader.THEMES[readerTheme()]
        val ff = Reader.FONTS[settings.readerFont.coerceIn(0, Reader.FONTS.lastIndex)].second
        readerView.evaluateJavascript(
            "(function(){var d=document.documentElement;d.style.background='$bg';d.style.color='$fg';" +
                "document.body.style.fontSize='${settings.readerSize * 0.19f}px';document.body.style.fontFamily=\"$ff\";})()", null)
        applyStatusColor()
    }

    private fun listen(t: Tab) {
        if (speaking) { tts?.stop(); speaking = false; toast("듣기 정지됨"); return }
        val text = t.readerJson?.optString("text").orEmpty()
        if (text.isNotBlank()) speak(text)
        else t.webView.evaluateJavascript("document.body.innerText") { r -> speak(parseJsString(r)) }
    }

    private fun speak(text: String) {
        if (text.isBlank()) { toast("읽을 내용이 없습니다"); return }
        val go = go@{
            val e = tts ?: return@go
            e.language = if (Regex("[가-힣]").containsMatchIn(text)) Locale.KOREAN else Locale.getDefault()
            val max = (TextToSpeech.getMaxSpeechInputLength() - 100).coerceAtLeast(500)
            val parts = mutableListOf<String>()
            val sb = StringBuilder()
            text.split(Regex("(?<=[.!?。\\n])\\s+")).forEach { s ->
                if (sb.length + s.length > max && sb.isNotEmpty()) { parts += sb.toString(); sb.clear() }
                sb.append(s.take(max)).append(' ')
            }
            if (sb.isNotBlank()) parts += sb.toString()
            e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (id == "p${parts.lastIndex}") main.post { speaking = false } }
                @Deprecated("Deprecated in Java") override fun onError(id: String?) { main.post { speaking = false } }
            })
            parts.forEachIndexed { i, p -> e.speak(p, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "p$i") }
            speaking = true
            toast("페이지 듣기 시작")
        }
        if (tts == null) tts = TextToSpeech(this) { st -> main.post { if (st == TextToSpeech.SUCCESS) go() else toast("음성 엔진을 사용할 수 없습니다") } }
        else go()
    }

    private fun translate(t: Tab) {
        if (t.url.contains(".translate.goog")) return
        t.webView.loadUrl("https://translate.google.com/translate?sl=auto&tl=ko&hl=ko&u=" + Uri.encode(t.url))
    }

    // ════════════════════════════════ 찾기 ════════════════════════════════

    internal fun openFind() {
        if (finding) return
        if (editing) stopEditing()
        setMinimized(false)
        finding = true
        fullRow.anim(160).alpha(0f).withEndAction { if (finding) fullRow.visibility = View.INVISIBLE }.start()
        findRow.visibility = View.VISIBLE
        findRow.alpha = 0f; findRow.translationY = dp(30) * (if (topBar) -1 else 1)
        findRow.spring(SPRING_SNAPPY).alpha(1f).translationY(0f).start()
        findInput.requestFocus()
        findInput.selectAll()
        findInput.post { imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT) }
        if (findInput.text.isNotEmpty()) findTarget()?.findAllAsync(findInput.text.toString())
        applyInsets()
    }

    private fun closeFind() {
        if (!finding) return
        finding = false
        imm.hideSoftInputFromWindow(findInput.windowToken, 0)
        findInput.clearFocus()
        tabs.forEach { it.webView.clearMatches() }
        readerView.clearMatches()
        findRow.anim(180).alpha(0f).translationY(dp(20) * (if (topBar) -1 else 1)).withEndAction { if (!finding) findRow.visibility = View.GONE }.start()
        fullRow.visibility = View.VISIBLE
        fullRow.spring(SPRING_SNAPPY).alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).start()
        applyInsets()
    }

    // ════════════════════════════════ 메뉴 (iOS 컨텍스트 메뉴) ════════════════════════════════

    private fun showMenu(anchor: View?, sections: List<List<MItem>>, header: String? = null,
                         topRows: List<View> = emptyList(), at: PointF? = null): FrameLayout {
        dismissMenu()
        menuCloseAnim?.end()
        menuCloseAnim = null
        val l = FrameLayout(this)
        l.setOnClickListener { dismissMenu() }
        val card = GlassView(this).apply {
            cornerRadius = dp(28); tint = pal.menuGlass; dark = pal.dark; backdrop = content
            elevation = dp(28); refraction = dp(7f); isClickable = true
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dpi(6), 0, dpi(6)) }
        var needGap = false
        val indent = sections.flatten().any { it.icon != 0 }
        if (header != null) {
            list.addView(TextView(this).apply {
                text = header; sp(13f); setTextColor(pal.label2); maxLines = 3; ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dpi(18), dpi(12), dpi(18), dpi(12))
            })
            needGap = true
        }
        topRows.forEach { row ->
            if (needGap) list.addView(sectionGap())
            list.addView(row, llp(MATCH, dpi(50)))
            needGap = true
        }
        sections.filter { it.isNotEmpty() }.forEach { sec ->
            if (needGap) list.addView(sectionGap())
            sec.forEach { item -> list.addView(menuRow(item, indent), llp(MATCH, dpi(48))) }
            needGap = true
        }
        val sv = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        sv.addView(list, flp(MATCH, WRAP))

        val width = dpi(262)
        list.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val sw = root.width; val sh = root.height
        val maxH = max(dpi(200), sh - insetTop - navBottom - dpi(110))
        var h = list.measuredHeight
        if (h > maxH) h = maxH
        card.addView(sv, flp(width, h))
        val a = when {
            at != null -> Rect(at.x.toInt(), at.y.toInt(), at.x.toInt(), at.y.toInt())
            anchor != null -> rectOf(anchor)
            else -> Rect(sw / 2, sh / 2, sw / 2, sh / 2)
        }
        val alignEnd = a.centerX() > sw / 2
        var left = if (at != null) a.centerX() - width / 2 else if (alignEnd) a.right - width else a.left
        left = left.coerceIn(dpi(12), max(dpi(12), sw - width - dpi(12)))
        val above = a.centerY() > sh / 2
        var top = if (above) a.top - h - dpi(10) else a.bottom + dpi(10)
        top = top.coerceIn(insetTop + dpi(8), max(insetTop + dpi(8), sh - h - navBottom - dpi(8)))
        val clp = flp(width, h).apply { leftMargin = left; topMargin = top }
        l.addView(card, clp)
        root.addView(l, flp(MATCH, MATCH))
        menuLayer = l

        // iOS 26: 유리 버튼이 그대로 늘어나 메뉴가 된다 (버튼 → 메뉴 모양 변형)
        if (anchor is GlassView && at == null && anchor.isShown && anchor.width > 0) {
            val m = MenuMorph(card, sv, a, Rect(left, top, left + width, top + h), anchor.cornerRadius, dp(24), anchor,
                if (anchor.alpha < 0.05f) 1f else anchor.alpha)
            menuMorph = m
            anchor.alpha = 0f
            m.apply(0f)
            menuAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = SPRING_SNAPPY.duration; interpolator = SPRING_SNAPPY
                addUpdateListener { m.apply(it.animatedValue as Float) }
                start()
            }
        } else {
            menuMorph = null
            card.pivotX = (a.centerX() - left).toFloat().coerceIn(0f, width.toFloat())
            card.pivotY = if (above) h.toFloat() else 0f
            card.alpha = 0f; card.scaleX = 0.25f; card.scaleY = 0.25f
            card.spring(SPRING_SNAPPY).alpha(1f).scaleX(1f).scaleY(1f).start()
        }
        return l
    }

    /** iOS 26 메뉴의 섹션 구분: 굵은 회색 띠 대신 위아래 여백이 있는 얇은 선 */
    private fun sectionGap() = View(this).apply {
        setBackgroundColor(pal.sep)
        layoutParams = llp(MATCH, max(1, dpi(0.5f))).apply { topMargin = dpi(6); bottomMargin = dpi(6); leftMargin = dpi(20); rightMargin = dpi(20) }
    }

    /** iOS 26 메뉴 줄: 아이콘이 글자 앞(왼쪽)에, 누르면 둥근 하이라이트 */
    private fun menuRow(item: MItem, indent: Boolean = true): View {
        val color = if (item.destructive) pal.red else pal.label
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(20), 0, dpi(18), 0)
            background = ripple(pal.ripple, android.graphics.drawable.InsetDrawable(roundRect(Color.WHITE, dp(14)), dpi(6), 0, dpi(6), 0))
            isEnabled = item.enabled
            alpha = if (item.enabled) 1f else 0.35f
            if (item.icon != 0) addView(icon(item.icon, color, dpi(20)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(14) })
            else if (indent) addView(View(context), llp(dpi(34), 1))
            addView(TextView(context).apply { text = item.label; sp(16f); setTextColor(color); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, llp(0, WRAP, 1f))
            setOnClickListener { haptic(); dismissMenu(); item.action() }
        }
    }

    /** 버튼 사각형 src 에서 메뉴 사각형 dst 로 모양을 바꾼다. 내용은 모양이 어느 정도 커진 뒤 나타난다 */
    private inner class MenuMorph(val card: GlassView, val body: View, val src: Rect, val dst: Rect,
                                  val r0: Float, val r1: Float, val anchor: View, val anchorAlpha: Float) {
        fun apply(p: Float) {
            val lp = card.layoutParams as FrameLayout.LayoutParams
            fun lerp(a: Int, b: Int) = (a + (b - a) * p).toInt()
            lp.leftMargin = lerp(src.left, dst.left)
            lp.topMargin = lerp(src.top, dst.top)
            lp.width = lerp(src.width(), dst.width()).coerceAtLeast(1)
            lp.height = lerp(src.height(), dst.height()).coerceAtLeast(1)
            card.layoutParams = lp
            card.cornerRadius = (r0 + (r1 - r0) * p.coerceIn(0f, 1f)).coerceAtMost(min(lp.width, lp.height) / 2f)
            body.alpha = ((p - 0.25f) / 0.45f).coerceIn(0f, 1f)
            // 내용은 모양에 맞춰 살짝 작게 시작
            val sc = 0.85f + 0.15f * p.coerceIn(0f, 1f)
            body.pivotX = (src.centerX() - dst.left).toFloat(); body.pivotY = (src.centerY() - dst.top).toFloat()
            body.scaleX = sc; body.scaleY = sc
            body.translationX = (lp.leftMargin - dst.left).toFloat() * -1f
            body.translationY = (lp.topMargin - dst.top).toFloat() * -1f
        }
    }
    private var menuMorph: MenuMorph? = null
    private var menuAnim: ValueAnimator? = null
    private var menuCloseAnim: ValueAnimator? = null

    private fun dismissMenu() {
        val l = menuLayer ?: return
        menuLayer = null
        l.isClickable = false
        val m = menuMorph
        menuMorph = null
        menuAnim?.cancel()
        if (m != null && m.anchor.isAttachedToWindow) {
            // 메뉴가 다시 버튼으로 줄어들어 돌아감
            val start = (m.card.layoutParams.width - m.src.width()).toFloat() / max(1, m.dst.width() - m.src.width())
            menuCloseAnim = ValueAnimator.ofFloat(start.coerceIn(0f, 1f), 0f).apply {
                duration = SPRING_SMOOTH.duration * 3 / 4; interpolator = SPRING_SMOOTH
                addUpdateListener { m.apply(it.animatedValue as Float) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        m.anchor.alpha = m.anchorAlpha
                        root.removeView(l)
                    }
                })
                start()
            }
            return
        }
        l.getChildAt(0)?.anim(160)?.scaleX(0.9f)?.scaleY(0.9f)?.start()
        l.anim(160).alpha(0f).withEndAction { root.removeView(l) }.start()
    }

    private fun dismissSheet() {
        val l = sheetLayer ?: return
        sheetLayer = null
        startEditorRender = null
        l.isClickable = false
        val dim = l.getChildAt(0)
        val panel = l.getChildAt(1)
        imm.hideSoftInputFromWindow(l.windowToken, 0)
        dim.anim(250).alpha(0f).start()
        animatePushBack(0f)
        panel.spring(SPRING_SMOOTH).translationY(panel.height.toFloat()).withEndAction { root.removeView(l) }.start()
    }

    // ── 시트가 열리면 뒤의 브라우저 전체가 둥근 카드로 살짝 물러난다 (iOS 페이지 시트) ──
    private var pushAmount = 0f
    private var pushAnim: ValueAnimator? = null
    private val pushOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, dp(12) * pushAmount + dp(0.01f))
        }
    }

    /** f: 0 = 원래 크기, 1 = 완전히 물러난 상태 */
    private fun setPushBack(f: Float) {
        pushAmount = f
        val sc = 1f - 0.075f * f
        val cx = root.width / 2f
        val cy = root.height / 2f + insetTop * 0.5f
        for (v in listOf<View>(content, barHolder, toolHolder)) {
            v.pivotX = cx - v.left; v.pivotY = cy - v.top
            v.scaleX = sc; v.scaleY = sc
        }
        // 물러난 카드 뒤는 검은 배경 (iOS 와 동일)
        root.setBackgroundColor(ArgbEvaluator().evaluate(f.coerceIn(0f, 1f), pal.grouped, Color.BLACK) as Int)
        content.outlineProvider = pushOutline
        content.clipToOutline = f > 0.001f
        content.invalidateOutline()
    }

    private fun animatePushBack(to: Float) {
        pushAnim?.cancel()
        pushAnim = ValueAnimator.ofFloat(pushAmount, to).apply {
            duration = SPRING_SMOOTH.duration; interpolator = SPRING_SMOOTH
            addUpdateListener { setPushBack(it.animatedValue as Float) }
            start()
        }
    }

    private fun item(label: String, icon: Int, enabled: Boolean = true, destructive: Boolean = false, action: () -> Unit) =
        MItem(label, icon, enabled, destructive, action)

    internal fun showMoreMenu() {
        val t = active ?: return
        val page = !t.showStart && t.url.isNotEmpty() && t.errorCode == null
        val fav = page && store.isFavorite(t.url)
        showMenu(moreBtn, listOf(
            listOf(
                item("공유…", R.drawable.ic_share, page) { share(t.url) },
                item(if (fav) "즐겨찾기에서 제거" else "즐겨찾기에 추가", if (fav) R.drawable.ic_star_fill else R.drawable.ic_star, page) { toggleFavorite(t) },
                item("읽기 목록에 추가", R.drawable.ic_glasses, page && !store.inReading(t.url)) {
                    store.addReading(t.title, t.url); toast("읽기 목록에 추가됨")
                },
                item("홈 화면에 추가", R.drawable.ic_add_square, page) { addToHome(t) },
                item("페이지에서 찾기", R.drawable.ic_search, page) { openFind() },
                item("프린트", R.drawable.ic_print, page) { print(t) },
            ),
            listOf(
                item("새로운 탭", R.drawable.ic_plus) { newTab(focus = true) },
                if (isPrivate) item("일반 탭으로 돌아가기", R.drawable.ic_tabs) { openNormal() }
                else item("새로운 개인 정보 보호 탭", R.drawable.ic_hand) { openPrivate() },
                item("모든 탭", R.drawable.ic_tabs) { openOverview() },
            ),
            listOfNotNull(
                item("즐겨찾기", R.drawable.ic_book) { openLibrary(0) },
                item("읽기 목록", R.drawable.ic_glasses) { openLibrary(1) },
                item("방문 기록", R.drawable.ic_clock) { openLibrary(2) },
                if (store.downloads.isNotEmpty()) item("다운로드", R.drawable.ic_download) { openDownloads() } else null,
            ),
            listOf(item("앞으로", R.drawable.ic_forward, canForward(t)) { goForward() }),
            listOf(item("설정", R.drawable.ic_gear) { openSettings() }),
        ))
    }

    private fun stepZoom(cur: Int, dir: Int): Int {
        val i = TEXT_ZOOMS.indexOfFirst { it >= cur }.let { if (it < 0) 3 else it }
        return TEXT_ZOOMS[(i + dir).coerceIn(0, TEXT_ZOOMS.lastIndex)]
    }

    private fun sizeRow(value: () -> Int, onStep: (Int) -> Unit): View {
        val pct = TextView(this).apply { text = "${value()}%"; sp(15f, medium = true); setTextColor(pal.label); gravity = Gravity.CENTER }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun btn(label: String, size: Float, dir: Int) = TextView(this).apply {
            text = label; sp(size); setTextColor(pal.label); gravity = Gravity.CENTER
            background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
            setOnClickListener { onStep(dir); pct.text = "${value()}%"; haptic() }
        }
        row.addView(btn("가", 14f, -1), llp(0, MATCH, 1f))
        row.addView(View(this).apply { setBackgroundColor(pal.sep) }, llp(max(1, dpi(0.5f)), dpi(26)))
        row.addView(pct, llp(0, MATCH, 1.1f))
        row.addView(View(this).apply { setBackgroundColor(pal.sep) }, llp(max(1, dpi(0.5f)), dpi(26)))
        row.addView(btn("가", 21f, 1), llp(0, MATCH, 1f))
        return row
    }

    internal fun showPageMenu() {
        val t = active ?: return
        if (t.showStart) return
        if (t.reader) return showReaderMenu(t)
        val host = hostOf(t.url)
        val zoom = sizeRow({ t.textZoom }) { dir ->
            t.textZoom = stepZoom(t.textZoom, dir)
            t.webView.settings.textZoom = t.textZoom
            settings.setZoom(host, t.textZoom)
        }
        val blocked = t.blocked.get()
        showMenu(pageMenuBtn, listOf(
            listOf(
                item("읽기 도구 보기", R.drawable.ic_reader, t.readerAvailable) { enterReader(t) },
                item("페이지 번역", R.drawable.ic_translate, t.errorCode == null) { translate(t) },
                item(if (speaking) "듣기 정지" else "페이지 듣기", R.drawable.ic_speaker) { listen(t) },
            ),
            listOf(
                item("툴바 가리기", R.drawable.ic_collapse) { setMinimized(true) },
                item(if (topBar) "하단 탭 막대 표시" else "상단 주소 막대 표시", if (topBar) R.drawable.ic_down else R.drawable.ic_up) { setTopBar(!topBar) },
                item("툴바 사용자화", R.drawable.ic_pencil) { openToolbarEditor() },
                if (t.desktop) item("모바일 웹 사이트 요청", R.drawable.ic_phone) { toggleDesktop(t) }
                else item("데스크탑 웹 사이트 요청", R.drawable.ic_desktop) { toggleDesktop(t) },
                item("웹 사이트 설정", R.drawable.ic_sliders) { openSiteSettings(t) },
            ),
            listOf(item(if (blocked > 0) "추적기 ${blocked}개 차단됨" else "개인 정보 보호 리포트", R.drawable.ic_shield) {
                val total = settings.blockedTotal + blockedSession.get()
                showAlert("개인 정보 보호 리포트",
                    (if (settings.preventTracking) "이 페이지에서 알려진 추적기 ${blocked}개를 차단했습니다.\n지금까지 총 ${total}개를 차단했습니다."
                     else "교차 사이트 추적 방지가 꺼져 있습니다. 설정에서 켤 수 있습니다."),
                    listOf(ABtn("확인", 1)))
            }),
        ), topRows = listOf(zoom))
    }

    private fun showReaderMenu(t: Tab) {
        val size = sizeRow({ settings.readerSize }) { dir -> settings.readerSize = stepZoom(settings.readerSize, dir); applyReaderStyle() }
        val themes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val dots = Reader.THEMES.mapIndexed { i, (_, bg, fg) ->
            FrameLayout(this).apply {
                addView(TextView(context).apply { text = "가"; sp(14f, bold = true); setTextColor(Color.parseColor(fg)); gravity = Gravity.CENTER }, flp(MATCH, MATCH))
                tag = bg
                setOnClickListener { settings.readerTheme = i; applyReaderStyle(); haptic(); (parent as ViewGroup).let { p -> for (k in 0 until p.childCount) styleDot(p.getChildAt(k), k == i) } }
            }
        }
        dots.forEachIndexed { i, d -> styleDot(d, i == readerTheme()); themes.addView(d, llp(dpi(34), dpi(34)).apply { marginStart = dpi(7); marginEnd = dpi(7) }) }
        showMenu(pageMenuBtn, listOf(
            Reader.FONTS.mapIndexed { i, (name, _) ->
                item(name, if (settings.readerFont == i) R.drawable.ic_check else 0) { settings.readerFont = i; applyReaderStyle() }
            },
            listOf(
                item(if (speaking) "듣기 정지" else "페이지 듣기", R.drawable.ic_speaker) { listen(t) },
                item("읽기 도구 가리기", R.drawable.ic_reader) { exitReader(t) },
                item(if (settings.autoReader(hostOf(t.url))) "자동 읽기 도구 끄기" else "이 웹 사이트에서 항상 사용", R.drawable.ic_sliders) {
                    settings.setAutoReader(hostOf(t.url), !settings.autoReader(hostOf(t.url)))
                },
            ),
        ), topRows = listOf(size, themes))
    }

    private fun styleDot(v: View, selected: Boolean) {
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(v.tag as String))
            setStroke(if (selected) dpi(2.5f) else max(1, dpi(0.8f)), if (selected) pal.blue else pal.sep)
        }
    }

    private fun toggleDesktop(t: Tab) {
        t.desktop = !t.desktop
        settings.setDesktop(hostOf(t.url), t.desktop)
        t.webView.settings.userAgentString = if (t.desktop) desktopUA else mobileUA
        t.webView.reload()
    }

    private fun toggleFavorite(t: Tab) {
        if (t.showStart || t.url.isEmpty()) return
        val added = store.toggleFavorite(t.title, t.url)
        toast(if (added) "즐겨찾기에 추가됨" else "즐겨찾기에서 제거됨")
    }

    private fun showAddressMenu() {
        val t = active ?: return
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        showMenu(capsule, listOf(listOfNotNull(
            if (!t.showStart) item("복사", R.drawable.ic_copy) { copy(t.url) } else null,
            if (pasted.isNotEmpty()) item("붙여넣고 이동", R.drawable.ic_paste) { navigate(pasted) } else null,
            item("모든 탭", R.drawable.ic_tabs) { openOverview() },
        )))
    }

    private fun showBackHistory() {
        val t = active ?: return
        val list = t.webView.copyBackForwardList()
        val cur = list.currentIndex
        val items = (cur - 1 downTo max(0, cur - 12)).map { i ->
            val h = list.getItemAtIndex(i)
            item(h.title?.ifBlank { null } ?: hostOf(h.url), 0) { t.webView.goBackOrForward(i - cur) }
        }.toMutableList()
        if (t.hasStart && !t.showStart) items += item("시작 페이지", R.drawable.ic_star) { t.showStart = true; syncUi(); updateOverlays() }
        if (items.isEmpty()) return
        haptic()
        showMenu(backView ?: capsule, listOf(items))
    }

    private fun showLinkMenu(link: String?, image: String?) {
        val sections = mutableListOf<List<MItem>>()
        val tabIdx = tabs.indexOf(active) + 1
        if (link != null) {
            sections += listOfNotNull(
                item("열기", R.drawable.ic_open) { navigate(link) },
                item("새로운 탭에서 열기", R.drawable.ic_tabs) { newTab(link, activate = false, index = tabIdx); toast("새로운 탭에서 열림") },
                if (!isPrivate) item("개인 정보 보호 탭에서 열기", R.drawable.ic_hand) { openPrivate(link) } else null,
                item("읽기 목록에 추가", R.drawable.ic_glasses) { store.addReading("", link); toast("읽기 목록에 추가됨") },
            )
            sections += listOf(
                item("링크 다운로드", R.drawable.ic_download) { download(link, mobileUA, null, null) },
                item("링크 복사", R.drawable.ic_copy) { copy(link) },
                item("공유…", R.drawable.ic_share) { share(link) },
            )
        }
        if (image != null) sections += listOf(
            item("이미지 열기", R.drawable.ic_image) { newTab(image, index = tabIdx) },
            item("이미지 저장", R.drawable.ic_download) { download(image, mobileUA, null, null) },
            item("이미지 복사", R.drawable.ic_copy) { copy(image) },
        )
        if (link != null) sections += listOf(
            item(if (settings.linkPreview) "미리보기 가리기" else "미리보기 보기", R.drawable.ic_eye_slash) { settings.linkPreview = !settings.linkPreview }
        )
        if (link != null && settings.linkPreview && root.height > dpi(560)) {
            val previewH = (root.height * 0.40f).toInt()
            val pTop = insetTop + dpi(12)
            val l = showMenu(null, sections, header = link, at = PointF(root.width / 2f, (pTop + previewH).toFloat()))
            addLinkPreview(l, link, pTop, previewH)
        } else {
            showMenu(null, sections, header = link ?: image, at = PointF(lastTouch.x, lastTouch.y))
        }
    }

    /** 링크를 길게 누르면 메뉴 위에 페이지 미리보기 (Safari 의 링크 미리보기) */
    @SuppressLint("SetJavaScriptEnabled")
    private fun addLinkPreview(l: FrameLayout, link: String, top: Int, h: Int) {
        val pw = WebView(this).apply {
            settings.javaScriptEnabled = this@MainActivity.settings.javascript
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            if (mobileUA.isNotEmpty()) settings.userAgentString = mobileUA
            setBackgroundColor(Color.WHITE)
            webViewClient = WebViewClient()
            loadUrl(link)
        }
        val r = dp(14)
        val card = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, r) }
            }
            clipToOutline = true
            elevation = dp(26)
            setBackgroundColor(Color.WHITE)
            addView(pw, flp(MATCH, MATCH))
            addView(View(context).apply { isClickable = true; setOnClickListener { dismissMenu(); navigate(link) } }, flp(MATCH, MATCH))
        }
        l.addView(card, flp(root.width - dpi(32), h).apply { leftMargin = dpi(16); topMargin = top })
        card.pivotY = h.toFloat()
        card.alpha = 0f; card.scaleX = 0.8f; card.scaleY = 0.8f
        card.spring(SPRING_SNAPPY).alpha(1f).scaleX(1f).scaleY(1f).start()
        l.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { pw.destroy() }
        })
    }

    private fun showRecentlyClosed(anchor: View) {
        if (closedTabs.isEmpty()) { toast("최근 닫은 탭이 없습니다"); return }
        showMenu(anchor, listOf(closedTabs.takeLast(10).reversed().map { s ->
            item(s.title, 0) { closedTabs.remove(s); if (overviewOpen) { newTab(s.url, activate = false); buildGrid() } else newTab(s.url) }
        }), header = "최근 닫은 탭")
    }

    // ════════════════════════════════ iOS 알림 ════════════════════════════════

    /** 한글 단어 중간에서 줄이 끊기지 않도록 글자 사이에 단어 결합 문자(U+2060)를 넣어 띄어쓰기에서만 줄바꿈 (iOS 와 동일) */
    private fun keepWords(text: String) = text.replace(Regex("(?<=[가-힣])(?=[가-힣?.!,])"), "\u2060")

    internal fun showAlert(title: String?, message: String?, buttons: List<ABtn>,
                           fields: List<Triple<String, String, Boolean>> = emptyList(), onCancel: (() -> Unit)? = null) {
        if (alertLayer != null) dismissAlert(false)
        val l = FrameLayout(this).apply { setBackgroundColor(0x40000000); isClickable = true }
        val card = GlassView(this).apply {
            cornerRadius = dp(34); tint = pal.menuGlass; dark = pal.dark; backdrop = content; elevation = dp(30); isClickable = true
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(22), dpi(22), dpi(22), dpi(18)) }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dpi(18)) }
        if (!title.isNullOrBlank()) head.addView(TextView(this).apply { text = title; sp(17f, bold = true); setTextColor(pal.label) })
        if (!message.isNullOrBlank()) head.addView(TextView(this).apply {
            text = keepWords(message); sp(15f); setTextColor(pal.label); setPadding(0, dpi(6), 0, 0); setLineSpacing(0f, 1.12f)
            maxLines = 12; ellipsize = TextUtils.TruncateAt.END
        })
        val edits = fields.map { (hintText, initial, password) ->
            EditText(this).apply {
                hint = hintText; setText(initial); setSingleLine(); textSize = 14f
                setTextColor(pal.label); setHintTextColor(pal.label3)
                background = roundRect(pal.fill, dp(20))
                setPadding(dpi(16), 0, dpi(16), 0)
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
                inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
            }.also { head.addView(it, llp(MATCH, dpi(40)).apply { topMargin = dpi(12) }) }
        }
        // iOS 26 알림 버튼: 캡슐. 선호(굵게) 버튼은 파란 채움 + 흰 글자, 나머지는 회색 채움
        fun btnView(b: ABtn) = TextView(this).apply {
            text = b.label; sp(17f, medium = true); gravity = Gravity.CENTER; maxLines = 1
            setTextColor(when (b.style) { 1 -> Color.WHITE; 2 -> pal.red; else -> pal.label })
            background = ripple(pal.ripple, roundRect(Color.WHITE, dp(24)), roundRect(if (b.style == 1) pal.blue else pal.fill, dp(24)))
            setOnClickListener { haptic(); dismissAlert(true); b.action(edits.map { it.text.toString() }) }
            pressable(0.96f)
        }
        box.addView(head)
        if (buttons.size == 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(btnView(buttons[0]), llp(0, dpi(48), 1f).apply { marginEnd = dpi(5) })
            row.addView(btnView(buttons[1]), llp(0, dpi(48), 1f).apply { marginStart = dpi(5) })
            box.addView(row)
        } else buttons.forEachIndexed { i, b ->
            box.addView(btnView(b), llp(MATCH, dpi(48)).apply { if (i > 0) topMargin = dpi(8) })
        }
        card.addView(box, flp(MATCH, WRAP))
        l.addView(card, flp(dpi(300), WRAP, Gravity.CENTER))
        root.addView(l, flp(MATCH, MATCH))
        alertLayer = l
        alertCard = card
        alertCancel = onCancel
        l.alpha = 0f
        l.anim(180).alpha(1f).start()
        card.scaleX = 1.18f; card.scaleY = 1.18f
        card.spring(SPRING_SNAPPY).scaleX(1f).scaleY(1f).start()
        edits.firstOrNull()?.let { e -> e.requestFocus(); e.selectAll(); e.post { imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT) } }
        applyImeOffset()
    }

    private fun dismissAlert(byButton: Boolean) {
        val l = alertLayer ?: return
        alertLayer = null
        alertCard = null
        val c = alertCancel
        alertCancel = null
        imm.hideSoftInputFromWindow(l.windowToken, 0)
        l.isClickable = false
        l.anim(160).alpha(0f).withEndAction { root.removeView(l) }.start()
        if (!byButton) c?.invoke()
    }

    // ════════════════════════════════ 시트 (공통) ════════════════════════════════

    @SuppressLint("ClickableViewAccessibility")
    private fun openSheet(titleText: String): SheetUi {
        dismissMenu()
        sheetLayer?.let { root.removeView(it) }
        sheetLayer = null
        if (editing) stopEditing()
        val l = FrameLayout(this)
        val dim = View(this).apply { setBackgroundColor(0x66000000); alpha = 0f; setOnClickListener { dismissSheet() } }
        l.addView(dim, flp(MATCH, MATCH))
        val r = dp(30)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(pal.grouped); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            elevation = dp(30)
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        head.addView(View(this).apply { background = roundRect(pal.label3, dp(3)) }, llp(dpi(36), dpi(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dpi(6) })
        val titleBar = FrameLayout(this)
        val title = TextView(this).apply { text = titleText; sp(17f, bold = true); setTextColor(pal.label) }
        // iOS 26 시트 툴바: 왼쪽 동작은 유리 캡슐 버튼, 오른쪽 '완료'는 파란 ✓ 원형 버튼
        val left = TextView(this).apply {
            sp(16f, medium = true); setTextColor(pal.label); setPadding(dpi(16), 0, dpi(16), 0); gravity = Gravity.CENTER; visibility = View.GONE
            background = ripple(pal.ripple, roundRect(Color.WHITE, dp(22)), roundRect(pal.fill, dp(22)))
            pressable(0.94f)
        }
        val done = FrameLayout(this).apply {
            background = ripple(0x33FFFFFF, oval(Color.WHITE), oval(pal.blue))
            contentDescription = "완료"
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_check); imageTintList = ColorStateList.valueOf(Color.WHITE); scaleType = ImageView.ScaleType.FIT_CENTER
            }, flp(dpi(18), dpi(18), Gravity.CENTER))
            setOnClickListener { dismissSheet() }
            pressable(0.9f)
        }
        titleBar.addView(title, flp(WRAP, WRAP, Gravity.CENTER))
        titleBar.addView(left, flp(WRAP, dpi(44), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dpi(16) })
        titleBar.addView(done, flp(dpi(44), dpi(44), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dpi(16) })
        head.addView(titleBar, llp(MATCH, dpi(58)))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dpi(8), 0, navBottom + dpi(24)) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body, flp(MATCH, WRAP)) }
        panel.addView(head, llp(MATCH, WRAP))
        panel.addView(scroll, llp(MATCH, 0, 1f))
        val panelH = (if (root.height > 0) root.height else resources.displayMetrics.heightPixels) - insetTop - dpi(10)
        l.addView(panel, flp(MATCH, panelH, Gravity.BOTTOM))
        root.addView(l, flp(MATCH, MATCH))
        sheetLayer = l

        // 헤더를 끌어내려 닫기
        var downY = 0f
        titleBar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_MOVE -> {
                    panel.translationY = max(0f, e.rawY - downY)
                    // 끌어내리는 만큼 뒤 화면이 다시 앞으로 나옴
                    pushAnim?.cancel()
                    setPushBack(1f - (panel.translationY / panelH).coerceIn(0f, 1f))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    if (panel.translationY > dp(110)) dismissSheet()
                    else { panel.spring(SPRING_SNAPPY).translationY(0f).start(); animatePushBack(1f) }
            }
            false
        }
        panel.translationY = panelH.toFloat()
        animatePushBack(1f)
        panel.spring(SPRING_SMOOTH).translationY(0f).start()
        dim.anim(280).alpha(1f).start()
        return SheetUi(l, head, title, left, body, scroll)
    }

    private fun emptyNote(text: String) = TextView(this).apply {
        this.text = text; sp(16f); setTextColor(pal.label2); gravity = Gravity.CENTER; setPadding(0, dpi(80), 0, 0)
    }

    private fun groupBox(rows: List<View>, color: Int = pal.cell) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(color, dp(24))
        outlineProvider = ViewOutlineProvider.BACKGROUND
        clipToOutline = true
        rows.forEach { addView(it) }
        layoutParams = llp(MATCH, WRAP).apply { leftMargin = dpi(16); rightMargin = dpi(16) }
    }

    private fun dayLabel(time: Long): String {
        if (DateUtils.isToday(time)) return "오늘"
        val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val c = Calendar.getInstance().apply { timeInMillis = time }
        if (y.get(Calendar.YEAR) == c.get(Calendar.YEAR) && y.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)) return "어제"
        return SimpleDateFormat("M월 d일 EEEE", Locale.KOREAN).format(c.time)
    }

    /** iOS 세그먼트 컨트롤: 선택 표시가 스프링으로 미끄러짐 */
    private fun segmented(labels: List<String>, initial: Int, onChange: (Int) -> Unit): FrameLayout {
        val box = FrameLayout(this).apply { background = roundRect(pal.fill, dp(22)); setPadding(dpi(3), dpi(3), dpi(3), dpi(3)) }
        val ind = View(this).apply { background = roundRect(pal.segSelected, dp(20)); elevation = dp(2) }
        box.addView(ind, flp(0, MATCH))
        // 라벨이 선택 표시(그림자) 위에 오도록 더 높은 z
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; elevation = dp(3) }
        var sel = initial
        labels.forEachIndexed { i, s ->
            row.addView(TextView(this).apply {
                text = s; sp(13f, medium = true); setTextColor(pal.label); gravity = Gravity.CENTER
                setOnClickListener {
                    if (sel == i) return@setOnClickListener
                    sel = i; haptic()
                    ind.spring(SPRING_SNAPPY).translationX(i * ind.width.toFloat()).start()
                    onChange(i)
                }
            }, llp(0, MATCH, 1f))
        }
        box.addView(row, flp(MATCH, MATCH))
        box.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ ->
            if (r - l == or_ - ol) return@addOnLayoutChangeListener
            val segW = (r - l - dpi(6)) / labels.size
            ind.layoutParams = flp(segW, MATCH)
            ind.translationX = sel * segW.toFloat()
        }
        return box
    }

    // ════════════════════════════════ 즐겨찾기 · 읽기 목록 · 방문 기록 ════════════════════════════════

    internal fun openLibrary(initial: Int) {
        val s = openSheet("")
        var seg = initial
        var query = ""
        lateinit var render: () -> Unit
        val (searchBox, _) = searchField("검색") { q -> query = q.lowercase(); render() }
        val segView = segmented(listOf("즐겨찾기", "읽기 목록", "방문 기록"), initial) { seg = it; render() }
        s.head.addView(segView, llp(MATCH, dpi(34)).apply { leftMargin = dpi(16); rightMargin = dpi(16); bottomMargin = dpi(8) })
        s.head.addView(searchBox, llp(MATCH, dpi(36)).apply { leftMargin = dpi(16); rightMargin = dpi(16); bottomMargin = dpi(6) })
        fun match(title: String, url: String) = query.isEmpty() || title.lowercase().contains(query) || url.lowercase().contains(query)
        fun at() = PointF(lastTouch.x, lastTouch.y)
        s.body.setOnTouchListener { _, e -> lastTouch.set(e.rawX, e.rawY); false }
        s.scroll.setOnTouchListener { _, e -> lastTouch.set(e.rawX, e.rawY); false }

        render = {
            s.title.text = listOf("즐겨찾기", "읽기 목록", "방문 기록")[seg]
            s.left.visibility = View.GONE
            s.body.removeAllViews()
            when (seg) {
                0 -> {
                    val list = store.favorites.filter { match(it.title, it.url) }
                    if (list.isEmpty()) s.body.addView(emptyNote("즐겨찾기가 없습니다"))
                    else s.body.addView(groupBox(list.mapIndexed { i, f ->
                        siteRow(f.title, f.url, i > 0, onLong = {
                            showMenu(null, listOf(
                                listOf(item("새로운 탭에서 열기", R.drawable.ic_tabs) { dismissSheet(); newTab(f.url) },
                                    item("링크 복사", R.drawable.ic_copy) { copy(f.url) }),
                                listOf(item("편집", R.drawable.ic_pencil) { editFavorite(f) { render() } },
                                    item("위로 이동", R.drawable.ic_up, store.favorites.indexOf(f) > 0) { store.moveFavorite(f, -1); render() },
                                    item("아래로 이동", R.drawable.ic_down, store.favorites.indexOf(f) < store.favorites.lastIndex) { store.moveFavorite(f, 1); render() }),
                                listOf(item("삭제", R.drawable.ic_trash, destructive = true) { store.removeFavorite(f.url); render() }),
                            ), header = f.title, at = at())
                        }) { dismissSheet(); navigate(f.url) }
                    }))
                }
                1 -> {
                    val list = store.reading.filter { match(it.title, it.url) }
                    if (list.isEmpty()) s.body.addView(emptyNote("읽기 목록이 비어 있습니다"))
                    else s.body.addView(groupBox(list.mapIndexed { i, r ->
                        siteRow(r.title, r.url, i > 0, subtitle = (if (r.read) "읽음 · " else "") + hostOf(r.url), dim = r.read, onLong = {
                            showMenu(null, listOf(
                                listOf(item(if (r.read) "읽지 않음으로 표시" else "읽음으로 표시", R.drawable.ic_glasses) { store.markRead(r.url, !r.read); render() },
                                    item("링크 복사", R.drawable.ic_copy) { copy(r.url) }),
                                listOf(item("삭제", R.drawable.ic_trash, destructive = true) { store.removeReading(r); render() }),
                            ), header = r.title, at = at())
                        }) { store.markRead(r.url); dismissSheet(); navigate(r.url) }
                    }))
                }
                else -> {
                    if (store.history.isNotEmpty() && !isPrivate) {
                        s.left.visibility = View.VISIBLE
                        s.left.text = "지우기"
                        s.left.setTextColor(pal.red)
                        s.left.setOnClickListener { showClearHistory(s.left) { render() } }
                    }
                    val list = store.history.filter { match(it.title, it.url) }.take(400)
                    if (list.isEmpty()) s.body.addView(emptyNote("방문 기록이 없습니다"))
                    list.groupBy { dayLabel(it.time) }.forEach { (day, visits) ->
                        s.body.addView(TextView(this).apply { text = day; sp(14f, bold = true); setTextColor(pal.label); setPadding(dpi(20), dpi(16), dpi(20), dpi(8)) })
                        s.body.addView(groupBox(visits.mapIndexed { i, v ->
                            siteRow(v.title, v.url, i > 0, onLong = {
                                showMenu(null, listOf(
                                    listOf(item("새로운 탭에서 열기", R.drawable.ic_tabs) { dismissSheet(); newTab(v.url) },
                                        item("링크 복사", R.drawable.ic_copy) { copy(v.url) }),
                                    listOf(item("삭제", R.drawable.ic_trash, destructive = true) { store.removeVisit(v); render() }),
                                ), header = v.title, at = at())
                            }) { dismissSheet(); navigate(v.url) }
                        }))
                    }
                }
            }
        }
        render()
    }

    private fun showClearHistory(anchor: View, after: () -> Unit) {
        val now = System.currentTimeMillis()
        val today = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        showMenu(anchor, listOf(listOf(
            item("지난 1시간", 0) { store.clearHistory(now - 3_600_000L); after() },
            item("오늘", 0) { store.clearHistory(today); after() },
            item("오늘과 어제", 0) { store.clearHistory(today - 86_400_000L); after() },
            item("모든 기록", 0, destructive = true) { clearAllData(); after() },
        )), header = "방문 기록 지우기")
    }

    private fun clearAllData() {
        store.clearHistory()
        closedTabs.clear()
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        tabs.forEach { it.webView.clearCache(true) }
        settings.clearSites()
        toast("방문 기록 및 데이터가 지워졌습니다")
    }

    private fun editFavorite(f: Store.Site, after: () -> Unit) {
        showAlert("즐겨찾기 편집", null, listOf(
            ABtn("취소"),
            ABtn("저장", 1) { v -> val u = toUrl(v[1]) ?: f.url; store.editFavorite(f, v[0], u); after() },
        ), fields = listOf(Triple("제목", f.title, false), Triple("URL", f.url, false)))
    }

    // ════════════════════════════════ 다운로드 ════════════════════════════════

    internal fun openDownloads() {
        val s = openSheet("다운로드")
        val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        s.left.text = "지우기"
        s.left.visibility = View.VISIBLE
        lateinit var render: () -> Unit
        s.left.setOnClickListener { store.downloads.clear(); store.save(); render() }
        var running = false
        render = {
            s.body.removeAllViews()
            running = false
            val rows = mutableListOf<View>()
            if (store.downloads.isNotEmpty()) runCatching {
                dm.query(DownloadManager.Query().setFilterById(*store.downloads.toLongArray()))?.use { c ->
                    val items = mutableListOf<Array<Any>>()
                    while (c.moveToNext()) {
                        items += arrayOf(
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)),
                            c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)) ?: "",
                            c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                            c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)))
                    }
                    items.sortByDescending { it[0] as Long }
                    items.forEachIndexed { i, a ->
                        val id = a[0] as Long; val name = a[1] as String; val st = a[2] as Int
                        val done = a[3] as Long; val total = a[4] as Long
                        val sub = when (st) {
                            DownloadManager.STATUS_SUCCESSFUL -> "완료 · " + Formatter.formatShortFileSize(this, max(done, total))
                            DownloadManager.STATUS_FAILED -> "실패"
                            DownloadManager.STATUS_PAUSED -> "일시 정지됨"
                            else -> { running = true; Formatter.formatShortFileSize(this, done) + (if (total > 0) " / " + Formatter.formatShortFileSize(this, total) else "") }
                        }
                        rows += downloadRow(name, sub, i > 0, st == DownloadManager.STATUS_SUCCESSFUL,
                            onOpen = { openDownloaded(dm, id) },
                            onDelete = { dm.remove(id); store.removeDownload(id); render() })
                    }
                }
            }
            if (rows.isEmpty()) s.body.addView(emptyNote("다운로드 항목 없음")) else s.body.addView(groupBox(rows))
            s.left.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        }
        render()
        val tick = object : Runnable {
            override fun run() { if (sheetLayer === s.layer) { if (running) render(); main.postDelayed(this, 800) } }
        }
        main.postDelayed(tick, 800)
    }

    private fun downloadRow(name: String, sub: String, sep: Boolean, done: Boolean, onOpen: () -> Unit, onDelete: () -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (sep) wrap.addView(separator(dpi(64)))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(16), 0, dpi(16), 0)
            background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
            setOnClickListener { if (done) onOpen() }
            setOnLongClickListener { v -> haptic(); showMenu(v, listOf(listOf(item("삭제", R.drawable.ic_trash, destructive = true) { onDelete() }))); true }
        }
        val ic = FrameLayout(this).apply { background = roundRect(pal.fill, dp(8)) }
        ic.addView(ImageView(this).apply { setImageResource(R.drawable.ic_download); imageTintList = ColorStateList.valueOf(pal.blue); scaleType = ImageView.ScaleType.CENTER }, flp(MATCH, MATCH))
        row.addView(ic, llp(dpi(34), dpi(34)).apply { marginEnd = dpi(14) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = name; sp(16f); setTextColor(pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
        texts.addView(TextView(this).apply { text = sub; sp(13f); setTextColor(pal.label2) })
        row.addView(texts, llp(0, WRAP, 1f))
        wrap.addView(row, llp(MATCH, dpi(58)))
        return wrap
    }

    private fun openDownloaded(dm: DownloadManager, id: Long) {
        try {
            val uri = dm.getUriForDownloadedFile(id) ?: return toast("파일을 찾을 수 없습니다")
            val mime = dm.getMimeTypeForDownloadedFile(id) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
            toast("이 파일을 열 수 있는 앱이 없습니다")
        }
    }

    // ════════════════════════════════ 설정 ════════════════════════════════

    private fun settingRow(label: String, value: String? = null, color: Int = pal.label, chevron: Boolean = false,
                           trailing: View? = null, onClick: ((View) -> Unit)? = null): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), 0, dpi(14), 0)
            minimumHeight = dpi(52)
            if (onClick != null) { background = ripple(pal.ripple, ColorDrawable(Color.WHITE)); setOnClickListener { v -> onClick(v) } }
            addView(TextView(context).apply { text = label; sp(16f); setTextColor(color); maxLines = 2 }, llp(0, WRAP, 1f))
            if (value != null) addView(TextView(context).apply { text = value; sp(16f); setTextColor(pal.label2); maxLines = 1; setPadding(dpi(8), 0, dpi(4), 0) })
            if (chevron) addView(icon(R.drawable.ic_forward, pal.label3, dpi(14)))
            if (trailing != null) addView(trailing)
        }
    }

    private fun switchRow(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
        settingRow(label, trailing = IosSwitch(this, on, onChange).apply { offColor = pal.fill })

    private fun settingsGroup(target: LinearLayout, header: String?, footer: String?, vararg rows: View) {
        if (header != null) target.addView(TextView(this).apply {
            text = header; sp(13f); setTextColor(pal.label2); setPadding(dpi(32), dpi(20), dpi(32), dpi(7))
        }) else target.addView(View(this), llp(MATCH, dpi(18)))
        val list = mutableListOf<View>()
        rows.forEachIndexed { i, r -> if (i > 0) list += separator(dpi(16)); list += r }
        target.addView(groupBox(list))
        if (footer != null) target.addView(TextView(this).apply {
            text = footer; sp(13f); setTextColor(pal.label2); setPadding(dpi(32), dpi(7), dpi(32), 0); setLineSpacing(0f, 1.1f)
        })
    }

    private fun choiceMenu(anchor: View, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        showMenu(anchor, listOf(options.mapIndexed { i, o -> item(o, if (i == selected) R.drawable.ic_check else 0) { onPick(i) } }))
    }

    internal fun openSettings() {
        val s = openSheet("설정")
        lateinit var render: () -> Unit
        render = {
            val y = s.scroll.scrollY
            s.body.removeAllViews()
            val b = s.body
            settingsGroup(b, "검색", null,
                settingRow("검색 엔진", settings.engine.name, chevron = true) { v ->
                    choiceMenu(v, Engine.ALL.map { it.name }, Engine.ALL.indexOf(settings.engine)) { settings.engine = Engine.ALL[it]; render() }
                },
                switchRow("검색 엔진 제안", settings.suggestions) { settings.suggestions = it })
            settingsGroup(b, "일반", null,
                switchRow("팝업 차단", settings.blockPopups) { v ->
                    settings.blockPopups = v
                    tabs.forEach { it.webView.settings.javaScriptCanOpenWindowsAutomatically = !v }
                },
                switchRow("링크 미리보기", settings.linkPreview) { settings.linkPreview = it },
                switchRow("웹 사이트 색상 표시", settings.siteColor) { settings.siteColor = it; applyStatusColor() })
            settingsGroup(b, "탭", null,
                settingRow("탭 막대 위치", if (topBar) "상단" else "하단", chevron = true) { v ->
                    choiceMenu(v, listOf("하단", "상단"), if (topBar) 1 else 0) { setTopBar(it == 1); render() }
                },
                settingRow("툴바 사용자화", if (classic) "클래식" else "간결", chevron = true) { openToolbarEditor() },
                settingRow("탭 닫기", when (settings.autoCloseDays) { 1 -> "하루 후"; 7 -> "일주일 후"; 30 -> "한 달 후"; else -> "수동으로" }, chevron = true) { v ->
                    val days = listOf(0, 1, 7, 30)
                    choiceMenu(v, listOf("수동으로", "하루 후", "일주일 후", "한 달 후"), days.indexOf(settings.autoCloseDays).coerceAtLeast(0)) {
                        settings.autoCloseDays = days[it]; render()
                    }
                })
            settingsGroup(b, "개인 정보 보호 및 보안",
                "교차 사이트 추적 방지는 제3자 쿠키를 거부하고 알려진 광고·분석 추적기의 요청을 차단합니다.",
                switchRow("교차 사이트 추적 방지", settings.preventTracking) { v ->
                    settings.preventTracking = v; blockTrackers = v
                    tabs.forEach { runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(it.webView, !v) } }
                },
                switchRow("모든 쿠키 차단", settings.blockAllCookies) { v ->
                    settings.blockAllCookies = v; CookieManager.getInstance().setAcceptCookie(!v)
                },
                switchRow("사기성 웹 사이트 경고", settings.safeBrowsing) { v ->
                    settings.safeBrowsing = v
                    if (Build.VERSION.SDK_INT >= 26) tabs.forEach { it.webView.settings.safeBrowsingEnabled = v }
                })
            settingsGroup(b, null, null,
                settingRow("방문 기록 및 웹 사이트 데이터 지우기", color = pal.blue) {
                    showAlert("방문 기록 및 데이터 지우기", "방문 기록, 쿠키 및 기타 브라우징 데이터가 지워집니다.",
                        listOf(ABtn("취소"), ABtn("지우기", 2) { clearAllData() }))
                })
            val camera = settings.perm(Settings.CAMERA); val mic = settings.perm(Settings.MIC); val loc = settings.perm(Settings.LOCATION)
            fun permRow(label: String, kind: String, cur: Perm) = settingRow(label, cur.label, chevron = true) { v ->
                choiceMenu(v, Perm.values().map { it.label }, cur.ordinal) { settings.setPerm(kind, Perm.values()[it]); render() }
            }
            settingsGroup(b, "웹 사이트 설정", null,
                settingRow("페이지 확대/축소", "${settings.defaultZoom}%", chevron = true) { v ->
                    choiceMenu(v, TEXT_ZOOMS.map { "$it%" }, TEXT_ZOOMS.indexOf(settings.defaultZoom)) { settings.defaultZoom = TEXT_ZOOMS[it]; render() }
                },
                switchRow("데스크탑 웹 사이트 요청", settings.desktopAll) { settings.desktopAll = it },
                permRow("카메라", Settings.CAMERA, camera),
                permRow("마이크", Settings.MIC, mic),
                permRow("위치", Settings.LOCATION, loc))
            settingsGroup(b, "고급", null,
                switchRow("JavaScript", settings.javascript) { v ->
                    settings.javascript = v; tabs.forEach { it.webView.settings.javaScriptEnabled = v; it.webView.reload() }
                })
            val ver = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: ""
            b.addView(TextView(this).apply {
                text = "Glass $ver · Chromium $chromeVersion"; sp(13f); setTextColor(pal.label2); gravity = Gravity.CENTER
                setPadding(0, dpi(24), 0, dpi(8))
            })
            s.scroll.post { s.scroll.scrollTo(0, y) }
        }
        render()
    }

    internal fun setTopBar(v: Boolean) {
        if (settings.topBar == v) return
        settings.topBar = v
        if (minimized) setMinimized(false)
        applyLayout()
        applyStatusColor()
        // 새 위치에서 유리 바가 미끄러져 들어옴
        if (!overviewShowing) {
            barHolder.alpha = 0f
            barHolder.translationY = barTy() + dp(46) * (if (v) -1 else 1)
            barHolder.spring(SPRING_SNAPPY).alpha(1f).translationY(barTy()).start()
        }
    }

    internal fun setBarStyle(style: Int) {
        if (settings.barStyle == style) return
        settings.barStyle = style
        if (minimized) setMinimized(false)
        rebuildToolbar()
        barHolder.translationY = barTy()
    }

    // ════════════════════════════════ 툴바 사용자화 ════════════════════════════════

    /** 위치(상단/하단), 스타일(간결/클래식), 버튼 추가·제거·순서 변경. 바뀔 때마다 실제 툴바와 미리보기가 즉시 갱신된다 */
    internal fun openToolbarEditor() {
        val s = openSheet("툴바 사용자화")
        lateinit var render: () -> Unit
        fun current() = if (classic) settings.classicItems else settings.compactItems
        fun save(list: List<String>) {
            if (classic) settings.classicItems = list else settings.compactItems = list
            rebuildToolbar()
            barHolder.translationY = barTy()
            render()
        }
        fun buttonCount(list: List<String>) = list.count { it != Settings.ADDRESS }
        val limit = { if (classic) Settings.MAX_CLASSIC else Settings.MAX_COMPACT }

        s.left.text = "재설정"
        s.left.visibility = View.VISIBLE
        s.left.setOnClickListener {
            if (classic) settings.classicItems = Settings.DEFAULT_CLASSIC else settings.compactItems = Settings.DEFAULT_COMPACT
            rebuildToolbar(); barHolder.translationY = barTy(); render(); haptic()
        }

        render = {
            val y = s.scroll.scrollY
            val b = s.body
            b.removeAllViews()
            b.addView(toolbarPreview(), llp(MATCH, dpi(210)).apply { leftMargin = dpi(16); rightMargin = dpi(16); topMargin = dpi(6) })

            fun check(label: String, on: Boolean, action: () -> Unit) =
                settingRow(label, trailing = if (on) icon(R.drawable.ic_check, pal.blue, dpi(18)) else null) { action(); render(); haptic() }
            settingsGroup(b, "위치", null,
                check("하단", !topBar) { setTopBar(false) },
                check("상단", topBar) { setTopBar(true) })
            settingsGroup(b, "스타일",
                if (classic) "주소창과 버튼 줄이 분리됩니다. 상단 위치에서는 주소창이 위, 툴바가 아래에 놓입니다."
                else "주소창 양옆에 유리 버튼을 둡니다. 버튼이 많을수록 주소창이 좁아집니다.",
                check("간결", !classic) { setBarStyle(0) },
                check("클래식", classic) { setBarStyle(1) })

            val list = current().toMutableList()
            b.addView(TextView(this).apply {
                text = "툴바에 있는 항목"; sp(13f); setTextColor(pal.label2); setPadding(dpi(32), dpi(20), dpi(32), dpi(7))
            })
            b.addView(toolListBox(list) { save(it) })
            b.addView(TextView(this).apply {
                text = "≡ 를 끌어서 순서를 바꿉니다. 주소창과 더 보기(···)는 뺄 수 없습니다."
                sp(13f); setTextColor(pal.label2); setPadding(dpi(32), dpi(7), dpi(32), 0); setLineSpacing(0f, 1.1f)
            })

            val full = buttonCount(list) >= limit()
            val avail = Settings.TOOL_IDS.filter { it !in list }
            val rows = avail.map { id ->
                val tl = toolOf(id)
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dpi(16), 0, dpi(16), 0); minimumHeight = dpi(48)
                    background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
                    alpha = if (full) 0.4f else 1f
                    addView(roundSign(true), llp(dpi(22), dpi(22)).apply { marginEnd = dpi(14) })
                    addView(icon(tl.icon, pal.label, dpi(20)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(12) })
                    addView(TextView(context).apply { text = tl.label; sp(16f); setTextColor(pal.label) }, llp(0, WRAP, 1f))
                    setOnClickListener {
                        if (full) { toast("버튼은 최대 ${limit()}개까지 넣을 수 있습니다"); return@setOnClickListener }
                        val l = current().toMutableList()
                        val at = l.indexOf(Settings.MORE).let { if (it < 0) l.size else it }
                        l.add(at, id)
                        haptic()
                        save(l)
                    }
                }
            }
            if (rows.isNotEmpty()) settingsGroup(b, "추가할 수 있는 항목",
                if (classic) "클래식 툴바에는 최대 ${Settings.MAX_CLASSIC}개를 넣을 수 있습니다." else "간결 스타일에서는 주소창 옆에 최대 ${Settings.MAX_COMPACT}개를 넣을 수 있습니다.",
                *rows.toTypedArray())
            s.scroll.post { s.scroll.scrollTo(0, y) }
        }
        render()
    }

    /** 빨간 빼기 / 초록 더하기 원 */
    private fun roundSign(plus: Boolean) = FrameLayout(this).apply {
        background = oval(if (plus) (if (pal.dark) 0xFF30D158.toInt() else 0xFF34C759.toInt()) else pal.red)
        addView(View(context).apply { background = roundRect(Color.WHITE, dp(1)) }, flp(dpi(11), dpi(2), Gravity.CENTER))
        if (plus) addView(View(context).apply { background = roundRect(Color.WHITE, dp(1)) }, flp(dpi(2), dpi(11), Gravity.CENTER))
    }

    /** 현재 툴바 항목 목록. 손잡이를 끌면 다른 줄이 비켜나며 순서가 바뀐다 */
    @SuppressLint("ClickableViewAccessibility")
    private fun toolListBox(list: MutableList<String>, onChange: (List<String>) -> Unit): View {
        val rowH = dpi(48)
        val box = FrameLayout(this).apply { background = roundRect(pal.cell, dp(24)); clipChildren = false; clipToPadding = false }
        val rows = ArrayList<View>()
        list.forEachIndexed { i, id ->
            val tl = toolOf(id)
            val required = id == Settings.ADDRESS || id == Settings.MORE
            val row = FrameLayout(this).apply { setBackgroundColor(pal.cell); translationY = (i * rowH).toFloat() }
            val inner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(16), 0, dpi(6), 0) }
            if (required) inner.addView(View(this), llp(dpi(22), dpi(22)).apply { marginEnd = dpi(14) })
            else inner.addView(roundSign(false).apply {
                setOnClickListener { haptic(); onChange(list.filter { it != id }) }
            }, llp(dpi(22), dpi(22)).apply { marginEnd = dpi(14) })
            inner.addView(icon(tl.icon, if (id == Settings.ADDRESS) pal.label2 else pal.label, dpi(20)).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dpi(12) })
            inner.addView(TextView(this).apply { text = tl.label; sp(16f); setTextColor(pal.label) }, llp(0, WRAP, 1f))
            val handle = TextView(this).apply { text = "≡"; sp(24f); setTextColor(pal.label3); gravity = Gravity.CENTER }
            inner.addView(handle, llp(dpi(48), MATCH))
            row.addView(inner, flp(MATCH, MATCH))
            if (i < list.lastIndex) row.addView(View(this).apply { setBackgroundColor(pal.sep) }, flp(MATCH, max(1, dpi(0.5f)), Gravity.BOTTOM).apply { leftMargin = dpi(52) })
            box.addView(row, flp(MATCH, rowH))
            rows += row

            var startY = 0f
            var target = i
            handle.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent.requestDisallowInterceptTouchEvent(true)
                        startY = e.rawY; target = i
                        row.bringToFront(); row.elevation = dp(8)
                        row.anim(160).scaleX(1.03f).scaleY(1.03f).start()
                        haptic()
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dy = e.rawY - startY
                        row.translationY = (i * rowH + dy).coerceIn(-rowH * 0.3f, (list.lastIndex + 0.3f) * rowH)
                        val nt = (i + Math.round(dy / rowH)).coerceIn(0, list.lastIndex)
                        if (nt != target) {
                            target = nt
                            haptic()
                            rows.forEachIndexed { j, r ->
                                if (j == i) return@forEachIndexed
                                val slot = when {
                                    j in (i + 1)..target -> j - 1
                                    j in target until i -> j + 1
                                    else -> j
                                }
                                r.anim(220).translationY((slot * rowH).toFloat()).start()
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        row.anim(220).scaleX(1f).scaleY(1f).translationY((target * rowH).toFloat()).withEndAction {
                            row.elevation = 0f
                            if (target != i) { val l = list.toMutableList(); l.add(target, l.removeAt(i)); onChange(l) }
                        }.start()
                    }
                }
                true
            }
        }
        box.layoutParams = llp(MATCH, rowH * list.size).apply { leftMargin = dpi(16); rightMargin = dpi(16) }
        box.outlineProvider = ViewOutlineProvider.BACKGROUND
        return box
    }

    /** 현재 구성 그대로 그린 미리보기 (진짜 유리, 가짜 웹페이지 위) */
    private fun toolbarPreview(): View {
        val frame = FrameLayout(this).apply {
            background = roundRect(pal.cell, dp(16)); outlineProvider = ViewOutlineProvider.BACKGROUND; clipToOutline = true
        }
        val bg = SampleBackdrop(this, pal.dark)
        frame.addView(bg, flp(MATCH, MATCH))
        fun glass(r: Float) = GlassView(this).apply { cornerRadius = r; tint = pal.glass; dark = pal.dark; backdrop = bg; elevation = dp(6) }
        fun glyph(res: Int, size: Int, color: Int = pal.label) = ImageView(this).apply {
            setImageResource(res); imageTintList = ColorStateList.valueOf(color); scaleType = ImageView.ScaleType.CENTER
            layoutParams = flp(dpi(size), dpi(size), Gravity.CENTER)
        }
        val addr = glass(dp(22)).apply {
            addView(TextView(context).apply {
                text = "example.com"; sp(14f, medium = true); setTextColor(pal.label); gravity = Gravity.CENTER
            }, flp(MATCH, MATCH))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(10), 0, dpi(10), 0); clipChildren = false }
        if (classic) {
            row.addView(addr, llp(0, dpi(44), 1f))
            val tb = glass(dp(22))
            val inner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            settings.classicItems.forEach { id -> inner.addView(glyph(toolOf(id).icon, 40), llp(0, dpi(40), 1f)) }
            tb.addView(inner, flp(MATCH, MATCH))
            val tbWrap = FrameLayout(this).apply { setPadding(dpi(10), 0, dpi(10), 0); clipChildren = false }
            tbWrap.addView(tb, flp(MATCH, dpi(44)))
            frame.addView(tbWrap, flp(MATCH, dpi(44), Gravity.BOTTOM).apply { bottomMargin = dpi(10) })
            frame.addView(row, flp(MATCH, dpi(44), if (topBar) Gravity.TOP else Gravity.BOTTOM).apply {
                if (topBar) topMargin = dpi(10) else bottomMargin = dpi(62)
            })
        } else {
            val items = settings.compactItems
            val n = items.count { it != Settings.ADDRESS }
            val size = when { n <= 2 -> 44; n == 3 -> 40; else -> 38 }
            items.forEachIndexed { i, id ->
                val v = if (id == Settings.ADDRESS) addr else glass(dp(size / 2f)).apply { addView(glyph(toolOf(id).icon, size)) }
                row.addView(v, (if (id == Settings.ADDRESS) llp(0, dpi(44), 1f) else llp(dpi(size), dpi(size))).apply { if (i > 0) marginStart = dpi(6) })
            }
            frame.addView(row, flp(MATCH, dpi(44), if (topBar) Gravity.TOP else Gravity.BOTTOM).apply {
                if (topBar) topMargin = dpi(10) else bottomMargin = dpi(10)
            })
        }
        return frame
    }

    /** 이 웹 사이트 설정 (가가 메뉴) */
    private fun openSiteSettings(t: Tab) {
        val host = hostOf(t.url)
        val s = openSheet(host)
        lateinit var render: () -> Unit
        render = {
            s.body.removeAllViews()
            settingsGroup(s.body, "${host} 설정", null,
                switchRow("읽기 도구 자동 사용", settings.autoReader(host)) { settings.setAutoReader(host, it) },
                switchRow("데스크탑 웹 사이트 요청", settings.desktop(host)) { v -> if (v != t.desktop) toggleDesktop(t) else settings.setDesktop(host, v) },
                settingRow("페이지 확대/축소", "${settings.zoom(host)}%", chevron = true) { v ->
                    choiceMenu(v, TEXT_ZOOMS.map { "$it%" }, TEXT_ZOOMS.indexOf(settings.zoom(host))) {
                        settings.setZoom(host, TEXT_ZOOMS[it]); t.textZoom = TEXT_ZOOMS[it]; t.webView.settings.textZoom = t.textZoom; render()
                    }
                })
            fun permRow(label: String, kind: String) = settingRow(label, settings.sitePerm(host, kind).label, chevron = true) { v ->
                choiceMenu(v, Perm.values().map { it.label }, settings.sitePerm(host, kind).ordinal) { settings.setSitePerm(host, kind, Perm.values()[it]); render() }
            }
            settingsGroup(s.body, "권한", null, permRow("카메라", Settings.CAMERA), permRow("마이크", Settings.MIC), permRow("위치", Settings.LOCATION))
        }
        render()
    }

    // ════════════════════════════════ 공유 · 프린트 · 홈 화면 ════════════════════════════════

    private fun print(t: Tab) {
        val pm = getSystemService(PRINT_SERVICE) as PrintManager
        val name = t.title.ifBlank { hostOf(t.url) }
        val wv = if (t.reader) readerView else t.webView
        pm.print(name, wv.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
    }

    private fun addToHome(t: Tab) {
        val sm = getSystemService(ShortcutManager::class.java)
        if (sm == null || !sm.isRequestPinShortcutSupported) { toast("이 런처는 홈 화면 바로가기를 지원하지 않습니다"); return }
        val url = t.url
        showAlert("홈 화면에 추가", "홈 화면에서 이 웹 사이트에 빠르게 접근할 수 있도록 아이콘이 추가됩니다.", listOf(
            ABtn("취소"),
            ABtn("추가", 1) { v ->
                val name = v[0].ifBlank { hostOf(url) }
                IconCache.load(this, hostOf(url)) { bmp ->
                    val src = bmp ?: t.favicon?.takeIf { it.width >= 64 } ?: letterBitmap(name, url, 192)
                    val icon = Bitmap.createScaledBitmap(src, 192, 192, true)
                    val info = ShortcutInfo.Builder(this, "site:" + url.hashCode())
                        .setShortLabel(name.take(24))
                        .setIcon(Icon.createWithBitmap(icon))
                        .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url), this, MainActivity::class.java))
                        .build()
                    runCatching { sm.requestPinShortcut(info, null) }
                }
            },
        ), fields = listOf(Triple("이름", t.title.ifBlank { hostOf(url) }.take(30), false)))
    }

    private fun share(url: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
        if (Build.VERSION.SDK_INT < 33) toast("복사됨")
    }

    // ════════════════════════════════ 개인 정보 보호 브라우징 ════════════════════════════════

    private fun openPrivate(url: String? = null) {
        if (Build.VERSION.SDK_INT < 28) {
            showAlert("개인 정보 보호 브라우징", "이 기능은 Android 9 이상에서 사용할 수 있습니다.", listOf(ABtn("확인", 1)))
            return
        }
        val i = Intent(this, PrivateActivity::class.java).putExtra(EXTRA_NEW_TAB, url == null)
        if (url != null) i.setAction(Intent.ACTION_VIEW).data = Uri.parse(url)
        startActivity(i)
    }

    private fun openNormal() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** 개인 정보 보호 탭을 모두 닫고 이 프로세스의 쿠키·저장소·캐시를 지운 뒤 종료 */
    private fun closePrivate() {
        tabs.forEach { it.webView.clearCache(true); it.webView.clearHistory() }
        WebStorage.getInstance().deleteAllData()
        CookieManager.getInstance().removeAllCookies {
            CookieManager.getInstance().flush()
            finishAndRemoveTask()
            main.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 400)
        }
    }

    // ════════════════════════════════ 탭 개요 ════════════════════════════════

    private fun rectOf(v: View): Rect {
        val loc = IntArray(2); v.getLocationInWindow(loc)
        val rl = IntArray(2); root.getLocationInWindow(rl)
        val x = loc[0] - rl[0]; val y = loc[1] - rl[1]
        return Rect(x, y, x + (v.width * v.scaleX).toInt(), y + (v.height * v.scaleY).toInt())
    }

    /** 현재 페이지가 보이는 영역 */
    private fun contentRect(): Rect {
        if (topBar) return Rect(0, insetTop + barArea, root.width, max(insetTop + barArea + 1, root.height - navBottom))
        val bottom = (barHolder.top + barHolder.translationY - dp(6)).toInt().coerceAtMost(root.height)
        return Rect(0, insetTop, root.width, max(insetTop + 1, bottom))
    }

    private fun capture(done: (Bitmap?) -> Unit) {
        val t = active ?: return done(null)
        val r = contentRect()
        if (r.width() <= 0 || r.height() <= 0) return done(null)
        val rl = IntArray(2); root.getLocationInWindow(rl)
        val src = Rect(r.left + rl[0], r.top + rl[1], r.right + rl[0], r.bottom + rl[1])
        val bmp = Bitmap.createBitmap(max(1, src.width() / 2), max(1, src.height() / 2), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, src, bmp, { res ->
                if (res == PixelCopy.SUCCESS) { t.thumb = bmp; done(bmp) } else done(t.thumb)
            }, main)
        } catch (_: Throwable) { done(t.thumb) }
    }

    internal fun openOverview() {
        if (overviewOpen || tabs.isEmpty()) return
        if (editing) stopEditing()
        if (finding) closeFind()
        dismissMenu()
        haptic()
        capture { bmp -> showOverview(bmp) }
    }

    internal fun showOverview(bmp: Bitmap?) {
        overviewSearch.setText("")
        buildGrid()
        overview.visibility = View.VISIBLE
        overview.alpha = 0f
        overviewBar.translationY = dp(100)
        barHolder.anim(200).alpha(0f).translationY(dp(30) * (if (topBar) -1 else 1)).withEndAction { barHolder.visibility = View.INVISIBLE }.start()
        overviewShowing = true
        updateToolRow()
        applyStatusColor()
        overviewScroll.post {
            val idx = groupTabs().indexOf(active)
            overviewCards.getChildAt(max(0, idx) / colsFor())?.let { overviewScroll.scrollTo(0, max(0, it.top - overviewScroll.height / 4)) }
            overviewScroll.post {
                val thumb = cardThumbs[active]
                var i = 0
                cardThumbs.values.forEach { v ->
                    val cell = v.parent as View
                    if (v !== thumb) {
                        cell.alpha = 0f; cell.scaleX = 0.9f; cell.scaleY = 0.9f
                        cell.spring(SPRING_SMOOTH).alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(60L + i * 25L).start()
                    }
                    i++
                }
                overview.anim(240).alpha(1f).start()
                overviewBar.spring(SPRING_SNAPPY).translationY(0f).start()
                if (thumb != null && bmp != null) {
                    thumb.alpha = 0f
                    fly(bmp, contentRect(), rectOf(thumb), opening = true) { thumb.alpha = 1f }
                }
            }
        }
    }

    private fun closeOverview(select: Tab?, animate: Boolean = true) {
        if (!overviewOpen) return
        imm.hideSoftInputFromWindow(overviewSearch.windowToken, 0)
        overviewSearch.clearFocus()
        val target = select ?: active ?: groupTabs().firstOrNull() ?: tabs.first()
        if (target !== active) activate(target)
        val thumb = cardThumbs[target]
        barHolder.visibility = View.VISIBLE
        barHolder.spring(SPRING_SNAPPY).alpha(1f).translationY(barTy()).start()
        overviewShowing = false
        updateToolRow()
        scheduleTone(450)
        overviewBar.anim(200).translationY(dp(100)).start()
        val endAll = {
            overview.visibility = View.GONE
            overviewCards.removeAllViews()
            cardThumbs.clear()
            applyStatusColor()
        }
        val bmp = target.thumb
        if (animate && thumb != null && bmp != null) {
            val card = rectOf(thumb)
            thumb.alpha = 0f
            fly(bmp, contentRect(), card, opening = false) {}
            overview.anim(300).alpha(0f).withEndAction(endAll).start()
        } else {
            overview.anim(if (animate) 220 else 0).alpha(0f).withEndAction(endAll).start()
        }
        setMinimized(false)
        syncUi()
        updateOverlays()
    }

    private fun newTabFromOverview() {
        val t = newTab(activate = false)
        activate(t)
        overview.anim(220).alpha(0f).withEndAction { overview.visibility = View.GONE; overviewCards.removeAllViews(); cardThumbs.clear(); applyStatusColor() }.start()
        barHolder.visibility = View.VISIBLE
        barHolder.spring(SPRING_SNAPPY).alpha(1f).translationY(barTy()).start()
        overviewShowing = false
        updateToolRow()
        scheduleTone(450)
        overviewBar.anim(200).translationY(dp(100)).start()
        root.postDelayed({ startEditing() }, 240)
    }

    private fun switchGroup(g: String) {
        currentGroup = g
        val list = groupTabs()
        if (list.isEmpty()) { newTab(activate = false, group = g).also { activate(it) } }
        else activate(list.maxByOrNull { it.lastViewed }!!)
        if (overviewOpen) buildGrid()
    }

    private fun uniqueGroupName(base: String): String {
        var n = base.ifBlank { "탭 그룹" }
        var i = 2
        while (n in groups) n = "${base.ifBlank { "탭 그룹" }} ${i++}"
        return n
    }

    internal fun showOverviewMenu() {
        val anchor = overviewTitle.parent.parent as View
        val groupItems = mutableListOf<MItem>()
        groupItems += item(defaultGroupName(), if (currentGroup.isEmpty()) R.drawable.ic_check else R.drawable.ic_tabs) { switchGroup("") }
        groups.forEach { g -> groupItems += item(g, if (g == currentGroup) R.drawable.ic_check else R.drawable.ic_group) { switchGroup(g) } }
        val manage = mutableListOf(
            item("새로운 빈 탭 그룹", R.drawable.ic_plus) {
                showAlert("새로운 탭 그룹", null, listOf(ABtn("취소"), ABtn("저장", 1) { v ->
                    val n = uniqueGroupName(v[0].trim()); groups += n; switchGroup(n)
                }), fields = listOf(Triple("이름", "", false)))
            })
        if (currentGroup.isNotEmpty()) {
            val g = currentGroup
            manage += item("이름 변경", R.drawable.ic_pencil) {
                showAlert("탭 그룹 이름 변경", null, listOf(ABtn("취소"), ABtn("저장", 1) { v ->
                    val n = v[0].trim()
                    if (n.isNotEmpty() && n != g && n !in groups) {
                        groups[groups.indexOf(g)] = n
                        tabs.filter { it.group == g }.forEach { it.group = n }
                        currentGroup = n
                        buildGrid()
                    }
                }), fields = listOf(Triple("이름", g, false)))
            }
            manage += item("탭 그룹 삭제", R.drawable.ic_trash, destructive = true) {
                showAlert("‘$g’ 탭 그룹을 삭제하겠습니까?", "이 그룹의 탭이 모두 닫힙니다.", listOf(ABtn("취소"), ABtn("삭제", 2) {
                    tabs.filter { it.group == g }.forEach { t -> pages.removeView(t.webView); t.webView.destroy(); tabs.remove(t) }
                    groups.remove(g)
                    active = null
                    switchGroup("")
                }))
            }
        }
        val count = groupTabs().size
        showMenu(anchor, listOf(
            groupItems,
            manage,
            listOf(
                if (isPrivate) item("일반 탭으로 돌아가기", R.drawable.ic_tabs) { openNormal() }
                else item("개인 정보 보호", R.drawable.ic_hand) { openPrivate() },
            ),
            listOf(
                item("제목으로 정렬", R.drawable.ic_sort) { sortGroup { it.title.ifBlank { hostOf(it.url) }.lowercase() } },
                item("웹 사이트로 정렬", R.drawable.ic_sort) { sortGroup { hostOf(it.url) } },
            ),
            listOf(item(if (isPrivate) "개인 정보 보호 탭 모두 닫기" else "${count}개의 탭 모두 닫기", R.drawable.ic_close, destructive = true) {
                if (isPrivate) { closePrivate(); return@item }
                groupTabs().forEach { t ->
                    if (!t.showStart) closedTabs.add(Store.Site(t.title, t.url))
                    pages.removeView(t.webView); t.webView.destroy(); tabs.remove(t)
                }
                active = null
                newTab()
                closeOverview(active, animate = false)
            }),
        ))
    }

    private fun sortGroup(key: (Tab) -> String) {
        val g = groupTabs().sortedBy(key)
        tabs.removeAll(g)
        tabs.addAll(g)
        buildGrid()
    }

    private fun colsFor(): Int = if ((if (root.width > 0) root.width else resources.displayMetrics.widthPixels) > dpi(600)) 3 else 2

    private fun buildGrid() {
        overviewCards.removeAllViews()
        cardThumbs.clear()
        overviewTitle.text = groupLabel()
        val q = overviewSearch.text.toString().trim().lowercase()
        val list = groupTabs().filter { q.isEmpty() || it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
        val w = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val cols = colsFor()
        val side = dpi(18); val gap = dpi(16)
        val colW = (w - side * 2 - gap * (cols - 1)) / cols
        val thumbH = (colW * 1.36f).toInt()
        if (list.isEmpty() && q.isNotEmpty()) {
            overviewCards.addView(emptyNote("일치하는 탭 없음"))
            return
        }
        list.chunked(cols).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(side, 0, side, 0); clipChildren = false; clipToPadding = false }
            chunk.forEachIndexed { i, t -> row.addView(makeCard(t, thumbH), llp(colW, WRAP).apply { if (i > 0) marginStart = gap }) }
            overviewCards.addView(row, llp(MATCH, WRAP).apply { bottomMargin = dpi(18) })
        }
    }

    private fun showCardMenu(t: Tab, anchor: View, cell: View) {
        val moveTargets = (listOf("") + groups).filter { it != t.group }
        showMenu(anchor, listOf(
            listOfNotNull(
                if (!t.showStart) item("링크 복사", R.drawable.ic_copy) { copy(t.url) } else null,
                if (!t.showStart) item("공유…", R.drawable.ic_share) { share(t.url) } else null,
                if (!t.showStart) item("탭 복제", R.drawable.ic_duplicate) { newTab(t.url, activate = false, index = tabs.indexOf(t) + 1, group = t.group); buildGrid() } else null,
                item("탭 그룹으로 이동", R.drawable.ic_group) {
                    showMenu(anchor, listOf(
                        moveTargets.map { g -> item(groupLabel(g).let { if (g.isEmpty()) "탭" else it }, if (g.isEmpty()) R.drawable.ic_tabs else R.drawable.ic_group) { moveToGroup(t, g) } },
                        listOf(item("새로운 탭 그룹", R.drawable.ic_plus) {
                            showAlert("새로운 탭 그룹", null, listOf(ABtn("취소"), ABtn("저장", 1) { v ->
                                val n = uniqueGroupName(v[0].trim()); groups += n; moveToGroup(t, n)
                            }), fields = listOf(Triple("이름", "", false)))
                        }),
                    ), header = "탭 그룹으로 이동")
                },
            ),
            listOf(
                item("다른 탭 모두 닫기", R.drawable.ic_close, groupTabs().size > 1, destructive = true) {
                    groupTabs().filter { it !== t }.forEach { o ->
                        if (!o.showStart) closedTabs.add(Store.Site(o.title, o.url))
                        pages.removeView(o.webView); o.webView.destroy(); tabs.remove(o)
                    }
                    activate(t); buildGrid()
                },
                item("탭 닫기", R.drawable.ic_close, destructive = true) { closeFromOverview(t, cell, -1) },
            ),
        ), header = if (t.showStart) "시작 페이지" else t.title.ifBlank { hostOf(t.url) })
    }

    private fun moveToGroup(t: Tab, g: String) {
        val wasActive = t === active
        val from = t.group
        t.group = g
        if (wasActive) {
            val rest = tabs.filter { it.group == from }
            active = null
            if (rest.isNotEmpty()) activate(rest.maxByOrNull { it.lastViewed }!!) else { currentGroup = from; newTab(group = from) }
        }
        toast("‘${groupLabel(g).let { if (g.isEmpty()) "탭" else it }}’(으)로 이동됨")
        buildGrid()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeCard(t: Tab, thumbH: Int): View {
        val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        val radius = dp(13)
        val thumb = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, radius) }
            }
            clipToOutline = true
            elevation = dp(5)
            setBackgroundColor(if (t.showStart) pal.startBg else if (t.thumb == null) pal.cell else Color.WHITE)
        }
        val bmp = t.thumb
        if (bmp != null) thumb.addView(TopCropImageView(this).apply { setImageBitmap(bmp) }, flp(MATCH, MATCH))
        else if (!t.showStart) thumb.addView(siteIcon(this, pal, t.url, t.title, dpi(52), dp(12)), flp(dpi(52), dpi(52), Gravity.CENTER))
        if (t === active) thumb.foreground = GradientDrawable().apply { cornerRadius = radius; setStroke(dpi(3), pal.blue) }
        val close = FrameLayout(this).apply {
            addView(View(context).apply { background = oval(0x8C000000.toInt()) }, flp(dpi(24), dpi(24), Gravity.CENTER))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_close); imageTintList = ColorStateList.valueOf(Color.WHITE); scaleType = ImageView.ScaleType.FIT_CENTER
            }, flp(dpi(11), dpi(11), Gravity.CENTER))
            setOnClickListener { closeFromOverview(t, cell, -1) }
        }
        thumb.addView(close, flp(dpi(40), dpi(40), Gravity.TOP or Gravity.END))
        cell.addView(thumb, llp(MATCH, thumbH))

        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dpi(4), dpi(8), dpi(4), 0) }
        if (!t.showStart) {
            val fav = t.favicon
            if (fav != null) titleRow.addView(ImageView(this).apply { setImageBitmap(fav) }, llp(dpi(15), dpi(15)).apply { marginEnd = dpi(6) })
            else titleRow.addView(siteIcon(this, pal, t.url, t.title, dpi(15), dp(4)), llp(dpi(15), dpi(15)).apply { marginEnd = dpi(6) })
        }
        titleRow.addView(TextView(this).apply {
            text = if (t.showStart) "시작 페이지" else t.title.ifBlank { hostOf(t.url) }
            sp(12.5f, medium = true); setTextColor(pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, llp(WRAP, WRAP))
        cell.addView(titleRow, llp(MATCH, WRAP))
        cardThumbs[t] = thumb

        // 탭 = 열기, 좌우 스와이프 = 닫기, 길게 = 메뉴
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var dragging = false
        var longFired = false
        val longPress = Runnable { longFired = true; haptic(); cell.spring(SPRING_SNAPPY).scaleX(1f).scaleY(1f).start(); showCardMenu(t, thumb, cell) }
        thumb.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; dragging = false; longFired = false
                    cell.anim(120).scaleX(0.96f).scaleY(0.96f).start()
                    main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!dragging && !longFired && abs(dx) > slop) { dragging = true; main.removeCallbacks(longPress); cell.parent.requestDisallowInterceptTouchEvent(true) }
                    if (dragging) { cell.translationX = dx; cell.alpha = 1f - min(abs(dx) / cell.width, 1f) * 0.8f }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    val dx = e.rawX - downX
                    if (longFired) Unit
                    else if (dragging && abs(dx) > cell.width * 0.35f) closeFromOverview(t, cell, if (dx > 0) 1 else -1)
                    else if (dragging) cell.spring(SPRING_SNAPPY).translationX(0f).alpha(1f).scaleX(1f).scaleY(1f).start()
                    else { cell.spring(SPRING_BOUNCY).scaleX(1f).scaleY(1f).start(); closeOverview(t) }
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    cell.spring(SPRING_SNAPPY).translationX(0f).alpha(1f).scaleX(1f).scaleY(1f).start()
                }
            }
            true
        }
        return cell
    }

    private fun closeFromOverview(t: Tab, cell: View, dir: Int) {
        haptic()
        cell.anim(220).translationX(dir * cell.width * 1.1f).alpha(0f).withEndAction {
            val before = cardThumbs.mapValues { rectOf(it.value.parent as View) }
            val wasLast = groupTabs().size == 1
            closeTab(t)
            if (wasLast) { closeOverview(active, animate = false); return@withEndAction }
            buildGrid()
            overviewCards.post {
                // 남은 카드가 새 위치로 미끄러져 들어감 (FLIP)
                cardThumbs.forEach { (tab, v) ->
                    val c = v.parent as View
                    val old = before[tab] ?: return@forEach
                    val now = rectOf(c)
                    c.translationX = (old.left - now.left).toFloat()
                    c.translationY = (old.top - now.top).toFloat()
                    c.spring(SPRING_SNAPPY).translationX(0f).translationY(0f).start()
                }
            }
        }.start()
    }

    /** 페이지 ↔ 카드 확대/축소 전환: 비트맵을 균일 스케일 + 아래쪽 클립 + 모서리 반경으로 보간 */
    private fun fly(bmp: Bitmap, full: Rect, card: Rect, opening: Boolean, onEnd: () -> Unit) {
        val fw = full.width().toFloat(); val fh = full.height().toFloat()
        if (fw <= 0 || card.width() <= 0) return onEnd()
        val s = card.width() / fw
        val clipEnd = (card.height() / s).coerceAtMost(fh)
        val rEnd = dp(13) / s
        var clipH = fh
        var rad = 0f
        val fl = FrameLayout(this).apply {
            pivotX = 0f; pivotY = 0f
            elevation = dp(10)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, clipH.toInt().coerceAtLeast(1), rad) }
            }
            clipToOutline = true
            addView(TopCropImageView(context).apply { setImageBitmap(bmp) }, flp(MATCH, MATCH))
        }
        root.addView(fl, flp(full.width(), full.height()).apply { leftMargin = full.left; topMargin = full.top })
        fun apply(p: Float) {
            fl.scaleX = 1f + (s - 1f) * p
            fl.scaleY = fl.scaleX
            fl.translationX = (card.left - full.left) * p
            fl.translationY = (card.top - full.top) * p
            clipH = (fh + (clipEnd - fh) * p).coerceIn(clipEnd, fh)
            rad = rEnd * p.coerceIn(0f, 1f)
            fl.invalidateOutline()
        }
        apply(if (opening) 0f else 1f)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = SPRING_SMOOTH.duration
            interpolator = SPRING_SMOOTH
            addUpdateListener { val f = it.animatedValue as Float; apply(if (opening) f else 1f - f) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { root.removeView(fl); onEnd() }
            })
        }.start()
    }

    // ════════════════════════════════ 알림 알약 ════════════════════════════════

    /** iOS 스타일 알림 알약 (상단에서 내려옴) */
    private fun toast(msg: String) {
        val p = GlassView(this).apply { cornerRadius = dp(22); tint = pal.menuGlass; dark = pal.dark; backdrop = content; elevation = dp(16) }
        p.addView(TextView(this).apply { text = msg; sp(14f, medium = true); setTextColor(pal.label); setPadding(dpi(20), dpi(12), dpi(20), dpi(12)); maxLines = 2 }, flp(WRAP, WRAP))
        root.addView(p, flp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = insetTop + dpi(8) + if (topBar) barArea else 0 })
        p.alpha = 0f; p.translationY = -dp(40); p.scaleX = 0.8f; p.scaleY = 0.8f
        p.spring(SPRING_SNAPPY).alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).start()
        root.postDelayed({ p.anim(260).alpha(0f).translationY(-dp(30)).withEndAction { root.removeView(p) }.start() }, 1700)
    }
}
