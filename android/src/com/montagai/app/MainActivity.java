package com.montagai.app;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Montage AI — غلاف أندرويد أصلي.
 *
 * يعرض تطبيق الويب (index.html + الخطوط) من داخل assets عبر أصل آمن
 * https://appassets.androidplatform.net حتى تعمل الـ fetch و IndexedDB و localStorage
 * بشكل طبيعي، ويضيف:
 *   - اختيار ملفات الوسائط من الجهاز (onShowFileChooser)
 *   - حفظ الفيديوهات المصدَّرة في مجلد التنزيلات (جسر AndroidApp)
 *   - زر الرجوع لإغلاق النوافذ قبل الخروج
 */
public class MainActivity extends Activity {
    private static final String TAG = "MontageAI";
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + ASSET_HOST + "/index.html";
    private static final int REQ_FILE_CHOOSER = 1001;
    private static final int REQ_STORAGE_PERMISSION = 1002;
    private static final String DOWNLOAD_SUBDIR = "Montage AI";

    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private boolean pendingSaveAfterPermission = false;

    // حالة الحفظ القادم من جسر JavaScript
    private File pendingFile;
    private OutputStream pendingOut;
    private String pendingName = "montage.mp4";
    private String pendingMime = "video/mp4";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setStatusBarColor(Color.parseColor("#08080C"));
        window.setNavigationBarColor(Color.parseColor("#08080C"));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.parseColor("#08080C"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " MontageAndroid/1.0");

        webView.setWebViewClient(new AssetClient());
        webView.setWebChromeClient(new ChromeClient());
        webView.addJavascriptInterface(new Bridge(), "AndroidApp");

        boolean restored = false;
        if (savedInstanceState != null) {
            restored = webView.restoreState(savedInstanceState) != null;
        }
        if (!restored) {
            webView.loadUrl(START_URL);
        }
    }

    /* ------------------------------------------------------------------ */
    /* تحميل الملفات من assets عبر أصل https آمن                            */
    /* ------------------------------------------------------------------ */

    private class AssetClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (ASSET_HOST.equals(uri.getHost())) {
                return serveAsset(uri.getPath());
            }
            return null;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (ASSET_HOST.equals(uri.getHost())) return false;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (Exception e) {
                Log.w(TAG, "Cannot open external url: " + uri, e);
            }
            return true;
        }
    }

    private WebResourceResponse serveAsset(String path) {
        String clean = path == null ? "" : path;
        while (clean.startsWith("/")) clean = clean.substring(1);
        if (clean.isEmpty()) clean = "index.html";
        if (clean.contains("..")) return notFound();
        try {
            InputStream is = getAssets().open(clean);
            String mime = mimeTypeFor(clean);
            String encoding = null;
            if (mime.startsWith("text/") || mime.equals("application/javascript")
                    || mime.equals("application/json") || mime.equals("image/svg+xml")) {
                encoding = "utf-8";
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-cache");
            headers.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse(mime, encoding, 200, "OK", headers, is);
        } catch (IOException e) {
            return notFound();
        }
    }

    private WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mimeTypeFor(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        if (n.endsWith(".js") || n.endsWith(".mjs")) return "application/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".woff")) return "font/woff";
        if (n.endsWith(".ttf")) return "font/ttf";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".wav")) return "audio/wav";
        return "application/octet-stream";
    }

    /* ------------------------------------------------------------------ */
    /* منتقي الملفات                                                       */
    /* ------------------------------------------------------------------ */

    private class ChromeClient extends WebChromeClient {
        @Override
        public boolean onConsoleMessage(ConsoleMessage cm) {
            Log.d(TAG, cm.message() + " @" + cm.lineNumber());
            return true;
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
            }
            filePathCallback = callback;
            try {
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*", "audio/*"});
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(Intent.createChooser(intent, "اختر ملفات الوسائط"), REQ_FILE_CHOOSER);
                return true;
            } catch (Exception e) {
                filePathCallback = null;
                Toast.makeText(MainActivity.this, "تعذّر فتح مدير الملفات.", Toast.LENGTH_SHORT).show();
                return false;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE_CHOOSER) {
            if (filePathCallback == null) return;
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) {
                        results[i] = data.getClipData().getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /* ------------------------------------------------------------------ */
    /* جسر الحفظ في التنزيلات                                               */
    /* ------------------------------------------------------------------ */

    private class Bridge {
        @JavascriptInterface
        public void beginSave(String name, String mime) {
            synchronized (MainActivity.this) {
                closePendingQuietly();
                deletePendingQuietly();
                pendingName = sanitizeName(name);
                pendingMime = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
                try {
                    pendingFile = new File(getCacheDir(), "montage-export.tmp");
                    pendingOut = new BufferedOutputStream(new FileOutputStream(pendingFile), 256 * 1024);
                } catch (IOException e) {
                    pendingFile = null;
                    pendingOut = null;
                    Log.e(TAG, "beginSave failed", e);
                }
            }
        }

        @JavascriptInterface
        public void writeChunk(String base64) {
            synchronized (MainActivity.this) {
                if (pendingOut == null) return;
                try {
                    byte[] data = Base64.decode(base64, Base64.DEFAULT);
                    pendingOut.write(data);
                } catch (Exception e) {
                    Log.e(TAG, "writeChunk failed", e);
                }
            }
        }

        @JavascriptInterface
        public void cancelSave() {
            synchronized (MainActivity.this) {
                closePendingQuietly();
                deletePendingQuietly();
            }
        }

        @JavascriptInterface
        public void finishSave() {
            synchronized (MainActivity.this) {
                closePendingQuietly();
            }
            commitPendingSave();
        }
    }

    private void commitPendingSave() {
        final File src = pendingFile;
        final String name = pendingName;
        final String mime = pendingMime;
        if (src == null || !src.exists()) {
            reportSaved(false, "لم يتم تجهيز الملف للحفظ.");
            return;
        }
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingSaveAfterPermission = true;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE_PERMISSION);
                }
            });
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String location = saveToDownloads(src, name, mime);
                    //noinspection ResultOfMethodCallIgnored
                    src.delete();
                    reportSaved(true, "تم حفظ الفيديو في «" + location + "» ✓");
                } catch (Exception e) {
                    Log.e(TAG, "save failed", e);
                    //noinspection ResultOfMethodCallIgnored
                    src.delete();
                    String detail = e.getMessage() == null ? "خطأ غير معروف" : e.getMessage();
                    reportSaved(false, "تعذّر حفظ الملف: " + detail);
                }
            }
        }).start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_STORAGE_PERMISSION) {
            boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (granted && pendingSaveAfterPermission) {
                pendingSaveAfterPermission = false;
                commitPendingSave();
            } else {
                pendingSaveAfterPermission = false;
                reportSaved(false, "لم يُمنح إذن التخزين، تعذّر حفظ الملف في التنزيلات.");
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private String saveToDownloads(File src, String name, String mime) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            return saveToDownloadsApi29(src, name, mime);
        }
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), DOWNLOAD_SUBDIR);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("تعذّر إنشاء مجلد التنزيلات");
        File out = new File(dir, name);
        FileOutputStream fos = new FileOutputStream(out);
        try {
            copy(src, fos);
            fos.flush();
        } finally {
            try {
                fos.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
        MediaScannerConnection.scanFile(this, new String[]{out.getAbsolutePath()}, new String[]{mime}, null);
        return "التنزيلات/" + DOWNLOAD_SUBDIR + "/" + name;
    }

    @TargetApi(29)
    private String saveToDownloadsApi29(File src, String name, String mime) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, name);
        values.put(MediaStore.Downloads.MIME_TYPE, mime);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOAD_SUBDIR);
        values.put(MediaStore.Downloads.IS_PENDING, 1);
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("تعذّر إنشاء الملف في التنزيلات");
        OutputStream os = null;
        try {
            os = getContentResolver().openOutputStream(uri);
            if (os == null) throw new IOException("تعذّر فتح الملف للكتابة");
            copy(src, os);
            os.flush();
        } catch (IOException e) {
            try {
                getContentResolver().delete(uri, null, null);
            } catch (Exception ignored) {
                // ignore
            }
            throw e;
        } finally {
            if (os != null) {
                try {
                    os.close();
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.Downloads.IS_PENDING, 0);
        getContentResolver().update(uri, done, null, null);
        return "التنزيلات/" + DOWNLOAD_SUBDIR + "/" + name;
    }

    private void reportSaved(final boolean ok, final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!ok) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                }
                if (webView != null) {
                    String js = "window.__androidSaved && window.__androidSaved(" + ok + "," + jsString(message) + ");";
                    webView.evaluateJavascript(js, null);
                }
            }
        });
    }

    private static String jsString(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    private static void copy(File src, OutputStream os) throws IOException {
        InputStream in = new FileInputStream(src);
        try {
            byte[] buf = new byte[256 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) {
                os.write(buf, 0, r);
            }
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private static String sanitizeName(String name) {
        String n = (name == null || name.trim().isEmpty()) ? "montage.mp4" : name.trim();
        n = n.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1F]+", "_");
        if (n.length() > 120) n = n.substring(n.length() - 120);
        return n;
    }

    private void closePendingQuietly() {
        if (pendingOut != null) {
            try {
                pendingOut.flush();
            } catch (IOException ignored) {
                // ignore
            }
            try {
                pendingOut.close();
            } catch (IOException ignored) {
                // ignore
            }
            pendingOut = null;
        }
    }

    private void deletePendingQuietly() {
        if (pendingFile != null) {
            //noinspection ResultOfMethodCallIgnored
            pendingFile.delete();
            pendingFile = null;
        }
    }

    /* ------------------------------------------------------------------ */
    /* دورة الحياة وزر الرجوع                                              */
    /* ------------------------------------------------------------------ */

    @Override
    public void onBackPressed() {
        if (webView == null) {
            super.onBackPressed();
            return;
        }
        webView.evaluateJavascript(
                "(function(){try{return window.__androidBack ? String(window.__androidBack()) : 'false';}catch(e){return 'false';}})()",
                new ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String value) {
                        boolean handled = value != null && value.contains("true");
                        if (handled) return;
                        if (webView != null && webView.canGoBack()) webView.goBack();
                        else finish();
                    }
                });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) {
            // إيقاف التشغيل عند مغادرة التطبيق حتى لا يستمر الصوت في الخلفية
            webView.evaluateJavascript("window.__androidPause && window.__androidPause();", null);
            webView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
