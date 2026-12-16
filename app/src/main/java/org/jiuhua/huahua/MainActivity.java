package org.jiuhua.huahua;

import android.app.Activity;
import android.app.StatusBarManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.AtomicFile;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** 花花接棒的外殼：畫面與規則都在 assets/index.html，這裡只負責手機本身的事。沒有網路權限。 */
public class MainActivity extends Activity {
    static final String CATCH = "org.jiuhua.huahua.CATCH";
    private static final int BACKUP = 1, RESTORE = 2, MAX_RESTORE = 20_000_000;

    private WebView web;
    private ClipboardManager clips;
    private boolean ready, catching;
    private String waiting;      // 畫面還沒載入完就收到的分享文字
    private String backupText;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        clips = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(0x17, 0x3a, 0x63));
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // 畫面避開狀態列、導覽列與鍵盤
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            }
            return in;
        });
        setContentView(root);
        // 測試版才開，讓模擬器測試能檢查畫面；要用 USB 連上電腦才碰得到
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowContentAccess(false);
        web.addJavascriptInterface(new Shell(), "Shell");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;     // 這個 WebView 只顯示自己的畫面，不開任何網頁
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                ready = true;
                deliver();
            }
        });
        web.loadUrl("file:///android_asset/index.html");
        if (state == null) receive(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        receive(intent);
    }

    private void receive(Intent in) {
        if (in == null || (in.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String a = in.getAction();
        CharSequence t = Intent.ACTION_SEND.equals(a) ? in.getCharSequenceExtra(Intent.EXTRA_TEXT)
                : Intent.ACTION_PROCESS_TEXT.equals(a) ? in.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT) : null;
        if (t != null) waiting = t.toString();
        if (CATCH.equals(a)) catching = true;
        deliver();
    }

    /** Android 10 起，只有在最前面的 App 才能讀剪貼簿，所以等視窗拿到焦點。 */
    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) deliver();
    }

    private void deliver() {
        if (!ready) return;
        if (waiting != null) {
            String t = waiting;
            waiting = null;
            js("arrive", t, "'share'");
        }
        if (catching && hasWindowFocus()) {
            catching = false;
            js("arrive", clip(), "'tile'");
        }
    }

    private void js(String fn, String text, String more) {
        web.evaluateJavascript("Huahua." + fn + "(" + JSONObject.quote(text) + (more == null ? "" : "," + more) + ")", null);
    }

    private String clip() {
        ClipData d = clips.getPrimaryClip();
        if (d == null || d.getItemCount() == 0) return "";
        CharSequence t = d.getItemAt(0).getText();
        return t == null ? "" : t.toString();
    }

    @Override
    public void onBackPressed() {
        if (ready) web.evaluateJavascript("Huahua.back()", null);
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            if (code == BACKUP) {
                try (OutputStream o = getContentResolver().openOutputStream(data.getData(), "wt")) {
                    if (o == null || backupText == null) throw new IOException();
                    o.write(backupText.getBytes(StandardCharsets.UTF_8));
                }
                js("told", "備份好了。", "false");
            } else if (code == RESTORE) {
                try (InputStream i = getContentResolver().openInputStream(data.getData())) {
                    if (i == null) throw new IOException();
                    js("restored", read(i), null);
                }
            }
        } catch (IOException | SecurityException e) {
            js("told", "檔案讀寫失敗，內容沒有更動。", "true");
        }
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) > 0; ) {
            o.write(b, 0, n);
            if (o.size() > MAX_RESTORE) throw new IOException();
        }
        return new String(o.toByteArray(), StandardCharsets.UTF_8);
    }

    private boolean start(Intent i) {
        try {
            startActivity(i);
            return true;
        } catch (RuntimeException e) {   // 沒有 App 能開、沒有權限，或內容太大
            return false;
        }
    }

    private static Intent textIntent(String text) {
        return new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
    }

    /** 給 index.html 呼叫的手機功能。 */
    class Shell {
        private AtomicFile file(String name) {
            return new AtomicFile(new File(getFilesDir(), name + ".json"));
        }

        @JavascriptInterface
        public synchronized String load() {
            try {
                return new String(file("huahua").readFully(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "";
            }
        }

        @JavascriptInterface
        public boolean save(String text) {
            return save(text, "huahua");
        }

        /** 先寫暫存檔再換上，寫到一半斷電也不會弄壞舊資料。 */
        @JavascriptInterface
        public synchronized boolean save(String text, String name) {
            AtomicFile f = file("broken".equals(name) ? "broken" : "huahua");
            FileOutputStream o = null;
            try {
                o = f.startWrite();
                o.write(text.getBytes(StandardCharsets.UTF_8));
                f.finishWrite(o);
                return true;
            } catch (IOException e) {
                if (o != null) f.failWrite(o);
                return false;
            }
        }

        @JavascriptInterface
        public boolean copy(String text) {
            try {
                clips.setPrimaryClip(ClipData.newPlainText("花花接棒", text));
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        }

        /** 舊版 WebView 不會跟著手機切換深色，所以直接告訴畫面。 */
        @JavascriptInterface
        public boolean dark() {
            return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        }

        @JavascriptInterface
        public String paste() {
            return clip();
        }

        @JavascriptInterface
        public boolean open(String url, String pkg) {
            if (url == null || !url.startsWith("https://")) return false;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
            if (pkg != null && !pkg.isEmpty() && start(new Intent(i).setPackage(pkg))) return true;
            return start(i);
        }

        @JavascriptInterface
        public boolean share(String text, String pkg) {
            return start(textIntent(text).setPackage(pkg));
        }

        @JavascriptInterface
        public boolean shareAll(String text) {
            return start(Intent.createChooser(textIntent(text), "交給誰？"));
        }

        /** 手機上能收文字的 App，讓使用者自己指定。 */
        @JavascriptInterface
        public String apps() {
            JSONArray out = new JSONArray();
            Set<String> seen = new HashSet<>();
            seen.add(getPackageName());
            for (ResolveInfo r : getPackageManager().queryIntentActivities(textIntent(""), 0)) {
                String p = r.activityInfo.packageName;
                if (!seen.add(p)) continue;
                try {
                    out.put(new JSONObject().put("pkg", p).put("label", String.valueOf(r.activityInfo.applicationInfo.loadLabel(getPackageManager()))));
                } catch (JSONException ignored) {
                    // 名稱讀不到就略過這個 App
                }
            }
            return out.toString();
        }

        @JavascriptInterface
        public void backup(String text) {
            runOnUiThread(() -> {
                backupText = text;
                pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).putExtra(Intent.EXTRA_TITLE, "花花接棒備份.json"), BACKUP);
            });
        }

        @JavascriptInterface
        public void restore() {
            runOnUiThread(() -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT), RESTORE));
        }

        private void pick(Intent i, int code) {
            try {
                startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE).setType(code == BACKUP ? "application/json" : "*/*"), code);
            } catch (RuntimeException e) {
                js("told", "這支手機打不開檔案選擇器。", "true");
            }
        }

        @JavascriptInterface
        public void addTile() {
            runOnUiThread(() -> {
                if (Build.VERSION.SDK_INT < 33) {
                    js("told", "把手機上方的面板完全拉下來，點編輯（鉛筆），把「接棒」拖進去。", "false");
                    return;
                }
                StatusBarManager bar = getSystemService(StatusBarManager.class);
                bar.requestAddTileService(new ComponentName(MainActivity.this, CatchTile.class), "接棒",
                        Icon.createWithResource(MainActivity.this, R.drawable.baton), getMainExecutor(), r -> { });
            });
        }

        @JavascriptInterface
        public void close() {
            runOnUiThread(() -> moveTaskToBack(true));
        }
    }
}
