package com.ben.jarvis;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Scanner;

/** Hosts the interface and gives it the phone's mic, voice, files and apps. */
public class MainActivity extends Activity {
    static final int ASK_MIC = 1, ASK_CONTACTS = 2, ASK_CAMERA = 3, PICK_FOLDER = 4, PICK_FILE = 5;
    private static final String HOME = "https://app.jarvis.invalid/";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable startListening = this::listen;
    private WebView web;
    private SpeechRecognizer recognizer;
    private TextToSpeech voice;
    private Commands commands;
    private ValueCallback<Uri[]> fileAnswer;
    private PermissionRequest cameraRequest;
    private boolean voiceReady, micOn, visible, listening;
    private volatile boolean speaking;
    private String language = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        commands = new Commands(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF141416);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new Chrome());
        root.addView(web);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);

        voice = new TextToSpeech(this, status -> {
            if (status != TextToSpeech.SUCCESS) return;
            voice.setOnUtteranceProgressListener(new Progress());
            voiceReady = true;
            js("window.__voices&&__voices()");
        });
        web.loadDataWithBaseURL(HOME, asset("index.html"), "text/html", "UTF-8", null);
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            return all.next();
        } catch (Exception e) {
            return "Jarvis could not load its screen.";
        }
    }

    private void js(String code) {
        main.post(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    private static String quote(String text) {
        return JSONObject.quote(text);
    }

    // ---------- listening ----------

    private void schedule(long delay) {
        main.removeCallbacks(startListening);
        main.postDelayed(startListening, delay);
    }

    /** The mic rests while Jarvis speaks so it does not answer itself. Tap the ring to interrupt. */
    private void listen() {
        if (!micOn || !visible || speaking || listening) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            micOn = false;
            js("__mic(false,'no speech service; enable the Google app')");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(new Ears());
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        if (!language.isEmpty()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
        listening = true;
        recognizer.startListening(intent);
    }

    private void stopRecognizer() {
        main.removeCallbacks(startListening);
        listening = false;
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
    }

    private class Ears implements RecognitionListener {
        private String first(Bundle results) {
            ArrayList<String> words = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            return words == null || words.isEmpty() ? "" : words.get(0);
        }

        @Override
        public void onResults(Bundle results) {
            listening = false;
            String text = first(results);
            if (!text.isEmpty()) js("__final(" + quote(text) + ")");
            schedule(250);
        }

        @Override
        public void onPartialResults(Bundle partial) {
            String text = first(partial);
            if (!text.isEmpty()) js("__partial(" + quote(text) + ")");
        }

        @Override
        public void onError(int error) {
            listening = false;
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                micOn = false;
                js("__mic(false,'not_granted')");
            } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                schedule(300);
            } else {
                stopRecognizer();
                schedule(2000);
            }
        }

        @Override public void onReadyForSpeech(Bundle params) { }
        @Override public void onBeginningOfSpeech() { }
        @Override public void onRmsChanged(float level) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override public void onEndOfSpeech() { }
        @Override public void onEvent(int type, Bundle params) { }
    }

    // ---------- speaking ----------

    private class Progress extends UtteranceProgressListener {
        @Override
        public void onStart(String id) {
            js("__tts(" + quote(id) + ",'start')");
        }

        @Override
        public void onDone(String id) {
            finished(id, "end");
        }

        @Override
        public void onError(String id) {
            finished(id, "error");
        }

        private void finished(String id, String how) {
            main.post(() -> {
                speaking = false;
                js("__tts(" + quote(id) + ",'" + how + "')");
                schedule(600);
            });
        }
    }

    // ---------- screens that answer back ----------

    void chooseFolder() {
        main.post(() -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER));
    }

    void askContacts() {
        main.post(() -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, ASK_CONTACTS));
    }

    private void say(String text) {
        js("__say(" + quote(text) + ")");
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FILE && fileAnswer != null) {
            fileAnswer.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileAnswer = null;
        } else if (request == PICK_FOLDER && result == RESULT_OK && data != null) {
            say(commands.folderChosen(data.getData()));
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (request == ASK_CONTACTS) {
            say(commands.contactsAnswered(granted));
        } else if (request == ASK_MIC) {
            micOn = granted;
            js(granted ? "__mic(true)" : "__mic(false,'not_granted')");
            schedule(300);
        } else if (request == ASK_CAMERA && cameraRequest != null) {
            if (granted) cameraRequest.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            else cameraRequest.deny();
            cameraRequest = null;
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
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopRecognizer();
        if (voice != null) voice.shutdown();
        web.destroy();
        web = null;
        super.onDestroy();
    }

    /** Links leave the app, so no outside page can ever reach the bridge. */
    private class Pages extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            try {
                String scheme = String.valueOf(url.getScheme());
                if (scheme.equals("https") || scheme.equals("tel") || scheme.equals("sms")) {
                    startActivity(new Intent(Intent.ACTION_VIEW, url));
                }
            } catch (Exception ignored) {
                js("__say('Nothing on this phone can open that, sir.')");
            }
            return true;
        }
    }

    private class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> answer, FileChooserParams params) {
            if (fileAnswer != null) fileAnswer.onReceiveValue(null);
            fileAnswer = answer;
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(pick, PICK_FILE);
            return true;
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            boolean onlyCamera = request.getResources().length == 1
                    && PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(request.getResources()[0]);
            if (!onlyCamera) {
                request.deny();
            } else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                request.grant(request.getResources());
            } else {
                cameraRequest = request;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, ASK_CAMERA);
            }
        }
    }

    /** Called by the interface. These arrive on a background thread. */
    private class Bridge {
        @JavascriptInterface
        public void micStart(String wanted) {
            main.post(() -> {
                language = wanted;
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC);
                    return;
                }
                micOn = true;
                js("__mic(true)");
                schedule(0);
            });
        }

        @JavascriptInterface
        public void micStop() {
            main.post(() -> {
                micOn = false;
                stopRecognizer();
                js("__mic(false,'stopped')");
            });
        }

        @JavascriptInterface
        public void speak(String id, String text, String name, float rate, float pitch) {
            main.post(() -> {
                if (!voiceReady) {
                    js("__tts(" + quote(id) + ",'error')");
                    return;
                }
                speaking = true;
                stopRecognizer();
                voice.setLanguage(java.util.Locale.UK);
                try {
                    for (Voice v : voice.getVoices()) if (v.getName().equals(name)) voice.setVoice(v);
                } catch (Exception ignored) {
                    // some speech engines cannot list voices; the default is used
                }
                voice.setSpeechRate(rate);
                voice.setPitch(pitch);
                voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, id);
            });
        }

        @JavascriptInterface
        public void stopSpeech() {
            main.post(() -> {
                if (voice != null) voice.stop();
                if (speaking) {
                    speaking = false;
                    schedule(400);
                }
            });
        }

        @JavascriptInterface
        public String voices() {
            JSONArray list = new JSONArray();
            try {
                for (Voice v : voice.getVoices()) {
                    String code = v.getLocale().toLanguageTag();
                    if (!v.isNetworkConnectionRequired() && code.matches("(en|fil|tl)(-.*)?")) {
                        list.put(new JSONObject().put("name", v.getName()).put("lang", code));
                    }
                }
            } catch (Exception ignored) {
                // an empty list means the default voice
            }
            return list.toString();
        }

        @JavascriptInterface
        public String run(String command) {
            return commands.run(command);
        }

        @JavascriptInterface
        public String saveFile(String name, String content) {
            return commands.save(name, content);
        }

        @JavascriptInterface
        public void chooseFolder() {
            MainActivity.this.chooseFolder();
        }

        @JavascriptInterface
        public boolean hasKey() {
            return commands.hasKey();
        }

        @JavascriptInterface
        public void setKey(String key) {
            commands.setKey(key);
        }

        @JavascriptInterface
        public void ask(String id, String prompt) {
            new Thread(() -> {
                try {
                    String answer = Brain.ask(commands.key(), prompt);
                    js("__ai(" + quote(id) + ",true," + quote(answer) + ")");
                } catch (Brain.Problem problem) {
                    js("__ai(" + quote(id) + ",false," + quote(problem.getMessage()) + ")");
                }
            }).start();
        }
    }
}
