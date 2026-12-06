package com.playnest.launcher;

import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import com.getcapacitor.Bridge;
import com.getcapacitor.BridgeWebViewClient;
import java.io.ByteArrayInputStream;
import java.util.HashMap;

/** 광고 서버로 가는 요청을 막음 (게임 안 iframe 포함). 목록은 electron/adblock.cjs 와 같게 유지 */
public class AdBlock extends BridgeWebViewClient {
    static volatile boolean enabled = true;
    static final String[] HOSTS = {
        "imasdk.googleapis.com", "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com",
        "google-analytics.com", "googletagmanager.com", "adtrafficquality.google", "2mdn.net", "adservice.google.com",
        "amazon-adsystem.com", "adnxs.com", "criteo.com", "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net",
        "taboola.com", "outbrain.com", "moatads.com", "adsafeprotected.com", "applovin.com", "unityads.unity3d.com",
        "adinplay.com", "cpmstar.com", "aniview.com", "spotxchange.com", "smartadserver.com", "adsterra.com", "propellerads.com",
        "an.yandex.ru", "mc.yandex.ru", "adcolony.com", "vungle.com", "inmobi.com", "mopub.com", "adform.net",
        "casalemedia.com", "sharethrough.com", "teads.tv", "yieldmo.com", "33across.com", "lijit.com", "sonobi.com", "gumgum.com",
    };

    public AdBlock(Bridge bridge) { super(bridge); }

    static boolean isAd(Uri uri) {
        String h = uri.getHost();
        if (h == null) return false;
        for (String d : HOSTS) if (h.equals(d) || h.endsWith("." + d)) return true;
        return false;
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        if (enabled && isAd(request.getUrl())) {
            // 실패 응답 → 게임의 광고 SDK가 "광고 없음"으로 처리하고 바로 게임을 이어감
            return new WebResourceResponse("text/plain", "utf-8", 404, "Blocked", new HashMap<>(), new ByteArrayInputStream(new byte[0]));
        }
        return super.shouldInterceptRequest(view, request);
    }
}
