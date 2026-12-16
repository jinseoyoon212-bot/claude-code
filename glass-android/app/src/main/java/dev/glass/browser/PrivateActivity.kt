package dev.glass.browser

import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import java.io.File

/**
 * 개인 정보 보호 브라우징. 별도 프로세스(:private)에서 실행되며 WebView 데이터 디렉터리를 분리해
 * 쿠키 · 로컬 저장소 · 캐시가 일반 탭과 섞이지 않습니다. 시작할 때 이전 세션의 데이터를 지웁니다.
 */
class PrivateActivity : MainActivity() {
    override val isPrivate = true

    override fun onCreate(savedInstanceState: Bundle?) {
        prepareProfile()
        super.onCreate(savedInstanceState)
    }

    private fun prepareProfile() {
        if (configured) return
        configured = true
        if (Build.VERSION.SDK_INT < 28) return
        runCatching { File(dataDir, "app_webview_private").deleteRecursively() }
        runCatching { WebView.setDataDirectorySuffix("private") }
    }

    companion object {
        private var configured = false
    }
}
