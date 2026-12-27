package com.faheem.nova;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.*;
import org.json.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

public class Agent {
  public interface Callback {
    void onStatus(String text);
    void onReply(String text);
    void onNeedPermission(String perm, Runnable after);
    void onConfirmCall(String name, String number, Runnable proceed);
  }

  final Context ctx;
  final SharedPreferences prefs;
  final Callback cb;

  public Agent(Context ctx, Callback cb) {
    this.ctx = ctx.getApplicationContext();
    this.prefs = this.ctx.getSharedPreferences("nova", 0);
    this.cb = cb;
  }

  void go(Intent i) {
    try {
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      if (android.os.Build.VERSION.SDK_INT >= 34) {
        android.app.ActivityOptions opts = android.app.ActivityOptions.makeBasic();
        opts.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        android.app.PendingIntent.getActivity(ctx, (int) (System.currentTimeMillis() & 0xFFFF), i,
          android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT).send(ctx, 0, null, null, null, null, opts.toBundle());
      } else {
        ctx.startActivity(i);
      }
    } catch (Exception e) {
      try {
        ctx.startActivity(i);
      } catch (Exception e2) {
        cb.onReply("Please allow Display over other apps so Nova can open that.");
      }
    }
  }

  Matcher match(String re, String s) {
    Matcher m = Pattern.compile(re, Pattern.CASE_INSENSITIVE).matcher(s);
    return m.matches() ? m : null;
  }

  public void handle(String s) {
    Matcher m;
    s = s.replaceFirst("(?i)^(hey |ok )?nova[, ]*", "").replaceAll("[.?!]+$", "").trim();
    if (s.length() == 0) return;

    if (match("(?:answer|attend|accept|pick up)(?: the| my)?(?: phone)? ?call", s) != null) {
      cb.onNeedPermission("android.permission.ANSWER_PHONE_CALLS", new Runnable() { public void run() {
        try { Object t = ctx.getSystemService("telecom"); t.getClass().getMethod("acceptRingingCall").invoke(t); cb.onReply("Answering call."); }
        catch (Exception e) { cb.onReply("This phone won’t let me answer calls."); }
      }});
      return;
    }

    s = s.replaceFirst("(?i)^set (?:a |an )?(\\d+)[ -](second|minute|hour) timer$", "set timer for $1 $2s");
    if ((m = match("(?:open|launch) (.+)", s)) != null) {
      openApp(m.group(1));
    } else if ((m = match("(?:please )?(?:make a )?(?:call|dial|ring|phone) (?:to )?(.+)", s)) != null) {
      startCall(m.group(1));
    } else if ((m = match(".*timer (?:for )?(\\d+) *(second|minute|hour)s?", s)) != null) {
      int n = Integer.parseInt(m.group(1)); String u = m.group(2).toLowerCase();
      cb.onReply("Setting timer.");
      go(new Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, n * (u.equals("hour") ? 3600 : u.equals("minute") ? 60 : 1)));
    } else if ((m = match(".*(?:alarm|wake(?: me)? up) (?:for |at |time )?(\\d{1,2})(?:[: ](\\d{2}))? *(?:([ap])\\.? ?m\\.?)?", s.matches("(?i).*[ap]\\.m") ? s + "." : s)) != null) {
      int h = Integer.parseInt(m.group(1)), min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
      if (m.group(3) != null) h = h % 12 + (m.group(3).equalsIgnoreCase("p") ? 12 : 0);
      if (h > 23 || min > 59) { cb.onReply("That time doesn’t look right."); return; }
      cb.onReply("Setting alarm.");
      go(new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, min));
    } else if ((m = match("(?:send )?(?:a )?(?:whatsapp|wa) (?:message )?(?:to )?(.+?) (?:saying|that|:) (.+)", s)) != null) {
      sendWhatsApp(m.group(1).trim(), m.group(2).trim());
    } else if ((m = match("(?:send )?(.+?) to (.+?) (?:on|in) whatsapp", s)) != null) {
      sendWhatsApp(m.group(2).trim(), m.group(1).trim());
    } else if ((m = match("(?:whatsapp|message) (.+?) (?:on whatsapp )?(?:saying )?(.+)", s)) != null) {
      sendWhatsApp(m.group(1).trim(), m.group(2).trim());
    } else if ((m = match("(?:send )?(?:a )?(?:message|whatsapp|text) (?:saying )?(.+)", s)) != null) {
      cb.onReply("Choose who to send it to.");
      Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, m.group(1));
      if (s.toLowerCase(Locale.ROOT).contains("whatsapp")) i.setPackage("com.whatsapp");
      go(Intent.createChooser(i, "Send with"));
    } else if ((m = match("(?:search|google) (?:for )?(.+)", s)) != null) {
      web(m.group(1));
    } else {
      chat(s);
    }
  }

  public void web(String q) {
    cb.onReply("Searching for " + q + ".");
    go(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))));
  }

  public void openApp(String name) {
    PackageManager pm = ctx.getPackageManager();
    String want = name.toLowerCase(Locale.ROOT).replace(" ", ""), pkg = null;
    for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      String n = r.loadLabel(pm).toString().toLowerCase(Locale.ROOT).replace(" ", "");
      if (n.equals(want)) { pkg = r.activityInfo.packageName; break; }
      if (pkg == null && n.contains(want)) pkg = r.activityInfo.packageName;
    }
    if (pkg == null) { cb.onReply(name + " isn’t installed."); return; }
    Intent launch = pm.getLaunchIntentForPackage(pkg);
    if (launch == null) { cb.onReply("Cannot open " + name + "."); return; }
    cb.onReply("Opening " + name + ".");
    go(launch);
  }

  String normName(String s) {
    if (s == null) return "";
    String t = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    t = t.replace("ph", "f").replace("ee", "i").replace("oo", "u").replace("th", "t").replace("dh", "d").replace("aa", "a");
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < t.length(); i++) {
      if (i == 0 || t.charAt(i) != t.charAt(i - 1)) sb.append(t.charAt(i));
    }
    return sb.toString();
  }

  int editDist(String a, String b) {
    int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
    for (int j = 0; j <= b.length(); j++) prev[j] = j;
    for (int i = 1; i <= a.length(); i++) {
      cur[0] = i;
      for (int j = 1; j <= b.length(); j++) {
        int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
      }
      int[] tmp = prev; prev = cur; cur = tmp;
    }
    return prev[b.length()];
  }

  String[] findContact(String rawWho) {
    String who = rawWho.replaceFirst("(?i)^(?:to|my) +", "").trim();
    Uri u = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(who));
    Cursor c = ctx.getContentResolver().query(u, new String[]{"display_name", "data1"}, null, null, null);
    if (c != null) {
      if (c.moveToFirst()) {
        String[] res = new String[]{c.getString(0), c.getString(1)};
        c.close();
        return res;
      }
      c.close();
    }
    String wantRaw = who.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    String wantNorm = normName(who);
    String bestName = null, bestNum = null;
    int bestDist = 99;
    Cursor c2 = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, new String[]{"display_name", "data1"}, null, null, null);
    if (c2 != null) {
      while (c2.moveToNext()) {
        String dn = c2.getString(0), num = c2.getString(1);
        if (dn == null || num == null) continue;
        String dnRaw = dn.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        String dnNorm = normName(dn);
        if (dnRaw.equals(wantRaw) || dnNorm.equals(wantNorm)) { c2.close(); return new String[]{dn, num}; }
        if (dnRaw.contains(wantRaw) || dnNorm.contains(wantNorm) || (dnNorm.length() >= 3 && wantNorm.contains(dnNorm))) {
          bestName = dn; bestNum = num; bestDist = 0; break;
        }
        int d = editDist(wantNorm, dnNorm);
        int maxD = wantNorm.length() <= 4 ? 1 : 2;
        if (d <= maxD && d < bestDist) { bestDist = d; bestName = dn; bestNum = num; }
      }
      c2.close();
    }
    return bestNum != null ? new String[]{bestName, bestNum} : null;
  }

  public void startCall(final String rawWho) {
    final String who = rawWho.replaceFirst("(?i)^(?:to|my) +", "").trim();
    if (who.replaceAll("[\\s\\-+()]", "").matches("\\d{3,}")) {
      placePhoneCall(who, who);
      return;
    }
    cb.onNeedPermission("android.permission.READ_CONTACTS", new Runnable() { public void run() {
      String[] found = findContact(who);
      if (found == null) { cb.onReply("I couldn’t find " + who + " in your contacts."); return; }
      placePhoneCall(found[0], found[1]);
    }});
  }

  void placePhoneCall(final String label, final String num) {
    final Uri tel = Uri.fromParts("tel", num, null);
    cb.onNeedPermission("android.permission.CALL_PHONE", new Runnable() { public void run() {
      cb.onConfirmCall(label, num, new Runnable() { public void run() {
        cb.onReply("Calling " + label + ".");
        try {
          android.telecom.TelecomManager tm = (android.telecom.TelecomManager) ctx.getSystemService(Context.TELECOM_SERVICE);
          if (tm != null) {
            tm.placeCall(tel, new android.os.Bundle());
            return;
          }
        } catch (Exception ignored) {}
        go(new Intent(Intent.ACTION_CALL, tel));
      }});
    }});
  }

  public void sendWhatsApp(final String who, final String text) {
    if (who.replaceAll("[\\s\\-+()]", "").matches("\\d{7,}")) {
      openWhatsAppNumber(who, who, text);
      return;
    }
    cb.onNeedPermission("android.permission.READ_CONTACTS", new Runnable() { public void run() {
      String[] found = findContact(who);
      if (found == null) {
        cb.onReply("I couldn’t find " + who + " in contacts. Choose on WhatsApp.");
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage("com.whatsapp");
        go(i);
        return;
      }
      openWhatsAppNumber(found[0], found[1], text);
    }});
  }

  void openWhatsAppNumber(String label, String rawNum, String text) {
    String digits = rawNum.replaceAll("[^0-9]", "");
    if (digits.startsWith("0") && digits.length() == 11) digits = "91" + digits.substring(1);
    else if (digits.length() == 10) digits = "91" + digits;
    cb.onReply("Opening WhatsApp for " + label + ".");
    Uri uri = Uri.parse("whatsapp://send?phone=" + digits + "&text=" + Uri.encode(text));
    Intent i = new Intent(Intent.ACTION_VIEW, uri);
    PackageManager pm = ctx.getPackageManager();
    if (pm.getLaunchIntentForPackage("com.whatsapp") != null) i.setPackage("com.whatsapp");
    else if (pm.getLaunchIntentForPackage("com.whatsapp.w4b") != null) i.setPackage("com.whatsapp.w4b");
    go(i);
  }

  void runAgentAction(String type, String val) {
    if ("open_app".equals(type)) openApp(val);
    else if ("call".equals(type)) startCall(val);
    else if ("whatsapp".equals(type)) {
      String[] p = val.split("\\|", 2);
      if (p.length == 2) sendWhatsApp(p[0].trim(), p[1].trim());
      else go(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, val).setPackage("com.whatsapp"));
    } else if ("timer".equals(type)) {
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
      String v = val.toLowerCase(Locale.ROOT);
      if (v.contains("wifi")) go(new Intent(Settings.ACTION_WIFI_SETTINGS));
      else if (v.contains("blue")) go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
      else go(new Intent(Settings.ACTION_SETTINGS));
    }
  }

  public void chat(final String q) {
    final String server = prefs.getString("server", "https://nova-backend-wwyd.onrender.com");
    final String code = prefs.getString("code", "nova2026");
    if (server.length() == 0) { web(q); return; }
    cb.onStatus("Thinking…");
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
        else if (status == 429) out = "Today’s question limit is used up.";
        else out = "Server returned error " + status + ".";
      } catch (Exception e) { out = "I couldn’t reach the server."; }
      final String raw = out;
      Matcher am = Pattern.compile("\\[ACTION:([a-z_]+):([^\\]]+)\\]").matcher(raw);
      if (am.find()) {
        String clean = raw.replace(am.group(0), "").trim();
        cb.onReply(clean.length() > 0 ? clean : "Done.");
        runAgentAction(am.group(1), am.group(2).trim());
      } else {
        cb.onReply(raw);
      }
    }}.start();
  }
}
