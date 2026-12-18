package ch.homebrew.eolas;

import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;
import java.util.Locale;

/** Listens continuously for a short spoken command ("Foto", "Photo", "Klick" …) and fires the shutter. */
class Voice implements RecognitionListener {
    static final String[] WORDS = { "foto", "photo", "fotos", "photos", "klick", "click", "clic", "bild", "scan",
        "scannen", "aufnahme", "shoot", "snap", "cheese", "weiter", "next", "los", "go" };

    final Context c;
    final Runnable onCommand;
    final Handler h = new Handler(Looper.getMainLooper());
    SpeechRecognizer sr;
    boolean running, fired;
    long lastFire;
    int mutedMusic = -1;

    Voice(Context c, Runnable onCommand) { this.c = c; this.onCommand = onCommand; }

    static boolean available(Context c) { return SpeechRecognizer.isRecognitionAvailable(c); }

    void start() {
        if (running) return;
        running = true;
        mute(true);
        listen();
    }

    void stop() {
        running = false;
        h.removeCallbacksAndMessages(null);
        if (sr != null) { try { sr.cancel(); sr.destroy(); } catch (Exception e) { } sr = null; }
        mute(false);
    }

    /** The recognizer beeps at every restart; muting the media stream keeps the scanning quiet. */
    void mute(boolean on) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (on) {
                if (!am.isStreamMute(AudioManager.STREAM_MUSIC)) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0); mutedMusic = 1; }
            } else if (mutedMusic == 1) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                mutedMusic = -1;
            }
        } catch (Exception e) { }
    }

    void listen() {
        if (!running) return;
        try {
            if (sr == null) { sr = SpeechRecognizer.createSpeechRecognizer(c); sr.setRecognitionListener(this); }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
            i.putExtra("android.speech.extra.PREFER_OFFLINE", true);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.getPackageName());
            fired = false;
            sr.startListening(i);
        } catch (Exception e) { restart(1000); }
    }

    void restart(long ms) {
        if (!running) return;
        h.removeCallbacksAndMessages(null);
        h.postDelayed(new Runnable() { public void run() { listen(); } }, ms);
    }

    void check(Bundle b) {
        if (fired || b == null) return;
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r == null) return;
        for (String s : r) {
            for (String w : s.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
                for (String k : WORDS) {
                    if (w.equals(k)) {
                        fired = true;
                        long now = System.currentTimeMillis();
                        if (now - lastFire > 1200) { lastFire = now; onCommand.run(); }
                        try { sr.cancel(); } catch (Exception e) { }
                        restart(400);
                        return;
                    }
                }
            }
        }
    }

    public void onPartialResults(Bundle b) { check(b); }
    public void onResults(Bundle b) { check(b); if (!fired) restart(100); }
    public void onError(int err) {
        if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { running = false; mute(false); return; }
        if (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY || err == SpeechRecognizer.ERROR_CLIENT) {
            if (sr != null) { try { sr.destroy(); } catch (Exception e) { } sr = null; }
            restart(800);
        } else restart(150);
    }
    public void onReadyForSpeech(Bundle b) { }
    public void onBeginningOfSpeech() { }
    public void onRmsChanged(float v) { }
    public void onBufferReceived(byte[] b) { }
    public void onEndOfSpeech() { }
    public void onEvent(int t, Bundle b) { }
}
