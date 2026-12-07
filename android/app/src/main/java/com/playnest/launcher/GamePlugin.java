package com.playnest.launcher;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import com.getcapacitor.JSObject;
import java.util.Arrays;
import java.util.List;
import android.net.Uri;
import android.view.Window;
import android.view.WindowManager;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** 게임 플레이 화면용 기능: 몰입 모드(상태바·내비게이션 바 숨김), 화면 방향, 화면 꺼짐 방지, 외부 브라우저 */
@CapacitorPlugin(name = "GameView")
public class GamePlugin extends Plugin {

    static void immersive(Window w, boolean on) {
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(w, w.getDecorView());
        if (on) {
            c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            c.show(WindowInsetsCompat.Type.systemBars());
        }
    }

    @PluginMethod
    public void setImmersive(PluginCall call) {
        boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        getActivity().runOnUiThread(() -> { immersive(getActivity().getWindow(), on); call.resolve(); });
    }

    @PluginMethod
    public void setOrientation(PluginCall call) {
        String mode = call.getString("mode", "auto");
        int o = "landscape".equals(mode) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            : "portrait".equals(mode) ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        getActivity().runOnUiThread(() -> { getActivity().setRequestedOrientation(o); call.resolve(); });
    }

    @PluginMethod
    public void keepAwake(PluginCall call) {
        boolean on = Boolean.TRUE.equals(call.getBoolean("on", false));
        getActivity().runOnUiThread(() -> {
            if (on) getActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            call.resolve();
        });
    }

    @PluginMethod
    public void setAdBlock(PluginCall call) {
        AdBlock.enabled = Boolean.TRUE.equals(call.getBoolean("on", true));
        call.resolve();
    }

    @PluginMethod
    public void openExternal(PluginCall call) {
        String url = call.getString("url", "");
        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) { call.reject("http(s) only"); return; }
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        getContext().startActivity(i);
        call.resolve();
    }

    /** 공식 게임 앱(설치된 경우)만 실행. 아무 앱이나 열지 않도록 목록으로 제한 */
    static final List<String> OFFICIAL_APPS = Arrays.asList("com.epicgames.fortnite", "com.roblox.client");

    @PluginMethod
    public void appInstalled(PluginCall call) {
        String pkg = call.getString("pkg", "");
        JSObject r = new JSObject();
        r.put("installed", OFFICIAL_APPS.contains(pkg) && getContext().getPackageManager().getLaunchIntentForPackage(pkg) != null);
        call.resolve(r);
    }

    @PluginMethod
    public void launchApp(PluginCall call) {
        String pkg = call.getString("pkg", "");
        JSObject r = new JSObject();
        Intent i = OFFICIAL_APPS.contains(pkg) ? getContext().getPackageManager().getLaunchIntentForPackage(pkg) : null;
        if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); getContext().startActivity(i); }
        r.put("launched", i != null);
        call.resolve(r);
    }
}
