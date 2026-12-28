package com.finn013.zircon;

import android.app.Activity;
import android.content.ClipData;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import org.json.JSONArray;
import org.json.JSONObject;
import android.content.ContentValues;
import android.content.Intent;
import android.app.PendingIntent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.*;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends Activity {
  private WebView web;
  private ValueCallback<Uri[]> fileCb;
  private static final int PICK = 1;
  private SharedPreferences prefs;
  static MainActivity inst;
  private volatile String inboxJson = null;   // 1.12: файл из «Открыть с помощью» / «Поделиться», ждёт JS
  private static final long INBOX_MAX = 300L * 1024 * 1024;

  private static final String INJECT =
    "(function(){if(window.__cnHook)return;window.__qHook=1;" +
    "var oc=HTMLAnchorElement.prototype.click;" +
    "HTMLAnchorElement.prototype.click=function(){var h=this.href||'',n=this.download;" +
    "if(n&&(h.indexOf('blob:')==0||h.indexOf('data:')==0)){fetch(h).then(function(r){return r.blob();})" +
    ".then(function(b){var fr=new FileReader();fr.onload=function(){var d=String(fr.result);ZirconAndroid.saveFile(n,d.substring(d.indexOf(',')+1),b.type||'');};fr.readAsDataURL(b);});return;}return oc.call(this);};})();";

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = getSharedPreferences("zircon", MODE_PRIVATE);
    inst = this;
    try { ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(7); } catch (Exception e) {}
    if (prefs.getBoolean("secure", true)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    if (b == null) delTree(ShareProvider.root(this));
    web = new WebView(this);
    setContentView(web);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    s.setDatabaseEnabled(true);
    s.setAllowFileAccess(true);
    s.setAllowContentAccess(true);
    s.setTextZoom(100);
    web.addJavascriptInterface(new Bridge(), "ZirconAndroid");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if ("file".equals(u.getScheme())) return false;
        if (!r.isForMainFrame()) return false;   // iframe в окошке ссылок
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) {}
        return true;
      }
      @Override public void onPageFinished(WebView v, String url) { v.evaluateJavascript(INJECT, null); if (inboxJson != null) notifyInbox(); }
      @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
        Uri u = r.getUrl();
        if (!"zircon.inbox".equals(u.getHost())) return null;
        HashMap<String, String> h = new HashMap<>(); h.put("Access-Control-Allow-Origin", "*"); h.put("Cache-Control", "no-store");
        try {
          String id = u.getLastPathSegment();
          if (id == null || !id.matches("\\d{1,4}")) throw new Exception();
          File f = new File(new File(getCacheDir(), "inbox"), id);
          return new WebResourceResponse("application/octet-stream", null, 200, "OK", h, new FileInputStream(f));
        } catch (Exception e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new java.io.ByteArrayInputStream(new byte[0])); }
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (fileCb != null) fileCb.onReceiveValue(null);
        fileCb = cb;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        String[] t = p.getAcceptTypes();
        String type = "*/*";
        if (t != null && t.length > 0 && t[0] != null && t[0].startsWith("image")) type = "image/*";
        i.setType(type);
        if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(Intent.createChooser(i, "Zircon"), PICK); }
        catch (Exception e) { fileCb = null; return false; }
        return true;
      }
    });
    if (b != null) web.restoreState(b); else { web.loadUrl("file:///android_asset/index.html"); handleIntent(getIntent()); }
  }

  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handleIntent(i); }

  private static void delTree(File f) {
    if (f == null || !f.exists()) return;
    File[] l = f.listFiles(); if (l != null) for (File x : l) delTree(x);
    f.delete();
  }
  private void notifyInbox() {
    runOnUiThread(new Runnable() { public void run() { web.evaluateJavascript("window.__zInbox&&__zInbox()", null); } });
  }
  private String nameOf(Uri u) {
    String n = null; Cursor c = null;
    try { c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null); if (c != null && c.moveToFirst()) n = c.getString(0); }
    catch (Exception e) {} finally { if (c != null) c.close(); }
    if (n == null || n.length() == 0) n = u.getLastPathSegment();
    if (n == null || n.length() == 0) n = "file";
    n = n.replaceAll("[\\\\/:*?\"<>|\\u0000-\\u001f]+", "_");
    return n.length() > 120 ? n.substring(n.length() - 120) : n;
  }
  // «Открыть с помощью» (.hvx) и «Поделиться»: копируем в cache/inbox, JS забирает через https://zircon.inbox/<n>
  private void handleIntent(Intent it) {
    if (it == null) return;
    final String act = it.getAction();
    final ArrayList<Uri> uris = new ArrayList<>();
    String text = null, subj = null;
    try {
      if (Intent.ACTION_VIEW.equals(act) && it.getData() != null) uris.add(it.getData());
      else if (Intent.ACTION_SEND.equals(act)) {
        Uri u = it.getParcelableExtra(Intent.EXTRA_STREAM);
        if (u != null) uris.add(u);
        CharSequence t = it.getCharSequenceExtra(Intent.EXTRA_TEXT); if (t != null) text = t.toString();
        subj = it.getStringExtra(Intent.EXTRA_SUBJECT);
      } else if (Intent.ACTION_SEND_MULTIPLE.equals(act)) {
        ArrayList<Uri> l = it.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if (l != null) for (Uri u : l) if (u != null) uris.add(u);
      } else return;
    } catch (Exception e) { return; }
    if (uris.isEmpty() && text == null) return;
    it.setAction(Intent.ACTION_MAIN);   // не обрабатывать повторно
    final String fText = text, fSubj = subj;
    new Thread(new Runnable() { public void run() {
      JSONObject o = new JSONObject();
      try {
        o.put("kind", Intent.ACTION_VIEW.equals(act) ? "view" : "send");
        if (fText != null) o.put("text", fText);
        if (fSubj != null) o.put("subject", fSubj);
        File dir = new File(getCacheDir(), "inbox"); delTree(dir); dir.mkdirs();
        JSONArray arr = new JSONArray(); long total = 0;
        for (int k = 0; k < uris.size() && k < 200; k++) {
          Uri u = uris.get(k);
          File f = new File(dir, String.valueOf(k));
          InputStream in = getContentResolver().openInputStream(u);
          if (in == null) throw new Exception("нет доступа к файлу");
          FileOutputStream out = new FileOutputStream(f);
          byte[] buf = new byte[65536]; int n;
          try {
            while ((n = in.read(buf)) > 0) { total += n; if (total > INBOX_MAX) throw new Exception("больше 300 МБ"); out.write(buf, 0, n); }
          } finally { out.close(); in.close(); }
          JSONObject x = new JSONObject();
          x.put("id", String.valueOf(k)); x.put("name", nameOf(u)); x.put("size", f.length());
          String t = null; try { t = getContentResolver().getType(u); } catch (Exception e) {}
          x.put("type", t == null ? "" : t);
          arr.put(x);
        }
        o.put("files", arr);
      } catch (Exception e) {
        try { o.put("error", e.getMessage() == null ? "ошибка чтения" : e.getMessage()); } catch (Exception e2) {}
        delTree(new File(getCacheDir(), "inbox"));
      }
      inboxJson = o.toString();
      notifyInbox();
    } }).start();
  }

  private void js(final String m) {
    runOnUiThread(new Runnable() { public void run() { web.evaluateJavascript("window.__zUpd&&__zUpd(" + org.json.JSONObject.quote(m) + ")", null); } });
  }
  private boolean pendingInstall = false;
  private void launchInstall() {
    if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
      pendingInstall = true;
      js("@prog:-1");
      Toast.makeText(this, "Разрешите Zircon устанавливать обновления и вернитесь назад", Toast.LENGTH_LONG).show();
      try { startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); } catch (Exception e) {}
      return;
    }
    pendingInstall = false;
    if (sessionInstall()) return;
    viewInstall();
  }
  private void viewInstall() {
    Intent i = new Intent(Intent.ACTION_VIEW);
    i.setDataAndType(Uri.parse("content://" + getPackageName() + ".upd/Zircon.apk"), "application/vnd.android.package-archive");
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
    try { startActivity(i); } catch (Exception e) { js("Не удалось открыть установщик: " + e.getMessage()); }
  }
  // 1.12: установка через PackageInstaller (на Android 12+ без вопроса, если Zircon сам себя уже обновлял)
  private boolean sessionInstall() {
    android.content.pm.PackageInstaller.Session ses = null;
    try {
      File f = new File(new File(getCacheDir(), "upd"), "Zircon.apk");
      android.content.pm.PackageInstaller pkgi = getPackageManager().getPackageInstaller();
      android.content.pm.PackageInstaller.SessionParams sp = new android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
      sp.setAppPackageName(getPackageName());
      sp.setSize(f.length());
      if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(android.content.pm.PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
      int id = pkgi.createSession(sp);
      ses = pkgi.openSession(id);
      OutputStream out = ses.openWrite("Zircon.apk", 0, f.length());
      FileInputStream in = new FileInputStream(f);
      byte[] buf = new byte[65536]; int n; while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
      ses.fsync(out); in.close(); out.close();
      Intent st = new Intent(this, InstallReceiver.class).setAction(InstallReceiver.ACT);
      int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
      ses.commit(PendingIntent.getBroadcast(this, 1, st, fl).getIntentSender());
      ses.close();
      js("@prog:-2");
      return true;
    } catch (Exception e) {
      if (ses != null) try { ses.abandon(); } catch (Exception e2) {}
      return false;
    }
  }
  static void updMsg(final String m) { MainActivity a = inst; if (a != null) { a.js("@prog:-1"); a.js(m); } }
  static void updFallback() { final MainActivity a = inst; if (a != null) a.runOnUiThread(new Runnable() { public void run() { a.viewInstall(); } }); }
  @Override protected void onDestroy() { if (inst == this) inst = null; super.onDestroy(); }

  @Override protected void onResume() {
    super.onResume();
    if (pendingInstall && (Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls())) launchInstall();
  }

  @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

  @Override protected void onActivityResult(int req, int res, Intent data) {
    if (req == PICK && fileCb != null) {
      Uri[] r = null;
      if (res == RESULT_OK && data != null) {
        ClipData c = data.getClipData();
        if (c != null && c.getItemCount() > 0) { r = new Uri[c.getItemCount()]; for (int k = 0; k < r.length; k++) r[k] = c.getItemAt(k).getUri(); }
        else if (data.getData() != null) r = new Uri[]{data.getData()};
      }
      fileCb.onReceiveValue(r); fileCb = null;
    } else super.onActivityResult(req, res, data);
  }

  // 1.12: «Назад» сначала закрывает окна/меню/поиск внутри Zircon
  @Override public void onBackPressed() {
    web.evaluateJavascript("(window.__zBack?String(__zBack()):'false')", new ValueCallback<String>() {
      public void onReceiveValue(String v) {
        if ("\"true\"".equals(v)) return;
        if (web.canGoBack()) web.goBack(); else MainActivity.super.onBackPressed();
      }
    });
  }

  class Bridge {
    @JavascriptInterface public String inboxTake() { String j = inboxJson; inboxJson = null; return j; }
    @JavascriptInterface public boolean isSecure() { return prefs.getBoolean("secure", true); }
    @JavascriptInterface public void setSecure(final boolean on) {
      prefs.edit().putBoolean("secure", on).apply();
      runOnUiThread(new Runnable() { public void run() {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
      } });
    }
    @JavascriptInterface public void exitApp() { runOnUiThread(new Runnable() { public void run() { finish(); } }); }
    // «Поделиться» расшифрованными файлами: shareBegin → shareChunk… → shareSend
    private final ArrayList<File> shareFiles = new ArrayList<>();
    @JavascriptInterface public void shareBegin() { delTree(ShareProvider.root(MainActivity.this)); shareFiles.clear(); }
    @JavascriptInterface public boolean shareChunk(int idx, String name, String b64) {
      try {
        if (idx < 0 || idx > 999) return false;
        String n = name.replaceAll("[\\\\/:*?\"<>|\\u0000-\\u001f]+", "_").replaceAll("^\\.+", "_");
        if (n.length() == 0) n = "file";
        if (n.length() > 120) n = n.substring(n.length() - 120);
        File d = new File(ShareProvider.root(MainActivity.this), String.valueOf(idx)); d.mkdirs();
        File f = new File(d, n);
        while (shareFiles.size() <= idx) shareFiles.add(null);
        boolean first = shareFiles.get(idx) == null; shareFiles.set(idx, f);
        FileOutputStream out = new FileOutputStream(f, !first);
        if (b64.length() > 0) out.write(Base64.decode(b64, Base64.DEFAULT));
        out.close();
        return true;
      } catch (Exception e) { return false; }
    }
    @JavascriptInterface public void shareSend() {
      runOnUiThread(new Runnable() { public void run() {
        ArrayList<Uri> l = new ArrayList<>(); String type = null;
        for (int k = 0; k < shareFiles.size(); k++) {
          File f = shareFiles.get(k); if (f == null) continue;
          l.add(Uri.parse("content://" + getPackageName() + ".share/" + k + "/" + Uri.encode(f.getName())));
          String t = ShareProvider.mime(f.getName());
          type = type == null ? t : (type.equals(t) ? type : "*/*");
        }
        if (l.isEmpty()) return;
        Intent i = new Intent(l.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        i.setType(type);
        if (l.size() == 1) i.putExtra(Intent.EXTRA_STREAM, l.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, l);
        ClipData cd = ClipData.newRawUri("", l.get(0)); for (int k = 1; k < l.size(); k++) cd.addItem(new ClipData.Item(l.get(k)));
        i.setClipData(cd);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(i, "Поделиться")); } catch (Exception e) { js("Не удалось поделиться: " + e.getMessage()); }
      } });
    }
    @JavascriptInterface public int versionCode() {
      try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
    }
    @JavascriptInterface public void installUpdate(final String url) {
      if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
        runOnUiThread(new Runnable() { public void run() { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 3); } });
      js("@prog:0");
      new Thread(new Runnable() { public void run() {
        try {
          if (!url.startsWith("https://")) throw new Exception("bad url");
          File dir = new File(getCacheDir(), "upd"); dir.mkdirs();
          File f = new File(dir, "Zircon.apk");
          java.net.URL cur = new java.net.URL(url); java.net.HttpURLConnection c = null;
          for (int i = 0; i < 6; i++) {
            c = (java.net.HttpURLConnection) cur.openConnection();
            c.setInstanceFollowRedirects(false); c.setConnectTimeout(20000); c.setReadTimeout(60000);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) { String loc = c.getHeaderField("Location"); c.disconnect(); cur = new java.net.URL(cur, loc); if (!"https".equals(cur.getProtocol())) throw new Exception("redirect"); continue; }
            if (code != 200) throw new Exception("HTTP " + code);
            break;
          }
          long len = c.getContentLength(), got = 0; int last = -1;
          java.io.InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(f);
          byte[] buf = new byte[65536]; int n;
          while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n); got += n;
            int pc = len > 0 ? (int) (got * 100 / len) : -3;
            if (pc != last && (pc < 0 ? got % (512 * 1024) < 65536 : true)) { last = pc; js("@prog:" + pc); }
          }
          out.close(); in.close(); c.disconnect();
          android.content.pm.PackageInfo pi = getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(), 0);
          if (pi == null || !getPackageName().equals(pi.packageName)) throw new Exception("файл повреждён");
          runOnUiThread(new Runnable() { public void run() { launchInstall(); } });
        } catch (final Exception e) { js("@prog:-1"); js("Не удалось скачать обновление: " + e.getMessage()); }
      } }).start();
    }
    @JavascriptInterface public void saveFile(final String name, final String b64, final String mime) {
      String msg;
      try {
        byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
        if (Build.VERSION.SDK_INT >= 29) {
          ContentValues cv = new ContentValues();
          cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
          cv.put(MediaStore.MediaColumns.MIME_TYPE, mime.length() > 0 ? mime : "application/octet-stream");
          cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Zircon");
          String rel = Environment.DIRECTORY_DOWNLOADS + "/Zircon/";
          Uri u = null;
          android.database.Cursor cur = null;
          try {
            cur = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[]{MediaStore.MediaColumns._ID},
              MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?", new String[]{name, rel}, null);
            if (cur != null && cur.moveToFirst()) u = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cur.getLong(0));
          } catch (Exception qe) { u = null; } finally { if (cur != null) cur.close(); }
          if (u == null) u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
          OutputStream os = getContentResolver().openOutputStream(u, "wt");
          os.write(bytes); os.close();
        } else {
          if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
          }
          File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Zircon");
          d.mkdirs();
          FileOutputStream f = new FileOutputStream(new File(d, name)); f.write(bytes); f.close();
        }
        msg = "Сохранено: Загрузки/Zircon/" + name;
      } catch (Exception e) { msg = "Не удалось сохранить: " + e.getMessage(); }
      final String m = msg;
      runOnUiThread(new Runnable() { public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); } });
    }
  }
}
