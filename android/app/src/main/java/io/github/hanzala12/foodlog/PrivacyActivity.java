package io.github.hanzala12.foodlog;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class PrivacyActivity extends Activity {
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    TextView t = new TextView(this);
    t.setPadding(48, 96, 48, 48);
    t.setTextSize(18);
    t.setText("Food Log reads your step count only to show it on your Today screen. It stays on this phone and is never sent anywhere.");
    setContentView(t);
  }
}
