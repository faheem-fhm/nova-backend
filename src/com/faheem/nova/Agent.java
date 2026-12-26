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
    } else if ((m = match(".*alarm (?:for |at )?(\\d{1,2})(?:[: ](\\d{2}))? *(?:([ap])\\.? ?m\\.?)?", s.matches("(?i).*[ap]\\.m") ? s + "." : s)) != null) {
      int h = Integer.parseInt(m.group(1)), min = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
      if (m.group(3) != null) h = h % 12 + (m.group(3).equalsIgnoreCase("p") ? 12 : 0);
      if (h > 23 || min > 59) { cb.onReply("That time doesn’t look right."); return; }
      cb.onReply("Setting alarm.");
      go(new Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, min));
    } else if ((m = match("(?:send )?(?:a )?(?:whatsapp|wa) (?:message )?(?:to )?(.+?) (?:saying|that|:) (.+)", s)) != null) {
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

  public void startCall(final String rawWho) {
    final String who = rawWho.replaceFirst("(?i)^(?:to|my) +", "").trim();
    if (who.replaceAll("[\\s\\-+()]", "").matches("\\d{3,}")) {
      placePhoneCall(who, who);
      return;
    }
    cb.onNeedPermission("android.permission.READ_CONTACTS", new Runnable() { public void run() {
      Uri u = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(who));
      Cursor c = ctx.getContentResolver().query(u, new String[]{"display_name", "data1"}, null, null, null);
      String name = null, num = null;
      if (c != null) {
        if (c.moveToFirst()) { name = c.getString(0); num = c.getString(1); }
        c.close();
      }
      if (num == null) {
        String want = who.toLowerCase(Locale.ROOT).replace(" ", "");
        Cursor c2 = ctx.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, new String[]{"display_name", "data1"}, null, null, null);
        if (c2 != null) {
          while (c2.moveToNext()) {
            String dn = c2.getString(0);
            if (dn != null && dn.toLowerCase(Locale.ROOT).replace(" ", "").contains(want)) {
              name = dn; num = c2.getString(1); break;
            }
          }
          c2.close();
        }
      }
      if (num == null) { cb.onReply("I couldn’t find " + who + " in your contacts."); return; }
      placePhoneCall(name, num);
    }});
  }

  void placePhoneCall(final String label, String num) {
    final Uri tel = Uri.fromParts("tel", num, null);
    cb.onNeedPermission("android.permission.CALL_PHONE", new Runnable() { public void run() {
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
  }

  public void sendWhatsApp(final String who, final String text) {
    if (who.replaceAll("[\\s\\-+()]", "").matches("\\d{7,}")) {
      openWhatsAppNumber(who, who, text);
      return;
    }
    cb.onNeedPermission("android.permission.READ_CONTACTS", new Runnable() { public void run() {
      Uri u = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(who));
      Cursor c = ctx.getContentResolver().query(u, new String[]{"display_name", "data1"}, null, null, null);
      String name = null, num = null;
      if (c != null) {
        if (c.moveToFirst()) { name = c.getString(0); num = c.getString(1); }
        c.close();
      }
      if (num == null) {
        cb.onReply("I couldn’t find " + who + " in contacts. Choose on WhatsApp.");
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage("com.whatsapp");
        go(i);
        return;
      }
      openWhatsAppNumber(name, num, text);
    }});
  }

  void openWhatsAppNumber(String label, String rawNum, String text) {
    String digits = rawNum.replaceAll("[^0-9]", "");
    if (digits.length() == 10) digits = "91" + digits;
    cb.onReply("Opening WhatsApp for " + label + ".");
    Uri uri = Uri.parse("https://api.whatsapp.com/send?phone=" + digits + "&text=" + Uri.encode(text));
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
