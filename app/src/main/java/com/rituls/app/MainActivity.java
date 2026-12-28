package com.rituls.app;
import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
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
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private ValueCallback<Uri[]> fileCallback;
    private WebView w;
    private MediaProjectionManager mpm;
    private MediaProjection mp;
    private VirtualDisplay vd;
    private ImageReader ir;
    private AudioRecord ar;
    private volatile boolean sharing = false;

    @Override
    protected void onCreate(Bundle s) {
        super.onCreate(s);
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA}, 1);
        mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        w = new WebView(this);
        WebSettings st = w.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setDatabaseEnabled(true);
        st.setAllowFileAccess(true);
        st.setAllowContentAccess(true);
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
        }, "AndroidScreen");

        Map<String, String> headers = new HashMap<>();
        headers.put("tuna-skip-browser-warning", "true");

        w.setWebViewClient(new WebViewClient());
        w.setWebChromeClient(new WebChromeClient() {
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
        String url = "https://" + "mv0ly3-46-39-51-45" + ".a.2na.am";
        w.loadUrl(url, headers);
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
                    Thread.sleep(140);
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
                        cropped.compress(Bitmap.CompressFormat.JPEG, 45, baos);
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
