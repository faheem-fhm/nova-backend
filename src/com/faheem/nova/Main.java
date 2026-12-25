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

  public void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = getSharedPreferences("nova", 0); d = getResources().getDisplayMetrics().density;
    if (!prefs.contains("server")) prefs.edit().putString("server", "https://nova-backend-wwyd.onrender.com").putString("code", "nova2026").apply();
    FrameLayout root = new FrameLayout(this); root.setBackgroundColor(0xD9050814);
    glow = new Glow(this); root.addView(glow);
    LinearLayout col = new LinearLayout(this); col.setOrientation(1);
    col.setPadding(dp(24), dp(48), dp(24), dp(150));
    LinearLayout top = new LinearLayout(this);
    top.addView(button("Settings", new View.OnClickListener() { public void onClick(View v) { settings(); } }));
    top.addView(button("Close", new View.OnClickListener() { public void onClick(View v) { finish(); } }));
    col.addView(top);
    ScrollView scroll = new ScrollView(this); LinearLayout text = new LinearLayout(this); text.setOrientation(1);
    heard = label(18, 0xFFB8C0D8); reply = label(24, 0xFFFFFFFF);
    GradientDrawable card = new GradientDrawable(); card.setColor(0x33FFFFFF); card.setCornerRadius(dp(22));
    reply.setBackground(card); reply.setPadding(dp(18), dp(16), dp(18), dp(16));
    text.addView(heard); text.addView(reply); scroll.addView(text);
    col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    input = new EditText(this); input.setHint("Type, or tap the orb to speak");
    input.setTextColor(-1); input.setHintTextColor(0xFF8891AA); input.setSingleLine();
    input.setImeOptions(EditorInfo.IME_ACTION_SEND);
    input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
      public boolean onEditorAction(TextView v, int a, KeyEvent e) {
        String s = input.getText().toString().trim(); input.setText(""); if (s.length() > 0) handle(s); return true; }});
    col.addView(input); root.addView(col);
    View orb = new View(this); orb.setContentDescription("Speak to Nova");
    orb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { listen(); } });
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(110), dp(110), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    lp.bottomMargin = dp(25); root.addView(orb, lp);
    setContentView(root);
    tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() { public void onInit(int s) {} });
    reply.setText("Hi, I’m Nova. Try “open YouTube”, “call Amma” or “set a timer for 5 minutes”.");
  }

  int dp(int v) { return (int) (v * d); }
  TextView label(int size, int color) { TextView t = new TextView(this); t.setTextSize(size); t.setTextColor(color); t.setPadding(0, dp(12), 0, dp(12)); return t; }
  Button button(String s, View.OnClickListener l) { Button b = new Button(this); b.setText(s); b.setOnClickListener(l); return b; }
  void say(String s) { reply.setText(s); tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "nova"); }

  void need(String perm, Runnable r) {
    if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) r.run();
    else { afterGrant = r; requestPermissions(new String[]{perm}, 1); }
  }
  public void onRequestPermissionsResult(int c, String[] p, int[] g) {
    Runnable r = afterGrant; afterGrant = null;
    if (g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) { if (r != null) r.run(); }
    else say("Permission not given, so I can’t do that. You can allow it in phone Settings.");
  }

  void listen() {
    need("android.permission.RECORD_AUDIO", new Runnable() { public void run() {
      if (!SpeechRecognizer.isRecognitionAvailable(Main.this)) { say("Speech recognition isn’t available. Install or enable the Google app."); return; }
      tts.stop(); if (sr != null) sr.destroy();
      sr = SpeechRecognizer.createSpeechRecognizer(Main.this);
      sr.setRecognitionListener(new RecognitionListener() {
        public void onReadyForSpeech(Bundle b) { heard.setText("Listening…"); glow.level = 0.4f; }
        public void onRmsChanged(float r) { glow.level = Math.max(0.2f, Math.min(1, r / 10)); }
        public void onPartialResults(Bundle b) { ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); if (l != null && l.size() > 0) heard.setText(l.get(0)); }
        public void onResults(Bundle b) { glow.level = 0.15f; ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION); if (l != null && l.size() > 0) handle(l.get(0)); }
        public void onError(int e) { glow.level = 0.15f; heard.setText("I didn’t catch that. Tap the orb to try again."); }
        public void onBeginningOfSpeech() {} public void onEndOfSpeech() {} public void onBufferReceived(byte[] x) {} public void onEvent(int a, Bundle x) {}
      });
      sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN").putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true));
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
      if (prefs.getBoolean("apps", false)) openApp(name);
      else new AlertDialog.Builder(this).setTitle("Allow app access?").setMessage("Nova will look through your installed apps to open the one you ask for.")
        .setNegativeButton("Don’t allow", null).setPositiveButton("Allow", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface x, int i) { prefs.edit().putBoolean("apps", true).apply(); openApp(name); } }).show();
    } else if ((m = match("call (.+)", s)) != null) {
      final String who = m.group(1);
      need("android.permission.READ_CONTACTS", new Runnable() { public void run() { call(who); } });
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

  void chat(final String q) {
    final String server = prefs.getString("server", ""), code = prefs.getString("code", "");
    if (server.length() == 0) { say("Add the server address in Settings for AI answers. Searching the web for now."); web(q); return; }
    reply.setText("Thinking… the first answer can take a minute."); glow.level = 0.5f;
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
      final String result = out;
      runOnUiThread(new Runnable() { public void run() { glow.level = 0.15f; if (!isDestroyed()) say(result); }});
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

  protected void onStop() { super.onStop(); if (sr != null) sr.cancel(); glow.level = 0.15f; }
  protected void onDestroy() { if (sr != null) sr.destroy(); tts.shutdown(); super.onDestroy(); }
}
