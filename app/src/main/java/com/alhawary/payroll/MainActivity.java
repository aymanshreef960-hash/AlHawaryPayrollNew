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
import android.print.PrintManager;
import android.print.PrintDocumentAdapter;
import android.print.PrintAttributes;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
  private WebView web;
  private SQLiteDatabase storageDb;
  private ValueCallback<Uri[]> fileCallback;
  private static final int FILE_CHOOSER = 4102;
  private static final int CREATE_BACKUP = 4103;
  private byte[] pendingBytes;
  private String pendingName = "نسخة_بيانات_الهواري.json";
  private String pendingMime = "application/json";
  private volatile String lastStorageError = "";

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    storageDb = openOrCreateDatabase("alhawary_data.db", MODE_PRIVATE, null);
    storageDb.execSQL("CREATE TABLE IF NOT EXISTS app_kv (k TEXT PRIMARY KEY NOT NULL, v TEXT NOT NULL)");
    storageDb.execSQL("CREATE TABLE IF NOT EXISTS app_kv_chunks (k TEXT NOT NULL, part INTEGER NOT NULL, v TEXT NOT NULL, PRIMARY KEY(k, part))");
    web = new WebView(this);
    WebSettings settings = web.getSettings();
    settings.setJavaScriptEnabled(true);
    settings.setDomStorageEnabled(true);
    settings.setAllowFileAccess(true);
    settings.setDatabaseEnabled(true);
    web.addJavascriptInterface(new BackupBridge(), "AndroidBridge");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
        if (url != null && (url.startsWith("https://wa.me/") || url.startsWith("https://api.whatsapp.com/"))) {
          try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); return true; }
          catch (Exception e) { runOnUiThread(() -> android.widget.Toast.makeText(MainActivity.this, "تعذر فتح واتساب", android.widget.Toast.LENGTH_LONG).show()); return true; }
        }
        return false;
      }
    });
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
    @JavascriptInterface public void printHtml(String html) {
      if (html == null || html.trim().isEmpty()) return;
      runOnUiThread(() -> {
        try {
          PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
          WebView pw = new WebView(MainActivity.this);
          pw.getSettings().setJavaScriptEnabled(false);
          pw.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
              PrintDocumentAdapter adapter = view.createPrintDocumentAdapter("كشف_الهواري");
              pm.print("كشف الهواري", adapter, new PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setResolution(new PrintAttributes.Resolution("alhawary", "طباعة", 300, 300))
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS).build());
            }
          });
          pw.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
        } catch (Exception e) {
          android.widget.Toast.makeText(MainActivity.this, "تعذر فتح الطباعة: " + e.getMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
      });
    }
    @JavascriptInterface public boolean openExternalUrl(String url) {
      if (url == null || !url.matches("https://wa\\.me/[0-9]{8,15}(\\?text=.*)?")) return false;
      try {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        startActivity(intent);
        return true;
      } catch (Exception e) { return false; }
    }
    private static final int STORAGE_CHUNK_CHARS = 120000;
    private String readChunks(String key) {
      Cursor c = null;
      StringBuilder out = new StringBuilder();
      try {
        c = storageDb.rawQuery("SELECT v FROM app_kv_chunks WHERE k=? ORDER BY part", new String[]{key});
        if (!c.moveToFirst()) return null;
        do { out.append(c.getString(0)); } while (c.moveToNext());
        return out.toString();
      } finally { if (c != null) c.close(); }
    }
    private String readLegacyInPieces(String key) {
      Cursor c = null;
      try {
        c = storageDb.rawQuery("SELECT length(v) FROM app_kv WHERE k=?", new String[]{key});
        if (!c.moveToFirst()) return null;
        int length = c.getInt(0);
        StringBuilder out = new StringBuilder(length);
        c.close(); c = null;
        for (int start = 1; start <= length; start += STORAGE_CHUNK_CHARS) {
          int count = Math.min(STORAGE_CHUNK_CHARS, length - start + 1);
          c = storageDb.rawQuery("SELECT substr(v, ?, ?) FROM app_kv WHERE k=?",
              new String[]{String.valueOf(start), String.valueOf(count), key});
          if (!c.moveToFirst()) throw new IllegalStateException("تعذر قراءة جزء من البيانات القديمة");
          out.append(c.getString(0));
          c.close(); c = null;
        }
        return out.toString();
      } finally { if (c != null) c.close(); }
    }
    @JavascriptInterface public synchronized String getStoredValue(String key) {
      try {
        String value = readChunks(key);
        if (value != null) return value;
        value = readLegacyInPieces(key);
        if (value != null) {
          // Migrate the legacy oversized row without deleting it until chunk verification succeeds.
          if (writeChunks(key, value)) storageDb.delete("app_kv", "k=?", new String[]{key});
        }
        return value;
      } catch (Exception e) {
        lastStorageError = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
        return null;
      }
    }
    private boolean writeChunks(String key, String value) {
      storageDb.beginTransaction();
      try {
        storageDb.delete("app_kv_chunks", "k=?", new String[]{key});
        int part = 0;
        if (value.length() == 0) {
          storageDb.execSQL("INSERT INTO app_kv_chunks(k,part,v) VALUES(?,?,?)", new Object[]{key, 0, ""});
        } else {
          for (int start = 0; start < value.length(); start += STORAGE_CHUNK_CHARS) {
            String piece = value.substring(start, Math.min(value.length(), start + STORAGE_CHUNK_CHARS));
            storageDb.execSQL("INSERT INTO app_kv_chunks(k,part,v) VALUES(?,?,?)",
                new Object[]{key, part++, piece});
          }
        }
        storageDb.setTransactionSuccessful();
      } finally { storageDb.endTransaction(); }
      String check = readChunks(key);
      return value.equals(check);
    }
    @JavascriptInterface public synchronized boolean setStoredValue(String key, String value) {
      try {
        if (storageDb == null || !storageDb.isOpen()) throw new IllegalStateException("قاعدة بيانات الهاتف غير مفتوحة");
        if (value == null) value = "";
        if (!writeChunks(key, value)) throw new IllegalStateException("لم يتم التحقق من اكتمال حفظ أجزاء البيانات");
        storageDb.delete("app_kv", "k=?", new String[]{key});
        lastStorageError = "";
        return true;
      } catch (Exception e) {
        lastStorageError = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
        return false;
      }
    }
    @JavascriptInterface public synchronized String getLastStorageError() {
      return lastStorageError;
    }
    @JavascriptInterface public synchronized String getStorageStatus() {
      try {
        if (storageDb == null || !storageDb.isOpen()) return "قاعدة بيانات الهاتف غير متاحة";
        Cursor c = storageDb.rawQuery("SELECT (SELECT COUNT(*) FROM app_kv) + (SELECT COUNT(DISTINCT k) FROM app_kv_chunks)", null);
        try { c.moveToFirst(); return "SQLite جاهزة؛ عدد مفاتيح التخزين: " + c.getInt(0); }
        finally { c.close(); }
      } catch (Exception e) { return "خطأ SQLite: " + e.getMessage(); }
    }
    @JavascriptInterface public synchronized void removeStoredValue(String key) {
      try { storageDb.delete("app_kv", "k=?", new String[]{key}); storageDb.delete("app_kv_chunks", "k=?", new String[]{key}); } catch (Exception ignored) {}
    }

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
