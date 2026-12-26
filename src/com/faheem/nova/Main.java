package com.faheem.nova;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

public class Main extends Activity {
  Glow glow; TextView heard, reply; EditText input; SpeechRecognizer sr; TextToSpeech tts;
  SharedPreferences prefs; Runnable afterGrant; float d;
  Button wakeBtn; boolean autoClose = false; Handler ui = new Handler(Looper.getMainLooper());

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
    reply.setText("Hi, I’m Nova. Tap “Hey Nova” to enable background voice wake, or tap the orb to speak.");
    if (prefs.getBoolean("bg_wake", false)) startWakeService("PAUSE");
    handleLaunchIntent(getIntent());
  }

  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    if (prefs.getBoolean("bg_wake", false)) startWakeService("PAUSE");
    handleLaunchIntent(intent);
  }

  void handleLaunchIntent(Intent intent) {
    if (intent != null && intent.getBooleanExtra("from_wake", false)) {
      autoClose = true;
      String cmd = intent.getStringExtra("wake_cmd");
      if (cmd != null && cmd.length() > 0) { handle(cmd); return; }
    }
    if (checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED) {
      ui.postDelayed(new Runnable() { public void run() { listen(); } }, 220);
    }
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
      .setMessage("Before running in the background, Nova needs your permission for:\n\n1. Microphone (to hear \"Hey Nova\")\n2. Display over other apps (to pop up over your screen)\n3. Notifications (for the active listener badge)")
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
    prefs.edit().putBoolean("bg_wake", true).apply();
    wakeBtn.setText("Hey Nova: ON");
    startWakeService("PAUSE");
    say("Background Hey Nova is enabled. When you close Nova, just say Hey Nova anytime.");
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
    if (tts != null) tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "nova");
    scheduleAutoClose();
  }

  void scheduleAutoClose() {
    if (!autoClose) return;
    ui.postDelayed(new Runnable() {
      public void run() {
        if (!autoClose || isDestroyed()) return;
        if (tts != null && tts.isSpeaking()) ui.postDelayed(this, 600);
        else finish();
      }
    }, 1500);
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
        public void onResults(Bundle b) { glow.level = 0.15f; ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); if (l != null && l.size() > 0) handle(l.get(0)); else scheduleAutoClose(); }
        public void onError(int e) { glow.level = 0.15f; heard.setText("Tap the orb to speak"); scheduleAutoClose(); }
        public void onBeginningOfSpeech() {} public void onEndOfSpeech() {} public void onBufferReceived(byte[] x) {} public void onEvent(int a, Bundle x) {}
      });
      sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true));
    }});
  }

  void go(Intent i) { try { startActivity(i); } catch (Exception e) { say("No app on this phone can do that."); } }
  Matcher match(String re, String s) { Matcher m = Pattern.compile(re, Pattern.CASE_INSENSITIVE).matcher(s); return m.matches() ? m : null; }

  void handle(String s) {
    heard.setText(s); Matcher m;
    s = s.replaceFirst("(?i)^(hey |ok )?nova[, ]*", "").replaceAll("[.?!]+$", "");
    if (match("(?:answer|attend|accept|pick up)(?: the| my)?(?: phone)? ?call", s) != null) {
      need("android.permission.ANSWER_PHONE_CALLS", new Runnable() { public void run() {
        try { Object t = getSystemService("telecom"); t.getClass().getMethod("acceptRingingCall").invoke(t); say("Answering, if a call is ringing."); }
        catch (Exception e) { say("This phone won’t let me answer calls."); } } });
      return;
    }
    s = s.replaceFirst("(?i)^set (?:a |an )?(\\d+)[ -](second|minute|hour) timer$", "set timer for $1 $2s");
    if ((m = match("(?:open|launch) (.+)", s)) != null) {
      final String name = m.group(1);
      if (prefs.getBoolean("apps", true)) openApp(name);
      else new AlertDialog.Builder(this).setTitle("Allow app access?").setMessage("Nova will look through your installed apps to open the one you ask for.")
        .setNegativeButton("Don’t allow", null).setPositiveButton("Allow", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface x, int i) { prefs.edit().putBoolean("apps", true).apply(); openApp(name); } }).show();
    } else if ((m = match("call (.+)", s)) != null) {
      startCall(m.group(1));
    } else if ((m = match(".*timer (?:for )?(\\d+) *(second|minute|hour)s?", s)) != null) {
      int n = Integer.parseInt(m.group(1)); String u = m.group(2).toLowerCase();
      say("Opening your timer.");
      go(new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, n * (u.equals("hour") ? 3600 : u.equals("minute") ? 60 : 1)));
    } else if ((m = match(".*alarm (?:for |at )?(\\d{1,2})(?:[: ](\\d{2}))? *(?:([ap])\\.? ?m\\.?)?", s.matches("(?i).*[ap]\\.m") ? s + "." : s)) != null) {
      int h = Integer.parseInt(m.group(1)), min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
      if (m.group(3) != null) h = h % 12 + (m.group(3).equalsIgnoreCase("p") ? 12 : 0);
      if (h > 23 || min > 59) { say("That time doesn’t look right."); return; }
      say("Opening your alarm.");
      go(new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, min));
    } else if ((m = match("(?:send )?(?:a )?(?:message|whatsapp|text) (?:saying )?(.+)", s)) != null) {
      say("Choose who to send it to.");
      go(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.group(1)), "Send with"));
    } else if ((m = match("(?:search|google) (?:for )?(.+)", s)) != null) web(m.group(1));
    else chat(s);
  }

  void startCall(final String who) {
    if (who.replaceAll("[\\s\\-+()]", "").matches("\\d{3,}")) {
      final Uri tel = Uri.fromParts("tel", who, null);
      need("android.permission.CALL_PHONE", new Runnable() { public void run() { say("Calling " + who + "."); go(new Intent(Intent.ACTION_CALL, tel)); } });
    } else {
      need("android.permission.READ_CONTACTS", new Runnable() { public void run() { call(who); } });
    }
  }

  void web(String q) { go(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))); }

  void openApp(String name) {
    PackageManager pm = getPackageManager(); String want = name.toLowerCase().replace(" ", ""), pkg = null;
    for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      String n = r.loadLabel(pm).toString().toLowerCase().replace(" ", "");
      if (n.equals(want)) { pkg = r.activityInfo.packageName; break; }
      if (pkg == null && n.contains(want)) pkg = r.activityInfo.packageName;
    }
    if (pkg == null) { say(name + " isn’t installed."); return; }
    say("Opening " + name + "."); go(pm.getLaunchIntentForPackage(pkg));
  }

  void call(String who) {
    Uri u = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(who));
    Cursor c = getContentResolver().query(u, new String[]{"display_name", "data1"}, null, null, null);
    final ArrayList<String> names = new ArrayList<String>(), nums = new ArrayList<String>();
    while (c != null && c.moveToNext()) { names.add(c.getString(0) + "\n" + c.getString(1)); nums.add(c.getString(1)); }
    if (c != null) c.close();
    if (nums.isEmpty()) { say("I couldn’t find " + who + " in your contacts."); return; }
    say("Tap the number to call.");
    new AlertDialog.Builder(this).setTitle("Call whom?").setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
      public void onClick(DialogInterface x, int i) { final Uri tel = Uri.fromParts("tel", nums.get(i), null);
        need("android.permission.CALL_PHONE", new Runnable() { public void run() { go(new Intent(Intent.ACTION_CALL, tel)); } }); }
    }).setNegativeButton("Cancel", null).show();
  }

  void runAgentAction(String type, String val) {
    if ("open_app".equals(type)) openApp(val);
    else if ("call".equals(type)) startCall(val);
    else if ("timer".equals(type)) {
      try { go(new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, Integer.parseInt(val.trim()))); } catch (Exception ignored) {}
    } else if ("alarm".equals(type)) {
      try {
        String[] p = val.trim().split(":");
        go(new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, Integer.parseInt(p[0])).putExtra(AlarmClock.EXTRA_MINUTES, Integer.parseInt(p[1])));
      } catch (Exception ignored) {}
    } else if ("message".equals(type)) {
      go(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, val), "Send with"));
    } else if ("search".equals(type)) {
      web(val);
    } else if ("settings".equals(type)) {
      String v = val.toLowerCase();
      if (v.contains("wifi")) go(new Intent(Settings.ACTION_WIFI_SETTINGS));
      else if (v.contains("blue")) go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
      else go(new Intent(Settings.ACTION_SETTINGS));
    }
  }

  void chat(final String q) {
    final String server = prefs.getString("server", ""), code = prefs.getString("code", "");
    if (server.length() == 0) { say("Add the server address in Settings for AI answers. Searching the web for now."); web(q); return; }
    reply.setText("Thinking…"); glow.level = 0.5f;
    new Thread() { public void run() {
      String out;
      try {
        HttpURLConnection h = (HttpURLConnection) new URL(server + "/chat").openConnection();
        h.setConnectTimeout(90000); h.setReadTimeout(90000); h.setDoOutput(true);
        h.setRequestProperty("Content-Type", "application/json"); h.setRequestProperty("X-Access-Code", code);
        h.getOutputStream().write(new JSONObject().put("message", q).toString().getBytes("UTF-8"));
        int status = h.getResponseCode();
        if (status == 200) out = new JSONObject(new Scanner(h.getInputStream(), "UTF-8").useDelimiter("\\A").next()).getString("reply");
        else if (status == 401) out = "Wrong access code. Check Settings.";
        else if (status == 429) out = "Today’s question limit is used up. Try again tomorrow.";
        else out = "The server returned error " + status + ".";
      } catch (Exception e) { out = "I couldn’t reach the server. Check your internet and the address in Settings."; }
      final String raw = out;
      runOnUiThread(new Runnable() { public void run() {
        glow.level = 0.15f;
        if (isDestroyed()) return;
        Matcher am = Pattern.compile("\\[ACTION:([a-z_]+):([^\\]]+)\\]").matcher(raw);
        if (am.find()) {
          String clean = raw.replace(am.group(0), "").trim();
          say(clean.length() > 0 ? clean : "Done.");
          runAgentAction(am.group(1), am.group(2).trim());
        } else {
          say(raw);
        }
      }});
    }}.start();
  }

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
