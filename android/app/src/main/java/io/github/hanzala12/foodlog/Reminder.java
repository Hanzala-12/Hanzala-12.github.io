package io.github.hanzala12.foodlog;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** Water reminders that work while the app is closed: about every 2 hours from 9am to 9pm. */
public class Reminder extends BroadcastReceiver {
  private static final String DRINK = "io.github.hanzala12.foodlog.DRINK";
  private static final String CHANNEL = "water";

  private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("reminders", Context.MODE_PRIVATE); }

  static boolean isOn(Context c) { return prefs(c).getBoolean("on", false); }

  static boolean allowed(Context c) { return c.getSystemService(NotificationManager.class).areNotificationsEnabled(); }

  static void done(Context c, String day, boolean done) {
    SharedPreferences.Editor e = prefs(c).edit();
    if (done) e.putString("done", day); else e.remove("done");
    e.apply();
  }

  static void set(Context c, boolean on) {
    prefs(c).edit().putBoolean("on", on).apply();
    AlarmManager am = c.getSystemService(AlarmManager.class);
    PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, Reminder.class).setAction(DRINK),
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    am.cancel(pi);
    if (!on) return;
    // Next odd hour, so the slots are 9, 11, 1 ... 9.
    LocalDateTime next = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0).plusHours(1);
    if (next.getHour() % 2 == 0) next = next.plusHours(1);
    long at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, 2 * AlarmManager.INTERVAL_HOUR, pi);
  }

  @Override public void onReceive(Context c, Intent i) {
    if (!DRINK.equals(i.getAction())) { if (isOn(c)) set(c, true); return; }
    int hour = LocalDateTime.now().getHour();
    if (hour < 9 || hour > 21 || LocalDate.now().toString().equals(prefs(c).getString("done", ""))) return;
    NotificationManager nm = c.getSystemService(NotificationManager.class);
    nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Water reminders", NotificationManager.IMPORTANCE_DEFAULT));
    PendingIntent open = PendingIntent.getActivity(c, 2, new Intent(c, MainActivity.class),
        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    nm.notify(1, new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_drop).setContentTitle("Time for water")
        .setContentText("Drink one glass, then tap to log it.").setContentIntent(open).setAutoCancel(true).build());
  }
}
