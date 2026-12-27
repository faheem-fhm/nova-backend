package com.faheem.nova;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

public class Main extends Activity {
  Glow glow; TextView heard, reply; EditText input; SpeechRecognizer sr; TextToSpeech tts;
  SharedPreferences prefs; Runnable afterGrant; float d;
  Button wakeBtn; boolean autoClose = false; Handler ui = new Handler(Looper.getMainLooper());
  Agent agent;

  public void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = getSharedPreferences("nova", 0); d = getResources().getDisplayMetrics().density;
    if (!prefs.contains("server")) prefs.edit().putString("server", "https://nova-backend-wwyd.onrender.com").putString("code", "nova2026").apply();
    if (Build.VERSION.SDK_INT >= 31) {
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
      WindowManager.LayoutParams wp = getWindow().getAttributes();
      wp.setBlurBehindRadius(36);
      getWindow().setAttributes(wp);
    }
    agent = new Agent(this, new Agent.Callback() {
      public void onStatus(final String text) {
        ui.post(new Runnable() { public void run() { if (!isDestroyed()) { reply.setText(text); glow.level = 0.5f; } } });
      }
      public void onReply(final String text) {
        ui.post(new Runnable() { public void run() { glow.level = 0.15f; if (!isDestroyed()) say(text); } });
      }
      public void onNeedPermission(final String perm, final Runnable after) {
        ui.post(new Runnable() { public void run() { need(perm, after); } });
      }
      public void onConfirmCall(final String name, final String number, final Runnable proceed) {
        ui.post(new Runnable() { public void run() {
          if (isDestroyed()) return;
          say("Should I call " + name + "?");
          new AlertDialog.Builder(Main.this)
            .setTitle("Call " + name + "?")
            .setMessage("Number: " + number)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Call", new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface x, int i) { proceed.run(); }
            }).show();
        }});
      }
    });

    FrameLayout root = new FrameLayout(this); root.setBackgroundColor(0x55050814);
    glow = new Glow(this); root.addView(glow);
    LinearLayout col = new LinearLayout(this); col.setOrientation(1);
    col.setPadding(dp(18), dp(42), dp(18), dp(138));
    LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.END);
    wakeBtn = pillButton(prefs.getBoolean("bg_wake", false) ? "Hey Nova: ON" : "Hey Nova: OFF", new View.OnClickListener() {
      public void onClick(View v) { toggleWake(); } });
    top.addView(wakeBtn);
    top.addView(space(6));
    top.addView(pillButton("Assistant", new View.OnClickListener() { public void onClick(View v) {
      go(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)); } }));
    top.addView(space(6));
    top.addView(pillButton("Permissions", new View.OnClickListener() { public void onClick(View v) { askAllPermissions(); } }));
    top.addView(space(6));
    top.addView(pillButton("Settings", new View.OnClickListener() { public void onClick(View v) { settings(); } }));
    top.addView(space(6));
    top.addView(pillButton("×", new View.OnClickListener() { public void onClick(View v) { finish(); } }));
    col.addView(top);
    View spacer = new View(this);
    col.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));
    GradientDrawable sheet = new GradientDrawable(); sheet.setColor(0xCC0B1022); sheet.setCornerRadius(dp(26));
    sheet.setStroke(dp(1), 0x44FFFFFF);
    LinearLayout cardBox = new LinearLayout(this); cardBox.setOrientation(1);
    cardBox.setBackground(sheet); cardBox.setPadding(dp(16), dp(12), dp(16), dp(14));
    heard = label(14, 0xFFB8C0D8); reply = label(19, 0xFFFFFFFF);
    cardBox.addView(heard); cardBox.addView(reply);
    GradientDrawable inBg = new GradientDrawable(); inBg.setColor(0x22FFFFFF); inBg.setCornerRadius(dp(22));
    inBg.setStroke(dp(1), 0x33FFFFFF);
    input = new EditText(this); input.setHint("Ask Nova anything…");
    input.setBackground(inBg); input.setPadding(dp(16), dp(10), dp(16), dp(10));
    input.setTextColor(-1); input.setHintTextColor(0xFF8891AA); input.setSingleLine();
    input.setImeOptions(EditorInfo.IME_ACTION_SEND);
    input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
      public boolean onEditorAction(TextView v, int a, KeyEvent e) {
        autoClose = false;
        String s = input.getText().toString().trim(); input.setText(""); if (s.length() > 0) handle(s); return true; }});
    cardBox.addView(input);
    col.addView(cardBox, new LinearLayout.LayoutParams(-1, -2));
    root.addView(col);
    View orb = new View(this); orb.setContentDescription("Speak to Nova");
    orb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { autoClose = false; listen(); } });
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(116), dp(116), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    lp.bottomMargin = dp(20); root.addView(orb, lp);
    setContentView(root);
    tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() { public void onInit(int s) {} });
    reply.setText("Hi, I’m Nova. Tap “Hey Nova” for silent background voice actions, or tap the orb.");
    if (prefs.getBoolean("bg_wake", false)) startWakeService("PAUSE");
    if (checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED) {
      ui.postDelayed(new Runnable() { public void run() { listen(); } }, 220);
    }
  }

  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    if (prefs.getBoolean("bg_wake", false)) startWakeService("PAUSE");
    if (checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED) listen();
  }

  void toggleWake() {
    if (prefs.getBoolean("bg_wake", false)) {
      prefs.edit().putBoolean("bg_wake", false).apply();
      wakeBtn.setText("Hey Nova: OFF");
      startWakeService("STOP");
      say("Background Hey Nova is turned off.");
      return;
    }
    new AlertDialog.Builder(this)
      .setTitle("Allow background \"Hey Nova\"?")
      .setMessage("Nova will listen quietly in the background without opening the app. When you say \"Hey Nova\", it will run your action directly and go right back to standby.\n\nRequires Microphone, Notifications, and Display over other apps.")
      .setNegativeButton("Cancel", null)
      .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface x, int i) { enableWakeWithPermissions(); }
      }).show();
  }

  void enableWakeWithPermissions() {
    ArrayList<String> req = new ArrayList<String>();
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) req.add("android.permission.RECORD_AUDIO");
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
      req.add("android.permission.POST_NOTIFICATIONS");
    }
    if (!req.isEmpty()) {
      afterGrant = new Runnable() { public void run() { finishEnableWake(); } };
      requestPermissions(req.toArray(new String[0]), 3);
    } else {
      finishEnableWake();
    }
  }

  void finishEnableWake() {
    if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
      say("Please allow Display over other apps, then tap Hey Nova again.");
      go(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
      return;
    }
    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
    if (Build.VERSION.SDK_INT >= 23 && pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
      try {
        startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
      } catch (Exception ignored) {}
    }
    prefs.edit().putBoolean("bg_wake", true).apply();
    wakeBtn.setText("Hey Nova: ON");
    startWakeService("PAUSE");
    say("Background Hey Nova is enabled. Close Nova and say Hey Nova anytime.");
  }

  void startWakeService(String action) {
    Intent i = new Intent(this, WakeService.class);
    if (action != null) i.setAction(action);
    if ("STOP".equals(action)) stopService(i);
    else startForegroundService(i);
  }

  int dp(int v) { return (int) (v * d); }
  View space(int w) { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(dp(w), 1)); return v; }
  TextView label(int size, int color) { TextView t = new TextView(this); t.setTextSize(size); t.setTextColor(color); t.setPadding(0, dp(10), 0, dp(10)); return t; }
  Button pillButton(String s, View.OnClickListener l) {
    Button b = new Button(this); b.setText(s); b.setTextColor(-1); b.setTextSize(11); b.setAllCaps(false);
    GradientDrawable bg = new GradientDrawable(); bg.setColor(0x28FFFFFF); bg.setCornerRadius(dp(20));
    bg.setStroke(dp(1), 0x33FFFFFF); b.setBackground(bg); b.setPadding(dp(10), dp(6), dp(10), dp(6));
    b.setMinHeight(0); b.setMinimumHeight(0); b.setMinWidth(0); b.setMinimumWidth(0);
    b.setOnClickListener(l); return b;
  }

  void say(String s) {
    reply.setText(s);
    if (tts != null) {
      tts.setLanguage(s.matches(".*[\\u0B80-\\u0BFF].*") ? new Locale("ta", "IN") : new Locale("en", "IN"));
      tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "nova");
    }
  }

  void askAllPermissions() {
    prefs.edit().putBoolean("apps", true).apply();
    ArrayList<String> req = new ArrayList<String>();
    String[] perms = {"android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS", "android.permission.CALL_PHONE", "android.permission.ANSWER_PHONE_CALLS"};
    for (String p : perms) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) req.add(p);
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
      req.add("android.permission.POST_NOTIFICATIONS");
    }
    if (req.isEmpty()) say("All phone permissions are already allowed.");
    else { afterGrant = new Runnable() { public void run() { say("Permissions updated. Nova is ready."); } }; requestPermissions(req.toArray(new String[0]), 2); }
  }

  void need(String perm, Runnable r) {
    if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) r.run();
    else { afterGrant = r; requestPermissions(new String[]{perm}, 1); }
  }
  public void onRequestPermissionsResult(int c, String[] p, int[] g) {
    Runnable r = afterGrant; afterGrant = null;
    if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) { if (r != null) r.run(); }
    else say("Permission not given, so I can’t do that. Tap Permissions or allow it in Phone Settings.");
  }

  void listen() {
    need("android.permission.RECORD_AUDIO", new Runnable() { public void run() {
      if (!SpeechRecognizer.isRecognitionAvailable(Main.this)) { say("Speech recognition isn’t available. Install or enable the Google app."); return; }
      if (tts != null) tts.stop();
      if (sr != null) sr.destroy();
      sr = SpeechRecognizer.createSpeechRecognizer(Main.this);
      sr.setRecognitionListener(new RecognitionListener() {
        public void onReadyForSpeech(Bundle b) { heard.setText("Listening…"); glow.level = 0.55f; }
        public void onRmsChanged(float r) { glow.level = Math.max(0.25f, Math.min(1, r / 9)); }
        public void onPartialResults(Bundle b) { ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); if (l != null && l.size() > 0) heard.setText(l.get(0)); }
        public void onResults(Bundle b) { glow.level = 0.15f; ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); if (l != null && l.size() > 0) handle(l.get(0)); }
        public void onError(int e) { glow.level = 0.15f; heard.setText("Tap the orb to speak"); }
        public void onBeginningOfSpeech() {} public void onEndOfSpeech() {} public void onBufferReceived(byte[] x) {} public void onEvent(int a, Bundle x) {}
      });
      sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
        .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L));
    }});
  }

  void go(Intent i) { try { startActivity(i); } catch (Exception e) { say("No app on this phone can do that."); } }
  void handle(String s) { heard.setText(s); agent.handle(s); }

  EditText field(String hint, String key, int type) { EditText e = new EditText(this); e.setHint(hint); e.setInputType(type); e.setText(prefs.getString(key, "")); return e; }
  void settings() {
    final EditText server = field("https://your-app.onrender.com", "server", 17), code = field("Access code", "code", 129);
    LinearLayout box = new LinearLayout(this); box.setOrientation(1); box.addView(server); box.addView(code);
    new AlertDialog.Builder(this).setTitle("Nova server").setMessage("Questions go to this server and on to Google’s Gemini.").setView(box)
      .setPositiveButton("Save", new DialogInterface.OnClickListener() { public void onClick(DialogInterface x, int i) {
        String u = server.getText().toString().trim().replaceAll("/+$", "");
        if (u.length() > 0 && !u.startsWith("https://")) { say("The server address must start with https://"); return; }
        prefs.edit().putString("server", u).putString("code", code.getText().toString().trim()).remove("key").apply(); } })
      .setNegativeButton("Cancel", null).show();
  }

  protected void onStop() {
    super.onStop();
    if (sr != null) sr.cancel();
    glow.level = 0.15f;
    if (prefs.getBoolean("bg_wake", false)) startWakeService(null);
  }
  protected void onDestroy() {
    ui.removeCallbacksAndMessages(null);
    if (sr != null) sr.destroy();
    if (tts != null) tts.shutdown();
    super.onDestroy();
  }
}
