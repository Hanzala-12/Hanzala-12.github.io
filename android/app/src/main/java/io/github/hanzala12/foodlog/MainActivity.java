package io.github.hanzala12.foodlog;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.HapticFeedbackConstants;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.health.connect.AggregateRecordsRequest;
import android.health.connect.AggregateRecordsResponse;
import android.health.connect.HealthConnectException;
import android.health.connect.HealthConnectManager;
import android.health.connect.TimeInstantRangeFilter;
import android.health.connect.datatypes.StepsRecord;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.OutcomeReceiver;
import android.provider.MediaStore;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public class MainActivity extends Activity implements SensorEventListener {
  private static final String HOME = "https://hanzala-12.github.io/food-log/";
  private static final String HC_STEPS = "android.permission.health.READ_STEPS";
  private WebView web;
  private ValueCallback<Uri[]> picker;
  private Uri shot; // where the camera writes a new photo
  private SharedPreferences prefs;
  private long seen = -1; // last sensor value while the app has been open

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("steps", MODE_PRIVATE);
    web = new WebView(this);
    web.setBackgroundColor(0xFF100E0C);
    web.getSettings().setJavaScriptEnabled(true);
    web.getSettings().setDomStorageEnabled(true);
    web.addJavascriptInterface(new Bridge(), "AndroidApp");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
        if (r.getUrl().toString().startsWith(HOME)) return false;
        try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
        return true;
      }
    });
    web.setWebChromeClient(new WebChromeClient() {
      @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
        if (picker != null) picker.onReceiveValue(null);
        picker = cb;
        boolean images = false, only = true;
        for (String t : p.getAcceptTypes()) { if (t.startsWith("image")) images = true; else only = false; }
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(images && only ? "image/*" : "*/*");
        shot = null;
        if (images) {
          Intent camera = cameraIntent();
          if (camera != null) i = Intent.createChooser(i, "Add a photo").putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[] { camera });
        }
        try { startActivityForResult(i, 1); } catch (Exception e) { picker = null; return false; }
        return true;
      }
    });
    setContentView(web);
    web.loadUrl(HOME);
    if (state == null && !allowed()) askPermissions();
  }

  private Intent cameraIntent() {
    try {
      ContentValues v = new ContentValues();
      v.put(MediaStore.Images.Media.DISPLAY_NAME, "foodlog-" + System.currentTimeMillis() + ".jpg");
      v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
      shot = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
      if (shot == null) return null;
      Intent c = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, shot)
          .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
      c.setClipData(ClipData.newRawUri("", shot));
      return c;
    } catch (Exception e) { shot = null; return null; }
  }

  private boolean granted(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

  private boolean allowed() {
    return (Build.VERSION.SDK_INT >= 34 && granted(HC_STEPS)) || granted(Manifest.permission.ACTIVITY_RECOGNITION);
  }

  private void askPermissions() {
    String[] wanted = Build.VERSION.SDK_INT >= 34
        ? new String[] { Manifest.permission.ACTIVITY_RECOGNITION, HC_STEPS }
        : new String[] { Manifest.permission.ACTIVITY_RECOGNITION };
    requestPermissions(wanted, 2);
  }

  @Override protected void onActivityResult(int req, int result, Intent data) {
    if (req == 1 && picker != null) {
      Uri[] files = WebChromeClient.FileChooserParams.parseResult(result, data);
      // The camera returns no data: the photo is at the address we gave it.
      boolean tookPhoto = result == RESULT_OK && (data == null || data.getData() == null) && shot != null;
      if (tookPhoto) files = new Uri[] { shot };
      else if (shot != null) { try { getContentResolver().delete(shot, null, null); } catch (Exception ignored) { } }
      shot = null;
      picker.onReceiveValue(files);
      picker = null;
    }
  }

  @Override public void onRequestPermissionsResult(int req, String[] p, int[] r) {
    if (req == 3) {
      boolean ok = Reminder.allowed(this);
      Reminder.set(this, ok);
      web.evaluateJavascript("window.onReminders&&onReminders(" + ok + ")", null);
    } else listen();
  }

  @Override protected void onResume() {
    super.onResume(); web.onResume(); listen();
    if (Reminder.isOn(this)) Reminder.set(this, true); // a force-stop drops alarms
  }

  @Override protected void onPause() {
    ((SensorManager) getSystemService(SENSOR_SERVICE)).unregisterListener(this);
    web.onPause();
    super.onPause();
  }

  @Override public void onBackPressed() {
    if (web.canGoBack()) web.goBack(); else super.onBackPressed();
  }

  /** Live counting while the app is on screen. */
  private void listen() {
    if (!granted(Manifest.permission.ACTIVITY_RECOGNITION)) return;
    SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
    Sensor s = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
    sm.unregisterListener(this);
    seen = -1;
    if (s != null) sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI, 0);
  }

  /** True once Health Connect has supplied steps, so it covers the time the app was closed. */
  private boolean healthConnectCounts() {
    return Build.VERSION.SDK_INT >= 34 && granted(HC_STEPS) && prefs.getBoolean("hc", false);
  }

  @Override public void onSensorChanged(SensorEvent e) {
    long now = (long) e.values[0];
    String today = LocalDate.now().toString();
    long add = 0;
    if (seen >= 0) {
      add = Math.max(0, now - seen);
    } else if (!healthConnectCounts() && today.equals(prefs.getString("lastDay", ""))) {
      // Without Health Connect, catch up on steps taken since the last reading today.
      long last = prefs.getLong("last", -1);
      if (last >= 0) add = now >= last ? now - last : now;
    }
    seen = now;
    long total = prefs.getLong(today, 0) + add;
    prefs.edit().putLong("last", now).putString("lastDay", today).putLong(today, total).apply();
    send(today, total);
  }

  @Override public void onAccuracyChanged(Sensor s, int a) { }

  private void send(String day, long steps) {
    runOnUiThread(() -> web.evaluateJavascript("window.onSteps&&onSteps('" + day + "'," + steps + ")", null));
  }

  private void read(String day) {
    LocalDate d;
    try { d = LocalDate.parse(day); } catch (Exception e) { return; }
    String key = d.toString();
    long own = prefs.getLong(key, 0); // never goes down within a day
    ZoneId zone = ZoneId.systemDefault();
    Instant start = d.atStartOfDay(zone).toInstant();
    Instant end = d.plusDays(1).atStartOfDay(zone).toInstant();
    if (end.isAfter(Instant.now())) end = Instant.now();
    if (Build.VERSION.SDK_INT < 34 || !granted(HC_STEPS) || !start.isBefore(end)) { send(key, own); return; }
    try {
      HealthConnectManager hc = getSystemService(HealthConnectManager.class);
      AggregateRecordsRequest<Long> q = new AggregateRecordsRequest.Builder<Long>(
          new TimeInstantRangeFilter.Builder().setStartTime(start).setEndTime(end).build())
          .addAggregationType(StepsRecord.STEPS_COUNT_TOTAL).build();
      hc.aggregate(q, getMainExecutor(), new OutcomeReceiver<AggregateRecordsResponse<Long>, HealthConnectException>() {
        @Override public void onResult(AggregateRecordsResponse<Long> r) {
          Long v = r.get(StepsRecord.STEPS_COUNT_TOTAL);
          long fromPhone = v == null ? 0 : v;
          long total = Math.max(fromPhone, prefs.getLong(key, 0));
          SharedPreferences.Editor ed = prefs.edit().putLong(key, total);
          if (fromPhone > 0) ed.putBoolean("hc", true);
          ed.apply();
          send(key, total);
        }
        @Override public void onError(HealthConnectException e) { send(key, own); }
      });
    } catch (Exception e) { send(key, own); }
  }

  public class Bridge {
    @JavascriptInterface public boolean hasSteps() { return allowed(); }

    @JavascriptInterface public boolean isLive() { return granted(Manifest.permission.ACTIVITY_RECOGNITION); }

    @JavascriptInterface public void askSteps() {
      runOnUiThread(() -> {
        // After "Don't allow" twice Android shows no dialog, so open the app's settings page instead.
        if (prefs.getBoolean("asked", false) && !shouldShowRequestPermissionRationale(Manifest.permission.ACTIVITY_RECOGNITION)) {
          startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              Uri.fromParts("package", getPackageName(), null)));
        } else { prefs.edit().putBoolean("asked", true).apply(); askPermissions(); }
      });
    }

    @JavascriptInterface public void readSteps(String day) { runOnUiThread(() -> read(day)); }

    @JavascriptInterface public void haptic(int kind) {
      runOnUiThread(() -> web.performHapticFeedback(
          kind == 2 ? HapticFeedbackConstants.LONG_PRESS
          : kind == 1 ? (Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY)
          : HapticFeedbackConstants.CLOCK_TICK));
    }

    @JavascriptInterface public boolean remindersOn() { return Reminder.isOn(MainActivity.this) && Reminder.allowed(MainActivity.this); }

    @JavascriptInterface public void setReminders(boolean on) {
      runOnUiThread(() -> {
        if (on && Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
          requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 3);
          return;
        }
        boolean ok = on && Reminder.allowed(MainActivity.this);
        Reminder.set(MainActivity.this, ok);
        web.evaluateJavascript("window.onReminders&&onReminders(" + (ok || !on) + ")", null);
      });
    }

    @JavascriptInterface public void setWaterDone(String day, boolean done) { Reminder.done(MainActivity.this, day, done); }

    @JavascriptInterface public boolean save(String name, String text) {
      try {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name.replaceAll("[^A-Za-z0-9._-]", "_"));
        v.put(MediaStore.Downloads.MIME_TYPE, "application/json");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        try (OutputStream out = getContentResolver().openOutputStream(u)) {
          out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return true;
      } catch (Exception e) { return false; }
    }
  }
}
