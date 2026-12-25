package com.faheem.nova;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.speech.*;
import java.util.*;

public class WakeService extends Service {
  SpeechRecognizer sr;
  Handler h;
  boolean active = false, paused = false;

  public void onCreate() {
    super.onCreate();
    h = new Handler(Looper.getMainLooper());
    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    if (nm != null && nm.getNotificationChannel("nova_wake") == null) {
      NotificationChannel ch = new NotificationChannel("nova_wake", "Nova Hey-Nova Listener", NotificationManager.IMPORTANCE_LOW);
      nm.createNotificationChannel(ch);
    }
    Intent open = new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
    Notification n = new Notification.Builder(this, "nova_wake")
      .setContentTitle("Nova is listening for \"Hey Nova\"")
      .setContentText("Tap to open Nova")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now)
      .setContentIntent(pi)
      .setOngoing(true)
      .build();
    startForeground(1, n);
  }

  public int onStartCommand(Intent intent, int flags, int startId) {
    String act = intent != null ? intent.getAction() : null;
    if ("STOP".equals(act)) { active = false; stopRec(); stopSelf(); return START_NOT_STICKY; }
    if ("PAUSE".equals(act)) { paused = true; stopRec(); return START_STICKY; }
    paused = false;
    active = true;
    scheduleListen(200);
    return START_STICKY;
  }

  void scheduleListen(long delayMs) {
    h.removeCallbacksAndMessages(null);
    h.postDelayed(new Runnable() { public void run() { startRec(); } }, delayMs);
  }

  void stopRec() {
    h.removeCallbacksAndMessages(null);
    if (sr != null) { try { sr.destroy(); } catch (Exception ignored) {} sr = null; }
  }

  void startRec() {
    if (!active || paused) return;
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) { stopSelf(); return; }
    if (!SpeechRecognizer.isRecognitionAvailable(this)) { scheduleListen(5000); return; }
    stopRec();
    sr = SpeechRecognizer.createSpeechRecognizer(this);
    sr.setRecognitionListener(new RecognitionListener() {
      public void onResults(Bundle b) {
        if (!checkWake(b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION))) scheduleListen(350);
      }
      public void onPartialResults(Bundle b) {
        checkWake(b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
      }
      public void onError(int e) { scheduleListen(e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 1200 : 600); }
      public void onReadyForSpeech(Bundle b) {}
      public void onBeginningOfSpeech() {}
      public void onRmsChanged(float r) {}
      public void onBufferReceived(byte[] x) {}
      public void onEndOfSpeech() {}
      public void onEvent(int a, Bundle x) {}
    });
    try {
      sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true));
    } catch (Exception e) { scheduleListen(1500); }
  }

  boolean checkWake(ArrayList<String> list) {
    if (!active || paused || list == null) return false;
    for (String raw : list) {
      String low = raw.toLowerCase(Locale.ROOT).trim();
      int idx = low.indexOf("hey nova");
      int len = 8;
      if (idx < 0) { idx = low.indexOf("ok nova"); len = 7; }
      if (idx >= 0) {
        paused = true;
        stopRec();
        String cmd = raw.substring(idx + len).replaceFirst("^[,\\s]+", "").trim();
        Intent i = new Intent(this, Main.class)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
          .putExtra("from_wake", true)
          .putExtra("wake_cmd", cmd);
        startActivity(i);
        return true;
      }
    }
    return false;
  }

  public void onDestroy() { active = false; stopRec(); super.onDestroy(); }
  public IBinder onBind(Intent i) { return null; }
}
