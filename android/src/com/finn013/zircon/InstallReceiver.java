package com.finn013.zircon;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

/* 1.12: статус установки обновления (PackageInstaller) и запуск после обновления. */
public class InstallReceiver extends BroadcastReceiver {
  static final String ACT = "com.finn013.zircon.INSTALL_STATUS";

  @Override public void onReceive(Context c, Intent i) {
    String a = i.getAction();
    if (!ACT.equals(a)) return;
    int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
    if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
      if (confirm != null) {
        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(confirm); } catch (Exception e) { MainActivity.updMsg("Не удалось открыть установщик: " + e.getMessage()); }
      }
    } else if (st == PackageInstaller.STATUS_SUCCESS) {
      MainActivity.updMsg("Обновление установлено");
    } else if (st != PackageInstaller.STATUS_FAILURE_ABORTED) {
      String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
      MainActivity.updMsg("Обновление не установлено" + (m != null ? ": " + m : ""));
      MainActivity.updFallback();
    } else {
      MainActivity.updMsg("Обновление отменено");
    }
  }

  /* Отдельный открытый приёмник только для системного MY_PACKAGE_REPLACED (защищённый broadcast). */
  public static class Replaced extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) { if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) relaunch(c); }
  }

  static void relaunch(Context c) {
    Intent l = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
    if (l == null) return;
    l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    try { c.startActivity(l); } catch (Exception e) {}   // Android 10+ может запретить запуск из фона — тогда уведомление
    try {
      NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) return;
      Notification.Builder b;
      if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(new NotificationChannel("upd", "Обновления", NotificationManager.IMPORTANCE_HIGH));
        b = new Notification.Builder(c, "upd");
      } else b = new Notification.Builder(c);
      String v = "";
      try { v = " " + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) {}
      PendingIntent pi = PendingIntent.getActivity(c, 0, l, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Zircon обновлён" + v)
        .setContentText("Нажмите, чтобы открыть").setContentIntent(pi).setAutoCancel(true);
      nm.notify(7, b.build());
    } catch (Exception e) {}
  }
}
