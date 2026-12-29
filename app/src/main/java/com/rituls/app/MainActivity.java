package com.rituls.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Vibrator;
import android.util.Base64;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;

public class MainActivity extends Activity {
    private ValueCallback<Uri[]> fileCallback;
    private WebView w;
    private MediaProjectionManager mpm;
    private MediaProjection mp;
    private VirtualDisplay vd;
    private ImageReader ir;
    private AudioRecord ar;
    private volatile boolean sharing = false;
    private long lastBackTime = 0;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA}, 1);
        mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        SharedPreferences prefs = getSharedPreferences("rituls_prefs", MODE_PRIVATE);
        boolean isFirstLaunch = prefs.getBoolean("first_launch", true);
        if (isFirstLaunch) {
            prefs.edit().putBoolean("first_launch", false).apply();
        }

        w = new WebView(this);
        w.setBackgroundColor(0xFF0F172A);
        WebSettings st = w.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setDatabaseEnabled(true);
        st.setAllowFileAccessFromFileURLs(true);
st.setAllowUniversalAccessFromFileURLs(true);
        st.setAllowFileAccess(true);
        st.setJavaScriptCanOpenWindowsAutomatically(true);
        st.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        st.setMediaPlaybackRequiresUserGesture(false);

        w.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void startScreen() {
                startForegroundService(new Intent(MainActivity.this, ScreenService.class));
                startActivityForResult(mpm.createScreenCaptureIntent(), 200);
            }
            @JavascriptInterface
            public void stopScreen() {
                sharing = false;
                if (vd != null) { vd.release(); vd = null; }
                if (ir != null) { ir.close(); ir = null; }
                if (ar != null) { try { ar.stop(); ar.release(); } catch (Exception ignored) {} ar = null; }
                if (mp != null) { mp.stop(); mp = null; }
                stopService(new Intent(MainActivity.this, ScreenService.class));
            }
            @JavascriptInterface
            public void vibrate(int ms) {
                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) v.vibrate(ms);
            }
        }, "AndroidScreen");

        w.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition, String mimetype, long contentLength) {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                File target = new File(dir, fileName);
                if (target.exists() && fileName.endsWith(".apk")) target.delete();

                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                req.setTitle(fileName);
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm == null) return;
                long dlId = dm.enqueue(req);
                Toast.makeText(getApplicationContext(), "Скачивание: " + fileName, Toast.LENGTH_SHORT).show();

                if (fileName.endsWith(".apk")) {
                    registerReceiver(new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context c, Intent i) {
                            long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                            if (id == dlId) {
                                try { unregisterReceiver(this); } catch (Exception ignored) {}
                                File apkFile = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName);
                                Uri apkUri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", apkFile);
                                Intent install = new Intent(Intent.ACTION_VIEW);
                                install.setDataAndType(apkUri, "application/vnd.android.package-archive");
                                install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(install);
                            }
                        }
                    }, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
                }
            }
        });

        String baseUrl = "https://" + "rapid-forest-1252" + ".a.tuna.free";

        w.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (!isFirstLaunch) {
                    view.postDelayed(() -> view.evaluateJavascript(
                        "(function(){var els=document.querySelectorAll('button,a,input');for(var i=0;i<els.length;i++){if((els[i].innerText||els[i].value||'').indexOf('Посетить')!==-1){els[i].click();break;}}})();",
                        null
                    ), 300);
                }
            }
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (failingUrl != null && failingUrl.startsWith("http")) {
                    String html = "<html><body style='background:#0f172a;color:#fff;font-family:sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;text-align:center;padding:20px'>"
                        + "<h3>Нет связи с сервером</h3><p style='color:#94a3b8;font-size:14px'>Проверь интернет или переключи VPN</p>"
                        + "<button onclick=\"location.href='" + baseUrl + "'\" style='margin-top:15px;padding:12px 24px;background:#2563eb;color:#fff;border:none;border-radius:10px;font-size:16px;font-weight:bold'>🔄 Повторить</button></body></html>";
                    view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
                }
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public Bitmap getDefaultVideoPoster() {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            }
            @Override
            public void onPermissionRequest(PermissionRequest r) { r.grant(r.getResources()); }
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this).setMessage(message).setPositiveButton("OK", (d, w) -> result.confirm()).setCancelable(false).show();
                return true;
            }
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                startActivityForResult(Intent.createChooser(i, "Выбери файл"), 100);
                return true;
            }
        });
        setContentView(w);
w.loadUrl("file:///android_asset/ui_apk.html");
    }

    @Override
    public void onBackPressed() {
        w.evaluateJavascript("if(window.goBackAndroid)goBackAndroid()", val -> {
            if ("true".equals(val)) return;
            if (w.canGoBack()) { w.goBack(); return; }
            long now = System.currentTimeMillis();
            if (now - lastBackTime < 2000) {
                moveTaskToBack(true);
            } else {
                lastBackTime = now;
                Toast.makeText(this, "Нажми ещё раз, чтобы свернуть", Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == 100 && fileCallback != null) {
Uri[] r = (res == Activity.RESULT_OK && data != null && data.getData() != null) ? new Uri[]{data.getData()} : null;
fileCallback.onReceiveValue(r);
fileCallback = null;
}
if (req == 200 && res == Activity.RESULT_OK && data != null) {
mp = mpm.getMediaProjection(res, data);
beginCapture();
}
super.onActivityResult(req, res, data);
}
private void beginCapture() {
sharing = true;
int width = 360, height = 640;
ir = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
vd = mp.createVirtualDisplay("RITULS_SCR", width, height, 160,
DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.getSurface(), null, null);
new Thread(() -> {
while (sharing) {
try {
Thread.sleep(150);
Image img = ir.acquireLatestImage();
if (img != null) {
Image.Plane[] planes = img.getPlanes();
ByteBuffer buf = planes[0].getBuffer();
int pixelStride = planes[0].getPixelStride();
int rowStride = planes[0].getRowStride();
int rowPadding = rowStride - pixelStride * width;
Bitmap bmp = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
bmp.copyPixelsFromBuffer(buf);
img.close();
Bitmap cropped = Bitmap.createBitmap(bmp, 0, 0, width, height);
bmp.recycle();
ByteArrayOutputStream baos = new ByteArrayOutputStream();
cropped.compress(Bitmap.CompressFormat.JPEG, 40, baos);
cropped.recycle();
String b64 = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
runOnUiThread(() -> w.evaluateJavascript("if(window.onNativeScreenFrame)onNativeScreenFrame('" + b64 + "')", null));
}
} catch (Exception ignored) {}
}
}).start();
new Thread(() -> {
try {
AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(mp)
.addMatchingUsage(AudioAttributes.USAGE_MEDIA)
.addMatchingUsage(AudioAttributes.USAGE_GAME)
.addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
.build();
AudioFormat fmt = new AudioFormat.Builder()
.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
.setSampleRate(16000)
.setChannelMask(AudioFormat.CHANNEL_IN_MONO)
.build();
int bufSize = Math.max(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 8192);
ar = new AudioRecord.Builder().setAudioFormat(fmt).setBufferSizeInBytes(bufSize).setAudioPlaybackCaptureConfig(cfg).build();
ar.startRecording();
byte[] pcm = new byte[8192];
while (sharing) {
int read = ar.read(pcm, 0, pcm.length);
if (read > 0) {
byte[] chunk = new byte[read];
System.arraycopy(pcm, 0, chunk, 0, read);
String b64 = Base64.encodeToString(chunk, Base64.NO_WRAP);
runOnUiThread(() -> w.evaluateJavascript("if(window.onNativeScreenAudio)onNativeScreenAudio('" + b64 + "')", null));
}
}
} catch (Exception ignored) {}
}).start();
}
}
