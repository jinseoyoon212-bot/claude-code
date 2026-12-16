package dev.glass.browser

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.LayoutTransition
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * iOS 26 Safari 와 같은 구조·동작의 UI. 페이지 렌더링만 Android System WebView(Chromium).
 */
class MainActivity : Activity() {

    companion object {
        private const val REQ_FILE = 41
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private val TEXT_ZOOMS = intArrayOf(50, 75, 85, 100, 115, 125, 150, 175, 200, 250, 300)
        private const val PLACEHOLDER = "검색 또는 웹 사이트 이름 입력"
        private const val THEME_JS = "(function(){var m=document.querySelector('meta[name=\"theme-color\"]');" +
            "var c=m&&m.content;if(!c){var b=document.body||document.documentElement;c=getComputedStyle(b).backgroundColor;}return c;})()"
    }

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
    }

    private class MItem(val label: String, val icon: Int, val enabled: Boolean = true,
                        val destructive: Boolean = false, val action: () -> Unit)

    private lateinit var pal: Palette
    private lateinit var store: Store
    internal val tabs = mutableListOf<Tab>()
    internal var active: Tab? = null
    private val closedUrls = ArrayList<String>()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // ── 뷰 ──
    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var pages: FrameLayout
    private lateinit var statusStrip: View
    private lateinit var startPage: ScrollView
    private lateinit var startList: LinearLayout
    private lateinit var suggestScroll: ScrollView
    private lateinit var suggestList: LinearLayout
    private lateinit var errorView: LinearLayout
    private lateinit var errorDescText: TextView

    private lateinit var barHolder: FrameLayout
    private lateinit var fullRow: LinearLayout
    private lateinit var backBtn: GlassView
    private lateinit var backIcon: ImageView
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
    private lateinit var moreBtn: GlassView
    private lateinit var cancelBtn: GlassView
    private lateinit var miniBar: GlassView
    private lateinit var miniText: TextView
    private lateinit var findRow: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView

    private lateinit var overview: FrameLayout
    private lateinit var overviewScroll: ScrollView
    private lateinit var overviewGrid: LinearLayout
    private lateinit var overviewBar: LinearLayout
    private lateinit var overviewTitle: TextView
    private val cardThumbs = LinkedHashMap<Tab, View>()

    private var layer: FrameLayout? = null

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
    private val lastTouchRoot = PointF()
    private val overlayWanted = HashMap<View, Boolean>()
    private var suggestTask: Runnable? = null
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var mobileUA = ""
    private var desktopUA = ""
    private val imm by lazy { getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager }

    private fun flp(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)
    private fun llp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun haptic() = root.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    private val overviewOpen get() = overview.visibility == View.VISIBLE

    // ════════════════════════════════ 생명주기 ════════════════════════════════

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        pal = Palette(dark, Build.VERSION.SDK_INT >= 31)
        store = Store(this)

        val defaultUA = runCatching { WebSettings.getDefaultUserAgent(this) }.getOrNull().orEmpty()
        mobileUA = defaultUA.replace("; wv", "").replace(Regex(" Version/[\\d.]+"), "")
        val chrome = Regex("Chrome/([\\d.]+)").find(defaultUA)?.groupValues?.get(1) ?: "131.0.0.0"
        desktopUA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"

        buildUi()
        setupWindow()
        restoreTabs()
        handleIntent(intent)
        if (tabs.isEmpty()) newTab()
        if (active == null) activate(tabs.first())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme in listOf("http", "https")) {
            if (overviewOpen) closeOverview(null, animate = false)
            newTab(data.toString())
        }
    }

    override fun onPause() {
        super.onPause()
        saveTabs()
        store.save()
        CookieManager.getInstance().flush()
        tabs.forEach { it.webView.onPause() }
    }

    override fun onResume() {
        super.onResume()
        tabs.forEach { it.webView.onResume() }
    }

    override fun onDestroy() {
        tabs.forEach { it.webView.destroy() }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val t = active
        when {
            customView != null -> hideCustomView()
            layer != null -> dismissLayer()
            finding -> closeFind()
            overviewOpen -> closeOverview(active)
            editing -> stopEditing()
            minimized -> setMinimized(false)
            t != null && canBack(t) -> goBack()
            else -> moveTaskToBack(true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_FILE) {
            fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
            fileCallback = null
        } else super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        root.post {
            if (overviewOpen) buildGrid()
            if (startPage.visibility == View.VISIBLE) renderStartPage(false)
        }
    }

    // ════════════════════════════════ 창 / 인셋 ════════════════════════════════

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

    private fun applyInsets() {
        statusStrip.layoutParams.height = insetTop
        statusStrip.requestLayout()
        val kb = max(0, imeBottom - navBottom)
        pages.setPadding(0, insetTop, 0, if (editing || finding) 0 else kb)
        val overlayBottom = max(navBottom, imeBottom) + dpi(84)
        startList.setPadding(0, insetTop + dpi(8), 0, overlayBottom)
        suggestList.setPadding(0, insetTop + dpi(8), 0, overlayBottom)
        errorView.setPadding(dpi(36), insetTop, dpi(36), navBottom + dpi(80))
        (barHolder.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBottom + dpi(8)
        barHolder.requestLayout()
        (overviewBar.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBottom + dpi(8)
        overviewBar.requestLayout()
        overviewGrid.setPadding(0, insetTop + dpi(16), 0, navBottom + dpi(90))
        applyImeOffset()
    }

    private fun applyImeOffset() {
        if (overviewOpen) return
        val kb = max(0, imeBottom - navBottom)
        barHolder.translationY = -kb.toFloat()
        // 웹페이지 입력창에 타이핑 중이면 바가 입력창을 가리지 않도록 숨김 (Safari 와 동일)
        val typingInPage = kb > dpi(80) && !editing && !finding
        barHolder.visibility = if (typingInPage) View.INVISIBLE else View.VISIBLE
    }

    private fun applyStatusColor() {
        val t = active
        val color = when {
            overviewOpen -> pal.grouped
            t == null -> pal.bg
            editing && userTyped && edit.text.isNotEmpty() -> pal.bg
            editing || t.showStart -> pal.startBg
            t.errorCode != null -> pal.bg
            else -> t.themeColor ?: Color.WHITE
        }
        statusStrip.setBackgroundColor(color)
        setLightStatusBar(Color.luminance(color) > 0.5f)
    }

    // ════════════════════════════════ UI 구성 ════════════════════════════════

    private fun glassButton(radius: Float, backdropView: View = content, onClick: () -> Unit) = GlassView(this).apply {
        cornerRadius = radius
        tint = pal.glass
        dark = pal.dark
        backdrop = backdropView
        elevation = dp(8)
        foreground = ripple(pal.ripple, roundRect(Color.WHITE, radius))
        isClickable = true
        setOnClickListener { onClick() }
        pressable(0.9f)
    }

    private fun glassCircle(icon: Int, backdropView: View = content, onClick: () -> Unit): GlassView = glassButton(dp(25), backdropView, onClick).apply {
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

    private fun buildUi() {
        root = FrameLayout(this).apply { setBackgroundColor(pal.grouped); clipChildren = false }
        content = FrameLayout(this)
        root.addView(content, flp(MATCH, MATCH))

        pages = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        content.addView(pages, flp(MATCH, MATCH))

        errorView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(pal.bg)
            visibility = View.GONE
            isClickable = true
        }
        errorView.addView(TextView(this).apply {
            text = "페이지를 열 수 없음"; sp(24f, bold = true); setTextColor(pal.label); gravity = Gravity.CENTER
        })
        errorDescText = TextView(this).apply { sp(16f); setTextColor(pal.label2); gravity = Gravity.CENTER; setPadding(0, dpi(10), 0, 0); setLineSpacing(0f, 1.15f) }
        errorView.addView(errorDescText)
        content.addView(errorView, flp(MATCH, MATCH))

        startPage = ScrollView(this).apply { setBackgroundColor(pal.startBg); clipToPadding = false; isVerticalScrollBarEnabled = false; visibility = View.GONE }
        startList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        startPage.addView(startList, flp(MATCH, WRAP))
        content.addView(startPage, flp(MATCH, MATCH))

        suggestScroll = ScrollView(this).apply { setBackgroundColor(pal.bg); visibility = View.GONE; isVerticalScrollBarEnabled = false }
        suggestList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        suggestScroll.addView(suggestList, flp(MATCH, WRAP))
        content.addView(suggestScroll, flp(MATCH, MATCH))

        buildOverview()
        content.addView(overview, flp(MATCH, MATCH))

        statusStrip = View(this)
        content.addView(statusStrip, flp(MATCH, 0, Gravity.TOP))

        buildBar()
        root.addView(barHolder, flp(MATCH, WRAP, Gravity.BOTTOM))
        setContentView(root)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildBar() {
        barHolder = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }

        // ─── 기본 바: [‹] [ AA  도메인  ↻ ] [···] ───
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
        backBtn = glassCircle(R.drawable.ic_back) { goBack() }
        backIcon = backBtn.getChildAt(0) as ImageView
        backBtn.setOnLongClickListener { showBackHistory(); true }

        capsule = GlassView(this).apply {
            cornerRadius = dp(25); tint = pal.glass; dark = pal.dark; backdrop = content; elevation = dp(8)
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

        // 주소창 제스처: 탭 = 입력, 좌우 = 탭 전환, 위로 = 모든 탭, 길게 = 복사/붙여넣기
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { startEditing(); return true }
            override fun onLongPress(e: MotionEvent) { haptic(); showAddressMenu() }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) > abs(vy) * 1.2f && abs(vx) > dp(350)) { swipeTab(if (vx < 0) 1 else -1); return true }
                if (vy < -dp(500) && abs(vy) > abs(vx)) { openOverview(); return true }
                return false
            }
        })
        normalBox.setOnTouchListener { _, e -> gd.onTouchEvent(e); true }

        editBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), 0, dpi(8), 0); visibility = View.GONE
        }
        editBox.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); imageTintList = ColorStateList.valueOf(pal.label2); scaleType = ImageView.ScaleType.FIT_CENTER
        }, llp(dpi(17), dpi(17)).apply { marginEnd = dpi(8) })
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
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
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

        moreBtn = glassCircle(R.drawable.ic_ellipsis) { showMoreMenu() }
        cancelBtn = glassCircle(R.drawable.ic_close) { stopEditing() }.apply { visibility = View.GONE }

        fullRow.addView(backBtn, llp(dpi(50), dpi(50)).apply { marginEnd = dpi(8) })
        fullRow.addView(capsule, llp(0, dpi(50), 1f))
        fullRow.addView(moreBtn, llp(dpi(50), dpi(50)).apply { marginStart = dpi(8) })
        fullRow.addView(cancelBtn, llp(dpi(50), dpi(50)).apply { marginStart = dpi(8) })
        fullRow.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width / 2f; v.pivotY = v.height.toFloat() }
        barHolder.addView(fullRow, flp(MATCH, dpi(50), Gravity.BOTTOM))

        // ─── 스크롤 시 축소된 주소 알약 ───
        miniBar = glassButton(dp(17)) { setMinimized(false) }.apply { visibility = View.GONE; elevation = dp(6) }
        miniText = TextView(this).apply { sp(13f, medium = true); setTextColor(pal.label); maxLines = 1; gravity = Gravity.CENTER; setPadding(dpi(18), 0, dpi(18), 0) }
        miniBar.addView(miniText, flp(WRAP, MATCH))
        barHolder.addView(miniBar, flp(WRAP, dpi(34), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        // ─── 페이지에서 찾기 (키보드 바로 위) ───
        findRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(12), 0, dpi(12), 0); visibility = View.GONE; clipChildren = false; clipToPadding = false
        }
        val findCapsule = GlassView(this).apply { cornerRadius = dp(25); tint = pal.glass; dark = pal.dark; backdrop = content; elevation = dp(8) }
        val findInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(16), 0, dpi(4), 0) }
        findInner.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); imageTintList = ColorStateList.valueOf(pal.label2); scaleType = ImageView.ScaleType.FIT_CENTER
        }, llp(dpi(17), dpi(17)).apply { marginEnd = dpi(8) })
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
                    if (q.isEmpty()) { active?.webView?.clearMatches(); findCount.text = "" } else active?.webView?.findAllAsync(q)
                }
            })
            setOnEditorActionListener { _, _, _ -> active?.webView?.findNext(true); true }
        }
        findInner.addView(findInput, llp(0, MATCH, 1f))
        findInner.addView(findCount)
        findInner.addView(smallIcon(R.drawable.ic_up) { active?.webView?.findNext(false) }, llp(dpi(40), dpi(40)))
        findInner.addView(smallIcon(R.drawable.ic_down) { active?.webView?.findNext(true) }, llp(dpi(40), dpi(40)))
        findCapsule.addView(findInner, flp(MATCH, MATCH))
        val findDone = glassButton(dp(25)) { closeFind() }.apply {
            addView(TextView(context).apply { text = "완료"; sp(16f, bold = true); setTextColor(pal.blue); gravity = Gravity.CENTER; setPadding(dpi(20), 0, dpi(20), 0) }, flp(WRAP, MATCH))
        }
        findRow.addView(findCapsule, llp(0, dpi(50), 1f))
        findRow.addView(findDone, llp(WRAP, dpi(50)).apply { marginStart = dpi(8) })
        barHolder.addView(findRow, flp(MATCH, dpi(50), Gravity.BOTTOM))
    }

    private fun buildOverview() {
        overview = FrameLayout(this).apply { setBackgroundColor(pal.grouped); visibility = View.GONE; isClickable = true }
        overviewScroll = ScrollView(this).apply { clipToPadding = false; isVerticalScrollBarEnabled = false }
        overviewGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        overviewScroll.addView(overviewGrid, flp(MATCH, WRAP))
        overview.addView(overviewScroll, flp(MATCH, MATCH))

        // 개요의 유리 버튼은 카드 스크롤 영역을 배경으로 굴절 (자기 자신을 포함하지 않음)
        overviewBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(12), 0, dpi(12), 0); clipChildren = false; clipToPadding = false }
        val plus = glassCircle(R.drawable.ic_plus, overviewScroll) { newTabFromOverview() }
        overviewTitle = TextView(this).apply { sp(16f, bold = true); setTextColor(pal.label); gravity = Gravity.CENTER; setPadding(dpi(18), 0, dpi(6), 0) }
        val titleBtn = glassButton(dp(25), overviewScroll) { showOverviewMenu() }
        val titleInner = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dpi(16), 0) }
        titleInner.addView(overviewTitle, llp(WRAP, MATCH))
        titleInner.addView(ImageView(this).apply { setImageResource(R.drawable.ic_down); imageTintList = ColorStateList.valueOf(pal.label2); scaleType = ImageView.ScaleType.FIT_CENTER }, llp(dpi(14), dpi(14)))
        titleBtn.addView(titleInner, flp(WRAP, MATCH))
        val done = glassButton(dp(25), overviewScroll) { closeOverview(active) }.apply {
            addView(TextView(context).apply { text = "완료"; sp(16f, bold = true); setTextColor(pal.blue); gravity = Gravity.CENTER; setPadding(dpi(20), 0, dpi(20), 0) }, flp(WRAP, MATCH))
        }
        overviewBar.addView(plus, llp(dpi(50), dpi(50)))
        overviewBar.addView(View(this), llp(0, 1, 1f))
        overviewBar.addView(titleBtn, llp(WRAP, dpi(50)))
        overviewBar.addView(View(this), llp(0, 1, 1f))
        overviewBar.addView(done, llp(WRAP, dpi(50)))
        overview.addView(overviewBar, flp(MATCH, dpi(50), Gravity.BOTTOM))
    }

    // ════════════════════════════════ 탭 ════════════════════════════════

    internal fun newTab(url: String? = null, activate: Boolean = true, focus: Boolean = false,
                        index: Int = tabs.size, lazy: Boolean = false, popup: Boolean = false): Tab {
        val t = Tab(WebView(this))
        configureWebView(t)
        tabs.add(index.coerceIn(0, tabs.size), t)
        t.webView.visibility = View.GONE
        pages.addView(t.webView, flp(MATCH, MATCH))
        when {
            url != null -> {
                t.url = url; t.showStart = false; t.hasStart = false; t.title = hostOf(url)
                if (!lazy) { t.webView.loadUrl(url); t.loaded = true }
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
        if (prev === t) { syncUi(); updateOverlays(); return }
        active = t
        if (!t.loaded && t.url.isNotEmpty()) { t.webView.loadUrl(t.url); t.loaded = true }
        val wv = t.webView
        wv.visibility = if (t.showStart) View.INVISIBLE else View.VISIBLE
        wv.bringToFront()
        val w = pages.width.toFloat()
        if (dir != 0 && prev != null && w > 0 && !t.showStart && !prev.showStart) {
            wv.translationX = dir * w
            wv.anim(480, Spring(0.9f, 12f)).translationX(0f).start()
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
    }

    private fun closeTab(t: Tab) {
        val i = tabs.indexOf(t)
        if (i < 0) return
        if (!t.showStart && t.url.isNotEmpty()) closedUrls.add(t.url)
        tabs.removeAt(i)
        if (t === active) {
            active = null
            val next = tabs.getOrNull(i) ?: tabs.getOrNull(i - 1)
            if (next != null) activate(next) else newTab()
        }
        pages.removeView(t.webView)
        t.webView.destroy()
        syncUi()
    }

    private fun swipeTab(dir: Int) {
        val j = tabs.indexOf(active) + dir
        haptic()
        when {
            j in tabs.indices -> activate(tabs[j], dir)
            dir > 0 -> { val t = newTab(activate = false); activate(t, dir) }   // 마지막 탭에서 왼쪽 → 새 탭
            else -> fullRow.anim(120).translationX(dp(16)).withEndAction { fullRow.anim(520, Spring(0.4f)).translationX(0f).start() }.start()
        }
    }

    private fun saveTabs() {
        val arr = JSONArray()
        tabs.forEach { arr.put(if (it.showStart) "" else it.url) }
        getSharedPreferences("glass", MODE_PRIVATE).edit()
            .putString("tabs", arr.toString()).putInt("active", tabs.indexOf(active)).apply()
    }

    private fun restoreTabs() {
        val p = getSharedPreferences("glass", MODE_PRIVATE)
        val raw = p.getString("tabs", null) ?: return
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val u = arr.optString(i)
            newTab(if (u.isEmpty()) null else u, activate = false, lazy = true)
        }
        (tabs.getOrNull(p.getInt("active", 0)) ?: tabs.firstOrNull())?.let { activate(it) }
    }

    private fun canBack(t: Tab) = t.webView.canGoBack() || (t.hasStart && !t.showStart)
    private fun canForward(t: Tab) = (!t.showStart && t.webView.canGoForward()) || (t.showStart && t.url.isNotEmpty())

    private fun goBack() {
        val t = active ?: return
        when {
            t.showStart -> {}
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

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun configureWebView(t: Tab) {
        val wv = t.webView
        wv.setBackgroundColor(Color.WHITE)
        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = true
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (mobileUA.isNotEmpty()) userAgentString = mobileUA
        }
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true) }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme in listOf("http", "https", "about", "data", "javascript", "blob")) return false
                openExternal(uri, view)
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                t.url = url; t.loading = true; t.errorCode = null; t.themeColor = null
                if (favicon != null) t.favicon = favicon
                if (t === active) { syncUi(); updateOverlays() }
            }
            override fun onPageFinished(view: WebView, url: String) {
                t.loading = false
                if (t.errorCode == null) {
                    store.addVisit(view.title.orEmpty(), url)
                    view.evaluateJavascript(THEME_JS) { r -> t.themeColor = parseCssColor(r); if (t === active) applyStatusColor() }
                }
                if (t === active) syncUi()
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
                if (t === active) { syncUi(); updateOverlays() }
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                t.progress = newProgress
                if (t === active) updateProgress()
            }
            override fun onReceivedTitle(view: WebView, title: String?) {
                t.title = title.orEmpty()
                store.updateTitle(view.url.orEmpty(), t.title)
            }
            override fun onReceivedIcon(view: WebView, icon: Bitmap?) { t.favicon = icon }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture) return false   // Safari 처럼 사용자 동작 없는 팝업 차단
                val nt = newTab(index = tabs.indexOf(t) + 1, popup = true)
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
        }

        wv.setFindListener { ord, n, done ->
            if (t !== active || !finding) return@setFindListener
            findCount.text = if (n == 0) (if (findInput.text.isEmpty()) "" else "0/0") else "${ord + 1}/$n"
            if (done && n == 0 && findInput.text.isNotEmpty()) findRow.shake()
        }
        wv.setDownloadListener { url, ua, cd, mime, _ -> download(url, ua, cd, mime) }

        wv.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                val loc = IntArray(2); v.getLocationInWindow(loc)
                lastTouch.set(loc[0] + e.x, loc[1] + e.y)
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
        wv.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (t !== active || editing || finding) return@setOnScrollChangeListener
            val dy = y - oldY
            if ((dy > 0) != (scrollAcc > 0)) scrollAcc = 0
            scrollAcc += dy
            if (scrollAcc > dpi(30) && y > dpi(80)) setMinimized(true)
            else if (scrollAcc < -dpi(40) || y <= 0) setMinimized(false)
        }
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
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            toast("다운로드 중 · $name")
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

    // ════════════════════════════════ 바 상태 ════════════════════════════════

    private fun syncUi() {
        val t = active ?: return
        backIcon.alpha = if (canBack(t)) 1f else 0.3f
        if (t.showStart) {
            domainIcon.visibility = View.VISIBLE
            domainIcon.setImageResource(R.drawable.ic_search)
            domainText.text = PLACEHOLDER
            domainText.setTextColor(pal.label2)
            pageMenuBtn.visibility = View.GONE
            reloadBtn.visibility = View.GONE
            miniText.text = "검색"
        } else {
            val host = hostOf(t.url)
            val insecure = t.url.startsWith("http://")
            domainIcon.visibility = if (insecure) View.VISIBLE else View.GONE
            domainIcon.setImageResource(R.drawable.ic_warning)
            domainText.text = if (insecure) "안전하지 않음 — $host" else host
            domainText.setTextColor(pal.label)
            pageMenuBtn.visibility = View.VISIBLE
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

    private fun setMinimized(m: Boolean) {
        if (minimized == m) return
        if (m && (editing || finding || layer != null || overviewOpen)) return
        minimized = m
        if (m) {
            fullRow.anim(240).alpha(0f).scaleX(0.82f).scaleY(0.82f).translationY(dp(10)).withEndAction {
                if (minimized) fullRow.visibility = View.INVISIBLE
            }.start()
            miniBar.visibility = View.VISIBLE
            miniBar.alpha = 0f; miniBar.scaleX = 1.35f; miniBar.scaleY = 1.35f; miniBar.translationY = -dp(8)
            miniBar.anim(480, Spring(0.78f)).alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).start()
        } else {
            fullRow.visibility = View.VISIBLE
            fullRow.anim(520, Spring(0.7f)).alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).start()
            miniBar.anim(180).alpha(0f).scaleX(1.2f).scaleY(1.2f).withEndAction { if (!minimized) miniBar.visibility = View.GONE }.start()
        }
    }

    // ════════════════════════════════ 주소 입력 ════════════════════════════════

    private fun toUrl(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(s) || Regex("^(about|data|view-source):.*").matches(s)) return s
        if (Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE).matches(s)) return "http://$s"
        if (!s.contains(' ') && Regex("^[^\\s/?#]+\\.[a-zA-Z\\u00a1-\\uffff]{2,}(:\\d+)?([/?#].*)?$").matches(s)) return "https://$s"
        return "https://www.google.com/search?q=" + Uri.encode(s)
    }

    internal fun navigate(input: String) {
        val url = toUrl(input) ?: return
        val t = active ?: return
        stopEditing()
        t.showStart = false
        t.errorCode = null
        t.url = url
        t.loaded = true
        t.webView.loadUrl(url)
        t.webView.requestFocus()
        syncUi()
        updateOverlays()
    }

    internal fun startEditing() {
        if (editing || overviewOpen) return
        val t = active ?: return
        if (finding) closeFind()
        dismissLayer()
        setMinimized(false)
        editing = true
        userTyped = false
        backBtn.visibility = View.GONE
        moreBtn.visibility = View.GONE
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
        backBtn.visibility = View.VISIBLE
        moreBtn.visibility = View.VISIBLE
        cancelBtn.visibility = View.GONE
        editBox.anim(100).alpha(0f).withEndAction { if (!editing) editBox.visibility = View.GONE }.start()
        normalBox.visibility = View.VISIBLE
        normalBox.anim(220).alpha(1f).start()
        suggestTask?.let { main.removeCallbacks(it) }
        syncUi()
        updateOverlays()
        applyInsets()
    }

    private fun onQueryChanged(q: String) {
        updateOverlays()
        applyStatusColor()
        if (q.isBlank()) return
        renderSuggestions(q, emptyList())
        suggestTask?.let { main.removeCallbacks(it) }
        val task = Runnable {
            io.execute {
                val list = fetchSuggestions(q)
                main.post { if (editing && edit.text.toString() == q) renderSuggestions(q, list) }
            }
        }
        suggestTask = task
        main.postDelayed(task, 120)
    }

    private fun fetchSuggestions(q: String): List<String> = try {
        val c = URL("https://suggestqueries.google.com/complete/search?client=firefox&hl=ko&ie=UTF-8&oe=UTF-8&q=" + Uri.encode(q))
            .openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 3000
        val body = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        c.disconnect()
        val arr = JSONArray(body).getJSONArray(1)
        (0 until min(arr.length(), 5)).map { arr.getString(it) }.filter { !it.equals(q.trim(), ignoreCase = true) }.take(4)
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
        header("Google 검색")
        (listOf(q.trim()) + remote).forEachIndexed { i, s ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(20), 0, dpi(20), 0)
                background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
                setOnClickListener { navigate(s) }
            }
            row.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_search); imageTintList = ColorStateList.valueOf(pal.label2); scaleType = ImageView.ScaleType.FIT_CENTER
            }, llp(dpi(18), dpi(18)).apply { marginEnd = dpi(16) })
            row.addView(TextView(this).apply { text = s; sp(16f); setTextColor(pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, llp(0, WRAP, 1f))
            if (i > 0) suggestList.addView(separator(dpi(54)))
            suggestList.addView(row, llp(MATCH, dpi(48)))
        }
    }

    private fun separator(inset: Int) = View(this).apply {
        setBackgroundColor(pal.sep)
        layoutParams = llp(MATCH, max(1, dpi(0.5f))).apply { marginStart = inset }
    }

    private fun siteRow(title: String, url: String, separator: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (separator) wrap.addView(separator(dpi(64)))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(16), 0, dpi(16), 0)
            background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
            setOnClickListener { onClick() }
            onLong?.let { l -> setOnLongClickListener { haptic(); l(); true } }
        }
        row.addView(siteIcon(this, pal, url, title, dpi(34), dp(8)), llp(dpi(34), dpi(34)).apply { marginEnd = dpi(14) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = title.ifBlank { hostOf(url) }; sp(16f); setTextColor(pal.label); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        texts.addView(TextView(this).apply { text = url.removePrefix("https://").removePrefix("http://").removeSuffix("/"); sp(13f); setTextColor(pal.label2); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        row.addView(texts, llp(0, WRAP, 1f))
        wrap.addView(row, llp(MATCH, dpi(58)))
        return wrap
    }

    // ════════════════════════════════ 오버레이 (시작 페이지 · 제안 · 오류) ════════════════════════════════

    private fun updateOverlays() {
        val t = active
        val showSuggest = editing && userTyped && edit.text.isNotEmpty()
        val showStart = !showSuggest && (editing || t?.showStart == true)
        val showError = !showStart && !showSuggest && t?.errorCode != null
        if (showStart && startPage.visibility != View.VISIBLE) renderStartPage(true)
        fade(startPage, showStart)
        fade(suggestScroll, showSuggest)
        if (showError && t != null) errorDescText.text = errorMessage(t)
        fade(errorView, showError)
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
        startSection("즐겨찾기", store.favorites, favorites = true, animate = animate)
        val freq = store.frequent(8)
        if (freq.isNotEmpty()) startSection("자주 방문한 사이트", freq, favorites = false, animate = animate)
    }

    private fun startSection(title: String, sites: List<Store.Site>, favorites: Boolean, animate: Boolean) {
        startList.addView(TextView(this).apply {
            text = title; sp(22f, bold = true); setTextColor(pal.label)
            setPadding(dpi(20), dpi(20), dpi(20), dpi(14))
        })
        if (sites.isEmpty()) {
            startList.addView(TextView(this).apply {
                text = "즐겨찾기가 없습니다"; sp(15f); setTextColor(pal.label2); setPadding(dpi(20), 0, dpi(20), dpi(10))
            })
            return
        }
        val w = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val cols = if (w > dpi(600)) 6 else 4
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
                        if (favorites) items += listOf(MItem("즐겨찾기에서 삭제", R.drawable.ic_trash, destructive = true) {
                            store.removeFavorite(s.url); renderStartPage(false)
                        })
                        showMenu(v, items, header = s.title)
                        true
                    }
                    pressable(0.9f)
                }
                val icon = siteIcon(this, pal, s.url, s.title, tile, dp(15)).apply { elevation = if (pal.dark) 0f else dp(1.5f) }
                cell.addView(icon, llp(tile, tile))
                cell.addView(TextView(this).apply {
                    text = s.title.ifBlank { hostOf(s.url) }; sp(12f); setTextColor(pal.label)
                    maxLines = 2; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dpi(2), dpi(7), dpi(2), 0)
                }, llp(MATCH, WRAP))
                row.addView(cell, llp(0, WRAP, 1f))
                if (animate) {
                    cell.alpha = 0f; cell.scaleX = 0.86f; cell.scaleY = 0.86f
                    cell.anim(520, Spring(0.75f)).alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(20L * n).start()
                }
                n++
            }
            repeat(cols - chunk.size) { row.addView(View(this), llp(0, 1, 1f)) }
            startList.addView(row, llp(MATCH, WRAP))
        }
    }

    // ════════════════════════════════ 찾기 ════════════════════════════════

    internal fun openFind() {
        if (finding) return
        if (editing) stopEditing()
        setMinimized(false)
        finding = true
        fullRow.anim(160).alpha(0f).withEndAction { if (finding) fullRow.visibility = View.INVISIBLE }.start()
        findRow.visibility = View.VISIBLE
        findRow.alpha = 0f; findRow.translationY = dp(30)
        findRow.anim(480, Spring(0.75f)).alpha(1f).translationY(0f).start()
        findInput.requestFocus()
        findInput.selectAll()
        findInput.post { imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT) }
        if (findInput.text.isNotEmpty()) active?.webView?.findAllAsync(findInput.text.toString())
        applyInsets()
    }

    private fun closeFind() {
        if (!finding) return
        finding = false
        imm.hideSoftInputFromWindow(findInput.windowToken, 0)
        findInput.clearFocus()
        tabs.forEach { it.webView.clearMatches() }
        findRow.anim(180).alpha(0f).translationY(dp(20)).withEndAction { if (!finding) findRow.visibility = View.GONE }.start()
        fullRow.visibility = View.VISIBLE
        fullRow.anim(480, Spring(0.75f)).alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).start()
        applyInsets()
    }

    // ════════════════════════════════ 메뉴 (iOS 컨텍스트 메뉴) ════════════════════════════════

    private fun showMenu(anchor: View?, sections: List<List<MItem>>, header: String? = null, topRow: View? = null, at: PointF? = null) {
        dismissLayer()
        val l = FrameLayout(this)
        l.setOnClickListener { dismissLayer() }
        val card = GlassView(this).apply {
            cornerRadius = dp(24); tint = pal.menuGlass; dark = pal.dark; backdrop = content
            elevation = dp(28); refraction = dp(7f); isClickable = true
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var needGap = false
        if (header != null) {
            list.addView(TextView(this).apply {
                text = header; sp(13f); setTextColor(pal.label2); maxLines = 3; ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dpi(18), dpi(12), dpi(18), dpi(12))
            })
            needGap = true
        }
        if (topRow != null) {
            if (needGap) list.addView(sectionGap())
            list.addView(topRow, llp(MATCH, dpi(50)))
            needGap = true
        }
        sections.filter { it.isNotEmpty() }.forEach { sec ->
            if (needGap) list.addView(sectionGap())
            sec.forEachIndexed { i, item ->
                if (i > 0) list.addView(separator(0))
                list.addView(menuRow(item), llp(MATCH, dpi(46)))
            }
            needGap = true
        }
        card.addView(list, flp(MATCH, WRAP))

        val width = dpi(254)
        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = card.measuredHeight
        val sw = root.width; val sh = root.height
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
        top = top.coerceIn(insetTop + dpi(8), max(insetTop + dpi(8), sh - h - dpi(8)))
        l.addView(card, flp(width, WRAP).apply { leftMargin = left; topMargin = top })
        root.addView(l, flp(MATCH, MATCH))
        layer = l

        card.pivotX = (a.centerX() - left).toFloat().coerceIn(0f, width.toFloat())
        card.pivotY = if (above) h.toFloat() else 0f
        card.alpha = 0f; card.scaleX = 0.25f; card.scaleY = 0.25f
        card.anim(480, Spring(0.8f, 14f)).alpha(1f).scaleX(1f).scaleY(1f).start()
    }

    private fun sectionGap() = View(this).apply { setBackgroundColor(pal.sectionGap); layoutParams = llp(MATCH, dpi(8)) }

    private fun menuRow(item: MItem): View {
        val color = if (item.destructive) pal.red else pal.label
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(18), 0, dpi(16), 0)
            background = ripple(pal.ripple, ColorDrawable(Color.WHITE))
            isEnabled = item.enabled
            alpha = if (item.enabled) 1f else 0.35f
            addView(TextView(context).apply { text = item.label; sp(16f); setTextColor(color); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, llp(0, WRAP, 1f))
            if (item.icon != 0) addView(ImageView(context).apply {
                setImageResource(item.icon); imageTintList = ColorStateList.valueOf(color); scaleType = ImageView.ScaleType.FIT_CENTER
            }, llp(dpi(20), dpi(20)))
            setOnClickListener { haptic(); dismissLayer(); item.action() }
        }
    }

    private fun dismissLayer() {
        val l = layer ?: return
        layer = null
        l.isClickable = false
        if (l.tag == "sheet") {
            val dim = l.getChildAt(0)
            val panel = l.getChildAt(1)
            dim.anim(250).alpha(0f).start()
            panel.anim(300).translationY(panel.height.toFloat()).withEndAction { root.removeView(l) }.start()
        } else {
            l.getChildAt(0).anim(160).alpha(0f).scaleX(0.88f).scaleY(0.88f).withEndAction { root.removeView(l) }.start()
        }
    }

    internal fun showMoreMenu() {
        val t = active ?: return
        val page = !t.showStart && t.url.isNotEmpty()
        val fav = page && store.isFavorite(t.url)
        showMenu(moreBtn, listOf(
            listOf(
                MItem("공유…", R.drawable.ic_share, page) { share(t.url) },
                MItem(if (fav) "즐겨찾기에서 제거" else "즐겨찾기에 추가", if (fav) R.drawable.ic_star_fill else R.drawable.ic_star, page) {
                    val added = store.toggleFavorite(t.title, t.url)
                    toast(if (added) "즐겨찾기에 추가됨" else "즐겨찾기에서 제거됨")
                },
                MItem("페이지에서 찾기", R.drawable.ic_search, page) { openFind() },
            ),
            listOf(
                MItem("새로운 탭", R.drawable.ic_plus) { newTab(focus = true) },
                MItem("모든 탭", R.drawable.ic_tabs) { openOverview() },
            ),
            listOf(
                MItem("즐겨찾기", R.drawable.ic_book) { openLibrary(0) },
                MItem("방문 기록", R.drawable.ic_clock) { openLibrary(1) },
            ),
            listOf(MItem("앞으로", R.drawable.ic_forward, canForward(t)) { goForward() }) +
                (if (closedUrls.isNotEmpty()) listOf(MItem("최근 닫은 탭 열기", R.drawable.ic_tabs) { newTab(closedUrls.removeAt(closedUrls.lastIndex)) }) else emptyList()),
        ))
    }

    internal fun showPageMenu() {
        val t = active ?: return
        if (t.showStart) return
        val pct = TextView(this).apply { text = "${t.textZoom}%"; sp(15f, medium = true); setTextColor(pal.label); gravity = Gravity.CENTER }
        fun zoom(dir: Int) {
            val i = TEXT_ZOOMS.indexOfFirst { it >= t.textZoom }.let { if (it < 0) 3 else it }
            t.textZoom = TEXT_ZOOMS[(i + dir).coerceIn(0, TEXT_ZOOMS.lastIndex)]
            t.webView.settings.textZoom = t.textZoom
            pct.text = "${t.textZoom}%"
            haptic()
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun sizeBtn(label: String, size: Float, dir: Int) = TextView(this).apply {
            text = label; sp(size); setTextColor(pal.label); gravity = Gravity.CENTER
            background = ripple(pal.ripple, ColorDrawable(Color.WHITE)); setOnClickListener { zoom(dir) }
        }
        top.addView(sizeBtn("가", 14f, -1), llp(0, MATCH, 1f))
        top.addView(View(this).apply { setBackgroundColor(pal.sep) }, llp(max(1, dpi(0.5f)), dpi(26)))
        top.addView(pct, llp(0, MATCH, 1.1f))
        top.addView(View(this).apply { setBackgroundColor(pal.sep) }, llp(max(1, dpi(0.5f)), dpi(26)))
        top.addView(sizeBtn("가", 21f, 1), llp(0, MATCH, 1f))

        showMenu(pageMenuBtn, listOf(
            listOf(MItem("툴바 가리기", R.drawable.ic_collapse) { setMinimized(true) }),
            listOf(
                if (t.desktop) MItem("모바일 웹 사이트 요청", R.drawable.ic_phone) { toggleDesktop(t) }
                else MItem("데스크탑 웹 사이트 요청", R.drawable.ic_desktop) { toggleDesktop(t) },
                MItem("새로고침", R.drawable.ic_reload) { t.webView.reload() },
            ),
        ), topRow = top)
    }

    private fun toggleDesktop(t: Tab) {
        t.desktop = !t.desktop
        t.webView.settings.userAgentString = if (t.desktop) desktopUA else mobileUA
        t.webView.reload()
    }

    private fun showAddressMenu() {
        val t = active ?: return
        val clip = (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        showMenu(capsule, listOf(listOfNotNull(
            if (!t.showStart) MItem("복사", R.drawable.ic_copy) { copy(t.url) } else null,
            if (pasted.isNotEmpty()) MItem("붙여넣고 이동", R.drawable.ic_paste) { navigate(pasted) } else null,
            MItem("모든 탭", R.drawable.ic_tabs) { openOverview() },
        )))
    }

    private fun showBackHistory() {
        val t = active ?: return
        val list = t.webView.copyBackForwardList()
        val cur = list.currentIndex
        val items = (cur - 1 downTo max(0, cur - 12)).map { i ->
            val h = list.getItemAtIndex(i)
            MItem(h.title?.ifBlank { null } ?: hostOf(h.url), 0) { t.webView.goBackOrForward(i - cur) }
        }.toMutableList()
        if (t.hasStart && !t.showStart) items += MItem("시작 페이지", R.drawable.ic_star) { t.showStart = true; syncUi(); updateOverlays() }
        if (items.isEmpty()) return
        haptic()
        showMenu(backBtn, listOf(items))
    }

    private fun showLinkMenu(link: String?, image: String?) {
        val sections = mutableListOf<List<MItem>>()
        if (link != null) {
            sections += listOf(
                MItem("열기", R.drawable.ic_open) { navigate(link) },
                MItem("새로운 탭에서 열기", R.drawable.ic_tabs) { newTab(link, activate = false, index = tabs.indexOf(active) + 1); toast("새로운 탭에서 열림") },
            )
            sections += listOf(
                MItem("링크 다운로드", R.drawable.ic_download) { download(link, mobileUA, null, null) },
                MItem("링크 복사", R.drawable.ic_copy) { copy(link) },
                MItem("공유…", R.drawable.ic_share) { share(link) },
            )
        }
        if (image != null) sections += listOf(
            MItem("이미지 열기", R.drawable.ic_image) { newTab(image, index = tabs.indexOf(active) + 1) },
            MItem("이미지 저장", R.drawable.ic_download) { download(image, mobileUA, null, null) },
        )
        showMenu(null, sections, header = link ?: image, at = PointF(lastTouch.x, lastTouch.y))
    }

    // ════════════════════════════════ 즐겨찾기 · 방문 기록 시트 ════════════════════════════════

    @SuppressLint("ClickableViewAccessibility")
    internal fun openLibrary(initial: Int) {
        if (layer != null) { layer?.let { root.removeView(it) }; layer = null }
        if (editing) stopEditing()
        val l = FrameLayout(this).apply { tag = "sheet" }
        val dim = View(this).apply { setBackgroundColor(0x66000000); alpha = 0f; setOnClickListener { dismissLayer() } }
        l.addView(dim, flp(MATCH, MATCH))
        val r = dp(14)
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
        val title = TextView(this).apply { sp(17f, bold = true); setTextColor(pal.label) }
        val clear = TextView(this).apply { text = "지우기"; sp(17f); setTextColor(pal.red); setPadding(dpi(16), 0, dpi(16), 0); gravity = Gravity.CENTER }
        val done = TextView(this).apply { text = "완료"; sp(17f, bold = true); setTextColor(pal.blue); setPadding(dpi(16), 0, dpi(16), 0); gravity = Gravity.CENTER; setOnClickListener { dismissLayer() } }
        titleBar.addView(title, flp(WRAP, WRAP, Gravity.CENTER))
        titleBar.addView(clear, flp(WRAP, MATCH, Gravity.START))
        titleBar.addView(done, flp(WRAP, MATCH, Gravity.END))
        head.addView(titleBar, llp(MATCH, dpi(46)))
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dpi(8), 0, navBottom + dpi(24)) }
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(listBox, flp(MATCH, WRAP)) }
        var seg = initial

        fun render() {
            title.text = if (seg == 0) "즐겨찾기" else "방문 기록"
            clear.visibility = if (seg == 1 && store.history.isNotEmpty()) View.VISIBLE else View.GONE
            listBox.removeAllViews()
            scroll.scrollTo(0, 0)
            if (seg == 0) {
                if (store.favorites.isEmpty()) { listBox.addView(emptyNote("즐겨찾기가 없습니다")); return }
                listBox.addView(groupBox(store.favorites.mapIndexed { i, s ->
                    siteRow(s.title, s.url, i > 0, onLong = {
                        showSubMenu(l, listOf(
                            listOf(MItem("새로운 탭에서 열기", R.drawable.ic_tabs) { dismissLayer(); newTab(s.url) }, MItem("링크 복사", R.drawable.ic_copy) { copy(s.url) }),
                            listOf(MItem("삭제", R.drawable.ic_trash, destructive = true) { store.removeFavorite(s.url); render() }),
                        ), s.title)
                    }) { dismissLayer(); navigate(s.url) }
                }))
            } else {
                if (store.history.isEmpty()) { listBox.addView(emptyNote("방문 기록이 없습니다")); return }
                store.history.take(300).groupBy { dayLabel(it.time) }.forEach { (day, visits) ->
                    listBox.addView(TextView(this).apply { text = day; sp(14f, bold = true); setTextColor(pal.label); setPadding(dpi(20), dpi(16), dpi(20), dpi(8)) })
                    listBox.addView(groupBox(visits.mapIndexed { i, v ->
                        siteRow(v.title, v.url, i > 0, onLong = {
                            showSubMenu(l, listOf(
                                listOf(MItem("새로운 탭에서 열기", R.drawable.ic_tabs) { dismissLayer(); newTab(v.url) }, MItem("링크 복사", R.drawable.ic_copy) { copy(v.url) }),
                                listOf(MItem("삭제", R.drawable.ic_trash, destructive = true) { store.removeVisit(v); render() }),
                            ), v.title)
                        }) { dismissLayer(); navigate(v.url) }
                    }))
                }
            }
        }
        clear.setOnClickListener {
            showSubMenu(l, listOf(listOf(MItem("방문 기록 지우기", R.drawable.ic_trash, destructive = true) {
                store.clearHistory(); render()
            })), null, clear)
        }
        val segView = segmented(listOf("즐겨찾기", "방문 기록"), initial) { seg = it; render() }
        head.addView(segView, llp(MATCH, dpi(34)).apply { leftMargin = dpi(16); rightMargin = dpi(16); bottomMargin = dpi(6) })
        panel.addView(head, llp(MATCH, WRAP))
        panel.addView(scroll, llp(MATCH, 0, 1f))
        val panelH = root.height - insetTop - dpi(10)
        l.addView(panel, flp(MATCH, panelH, Gravity.BOTTOM))
        val track = View.OnTouchListener { _, e -> lastTouchRoot.set(e.rawX, e.rawY); false }
        scroll.setOnTouchListener(track)
        root.addView(l, flp(MATCH, MATCH))
        layer = l
        render()

        // 헤더를 끌어내려 닫기
        var downY = 0f
        head.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_MOVE -> panel.translationY = max(0f, e.rawY - downY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    if (panel.translationY > dp(110)) dismissLayer()
                    else panel.anim(420, Spring(0.8f)).translationY(0f).start()
            }
            true
        }
        panel.translationY = panelH.toFloat()
        panel.anim(520, Spring(0.92f, 11f)).translationY(0f).start()
        dim.anim(280).alpha(1f).start()
    }

    /** 시트 위에 띄우는 컨텍스트 메뉴 (시트는 유지) */
    private fun showSubMenu(sheet: FrameLayout, sections: List<List<MItem>>, header: String?, anchor: View? = null) {
        val saved = layer
        layer = null
        showMenu(anchor, sections, header = header, at = if (anchor == null) PointF(lastTouchRoot.x, lastTouchRoot.y) else null)
        val menuLayer = layer ?: return
        // 메뉴가 닫히면 다시 시트를 현재 레이어로
        layer = menuLayer
        menuLayer.tag = "menu-over-sheet"
        menuLayer.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { if (saved === sheet && sheet.parent != null && layer == null) layer = sheet }
        })
    }

    private fun emptyNote(text: String) = TextView(this).apply {
        this.text = text; sp(16f); setTextColor(pal.label2); gravity = Gravity.CENTER; setPadding(0, dpi(80), 0, 0)
    }

    private fun groupBox(rows: List<View>) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(pal.cell, dp(12))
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
        val box = FrameLayout(this).apply { background = roundRect(pal.fill, dp(9)); setPadding(dpi(2), dpi(2), dpi(2), dpi(2)) }
        val ind = View(this).apply { background = roundRect(pal.segSelected, dp(7)); elevation = dp(2) }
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
                    ind.anim(420, Spring(0.82f, 14f)).translationX(i * ind.width.toFloat()).start()
                    onChange(i)
                }
            }, llp(0, MATCH, 1f))
        }
        box.addView(row, flp(MATCH, MATCH))
        box.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or_, _ ->
            if (r - l == or_ - ol) return@addOnLayoutChangeListener
            val segW = (r - l - dpi(4)) / labels.size
            ind.layoutParams = flp(segW, MATCH)
            ind.translationX = sel * segW.toFloat()
        }
        return box
    }

    // ════════════════════════════════ 탭 개요 ════════════════════════════════

    private fun rectOf(v: View): Rect {
        val loc = IntArray(2); v.getLocationInWindow(loc)
        val rl = IntArray(2); root.getLocationInWindow(rl)
        val x = loc[0] - rl[0]; val y = loc[1] - rl[1]
        return Rect(x, y, x + (v.width * v.scaleX).toInt(), y + (v.height * v.scaleY).toInt())
    }

    /** 현재 화면(상태 바 아래 ~ 하단 바 위) */
    private fun contentRect(): Rect {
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
        dismissLayer()
        haptic()
        capture { bmp -> showOverview(bmp) }
    }

    internal fun showOverview(bmp: Bitmap?) {
        buildGrid()
        overview.visibility = View.VISIBLE
        overview.alpha = 0f
        overviewBar.translationY = dp(100)
        barHolder.anim(200).alpha(0f).translationY(dp(30)).withEndAction { barHolder.visibility = View.INVISIBLE }.start()
        applyStatusColor()
        overviewScroll.post {
            val idx = tabs.indexOf(active)
            overviewGrid.getChildAt(idx / colsFor())?.let { overviewScroll.scrollTo(0, max(0, it.top - overviewScroll.height / 4)) }
            overviewScroll.post {
                val thumb = cardThumbs[active]
                var i = 0
                cardThumbs.values.forEach { v ->
                    val cell = v.parent as View
                    if (v !== thumb) {
                        cell.alpha = 0f; cell.scaleX = 0.9f; cell.scaleY = 0.9f
                        cell.anim(460, Spring(0.85f)).alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(60L + i * 25L).start()
                    }
                    i++
                }
                overview.anim(240).alpha(1f).start()
                overviewBar.anim(560, Spring(0.78f)).translationY(0f).start()
                if (thumb != null && bmp != null) {
                    thumb.alpha = 0f
                    fly(bmp, contentRect(), rectOf(thumb), opening = true) { thumb.alpha = 1f }
                }
            }
        }
    }

    private fun closeOverview(select: Tab?, animate: Boolean = true) {
        if (!overviewOpen) return
        val target = select ?: active ?: tabs.first()
        if (target !== active) activate(target)
        val thumb = cardThumbs[target]
        barHolder.visibility = View.VISIBLE
        barHolder.anim(520, Spring(0.8f)).alpha(1f).translationY(-max(0, imeBottom - navBottom).toFloat()).start()
        overviewBar.anim(200).translationY(dp(100)).start()
        val endAll = {
            overview.visibility = View.GONE
            overviewGrid.removeAllViews()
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
        overview.anim(220).alpha(0f).withEndAction { overview.visibility = View.GONE; overviewGrid.removeAllViews(); cardThumbs.clear(); applyStatusColor() }.start()
        barHolder.visibility = View.VISIBLE
        barHolder.anim(480, Spring(0.8f)).alpha(1f).translationY(0f).start()
        overviewBar.anim(200).translationY(dp(100)).start()
        root.postDelayed({ startEditing() }, 240)
    }

    private fun showOverviewMenu() {
        showMenu(overviewTitle.parent.parent as View, listOf(
            listOf(MItem("새로운 탭", R.drawable.ic_plus) { newTabFromOverview() }),
            listOf(MItem("${tabs.size}개의 탭 모두 닫기", R.drawable.ic_close, destructive = true) {
                tabs.toList().forEach { if (!it.showStart) closedUrls.add(it.url); pages.removeView(it.webView); it.webView.destroy() }
                tabs.clear(); active = null
                newTab()
                closeOverview(active, animate = false)
            }),
        ))
    }

    private fun colsFor(): Int = if ((if (root.width > 0) root.width else resources.displayMetrics.widthPixels) > dpi(600)) 3 else 2

    private fun buildGrid() {
        overviewGrid.removeAllViews()
        cardThumbs.clear()
        overviewTitle.text = "${tabs.size}개의 탭"
        val w = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val cols = colsFor()
        val side = dpi(18); val gap = dpi(16)
        val colW = (w - side * 2 - gap * (cols - 1)) / cols
        val thumbH = (colW * 1.36f).toInt()
        tabs.chunked(cols).forEach { chunk ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(side, 0, side, 0); clipChildren = false; clipToPadding = false }
            chunk.forEachIndexed { i, t -> row.addView(makeCard(t, thumbH), llp(colW, WRAP).apply { if (i > 0) marginStart = gap }) }
            overviewGrid.addView(row, llp(MATCH, WRAP).apply { bottomMargin = dpi(18) })
        }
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

        // 탭 = 열기, 좌우 스와이프 = 닫기
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var dragging = false
        thumb.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; dragging = false; cell.anim(120).scaleX(0.96f).scaleY(0.96f).start() }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!dragging && abs(dx) > slop) { dragging = true; cell.parent.requestDisallowInterceptTouchEvent(true) }
                    if (dragging) { cell.translationX = dx; cell.alpha = 1f - min(abs(dx) / cell.width, 1f) * 0.8f }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = e.rawX - downX
                    if (dragging && abs(dx) > cell.width * 0.35f) closeFromOverview(t, cell, if (dx > 0) 1 else -1)
                    else if (dragging) cell.anim(480, Spring(0.6f)).translationX(0f).alpha(1f).scaleX(1f).scaleY(1f).start()
                    else { cell.anim(380, Spring(0.55f)).scaleX(1f).scaleY(1f).start(); closeOverview(t) }
                }
                MotionEvent.ACTION_CANCEL -> cell.anim(420, Spring(0.6f)).translationX(0f).alpha(1f).scaleX(1f).scaleY(1f).start()
            }
            true
        }
        return cell
    }

    private fun closeFromOverview(t: Tab, cell: View, dir: Int) {
        haptic()
        cell.anim(220).translationX(dir * cell.width * 1.1f).alpha(0f).withEndAction {
            val before = cardThumbs.mapValues { rectOf(it.value.parent as View) }
            val wasLast = tabs.size == 1
            closeTab(t)
            if (wasLast) { closeOverview(active, animate = false); return@withEndAction }
            buildGrid()
            overviewGrid.post {
                // 남은 카드가 새 위치로 미끄러져 들어감 (FLIP)
                cardThumbs.forEach { (tab, v) ->
                    val c = v.parent as View
                    val old = before[tab] ?: return@forEach
                    val now = rectOf(c)
                    c.translationX = (old.left - now.left).toFloat()
                    c.translationY = (old.top - now.top).toFloat()
                    c.anim(500, Spring(0.82f)).translationX(0f).translationY(0f).start()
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
            duration = 460
            interpolator = Spring(0.88f, 12f)
            addUpdateListener { val f = it.animatedValue as Float; apply(if (opening) f else 1f - f) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) { root.removeView(fl); onEnd() }
            })
        }.start()
    }

    // ════════════════════════════════ 공용 ════════════════════════════════

    private fun share(url: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
        if (Build.VERSION.SDK_INT < 33) toast("복사됨")
    }

    /** iOS 스타일 알림 알약 (상단에서 내려옴) */
    private fun toast(msg: String) {
        val p = GlassView(this).apply { cornerRadius = dp(22); tint = pal.menuGlass; dark = pal.dark; backdrop = content; elevation = dp(16) }
        p.addView(TextView(this).apply { text = msg; sp(14f, medium = true); setTextColor(pal.label); setPadding(dpi(20), dpi(12), dpi(20), dpi(12)); maxLines = 2 }, flp(WRAP, WRAP))
        root.addView(p, flp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = insetTop + dpi(8) })
        p.alpha = 0f; p.translationY = -dp(40); p.scaleX = 0.8f; p.scaleY = 0.8f
        p.anim(520, Spring(0.72f)).alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).start()
        root.postDelayed({ p.anim(260).alpha(0f).translationY(-dp(30)).withEndAction { root.removeView(p) }.start() }, 1700)
    }
}
