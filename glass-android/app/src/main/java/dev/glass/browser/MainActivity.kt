package dev.glass.browser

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
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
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
import android.view.GestureDetector
import android.view.Gravity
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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : Activity() {

    companion object {
        const val NEWTAB = "file:///android_asset/newtab.html"
        private const val REQ_FILE = 41
        private const val PREFS = "glass"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    inner class Tab(val webView: WebView) {
        var url = ""
        var title = ""
        var favicon: Bitmap? = null
        var thumb: Bitmap? = null
        var progress = 100
        var loading = false
        var loaded = false
        var error: String? = null
        var errorUrl: String? = null
        var desktop = false
        val isNewTab get() = url.isEmpty() || url.startsWith(NEWTAB)
    }

    private class SheetItem(val icon: Int, val label: String, val checked: Boolean? = null,
                            val enabled: Boolean = true, val action: () -> Unit)

    private val tabs = mutableListOf<Tab>()
    private var active: Tab? = null
    private val closedUrls = ArrayDeque<String>()
    private var dark = false

    // 팔레트
    private var cText = 0
    private var cDim = 0
    private var cGlass = 0
    private var cPill = 0
    private var cAccent = 0
    private var cRipple = 0

    // 뷰
    private lateinit var root: FrameLayout
    private lateinit var aurora: AuroraView
    private lateinit var pages: FrameLayout
    private lateinit var statusStrip: View
    private lateinit var barHolder: FrameLayout
    private lateinit var bar: GlassView
    private lateinit var backBtn: ImageView
    private lateinit var pill: LinearLayout
    private lateinit var siteIcon: ImageView
    private lateinit var address: EditText
    private lateinit var tabsBtn: FrameLayout
    private lateinit var tabsCount: TextView
    private lateinit var menuBtn: ImageView
    private lateinit var progress: View
    private lateinit var findBar: GlassView
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    private lateinit var errorCard: GlassView
    private lateinit var errorUrlText: TextView
    private lateinit var errorCodeText: TextView
    private lateinit var switcher: FrameLayout
    private lateinit var switcherContent: FrameLayout
    private lateinit var switcherAurora: AuroraView
    private lateinit var grid: LinearLayout
    private lateinit var switcherScroll: ScrollView
    private lateinit var switcherTitle: TextView
    private lateinit var switcherBar: GlassView

    private var sheet: FrameLayout? = null
    private var editing = false
    private var collapsed = false
    private var insetTop = 0
    private var navBottom = 0
    private var imeBottom = 0
    private var scrollAcc = 0
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var mobileUA: String
    private lateinit var desktopUA: String
    private val imm by lazy { getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager }

    private fun dp(v: Number) = v.toFloat() * resources.displayMetrics.density
    private fun dpi(v: Number) = dp(v).roundToInt()
    private fun flp(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)
    private fun llp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    // ════════════════════════════ 생명주기 ════════════════════════════

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        cText = if (dark) 0xF2FFFFFF.toInt() else 0xE6101426.toInt()
        cDim = if (dark) 0x99FFFFFF.toInt() else 0x8C101426.toInt()
        val blur = Build.VERSION.SDK_INT >= 31
        cGlass = if (dark) (if (blur) 0x8C16182C else 0xE616182C).toInt() else (if (blur) 0x8CFFFFFF else 0xE8FFFFFF).toInt()
        cPill = if (dark) 0x1FFFFFFF else 0x12101426
        cAccent = if (dark) 0xFF8AB4FF.toInt() else 0xFF3D6DFF.toInt()
        cRipple = if (dark) 0x33FFFFFF else 0x22101426

        val defaultUA = WebSettings.getDefaultUserAgent(this)
        mobileUA = defaultUA.replace("; wv", "").replace(Regex(" Version/[\\d.]+"), "")
        val chrome = Regex("Chrome/([\\d.]+)").find(defaultUA)?.groupValues?.get(1) ?: "131.0.0.0"
        desktopUA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"

        buildUi()
        setupWindow()
        restoreTabs()
        handleIntent(intent)
        if (tabs.isEmpty()) newTab(NEWTAB)
        if (active == null) activate(tabs.first())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme in listOf("http", "https")) {
            if (switcher.visibility == View.VISIBLE) closeSwitcher(null, null)
            newTab(data.toString())
        }
    }

    override fun onPause() {
        super.onPause()
        saveTabs()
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
            sheet != null -> dismissSheet()
            findBar.visibility == View.VISIBLE -> closeFind()
            switcher.visibility == View.VISIBLE -> closeSwitcher(active, null)
            editing -> stopEditing()
            t != null && t.webView.canGoBack() -> t.webView.goBack()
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
        if (switcher.visibility == View.VISIBLE) root.post { buildGrid(animate = false) }
    }

    // ════════════════════════════ 창 / 인셋 ════════════════════════════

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
            val f = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (dark) 0 else f, f)
            // 키보드가 올라오는 동안 바가 프레임 단위로 따라 올라감
            root.setWindowInsetsAnimationCallback(object : WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                override fun onProgress(insets: WindowInsets, running: MutableList<WindowInsetsAnimation>): WindowInsets {
                    imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
                    applyImeOffset()
                    return insets
                }
            })
        } else {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!dark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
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
    }

    private fun applyInsets() {
        statusStrip.layoutParams.height = insetTop
        statusStrip.requestLayout()
        pages.setPadding(0, insetTop, 0, if (editing) 0 else max(0, imeBottom))
        (barHolder.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBottom + dpi(10)
        barHolder.requestLayout()
        (findBar.layoutParams as FrameLayout.LayoutParams).topMargin = insetTop + dpi(8)
        findBar.requestLayout()
        (switcherBar.layoutParams as FrameLayout.LayoutParams).bottomMargin = navBottom + dpi(10)
        switcherBar.requestLayout()
        grid.setPadding(0, insetTop + dpi(18), 0, navBottom + dpi(100))
        applyImeOffset()
    }

    private fun applyImeOffset() {
        if (switcher.visibility == View.VISIBLE) return
        val kb = max(0, imeBottom - navBottom)
        barHolder.translationY = -kb.toFloat()
        // 웹페이지 입력창에 타이핑 중이면 바가 입력창을 가리지 않도록 숨김
        val typingInPage = kb > dpi(80) && !editing
        barHolder.alpha = if (typingInPage) 0f else 1f
        barHolder.visibility = if (typingInPage) View.INVISIBLE else View.VISIBLE
    }

    // ════════════════════════════ UI 구성 ════════════════════════════

    private fun iconButton(res: Int, size: Int = 44, tint: Int = cText, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER
        background = RippleDrawable(ColorStateList.valueOf(cRipple), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
        layoutParams = llp(dpi(size), dpi(size))
        setOnClickListener { onClick() }
        pressable()
    }

    private fun glass(radius: Float) = GlassView(this).apply {
        cornerRadius = radius
        tint = cGlass
        dark = this@MainActivity.dark
        backdrop = pages
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        root = FrameLayout(this).apply { clipChildren = false }
        aurora = AuroraView(this, dark)
        root.addView(aurora, flp(MATCH, MATCH))

        pages = FrameLayout(this).apply { clipChildren = false }
        root.addView(pages, flp(MATCH, MATCH))

        statusStrip = View(this).apply { setBackgroundColor(if (dark) 0x66070A18 else 0x55FFFFFF) }
        root.addView(statusStrip, flp(MATCH, 0, Gravity.TOP))

        // ─── 하단 플로팅 글래스 바 ───
        bar = glass(dp(29)).apply { elevation = dp(14); setOnClickListener { if (collapsed) setCollapsed(false) } }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(6), 0, dpi(6), 0)
        }
        backBtn = iconButton(R.drawable.ic_back) { active?.webView?.let { if (it.canGoBack()) it.goBack() } }

        pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(20); setColor(cPill) }
            setPadding(dpi(14), 0, dpi(14), 0)
            layoutTransition = android.animation.LayoutTransition().apply { enableTransitionType(android.animation.LayoutTransition.CHANGING) }
        }
        siteIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            imageTintList = ColorStateList.valueOf(cDim)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        pill.addView(siteIcon, llp(dpi(16), dpi(16)).apply { marginEnd = dpi(8) })
        address = EditText(this).apply {
            background = null
            setSingleLine()
            textSize = 15f
            setTextColor(cText)
            setHintTextColor(cDim)
            hint = "검색 또는 URL 입력"
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(0, 0, 0, 0)
            isFocusableInTouchMode = false
            gravity = Gravity.CENTER
            highlightColor = (cAccent and 0x00FFFFFF) or 0x55000000
            ellipsize = TextUtils.TruncateAt.END
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { navigate(text.toString()); true } else false
            }
            setOnFocusChangeListener { _, has -> if (!has) stopEditing() }
        }
        pill.addView(address, llp(WRAP, MATCH))

        // 주소창: 탭 = 편집, 좌우 플릭 = 탭 전환
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (collapsed) setCollapsed(false) else startEditing()
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) > abs(vy) * 1.3f && abs(vx) > dp(400)) { swipeTab(if (vx < 0) 1 else -1); return true }
                return false
            }
        })
        val pillTouch = View.OnTouchListener { _, e -> if (editing) false else { gd.onTouchEvent(e); true } }
        address.setOnTouchListener(pillTouch)
        pill.setOnTouchListener(pillTouch)

        tabsCount = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cText)
            background = GradientDrawable().apply { cornerRadius = dp(7); setStroke(dpi(1.8f), cText) }
        }
        tabsBtn = FrameLayout(this).apply {
            background = RippleDrawable(ColorStateList.valueOf(cRipple), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            addView(tabsCount, flp(dpi(23), dpi(23), Gravity.CENTER))
            setOnClickListener { openSwitcher() }
            setOnLongClickListener { newTab(NEWTAB, focus = true); true }
            pressable()
        }
        menuBtn = iconButton(R.drawable.ic_more) { showMainMenu() }

        row.addView(backBtn)
        row.addView(pill, llp(0, dpi(40), 1f).apply { marginStart = dpi(2); marginEnd = dpi(2) })
        row.addView(tabsBtn, llp(dpi(44), dpi(44)))
        row.addView(menuBtn)
        bar.addView(row, flp(MATCH, MATCH))

        progress = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(cAccent and 0x00FFFFFF, cAccent, Color.WHITE)).apply { cornerRadius = dp(2) }
            pivotX = 0f
            scaleX = 0f
            alpha = 0f
        }
        bar.addView(progress, flp(MATCH, dpi(2.5f), Gravity.BOTTOM).apply { leftMargin = dpi(28); rightMargin = dpi(28); bottomMargin = dpi(3) })
        bar.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> v.pivotX = v.width / 2f; v.pivotY = v.height.toFloat() }

        barHolder = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        barHolder.addView(bar, flp(MATCH, dpi(58)).apply { leftMargin = dpi(12); rightMargin = dpi(12) })
        root.addView(barHolder, flp(MATCH, WRAP, Gravity.BOTTOM))

        buildFindBar()
        buildErrorCard()
        buildSwitcher()
        setContentView(root)
    }

    private fun buildFindBar() {
        findBar = glass(dp(25)).apply { elevation = dp(12); visibility = View.GONE }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(18), 0, dpi(4), 0)
        }
        findInput = EditText(this).apply {
            background = null
            setSingleLine()
            textSize = 15f
            setTextColor(cText)
            setHintTextColor(cDim)
            hint = "페이지에서 찾기"
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(0, 0, 0, 0)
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
        findCount = TextView(this).apply { textSize = 12f; setTextColor(cDim); setPadding(dpi(6), 0, dpi(4), 0) }
        row.addView(findInput, llp(0, MATCH, 1f))
        row.addView(findCount)
        row.addView(iconButton(R.drawable.ic_up, 40) { active?.webView?.findNext(false) })
        row.addView(iconButton(R.drawable.ic_down, 40) { active?.webView?.findNext(true) })
        row.addView(iconButton(R.drawable.ic_close, 40) { closeFind() })
        findBar.addView(row, flp(MATCH, MATCH))
        root.addView(findBar, flp(MATCH, dpi(52), Gravity.TOP).apply { leftMargin = dpi(12); rightMargin = dpi(12) })
    }

    private fun buildErrorCard() {
        errorCard = glass(dp(30)).apply { elevation = dp(16); visibility = View.GONE; refraction = dp(14f) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dpi(26), dpi(30), dpi(26), dpi(26))
        }
        val orb = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFFF4FA3.toInt(), 0xFF6D5DFC.toInt())).apply { shape = GradientDrawable.OVAL }
            elevation = dp(10)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_wifi_off)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER
            }, flp(MATCH, MATCH))
        }
        col.addView(orb, llp(dpi(64), dpi(64)).apply { bottomMargin = dpi(16) })
        col.addView(TextView(this).apply {
            text = "이 사이트에 연결할 수 없어요"
            textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setTextColor(cText); gravity = Gravity.CENTER
        })
        errorUrlText = TextView(this).apply { textSize = 13f; setTextColor(cDim); gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE; setPadding(0, dpi(6), 0, dpi(4)) }
        errorCodeText = TextView(this).apply { textSize = 11f; setTextColor(cDim); gravity = Gravity.CENTER; typeface = Typeface.MONOSPACE; alpha = 0.7f }
        col.addView(errorUrlText)
        col.addView(errorCodeText)
        val retry = TextView(this).apply {
            text = "다시 시도"
            textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF),
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(lighten(cAccent), cAccent)).apply { cornerRadius = dp(22) }, null)
            elevation = dp(6)
            setPadding(dpi(28), 0, dpi(28), 0)
            setOnClickListener { active?.let { it.error = null; renderError(); it.webView.reload() } }
            pressable(0.92f)
        }
        col.addView(retry, llp(WRAP, dpi(44)).apply { topMargin = dpi(20) })
        errorCard.addView(col, flp(MATCH, WRAP))
        root.addView(errorCard, flp(dpi(310), WRAP, Gravity.CENTER))
    }

    private fun lighten(c: Int) = Color.rgb(
        Color.red(c) + (255 - Color.red(c)) / 3, Color.green(c) + (255 - Color.green(c)) / 3, Color.blue(c) + (255 - Color.blue(c)) / 3)

    private fun buildSwitcher() {
        switcher = FrameLayout(this).apply { visibility = View.GONE; isClickable = true }
        switcherContent = FrameLayout(this)
        switcherAurora = AuroraView(this, dark)
        switcherContent.addView(switcherAurora, flp(MATCH, MATCH))
        switcherScroll = ScrollView(this).apply { clipToPadding = false; isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_ALWAYS }
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        switcherScroll.addView(grid, flp(MATCH, WRAP))
        switcherContent.addView(switcherScroll, flp(MATCH, MATCH))
        switcher.addView(switcherContent, flp(MATCH, MATCH))

        switcherBar = glass(dp(29)).apply { elevation = dp(14); backdrop = switcherContent }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(6), 0, dpi(6), 0) }
        row.addView(iconButton(R.drawable.ic_plus) {
            val t = newTab(NEWTAB, activate = false)
            closeSwitcher(t, null)
            root.postDelayed({ startEditing() }, 380)
        })
        switcherTitle = TextView(this).apply { textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(cText); gravity = Gravity.CENTER }
        row.addView(switcherTitle, llp(0, WRAP, 1f))
        row.addView(TextView(this).apply {
            text = "완료"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(cAccent); gravity = Gravity.CENTER
            setPadding(dpi(18), 0, dpi(18), 0)
            background = RippleDrawable(ColorStateList.valueOf(cRipple), null, GradientDrawable().apply { cornerRadius = dp(22); setColor(Color.WHITE) })
            setOnClickListener { closeSwitcher(active, null) }
            pressable(0.9f)
        }, llp(WRAP, dpi(44)))
        switcherBar.addView(row, flp(MATCH, MATCH))
        switcher.addView(switcherBar, flp(MATCH, dpi(58), Gravity.BOTTOM).apply { leftMargin = dpi(12); rightMargin = dpi(12) })
        root.addView(switcher, flp(MATCH, MATCH))
    }

    // ════════════════════════════ 탭 ════════════════════════════

    private fun newTab(url: String?, activate: Boolean = true, focus: Boolean = false, index: Int = tabs.size, lazy: Boolean = false): Tab {
        val tab = Tab(WebView(this))
        configureWebView(tab)
        tabs.add(index.coerceIn(0, tabs.size), tab)
        tab.webView.visibility = View.GONE
        pages.addView(tab.webView, flp(MATCH, MATCH))
        if (url != null) {
            tab.url = url
            tab.title = if (tab.isNewTab) "새 탭" else (Uri.parse(url).host ?: url)
            if (!lazy) { tab.webView.loadUrl(url); tab.loaded = true }
        } else tab.loaded = true
        if (activate) activate(tab) else syncUi()
        if (focus) root.postDelayed({ startEditing() }, 120)
        if (::tabsCount.isInitialized) tabsCount.bounce()
        return tab
    }

    /** dir: 0 = 즉시 전환, ±1 = 좌우로 미끄러지며 전환 */
    private fun activate(tab: Tab, dir: Int = 0) {
        val prev = active
        if (prev === tab) { syncUi(); return }
        active = tab
        if (!tab.loaded) { tab.webView.loadUrl(tab.url); tab.loaded = true }
        val wv = tab.webView
        wv.visibility = View.VISIBLE
        wv.bringToFront()
        if (dir != 0 && prev != null && pages.width > 0) {
            val w = pages.width.toFloat()
            wv.translationX = dir * w
            wv.alpha = 1f
            wv.anim(520, Spring(0.86f)).translationX(0f).start()
            prev.webView.anim(380).translationX(-dir * w * 0.35f).alpha(0f).withEndAction {
                if (active !== prev) prev.webView.visibility = View.GONE
                prev.webView.translationX = 0f
                prev.webView.alpha = 1f
            }.start()
        } else {
            wv.translationX = 0f; wv.alpha = 1f
            prev?.webView?.visibility = View.GONE
        }
        if (findBar.visibility == View.VISIBLE) closeFind()
        setCollapsed(false)
        syncUi()
    }

    private fun closeTab(tab: Tab) {
        val i = tabs.indexOf(tab)
        if (i < 0) return
        if (!tab.isNewTab) closedUrls.addLast(tab.url)
        tabs.removeAt(i)
        if (tab === active) {
            active = null
            val next = tabs.getOrNull(i) ?: tabs.getOrNull(i - 1)
            if (next != null) activate(next) else newTab(NEWTAB)
        }
        pages.removeView(tab.webView)
        tab.webView.destroy()
        syncUi()
    }

    private fun swipeTab(dir: Int) {
        val i = tabs.indexOf(active)
        val j = i + dir
        when {
            j in tabs.indices -> activate(tabs[j], dir)
            dir > 0 -> { val t = newTab(NEWTAB, activate = false); activate(t, dir) }
            else -> bar.anim(140).translationX(dp(14)).withEndAction { bar.anim(500, Spring(0.4f)).translationX(0f).start() }.start()
        }
    }

    private fun saveTabs() {
        val arr = JSONArray()
        tabs.forEach { arr.put(if (it.isNewTab) "" else it.url) }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString("tabs", arr.toString())
            .putInt("active", tabs.indexOf(active))
            .apply()
    }

    private fun restoreTabs() {
        val p = getSharedPreferences(PREFS, MODE_PRIVATE)
        val s = p.getString("tabs", null) ?: return
        val arr = try { JSONArray(s) } catch (_: Exception) { return }
        for (i in 0 until arr.length()) {
            val u = arr.optString(i)
            newTab(if (u.isEmpty()) NEWTAB else u, activate = false, lazy = true)
        }
        (tabs.getOrNull(p.getInt("active", 0)) ?: tabs.firstOrNull())?.let { activate(it) }
    }

    // ════════════════════════════ WebView ════════════════════════════

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun configureWebView(tab: Tab) {
        val wv = tab.webView
        wv.setBackgroundColor(if (dark) 0xFF0B0F1E.toInt() else Color.WHITE)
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
            userAgentString = mobileUA
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme in listOf("http", "https", "file", "about", "data", "javascript", "blob")) return false
                openExternal(uri, view)
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                tab.url = url; tab.loading = true; tab.error = null
                if (favicon != null) tab.favicon = favicon
                if (tab === active) { syncUi(); renderError() }
            }
            override fun onPageFinished(view: WebView, url: String) {
                tab.loading = false
                if (tab === active) syncUi()
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                tab.url = url
                if (tab === active) syncUi()
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                tab.error = "${error.description} (${error.errorCode})"
                tab.errorUrl = request.url.toString()
                tab.title = "연결할 수 없음"
                if (tab === active) renderError()
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                tab.progress = newProgress
                if (tab === active) updateProgress()
            }
            override fun onReceivedTitle(view: WebView, title: String?) { tab.title = title.orEmpty() }
            override fun onReceivedIcon(view: WebView, icon: Bitmap?) { tab.favicon = icon }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture) return false // 팝업 차단
                val t = newTab(null, index = tabs.indexOf(tab) + 1)
                (resultMsg.obj as WebView.WebViewTransport).webView = t.webView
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
            if (tab !== active || findBar.visibility != View.VISIBLE) return@setFindListener
            findCount.text = if (n == 0) "0/0" else "${ord + 1}/$n"
            if (done && n == 0 && findInput.text.isNotEmpty()) findBar.shake()
        }

        wv.setDownloadListener { url, ua, cd, mime, _ -> download(url, ua, cd, mime) }

        // 길게 누르기: 링크/이미지 메뉴
        wv.setOnLongClickListener {
            val r = wv.hitTestResult
            val extra = r.extra ?: return@setOnLongClickListener false
            when (r.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> { showLinkSheet(extra, null); true }
                WebView.HitTestResult.IMAGE_TYPE -> { showLinkSheet(null, extra); true }
                WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                    val msg = Handler(Looper.getMainLooper()) { m -> showLinkSheet(m.data.getString("url") ?: extra, extra); true }.obtainMessage()
                    wv.requestFocusNodeHref(msg)
                    true
                }
                else -> false
            }
        }

        // 스크롤 내리면 바가 작게 접히고, 올리면 펼쳐짐 (Safari 스타일)
        wv.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (tab !== active || editing) return@setOnScrollChangeListener
            val dy = y - oldY
            if ((dy > 0) != (scrollAcc > 0)) scrollAcc = 0
            scrollAcc += dy
            if (scrollAcc > dpi(28) && y > dpi(80)) setCollapsed(true)
            else if (scrollAcc < -dpi(28) || y <= 0) setCollapsed(false)
        }
    }

    private fun openExternal(uri: Uri, view: WebView) {
        try {
            val intent = if (uri.scheme == "intent") Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, uri)
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            startActivity(intent)
        } catch (_: Exception) {
            if (uri.scheme == "intent") {
                val fallback = try { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") } catch (_: Exception) { null }
                if (fallback != null) view.loadUrl(fallback) else toast("이 링크를 열 수 있는 앱이 없어요")
            } else toast("이 링크를 열 수 있는 앱이 없어요")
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
            toast("다운로드 시작 · $name")
        } catch (_: Exception) {
            toast("다운로드할 수 없어요")
        }
    }

    @Suppress("DEPRECATION")
    private fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) { callback.onCustomViewHidden(); return }
        customView = view
        customCallback = callback
        view.setBackgroundColor(Color.BLACK)
        root.addView(view, flp(MATCH, MATCH))
        view.alpha = 0f
        view.anim(250).alpha(1f).start()
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.hide(WindowInsets.Type.systemBars())
        else window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    @Suppress("DEPRECATION")
    private fun hideCustomView() {
        val v = customView ?: return
        root.removeView(v)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.show(WindowInsets.Type.systemBars())
        else setupWindow()
    }

    // ════════════════════════════ 주소창 / 툴바 ════════════════════════════

    private fun toUrl(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return null
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*").matches(s) || Regex("^(about|data|view-source):.*").matches(s)) return s
        if (Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?([/?#].*)?$", RegexOption.IGNORE_CASE).matches(s)) return "http://$s"
        if (!s.contains(' ') && Regex("^[^\\s/?#]+\\.[a-zA-Z\\u00a1-\\uffff]{2,}(:\\d+)?([/?#].*)?$").matches(s)) return "https://$s"
        return "https://www.google.com/search?q=" + Uri.encode(s)
    }

    private fun navigate(input: String) {
        val url = toUrl(input) ?: return
        val t = active ?: return
        stopEditing()
        t.url = url
        t.error = null
        t.loaded = true
        t.webView.loadUrl(url)
        t.webView.requestFocus()
        syncUi()
    }

    private fun startEditing() {
        if (editing) return
        val t = active ?: return
        editing = true
        setCollapsed(false)
        address.isFocusableInTouchMode = true
        address.layoutParams = llp(0, MATCH, 1f)
        address.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        address.setText(if (t.isNewTab) "" else t.url)
        address.requestFocus()
        address.selectAll()
        address.post { imm.showSoftInput(address, InputMethodManager.SHOW_IMPLICIT) }
        updateSiteIcon()
        bar.bounce(1.03f)
    }

    private fun stopEditing() {
        if (!editing) return
        editing = false
        imm.hideSoftInputFromWindow(address.windowToken, 0)
        address.isFocusableInTouchMode = false
        address.clearFocus()
        address.layoutParams = llp(WRAP, MATCH)
        address.gravity = Gravity.CENTER
        applyInsets()
        syncUi()
    }

    private fun setCollapsed(c: Boolean) {
        if (collapsed == c) return
        if (c && (editing || sheet != null || findBar.visibility == View.VISIBLE)) return
        collapsed = c
        bar.interceptAll = c
        val s = if (c) 0.76f else 1f
        bar.anim(560, Spring(if (c) 0.82f else 0.6f)).scaleX(s).scaleY(s).translationY(if (c) dp(6) else 0f).start()
        for (v in listOf(backBtn, tabsBtn, menuBtn)) {
            v.anim(if (c) 180L else 420L, if (c) SMOOTH else Spring(0.55f))
                .alpha(if (c) 0f else 1f).scaleX(if (c) 0.5f else 1f).scaleY(if (c) 0.5f else 1f).start()
        }
        pill.background.alpha = if (c) 0 else 255
    }

    private fun syncUi() {
        val t = active ?: return
        backBtn.imageAlpha = if (t.webView.canGoBack()) 255 else 90
        if (!editing) {
            address.setText(if (t.isNewTab) "" else displayHost(t.url))
        }
        tabsCount.text = tabs.size.toString()
        updateSiteIcon()
        updateProgress()
        renderError()
    }

    private fun displayHost(url: String): String {
        val host = Uri.parse(url).host ?: return url
        return host.removePrefix("www.")
    }

    private fun updateSiteIcon() {
        val t = active ?: return
        val (res, tint) = when {
            editing || t.isNewTab -> R.drawable.ic_search to cDim
            t.url.startsWith("https://") -> R.drawable.ic_lock to 0xFF3CCF7A.toInt()
            else -> R.drawable.ic_info to cDim
        }
        if (siteIcon.tag == res) return
        siteIcon.tag = res
        siteIcon.anim(110).scaleX(0f).scaleY(0f).withEndAction {
            siteIcon.setImageResource(res)
            siteIcon.imageTintList = ColorStateList.valueOf(tint)
            siteIcon.anim(420, Spring(0.45f)).scaleX(1f).scaleY(1f).start()
        }.start()
    }

    private fun updateProgress() {
        val t = active ?: return
        if (t.loading && t.progress < 100 && !t.isNewTab) {
            progress.alpha = 1f
            progress.anim(260).scaleX(max(t.progress, 8) / 100f).start()
        } else if (progress.alpha > 0f) {
            progress.anim(160).scaleX(1f).withEndAction {
                progress.anim(380).alpha(0f).withEndAction { if (active?.loading != true) progress.scaleX = 0f }.start()
            }.start()
        }
    }

    private fun renderError() {
        val t = active
        val err = t?.error
        if (err != null && t.errorUrl != null) {
            errorUrlText.text = t.errorUrl
            errorCodeText.text = err
            if (errorCard.visibility != View.VISIBLE) {
                errorCard.visibility = View.VISIBLE
                errorCard.alpha = 0f; errorCard.scaleX = 0.86f; errorCard.scaleY = 0.86f
                errorCard.anim(620, Spring(0.6f)).alpha(1f).scaleX(1f).scaleY(1f).start()
            }
        } else if (errorCard.visibility == View.VISIBLE) {
            errorCard.anim(200).alpha(0f).scaleX(0.9f).scaleY(0.9f).withEndAction { errorCard.visibility = View.GONE }.start()
        }
    }

    // ════════════════════════════ 찾기 ════════════════════════════

    private fun openFind() {
        setCollapsed(false)
        findBar.visibility = View.VISIBLE
        findBar.translationY = -dp(90)
        findBar.alpha = 0f
        findBar.anim(600, Spring(0.62f)).translationY(0f).alpha(1f).start()
        findInput.requestFocus()
        findInput.selectAll()
        findInput.post { imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT) }
        if (findInput.text.isNotEmpty()) active?.webView?.findAllAsync(findInput.text.toString())
    }

    private fun closeFind() {
        if (findBar.visibility != View.VISIBLE) return
        imm.hideSoftInputFromWindow(findInput.windowToken, 0)
        findInput.clearFocus()
        tabs.forEach { it.webView.clearMatches() }
        findBar.anim(240).translationY(-dp(90)).alpha(0f).withEndAction { findBar.visibility = View.GONE }.start()
    }

    // ════════════════════════════ 시트(메뉴) ════════════════════════════

    private fun showMainMenu() {
        val t = active ?: return
        val wv = t.webView
        val items = mutableListOf(
            SheetItem(R.drawable.ic_plus, "새 탭") { newTab(NEWTAB, focus = true) },
            SheetItem(R.drawable.ic_forward, "앞으로", enabled = wv.canGoForward()) { wv.goForward() },
            if (t.loading) SheetItem(R.drawable.ic_close, "로딩 중지") { wv.stopLoading() }
            else SheetItem(R.drawable.ic_reload, "새로고침") { wv.reload() },
            SheetItem(R.drawable.ic_search, "페이지에서 찾기", enabled = !t.isNewTab) { openFind() },
            SheetItem(R.drawable.ic_desktop, "데스크톱 사이트", checked = t.desktop, enabled = !t.isNewTab) {
                t.desktop = !t.desktop
                wv.settings.userAgentString = if (t.desktop) desktopUA else mobileUA
                wv.reload()
            },
            SheetItem(R.drawable.ic_share, "공유", enabled = !t.isNewTab) { share(t.url) },
            SheetItem(R.drawable.ic_copy, "링크 복사", enabled = !t.isNewTab) { copy(t.url) },
        )
        if (closedUrls.isNotEmpty()) items.add(SheetItem(R.drawable.ic_restore, "닫은 탭 다시 열기") { newTab(closedUrls.removeAt(closedUrls.lastIndex)) })
        showSheet(null, items, anchorEnd = true)
    }

    private fun showLinkSheet(link: String?, image: String?) {
        val items = mutableListOf<SheetItem>()
        if (link != null) {
            items += SheetItem(R.drawable.ic_open, "새 탭에서 열기") {
                newTab(link, activate = false, index = tabs.indexOf(active) + 1)
                toast("백그라운드 탭에서 열었어요")
            }
            items += SheetItem(R.drawable.ic_copy, "링크 복사") { copy(link) }
            items += SheetItem(R.drawable.ic_share, "링크 공유") { share(link) }
        }
        if (image != null) {
            items += SheetItem(R.drawable.ic_image, "새 탭에서 이미지 열기") { newTab(image, index = tabs.indexOf(active) + 1) }
            items += SheetItem(R.drawable.ic_down, "이미지 다운로드") { download(image, mobileUA, null, null) }
        }
        showSheet(link ?: image, items, anchorEnd = false)
    }

    private fun showSheet(title: String?, items: List<SheetItem>, anchorEnd: Boolean) {
        dismissSheet()
        setCollapsed(false)
        val layer = FrameLayout(this)
        val dim = View(this).apply { setBackgroundColor(0x33000000); alpha = 0f }
        layer.addView(dim, flp(MATCH, MATCH))
        layer.setOnClickListener { dismissSheet() }

        val card = glass(dp(26)).apply { elevation = dp(22); refraction = dp(12f); isClickable = true; alpha = 0f }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(8), dpi(8), dpi(8), dpi(8)) }
        if (title != null) {
            list.addView(TextView(this).apply {
                text = title; textSize = 12f; setTextColor(cDim); maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dpi(14), dpi(8), dpi(14), dpi(8))
            })
        }
        items.forEach { item ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(14), 0, dpi(14), 0)
                background = RippleDrawable(ColorStateList.valueOf(cRipple), null, GradientDrawable().apply { cornerRadius = dp(16); setColor(Color.WHITE) })
                isEnabled = item.enabled
                alpha = if (item.enabled) 1f else 0.38f
                setOnClickListener { dismissSheet(); item.action() }
            }
            r.addView(ImageView(this).apply {
                setImageResource(item.icon); imageTintList = ColorStateList.valueOf(cText); scaleType = ImageView.ScaleType.FIT_CENTER
            }, llp(dpi(20), dpi(20)).apply { marginEnd = dpi(14) })
            r.addView(TextView(this).apply { text = item.label; textSize = 15f; setTextColor(cText) }, llp(0, WRAP, 1f))
            if (item.checked != null) r.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_check); imageTintList = ColorStateList.valueOf(cAccent)
                alpha = if (item.checked) 1f else 0f
            }, llp(dpi(20), dpi(20)))
            list.addView(r, llp(MATCH, dpi(48)))
        }
        card.addView(list, flp(MATCH, WRAP))
        val bottom = navBottom + dpi(10 + 58 + 10)
        val lp = if (anchorEnd) flp(dpi(268), WRAP, Gravity.BOTTOM or Gravity.END).apply { rightMargin = dpi(14); bottomMargin = bottom }
                 else flp(MATCH, WRAP, Gravity.BOTTOM).apply { leftMargin = dpi(12); rightMargin = dpi(12); bottomMargin = bottom }
        layer.addView(card, lp)
        root.addView(layer, flp(MATCH, MATCH))
        sheet = layer

        dim.anim(250).alpha(1f).start()
        card.post {
            card.pivotX = if (anchorEnd) card.width - dp(24) else card.width / 2f
            card.pivotY = card.height.toFloat()
            card.scaleX = 0.4f; card.scaleY = 0.4f; card.translationY = dp(30)
            card.anim(560, Spring(0.68f)).alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).start()
            // 항목이 순서대로 떠오름
            for (i in 0 until list.childCount) {
                val c = list.getChildAt(i)
                val target = c.alpha
                c.alpha = 0f; c.translationY = dp(10)
                c.anim(420, SMOOTH).alpha(target).translationY(0f).setStartDelay(40L + i * 28L).start()
            }
        }
    }

    private fun dismissSheet() {
        val layer = sheet ?: return
        sheet = null
        layer.isClickable = false
        val card = layer.getChildAt(1)
        layer.getChildAt(0).anim(200).alpha(0f).start()
        card.anim(190).alpha(0f).scaleX(0.85f).scaleY(0.85f).translationY(dp(16)).withEndAction { root.removeView(layer) }.start()
    }

    private fun share(url: String) {
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
        if (Build.VERSION.SDK_INT < 33) toast("링크를 복사했어요")
    }

    // ════════════════════════════ 토스트 ════════════════════════════

    private fun toast(msg: String) {
        val pillToast = glass(dp(20)).apply { elevation = dp(12); refraction = dp(6f) }
        pillToast.addView(TextView(this).apply {
            text = msg; textSize = 13f; setTextColor(cText); setPadding(dpi(18), dpi(11), dpi(18), dpi(11)); maxLines = 2
        }, flp(WRAP, WRAP))
        root.addView(pillToast, flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = navBottom + dpi(84) })
        pillToast.alpha = 0f; pillToast.translationY = dp(24); pillToast.scaleX = 0.8f; pillToast.scaleY = 0.8f
        pillToast.anim(520, Spring(0.6f)).alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).start()
        root.postDelayed({
            pillToast.anim(260).alpha(0f).translationY(dp(12)).withEndAction { root.removeView(pillToast) }.start()
        }, 1900)
    }

    // ════════════════════════════ 탭 전환 화면 ════════════════════════════

    private fun captureThumb(tab: Tab?, done: () -> Unit) {
        val wv = tab?.webView
        if (wv == null || wv.width == 0 || wv.visibility != View.VISIBLE) { done(); return }
        val loc = IntArray(2)
        wv.getLocationInWindow(loc)
        val barLoc = IntArray(2)
        bar.getLocationInWindow(barLoc)
        val bottom = min(loc[1] + wv.height, barLoc[1] - dpi(6))
        val rect = Rect(loc[0], loc[1], loc[0] + wv.width, bottom)
        if (rect.height() <= 0) { done(); return }
        val bmp = Bitmap.createBitmap(max(1, rect.width() / 2), max(1, rect.height() / 2), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, rect, bmp, { r ->
                if (r == PixelCopy.SUCCESS) tab.thumb = bmp
                done()
            }, Handler(Looper.getMainLooper()))
        } catch (_: Exception) { done() }
    }

    private fun openSwitcher() {
        if (switcher.visibility == View.VISIBLE) return
        dismissSheet(); closeFind(); stopEditing()
        captureThumb(active) {
            buildGrid(animate = true)
            switcher.visibility = View.VISIBLE
            switcher.alpha = 0f
            switcher.anim(240).alpha(1f).start()
            switcherAurora.animating = true
            pages.anim(340).scaleX(0.88f).scaleY(0.88f).alpha(0f).start()
            barHolder.anim(300).translationY(dp(140)).alpha(0f).start()
            switcherBar.translationY = dp(120)
            switcherBar.anim(620, Spring(0.66f)).translationY(0f).start()
            // 현재 탭 카드가 보이도록 스크롤
            switcherScroll.post {
                val idx = tabs.indexOf(active)
                val rowView = grid.getChildAt(idx / 2) ?: return@post
                switcherScroll.scrollTo(0, max(0, rowView.top - switcherScroll.height / 3))
            }
        }
    }

    private fun closeSwitcher(select: Tab?, card: View?) {
        if (switcher.visibility != View.VISIBLE) { select?.let { activate(it) }; return }
        select?.let { if (it !== active) activate(it) }
        card?.anim(280).let { it?.scaleX(1.12f)?.scaleY(1.12f)?.alpha(0f)?.start() }
        switcherBar.anim(260).translationY(dp(120)).start()
        switcher.anim(300).alpha(0f).setStartDelay(60).withEndAction {
            switcher.visibility = View.GONE
            switcherAurora.animating = false
            grid.removeAllViews()
        }.start()
        pages.scaleX = 0.9f; pages.scaleY = 0.9f
        pages.anim(620, Spring(0.74f)).scaleX(1f).scaleY(1f).alpha(1f).start()
        barHolder.anim(620, Spring(0.7f)).translationY(-max(0, imeBottom - navBottom).toFloat()).alpha(1f).start()
        setCollapsed(false)
        syncUi()
    }

    private fun buildGrid(animate: Boolean) {
        grid.removeAllViews()
        switcherTitle.text = "탭 ${tabs.size}개"
        val gap = dpi(14)
        val w = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val cols = if (w > dpi(600)) 3 else 2
        val colW = (w - gap * (cols + 1)) / cols
        val cardH = (colW * 1.45f).toInt()
        var row: LinearLayout? = null
        tabs.forEachIndexed { i, t ->
            if (i % cols == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false }
                grid.addView(row, llp(MATCH, WRAP).apply { bottomMargin = gap })
            }
            val card = makeCard(t)
            row!!.addView(card, llp(colW, cardH).apply { marginStart = gap })
            if (animate) {
                card.alpha = 0f; card.scaleX = 0.82f; card.scaleY = 0.82f; card.translationY = dp(40)
                card.anim(640, Spring(0.7f)).alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setStartDelay(30L + i * 35L).start()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeCard(t: Tab): View {
        val radius = dp(22)
        val card = FrameLayout(this).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, radius) }
            }
            clipToOutline = true
            elevation = dp(10)
            background = ColorDrawable(if (dark) 0xFF1B1E33.toInt() else Color.WHITE)
            if (t === active) foreground = GradientDrawable().apply { cornerRadius = radius; setStroke(dpi(3), cAccent) }
        }
        val thumb = t.thumb
        if (thumb != null) {
            card.addView(TopCropImageView(this).apply { setImageBitmap(thumb) }, flp(MATCH, MATCH))
        } else {
            card.addView(TextView(this).apply {
                text = if (t.isNewTab) "새 탭" else displayHost(t.url)
                textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFF6D5DFC.toInt(), 0xFF3A8DFF.toInt(), 0xFF00C6FF.toInt()))
            }, flp(MATCH, MATCH))
        }
        val strip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.BOTTOM
            setPadding(dpi(12), 0, dpi(12), dpi(10))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x00000000))
        }
        t.favicon?.let { fav ->
            strip.addView(ImageView(this).apply { setImageBitmap(fav) }, llp(dpi(16), dpi(16)).apply { marginEnd = dpi(7); bottomMargin = dpi(1) })
        }
        strip.addView(TextView(this).apply {
            text = t.title.ifEmpty { if (t.isNewTab) "새 탭" else displayHost(t.url) }
            textSize = 12f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, llp(0, WRAP, 1f))
        card.addView(strip, flp(MATCH, dpi(58), Gravity.BOTTOM))

        val close = ImageView(this).apply {
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dpi(7), dpi(7), dpi(7), dpi(7))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x66000000) }
            setOnClickListener { closeFromSwitcher(t, card, 1) }
            pressable(0.8f)
        }
        card.addView(close, flp(dpi(28), dpi(28), Gravity.TOP or Gravity.END).apply { topMargin = dpi(8); rightMargin = dpi(8) })

        // 탭 = 선택, 좌우 스와이프 = 닫기
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var dragging = false
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; dragging = false; v.anim(120).scaleX(0.95f).scaleY(0.95f).start() }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!dragging && abs(dx) > slop) { dragging = true; v.parent.requestDisallowInterceptTouchEvent(true) }
                    if (dragging) { v.translationX = dx; v.alpha = 1f - min(abs(dx) / v.width, 1f) * 0.7f; v.rotation = dx / v.width * 6f }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = e.rawX - downX
                    if (dragging && abs(dx) > v.width * 0.33f) closeFromSwitcher(t, v, if (dx > 0) 1 else -1)
                    else if (dragging) v.anim(520, Spring(0.55f)).translationX(0f).rotation(0f).alpha(1f).scaleX(1f).scaleY(1f).start()
                    else { v.anim(400, Spring(0.5f)).scaleX(1f).scaleY(1f).start(); closeSwitcher(t, v) }
                }
                MotionEvent.ACTION_CANCEL -> v.anim(420, Spring(0.55f)).translationX(0f).rotation(0f).alpha(1f).scaleX(1f).scaleY(1f).start()
            }
            true
        }
        return card
    }

    private fun closeFromSwitcher(t: Tab, card: View, dir: Int) {
        card.anim(240).translationX(dir * card.width * 1.2f).alpha(0f).rotation(dir * 10f).withEndAction {
            val wasLast = tabs.size == 1
            closeTab(t)
            if (wasLast) closeSwitcher(active, null) else buildGrid(animate = false)
        }.start()
    }
}
