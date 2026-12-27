package com.faheem.nova;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.speech.*;
import android.speech.tts.TextToSpeech;
import java.util.*;

public class WakeService extends Service {
  SpeechRecognizer sr;
  TextToSpeech tts;
  AudioManager am;
  Agent agent;
  Handler h, muteH;
  Thread vadThread;
  Runnable pendingCallConfirm;
  PowerManager.WakeLock wakeLock;
  volatile boolean active = false, paused = false, waitingCmd = false, vadRunning = false;

  final Runnable unmuteTask = new Runnable() {
    public void run() { unmuteBeeps(); }
  };

  public void onCreate() {
    super.onCreate();
    h = new Handler(Looper.getMainLooper());
    muteH = new Handler(Looper.getMainLooper());
    am = (AudioManager) getSystemService(AUDIO_SERVICE);
    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
    if (pm != null) {
      wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Nova:WakeService");
      wakeLock.setReferenceCounted(false);
    }
    tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() { public void onInit(int s) {} });
    agent = new Agent(this, new Agent.Callback() {
      public void onStatus(String text) {}
      public void onReply(final String text) {
        h.post(new Runnable() { public void run() {
          unmuteBeeps();
          if (tts != null) {
            tts.setLanguage(text.matches(".*[\\u0B80-\\u0BFF].*") ? new Locale("ta", "IN") : new Locale("en", "IN"));
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nova_bg");
          }
          resumeVadAfterSpeak();
        }});
      }
      public void onNeedPermission(String perm, final Runnable after) {
        if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) after.run();
        else onReply("Please open Nova and tap Permissions to allow that.");
      }
      public void onConfirmCall(final String name, final String number, final Runnable proceed) {
        h.post(new Runnable() { public void run() {
          unmuteBeeps();
          pendingCallConfirm = proceed;
          waitingCmd = true;
          paused = false;
          String q = "Should I call " + name + "? Say yes to call.";
          if (tts != null) {
            tts.setLanguage(new Locale("en", "IN"));
            tts.speak(q, TextToSpeech.QUEUE_FLUSH, null, "nova_confirm");
          }
          h.postDelayed(new Runnable() { public void run() { startRec(); } }, 2100);
        }});
      }
    });

    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    if (nm != null && nm.getNotificationChannel("nova_wake") == null) {
      NotificationChannel ch = new NotificationChannel("nova_wake", "Nova Hey-Nova Listener", NotificationManager.IMPORTANCE_LOW);
      nm.createNotificationChannel(ch);
    }
    Intent open = new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
    Intent stopIntent = new Intent(this, WakeService.class).setAction("STOP");
    PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE);
    Notification n = new Notification.Builder(this, "nova_wake")
      .setContentTitle("Nova is on silent standby for \"Hey Nova\"")
      .setContentText("Tap to open or Turn Off")
      .setSmallIcon(android.R.drawable.ic_btn_speak_now)
      .setContentIntent(pi)
      .addAction(new Notification.Action.Builder(null, "Turn Off", stopPi).build())
      .setOngoing(true)
      .build();
    startForeground(1, n);
  }

  public int onStartCommand(Intent intent, int flags, int startId) {
    String act = intent != null ? intent.getAction() : null;
    if ("STOP".equals(act)) { active = false; releaseWakeLock(); stopVad(); stopRec(); unmuteBeeps(); stopSelf(); return START_NOT_STICKY; }
    if ("PAUSE".equals(act)) { paused = true; stopVad(); stopRec(); unmuteBeeps(); return START_STICKY; }
    paused = false;
    active = true;
    waitingCmd = false;
    acquireWakeLock();
    startVad();
    return START_STICKY;
  }

  void acquireWakeLock() {
    try { if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire(); } catch (Exception ignored) {}
  }

  void releaseWakeLock() {
    try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
  }

  public void onTaskRemoved(Intent rootIntent) {
    if (active && getSharedPreferences("nova", 0).getBoolean("bg_wake", false)) {
      Intent restart = new Intent(getApplicationContext(), WakeService.class);
      startForegroundService(restart);
    }
    super.onTaskRemoved(rootIntent);
  }

  void muteBeepsBriefly(long ms) {
    if (am == null || waitingCmd || am.isMusicActive()) return;
    muteH.removeCallbacks(unmuteTask);
    try {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0);
    } catch (Exception ignored) {}
    muteH.postDelayed(unmuteTask, ms);
  }

  void unmuteBeeps() {
    if (am == null) return;
    muteH.removeCallbacks(unmuteTask);
    try {
      am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0);
      am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0);
    } catch (Exception ignored) {}
  }

  void resumeVadAfterSpeak() {
    h.postDelayed(new Runnable() {
      public void run() {
        if (!active) return;
        if (tts != null && tts.isSpeaking()) { h.postDelayed(this, 500); return; }
        waitingCmd = false;
        paused = false;
        startVad();
      }
    }, 1000);
  }

  void startVad() {
    if (!active || paused || vadRunning) return;
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) { stopSelf(); return; }
    vadRunning = true;
    vadThread = new Thread(new Runnable() {
      public void run() {
        int rate = 16000;
        int minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf, rate / 2);
        AudioRecord rec = null;
        try {
          rec = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
          if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            vadRunning = false;
            h.postDelayed(new Runnable() { public void run() { startVad(); } }, 2000);
            return;
          }
          short[] buf = new short[640];
          rec.startRecording();
          double noise = 220;
          int hits = 0;
          while (vadRunning && active && !paused) {
            if (am != null && (am.isMusicActive() || am.getMode() != AudioManager.MODE_NORMAL)) {
              hits = 0;
              try { Thread.sleep(400); } catch (InterruptedException ignored) {}
              continue;
            }
            int n = rec.read(buf, 0, buf.length);
            if (n > 0) {
              long sum = 0;
              for (int i = 0; i < n; i++) sum += (long) buf[i] * buf[i];
              double rms = Math.sqrt((double) sum / n);
              double thresh = Math.max(700.0, noise * 2.8);
              if (rms > thresh) {
                hits++;
                if (hits == 1) {
                  h.post(new Runnable() { public void run() { muteBeepsBriefly(8000); } });
                }
                if (hits >= 2) {
                  vadRunning = false;
                  try { rec.stop(); } catch (Exception ignored) {}
                  try { rec.release(); } catch (Exception ignored) {}
                  rec = null;
                  h.post(new Runnable() { public void run() { startRec(); } });
                  return;
                }
              } else {
                hits = 0;
                noise = noise * 0.92 + rms * 0.08;
              }
            }
          }
        } catch (Exception ignored) {
        } finally {
          vadRunning = false;
          if (rec != null) {
            try { rec.stop(); } catch (Exception ignored) {}
            try { rec.release(); } catch (Exception ignored) {}
          }
        }
      }
    });
    vadThread.start();
  }

  void stopVad() {
    vadRunning = false;
    if (vadThread != null) { vadThread.interrupt(); vadThread = null; }
  }

  void stopRec() {
    h.removeCallbacksAndMessages(null);
    if (sr != null) { try { sr.destroy(); } catch (Exception ignored) {} sr = null; }
  }

  void startRec() {
    if (!active || paused) return;
    if (!waitingCmd && am != null && (am.isMusicActive() || am.getMode() != AudioManager.MODE_NORMAL)) {
      unmuteBeeps();
      h.postDelayed(new Runnable() { public void run() { startVad(); } }, 500);
      return;
    }
    if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) { stopSelf(); return; }
    if (!SpeechRecognizer.isRecognitionAvailable(this)) { return; }
    stopVad();
    stopRec();
    muteBeepsBriefly(8000);
    sr = SpeechRecognizer.createSpeechRecognizer(this);
    sr.setRecognitionListener(new RecognitionListener() {
      public void onResults(Bundle b) {
        muteBeepsBriefly(800);
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (pendingCallConfirm != null) {
          Runnable act = pendingCallConfirm;
          pendingCallConfirm = null;
          waitingCmd = false;
          String ans = (list != null && !list.isEmpty()) ? list.get(0).toLowerCase(Locale.ROOT) : "";
          if (ans.matches(".*\\b(yes|yeah|yep|ok|okay|sure|call|pannu|aam|ha)\\b.*")) {
            act.run();
          } else {
            paused = false;
            if (tts != null) tts.speak("Call cancelled.", TextToSpeech.QUEUE_FLUSH, null, "nova_cancel");
            resumeVadAfterSpeak();
          }
          return;
        }
        if (waitingCmd) {
          waitingCmd = false;
          if (list != null && !list.isEmpty()) { executeDirect(list.get(0)); return; }
          paused = false;
          h.postDelayed(new Runnable() { public void run() { startVad(); } }, 900);
          return;
        }
        if (!checkWake(list)) {
          h.postDelayed(new Runnable() { public void run() { startVad(); } }, 900);
        }
      }
      public void onPartialResults(Bundle b) {}
      public void onError(int e) {
        muteBeepsBriefly(800);
        pendingCallConfirm = null;
        if (waitingCmd) { waitingCmd = false; paused = false; }
        h.postDelayed(new Runnable() { public void run() { startVad(); } }, 1000);
      }
      public void onReadyForSpeech(Bundle b) {}
      public void onBeginningOfSpeech() {}
      public void onRmsChanged(float r) {}
      public void onBufferReceived(byte[] x) {}
      public void onEndOfSpeech() {}
      public void onEvent(int a, Bundle x) {}
    });
    h.postDelayed(new Runnable() { public void run() {
      if (!active || paused || sr == null) return;
      try {
        sr.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
          .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
          .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
          .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
          .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L));
      } catch (Exception e) { h.postDelayed(new Runnable() { public void run() { startVad(); } }, 1000); }
    }}, 60);
  }

  boolean checkWake(ArrayList<String> list) {
    if (!active || paused || list == null) return false;
    for (String raw : list) {
      String low = raw.toLowerCase(Locale.ROOT).trim();
      String[] wakes = {"hey nova", "ok nova", "hi nova", "a nova", "nova", "noah", "nava", "nowa"};
      int idx = -1, len = 0;
      for (String w : wakes) {
        int pos = low.indexOf(w);
        if (pos >= 0 && (pos == 0 || !Character.isLetterOrDigit(low.charAt(pos - 1)))) {
          idx = pos; len = w.length(); break;
        }
      }
      if (idx >= 0) {
        stopRec();
        unmuteBeeps();
        String cmd = raw.substring(idx + len).replaceFirst("^[,\\s]+", "").trim();
        if (cmd.length() > 0) {
          executeDirect(cmd);
        } else {
          waitingCmd = true;
          if (tts != null) tts.speak("Yes?", TextToSpeech.QUEUE_FLUSH, null, "nova_yes");
          h.postDelayed(new Runnable() { public void run() { startRec(); } }, 900);
        }
        return true;
      }
    }
    return false;
  }

  void executeDirect(String cmd) {
    paused = true;
    stopVad();
    stopRec();
    agent.handle(cmd);
  }

  public void onDestroy() {
    active = false;
    releaseWakeLock();
    stopVad();
    stopRec();
    unmuteBeeps();
    if (tts != null) tts.shutdown();
    super.onDestroy();
  }
  public IBinder onBind(Intent i) { return null; }
}
