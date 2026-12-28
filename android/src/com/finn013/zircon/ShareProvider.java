package com.finn013.zircon;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/* 1.12: отдаёт расшифрованные файлы другим приложениям при «Поделиться» (cache/share/<n>/<имя>). */
public class ShareProvider extends ContentProvider {
  static File root(android.content.Context c) { return new File(c.getCacheDir(), "share"); }
  private File file(Uri u) throws FileNotFoundException {
    List<String> p = u.getPathSegments();
    if (p.size() != 2 || !p.get(0).matches("\\d{1,4}") || p.get(1).contains("/") || p.get(1).startsWith(".")) throw new FileNotFoundException();
    File f = new File(new File(root(getContext()), p.get(0)), p.get(1));
    if (!f.isFile()) throw new FileNotFoundException();
    return f;
  }
  static String mime(String name) {
    int i = name.lastIndexOf('.');
    String t = i >= 0 ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(i + 1).toLowerCase()) : null;
    return t != null ? t : "application/octet-stream";
  }
  @Override public boolean onCreate() { return true; }
  @Override public String getType(Uri u) { return mime(u.getLastPathSegment() == null ? "" : u.getLastPathSegment()); }
  @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
    return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
  }
  @Override public Cursor query(Uri u, String[] proj, String s, String[] a, String o) {
    MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
    try { File f = file(u); c.addRow(new Object[]{f.getName(), f.length()}); } catch (Exception e) {}
    return c;
  }
  @Override public Uri insert(Uri u, ContentValues v) { return null; }
  @Override public int delete(Uri u, String s, String[] a) { return 0; }
  @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
