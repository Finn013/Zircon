package com.finn013.zircon;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/* Отдаёт скачанный APK установщику (без androidx FileProvider). */
public class UpdProvider extends ContentProvider {
  private File file() { return new File(new File(getContext().getCacheDir(), "upd"), "Zircon.apk"); }
  @Override public boolean onCreate() { return true; }
  @Override public String getType(Uri u) { return "application/vnd.android.package-archive"; }
  @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
    if (!"Zircon.apk".equals(u.getLastPathSegment())) throw new FileNotFoundException();
    return ParcelFileDescriptor.open(file(), ParcelFileDescriptor.MODE_READ_ONLY);
  }
  @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
    MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
    c.addRow(new Object[]{"Zircon.apk", file().length()}); return c;
  }
  @Override public Uri insert(Uri u, ContentValues v) { return null; }
  @Override public int delete(Uri u, String s, String[] a) { return 0; }
  @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
