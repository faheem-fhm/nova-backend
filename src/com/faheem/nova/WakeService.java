package com.faheem.nova;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import java.util.*;

public class WakeService extends Service {
  SpeechRecognizer sr;
  TextToSpeech tts;
  AudioManager am;
  Agent agent;
  Handler h;
  boolean active = false, paused = false, waitingCmd = false;

  public void onCreate() {
    super.onCreate();
    h = new Handler(Looper.getMainLooper());
    am = (AudioManager) getSystemService(AUDIO_SERVICE);
    tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() { public void onInit(int s) {} });
    agent = new Agent(this, new Agent.Callback() {
      public void onStatus(String text) {}
      public void onReply(final String text) {
        h.post(new Runnable() { public void run() {
          unmuteBeeps();
          if (tts != null) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_bg");
          resumeWakeAfterSpeak();
        }});
      }
      public void onNeedPermission(String perm, final Runnable after) {
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) after.run();
        else onReply("Please open Nova and tap Permissions to allow that.");
      }
    });

    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    if (nm != null && nm.getNotificationChannel("nova_wake") == null) {
      NotificationChannel ch = new NotificationChannel("nova_wake", "Nova Hey-Nova Listener", NotificationManager.IMPORTANCE_LOW);
      nm.createNotificationChannel(ch);
    }
    Intent open = new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
    Notification n = new Notification.Builder(this, "nova_wake")
      .setContentTitle("Nova is listening quietly for \"Hey Nova\"")
      .setContentText("Tap to open Nova")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now)
      .setContentIntent(pi)
      .setOngoing(true)
      .build();
    startForeground(1, n);
  }

  public int onStartCommand(Intent intent, int flags, int startId) {
    String act = intent != null ? intent.getAction() : null;
    if ("STOP".equals(act)) { active = false; stopRec(); unmuteBeeps(); stopSelf(); return START_NOT_STICKY; }
    if ("PAUSE".equals(act)) { paused = true; stopRec(); unmuteBeeps(); return START_STICKY; }
    paused = false;
    active = true;
    waitingCmd = false;
    scheduleListen(250);
    return START_STICKY;
  }

  void muteBeepsBriefly(long ms) {
    if (am == null || waitingCmd || am.isMusicActive()) return;
    try {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0);
    } catch (Exception ignored) {}
    h.postDelayed(new Runnable() { public void run() { unmuteBeeps(); } }, ms);
  }

  void unmuteBeeps() {
    if (am == null) return;
    try {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0);
    } catch (Exception ignored) {}
  }

  void resumeWakeAfterSpeak() {
    h.postDelayed(new Runnable() {
      public void run() {
        if (!active) return;
        if (tts != null && tts.isSpeaking()) { h.postDelayed(this, 500); return; }
        waitingCmd = false;
        paused = false;
        scheduleListen(300);
      }
    }, 1200);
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
    muteBeepsBriefly(1400);
    sr = SpeechRecognizer.createSpeechRecognizer(this);
    sr.setRecognitionListener(new RecognitionListener() {
      public void onResults(Bundle b) {
        muteBeepsBriefly(900);
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (waitingCmd) {
          waitingCmd = false;
          if (list != null && !list.isEmpty()) { executeDirect(list.get(0)); return; }
          paused = false;
          scheduleListen(1200);
          return;
        }
        if (!checkWake(list)) scheduleListen(1500);
      }
      public void onPartialResults(Bundle b) {}
      public void onError(int e) {
        muteBeepsBriefly(900);
        if (waitingCmd) { waitingCmd = false; paused = false; }
        scheduleListen(e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 2000 : 1500);
      }
      public void onReadyForSpeech(Bundle b) {}
      public void onBeginningOfSpeech() {}
      public void onRmsChanged(float r) {}
      public void onBufferReceived(byte[] x) {}
      public void onEndOfSpeech() { muteBeepsBriefly(900); }
      public void onEvent(int a, Bundle x) {}
    });
    h.postDelayed(new Runnable() { public void run() {
      if (!active || paused || sr == null) return;
      try {
        sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
          .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
          .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L));
      } catch (Exception e) { scheduleListen(1500); }
    }}, 80);
  }

  boolean checkWake(ArrayList<String> list) {
    if (!active || paused || list == null) return false;
    for (String raw : list) {
      String low = raw.toLowerCase(Locale.ROOT).trim();
      int idx = low.indexOf("hey nova");
      int len = 8;
      if (idx < 0) { idx = low.indexOf("ok nova"); len = 7; }
      if (idx >= 0) {
        stopRec();
        unmuteBeeps();
        String cmd = raw.substring(idx + len).replaceFirst("^[,\\s]+", "").trim();
        if (cmd.length() > 0) {
          executeDirect(cmd);
        } else {
          waitingCmd = true;
          if (tts != null) tts.speak("Yes?", TextToSpeech.QUEUE_FLUSH, null, "nova_yes");
          h.postDelayed(new Runnable() { public void run() { startRec(); } }, 950);
        }
        return true;
      }
    }
    return false;
  }

  void executeDirect(String cmd) {
    paused = true;
    stopRec();
    agent.handle(cmd);
  }

  public void onDestroy() {
    active = false;
    stopRec();
    unmuteBeeps();
    if (tts != null) tts.shutdown();
    super.onDestroy();
  }
  public IBinder onBind(Intent i) { return null; }
}
