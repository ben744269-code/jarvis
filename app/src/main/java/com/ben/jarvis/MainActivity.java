package com.ben.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Screen, microphone and voice. What the commands do lives in Commands. */
public class MainActivity extends Activity {
    static final int ASK_MIC = 1, ASK_CONTACTS = 2, PICK_FOLDER = 3;
    private static final Pattern WAKE = Pattern.compile(
            "\\b(?:(?:hey|hi|ok|okay) )?(?:jarvis|jarvas|jervis|travis)\\b[,.!?]*", Pattern.CASE_INSENSITIVE);

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable startListening = this::listen;
    private WebView hud;
    private SpeechRecognizer recognizer;
    private TextToSpeech voice;
    private Commands commands;
    private boolean voiceReady, pageReady, micOn = true, visible, listening, speaking;
    private long awakeUntil;
    private String greeting = "Good day, sir. Jarvis is ready.";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        commands = new Commands(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF141416);
        hud = new WebView(this);
        hud.getSettings().setJavaScriptEnabled(true);
        hud.addJavascriptInterface(new Bridge(), "Android");
        hud.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                update();
                greet();
            }
        });
        root.addView(hud);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
        hud.loadUrl("file:///android_asset/hud.html");

        voice = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            voice.setLanguage(Locale.UK);
            voice.setPitch(0.8f);
            voice.setSpeechRate(0.97f);
            voice.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { }
                @Override public void onDone(String id) { main.post(MainActivity.this::finishedSpeaking); }
                @Override public void onError(String id) { main.post(MainActivity.this::finishedSpeaking); }
            });
            voiceReady = true;
            main.post(this::greet);
        });

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC);
        }
    }

    private void greet() {
        if (greeting == null || !voiceReady || !pageReady) return;
        String text = greeting;
        greeting = null;
        say(text);
    }

    /** Shows and speaks a reply. The mic pauses so Jarvis does not hear itself. */
    void say(String text) {
        js("reply(" + JSONObject.quote(text) + ")");
        if (!voiceReady) return;
        speaking = true;
        stopRecognizer();
        update();
        voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply");
    }

    private void finishedSpeaking() {
        speaking = false;
        awakeUntil = System.currentTimeMillis() + 15000;
        update();
        schedule(250);
    }

    private void schedule(long delay) {
        main.removeCallbacks(startListening);
        main.postDelayed(startListening, delay);
    }

    private void listen() {
        if (!micOn || !visible || speaking || listening) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("reply('This phone has no speech recognition service. Install or enable the Google app.')");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new Ears());
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        listening = true;
        recognizer.startListening(intent);
        update();
    }

    private void stopRecognizer() {
        main.removeCallbacks(startListening);
        listening = false;
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
    }

    private void heard(String text) {
        js("heard(" + JSONObject.quote(text) + ")");
        Matcher wake = WAKE.matcher(text);
        boolean woke = wake.find();
        if (!woke && System.currentTimeMillis() > awakeUntil) return;
        String command = woke ? text.substring(wake.end()).trim() : text.trim();
        if (command.isEmpty()) {
            say("Sir?");
            return;
        }
        awakeUntil = 0;
        String answer = commands.run(command);
        if (answer != null) say(answer);
    }

    private void update() {
        String state = speaking ? "SPEAKING" : listening ? "LISTENING" : "STANDBY";
        js("setState('" + state + "'," + micOn + ")");
    }

    private void js(String code) {
        if (pageReady) hud.evaluateJavascript(code, null);
    }

    void chooseFolder() {
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER);
    }

    void askContacts() {
        requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, ASK_CONTACTS);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_FOLDER || result != RESULT_OK || data == null) return;
        String answer = commands.folderChosen(data.getData());
        // the voice may be asked to speak before onResume, which is fine
        say(answer);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (request == ASK_CONTACTS) say(commands.contactsAnswered(granted));
        else if (request == ASK_MIC) {
            if (granted) schedule(300);
            else say("I need the microphone to hear you, sir.");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        schedule(500);
    }

    @Override
    protected void onPause() {
        visible = false;
        stopRecognizer();
        update();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopRecognizer();
        if (voice != null) voice.shutdown();
        hud.destroy();
        super.onDestroy();
    }

    /** Buttons on the screen. These arrive on a background thread. */
    private class Bridge {
        @JavascriptInterface
        public void toggleMic() {
            main.post(() -> {
                micOn = !micOn;
                if (micOn) schedule(0);
                else stopRecognizer();
                update();
            });
        }

        @JavascriptInterface
        public void stopTalking() {
            main.post(() -> {
                if (speaking) {
                    voice.stop();
                    finishedSpeaking();
                }
            });
        }

        @JavascriptInterface
        public void chooseFolder() {
            main.post(MainActivity.this::chooseFolder);
        }
    }

    private class Ears implements RecognitionListener {
        @Override
        public void onResults(Bundle results) {
            listening = false;
            ArrayList<String> words = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (words != null && !words.isEmpty()) heard(words.get(0));
            update();
            schedule(200);
        }

        @Override
        public void onError(int error) {
            listening = false;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                micOn = false;
                js("reply('Microphone permission is off. Allow it in Settings, Apps, Jarvis.')");
            } else if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                stopRecognizer();
                schedule(2000);
                update();
                return;
            }
            update();
            schedule(300);
        }

        @Override public void onReadyForSpeech(Bundle params) { }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float level) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() { }
        @Override public void onPartialResults(Bundle partial) { }
        @Override public void onEvent(int type, Bundle params) { }
    }
}
