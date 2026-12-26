package com.alhawary.payroll;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
  private WebView web;
  private ValueCallback<Uri[]> fileCallback;
  private static final int FILE_CHOOSER = 4102;
  private static final int CREATE_BACKUP = 4103;
  private byte[] pendingBytes;
  private String pendingName = "نسخة_بيانات_الهواري.json";
  private String pendingMime = "application/json";

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    web = new WebView(this);
    WebSettings settings = web.getSettings();
    settings.setJavaScriptEnabled(true);
    settings.setDomStorageEnabled(true);
    settings.setAllowFileAccess(true);
    settings.setDatabaseEnabled(true);
    web.addJavascriptInterface(new BackupBridge(), "AndroidBridge");
    web.setWebViewClient(new WebViewClient());
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        fileCallback = callback;
        Intent intent = params.createIntent();
        try { startActivityForResult(intent, FILE_CHOOSER); return true; }
        catch (Exception e) { fileCallback = null; return false; }
      }
    });
    setContentView(web);
    if (state == null) web.loadUrl("file:///android_asset/index.html");
    else web.restoreState(state);
  }

  private class BackupBridge {
    @JavascriptInterface public void saveTextFile(String filename, String content) {
      if (content == null) return;
      requestSave(filename, content.getBytes(StandardCharsets.UTF_8), "application/json");
    }
    @JavascriptInterface public void saveBase64File(String filename, String dataUrl) {
      if (dataUrl == null) return;
      try {
        int comma = dataUrl.indexOf(',');
        String encoded = comma >= 0 ? dataUrl.substring(comma + 1) : dataUrl;
        requestSave(filename, Base64.decode(encoded, Base64.DEFAULT), "image/png");
      } catch (Exception e) {
        notifySave(false, filename, "تعذر تجهيز الصورة");
      }
    }
  }

  private void requestSave(String filename, byte[] bytes, String mime) {
    runOnUiThread(() -> {
      pendingName = (filename == null || filename.trim().isEmpty()) ? "backup.json" : filename;
      pendingBytes = bytes;
      pendingMime = mime;
      Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
      intent.addCategory(Intent.CATEGORY_OPENABLE);
      intent.setType(mime);
      intent.putExtra(Intent.EXTRA_TITLE, pendingName);
      try { startActivityForResult(intent, CREATE_BACKUP); }
      catch (Exception e) { pendingBytes = null; notifySave(false, pendingName, "تعذر فتح نافذة حفظ الملف"); }
    });
  }

  private void notifySave(boolean ok, String filename, String message) {
    if (web == null) return;
    String name = filename == null ? "" : filename.replace("\\", "\\\\").replace("'", "\\'");
    String msg = message == null ? "" : message.replace("\\", "\\\\").replace("'", "\\'");
    final String script = "window.onNativeFileSaved && window.onNativeFileSaved(" + ok + ",'" + name + "','" + msg + "');";
    runOnUiThread(() -> web.evaluateJavascript(script, null));
  }

  @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode == FILE_CHOOSER && fileCallback != null) {
      Uri[] results = WebChromeClient.FileChooserParams.parseResult(resultCode, data);
      fileCallback.onReceiveValue(results);
      fileCallback = null;
      return;
    }
    if (requestCode == CREATE_BACKUP) {
      if (resultCode == RESULT_OK && data != null && data.getData() != null && pendingBytes != null) {
        try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "w")) {
          if (out == null) throw new Exception("تعذر فتح الملف");
          out.write(pendingBytes);
          out.flush();
          notifySave(true, pendingName, "");
        } catch (Exception e) {
          notifySave(false, pendingName, "فشل كتابة الملف");
        }
      } else {
        notifySave(false, pendingName, "تم إلغاء الحفظ");
      }
      pendingBytes = null;
    }
  }

  @Override public void onBackPressed() {
    if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
  }

  @Override protected void onSaveInstanceState(Bundle out) {
    super.onSaveInstanceState(out);
    if (web != null) web.saveState(out);
  }
}
