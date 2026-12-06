package com.playnest.launcher;

import android.os.Build;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(GamePlugin.class);
        super.onCreate(savedInstanceState);

        WebView wv = getBridge().getWebView();
        // 광고 차단
        getBridge().setWebViewClient(new AdBlock(getBridge()));
        // 게임 안 전체 화면 지원
        wv.setWebChromeClient(new GameChromeClient(getBridge(), this));

        WebSettings s = wv.getSettings();
        s.setMediaPlaybackRequiresUserGesture(false); // 게임 사운드·광고 영상 자동 재생
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        // 게임을 돌리는 웹뷰 렌더러를 시스템이 함부로 종료하지 않도록 우선순위를 높임
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        wv.setLayerType(WebView.LAYER_TYPE_HARDWARE, null);
    }
}
