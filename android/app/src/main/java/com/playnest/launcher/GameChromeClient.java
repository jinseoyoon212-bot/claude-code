package com.playnest.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import com.getcapacitor.Bridge;
import com.getcapacitor.BridgeWebChromeClient;

/**
 * 게임 안의 "전체 화면" 버튼(Unity, 광고 영상 등)이 실제로 전체 화면이 되도록 처리.
 * Capacitor 기본 구현은 전체 화면 요청을 바로 취소해 버려서 아무 반응이 없음.
 */
public class GameChromeClient extends BridgeWebChromeClient {
    private final AppCompatActivity activity;
    private View custom;
    private CustomViewCallback callback;
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { onHideCustomView(); }
    };

    public GameChromeClient(Bridge bridge, AppCompatActivity activity) {
        super(bridge);
        this.activity = activity;
        activity.getOnBackPressedDispatcher().addCallback(activity, back);
    }

    @Override
    public void onShowCustomView(View view, CustomViewCallback cb) {
        if (custom != null) { cb.onCustomViewHidden(); return; }
        custom = view; callback = cb;
        view.setBackgroundColor(Color.BLACK);
        decor().addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        GamePlugin.immersive(activity.getWindow(), true);
        back.setEnabled(true);
    }

    @Override
    public void onHideCustomView() {
        if (custom == null) return;
        decor().removeView(custom);
        custom = null;
        back.setEnabled(false);
        GamePlugin.immersive(activity.getWindow(), false);
        if (callback != null) { CustomViewCallback c = callback; callback = null; c.onCustomViewHidden(); }
    }

    private FrameLayout decor() { return (FrameLayout) ((Activity) activity).getWindow().getDecorView(); }
}
