package com.ben.jarvis;

import android.Manifest;
import android.app.Activity;
import android.app.KeyguardManager;
import android.view.View;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.content.pm.ResolveInfo;
import android.speech.RecognitionService;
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
import android.util.Log;
import android.webkit.ConsoleMessage;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceResponse;
import android.os.Build;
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Scanner;

/** Hosts the interface and gives it the phone's mic, voice, files and apps. */
public class MainActivity extends Activity {
    static final int ASK_MIC = 1, ASK_CONTACTS = 2, ASK_CAMERA = 3, PICK_FOLDER = 4, PICK_FILE = 5, UNLOCK = 6;
    private static final String HOME = "https://app.jarvis.invalid/";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable startListening = this::listen;
    private WebView web;
    private SpeechRecognizer recognizer;
    private TextToSpeech voice;
    private Commands commands;
    private ValueCallback<Uri[]> fileAnswer;
    private PermissionRequest cameraRequest;
    private boolean voiceReady, micOn, visible, listening, screenReady, backupShown;
    private int failures;
    private Runnable waitingSpeech;
    private final Runnable useBackup = () -> {
        if (!screenReady) showBackup();
    };
    private volatile boolean speaking;
    private String language = "";
    private String voiceName, lastPartial = "", utterance = "";
    private int stumbles;
    private boolean unlocked, asking, turningOff;
    private long leftAt;
    /**
     * Android beeps each time a listening session starts. From Android 13 one session can stay open
     * through pauses, handing over each sentence as it comes. "longSession" is whether this one was
     * asked to; "plain" gives up on that if the voice service objects.
     */
    private boolean longSession, plain;
    /** The sentence being heard was already acted on; do not act on it twice. */
    private boolean skip;
    /** The words are already known; do not sit waiting for the service to confirm them. */
    private final Runnable dontWait = () -> {
        if (lastPartial.isEmpty()) return;
        String text = lastPartial;
        lastPartial = "";
        if (longSession) skip = true; // leave the session open
        else stopRecognizer();
        js("__final(" + JSONObject.quote(text) + ")");
        if (!longSession) schedule(50);
    };
    /** If the voice engine never says it finished, open the mic again anyway. */
    private final Runnable speechOver = () -> {
        speaking = false;
        js("__tts(" + JSONObject.quote(utterance) + ",'end')");
        schedule(100);
    };
    private boolean otherSound;
    private final Runnable checkOtherSound = () -> {
        otherSound = ((AudioManager) getSystemService(AUDIO_SERVICE)).isMusicActive();
        hushBeeps(!otherSound);
    };
    private String service = "phone default";
    private boolean sound;
    /** Some voice services stop answering without any error; start them again. */
    private final Runnable noAnswer = () -> {
        stopRecognizer();
        report("the voice service (" + service + ") is not answering");
        schedule(500);
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        commands = new Commands(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF141416);
        // lets the build server inspect the app in its test emulator; never on a real phone
        if ("ranchu".equals(Build.HARDWARE)) WebView.setWebContentsDebuggingEnabled(true);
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

        startVoice("com.google.android.tts");
        web.loadUrl(HOME + "index.html");
        main.postDelayed(useBackup, 12000);
    }

    /** Google's speaking voice where the phone has it, otherwise the phone's own. */
    private void startVoice(String engine) {
        voice = new TextToSpeech(this, status -> main.post(() -> {
            if (status != TextToSpeech.SUCCESS) {
                if (engine != null) {
                    voice.shutdown();
                    startVoice(null);
                }
                return;
            }
            voice.setOnUtteranceProgressListener(new Progress());
            voiceName = null;
            voiceReady = true;
            if (waitingSpeech != null) waitingSpeech.run();
            waitingSpeech = null;
            js("window.__voices&&__voices()");
        }), engine);
    }

    /** A small screen with no extras, for when the main one cannot start. */
    private void showBackup() {
        main.post(() -> {
            if (web == null) return;
            backupShown = true;
            web.loadUrl(HOME + "backup.html");
        });
    }

    @Override
    public void onBackPressed() {
        if (backupShown || !screenReady) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("window.__back&&__back()", closed -> {
            if (!"true".equals(closed)) finish();
        });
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
        if (!micOn || !visible || speaking || listening || (commands.lockOn() && !unlocked)) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            micOn = false;
            js("__mic(false,'no speech service; enable the Google app')");
            return;
        }
        if (recognizer == null) {
            recognizer = newRecognizer();
            recognizer.setRecognitionListener(new Ears());
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        if (!language.isEmpty()) intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
        intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        if (Build.VERSION.SDK_INT >= 33) intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, commands.words());
        longSession = Build.VERSION.SDK_INT >= 33 && !plain;
        if (longSession) {
            intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,
                            RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 600000);
        }
        lastPartial = "";
        skip = false;
        hushBeeps(true);
        listening = true;
        sound = false;
        main.postDelayed(noAnswer, 8000);
        main.removeCallbacks(checkOtherSound);
        main.postDelayed(checkOtherSound, 2500); // the start beep is long over by then
        try {
            recognizer.startListening(intent);
        } catch (Exception e) {
            stopRecognizer();
            schedule(2000);
        }
    }

    /**
     * Android's voice service beeps every time it starts and stops, and Jarvis restarts it all day.
     * Keep those sounds off while listening, unless something else is playing.
     * Whether something else is playing is only judged when none of our own beeps can be sounding.
     */
    private void hushBeeps(boolean on) {
        AudioManager audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (on && otherSound) on = false;
        SharedPreferences store = getSharedPreferences("jarvis", MODE_PRIVATE);
        for (int stream : new int[]{AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM}) {
            String ours = "muted" + stream; // never unmute what the user muted themselves
            try {
                if (on && !audio.isStreamMute(stream)) {
                    store.edit().putBoolean(ours, true).commit();
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0);
                } else if (!on && store.getBoolean(ours, false)) {
                    store.edit().remove(ours).commit();
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0);
                }
            } catch (SecurityException doNotDisturb) {
                // Do Not Disturb is on; the phone is already quiet
            }
        }
    }

    private void stopRecognizer() {
        main.removeCallbacks(startListening);
        main.removeCallbacks(noAnswer);
        main.removeCallbacks(dontWait);
        main.removeCallbacks(checkOtherSound);
        listening = false;
        if (recognizer != null) {
            recognizer.destroy();
            recognizer = null;
        }
    }

    /** Google's voice service works more reliably for apps than some phone makers' own. */
    private SpeechRecognizer newRecognizer() {
        String[] google = {"com.google.android.googlequicksearchbox", "com.google.android.tts", "com.google.android.as"};
        for (String wanted : google) {
            for (ResolveInfo found : getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0)) {
                if (found.serviceInfo.packageName.equals(wanted)) {
                    service = "Google";
                    return SpeechRecognizer.createSpeechRecognizer(this, new ComponentName(wanted, found.serviceInfo.name));
                }
            }
        }
        return SpeechRecognizer.createSpeechRecognizer(this);
    }

    private void report(String note) {
        js("window.__diag&&__diag(" + quote(note) + ")");
    }

    private class Ears implements RecognitionListener {
        private ArrayList<String> guesses(Bundle results) {
            ArrayList<String> words = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            return words == null ? new ArrayList<>() : words;
        }

        private String first(Bundle results) {
            ArrayList<String> words = guesses(results);
            return words.isEmpty() ? "" : words.get(0);
        }

        private void deliver(String text, JSONArray others) {
            lastPartial = "";
            js("__final(" + quote(text) + "," + others + ")");
        }

        @Override
        public void onResults(Bundle results) {
            main.removeCallbacks(noAnswer);
            main.removeCallbacks(dontWait);
            listening = false;
            failures = 0;
            stumbles = 0;
            String text = first(results);
            if (text.isEmpty()) text = lastPartial;
            if (!skip && !text.isEmpty()) deliver(text, new JSONArray(guesses(results)));
            skip = false;
            schedule(50);
        }

        /** One sentence of a long session; the mic stays open for the next. */
        @Override
        public void onSegmentResults(Bundle results) {
            main.removeCallbacks(noAnswer);
            main.removeCallbacks(dontWait);
            main.postDelayed(noAnswer, 120000);
            failures = 0;
            stumbles = 0;
            String text = first(results);
            if (text.isEmpty()) text = lastPartial;
            lastPartial = "";
            if (!skip && !text.isEmpty()) deliver(text, new JSONArray(guesses(results)));
            skip = false;
        }

        @Override
        public void onEndOfSegmentedSession() {
            main.removeCallbacks(noAnswer);
            main.removeCallbacks(dontWait);
            listening = false;
            schedule(50);
        }

        @Override
        public void onPartialResults(Bundle partial) {
            if (skip) return;
            String text = first(partial);
            if (text.isEmpty()) return;
            lastPartial = text;
            main.removeCallbacks(noAnswer);
            main.postDelayed(noAnswer, 15000);
            js("__partial(" + quote(text) + ")");
        }

        @Override
        public void onError(int error) {
            main.removeCallbacks(noAnswer);
            listening = false;
            boolean quiet = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
            // the recogniser heard words and then gave up: use what it heard
            if (!lastPartial.isEmpty() && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                deliver(lastPartial, new JSONArray());
                stopRecognizer();
                schedule(100);
                return;
            }
            // 5, 8 and 11: the service tripped over the last session; a fresh one fixes it at once
            if ((error == 5 || error == 8 || error == 11) && ++stumbles <= 3) {
                stopRecognizer();
                schedule(300);
                return;
            }
            if (!quiet) report("voice input problem (" + service + ", code " + error + ")");
            else if (sound) report("heard sound but no words (" + service + ")");
            if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                micOn = false;
                hushBeeps(false);
                js("__mic(false,'not_granted')");
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    report("allow the microphone for the Google app in phone Settings, then tap the ring");
                }
            } else if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                schedule(100);
            } else {
                // 12 and 13: the chosen language is not supported or not downloaded
                if (error == 12 || error == 13) {
                    if (language.startsWith("pa")) {
                        report("Punjabi listening is not available. Add Punjabi in the Google app, under Voice settings.");
                    }
                    language = "";
                }
                stopRecognizer();
                if (failures >= 1) plain = true; // it may not like long sessions
                if (++failures == 3) {
                    js("window.status&&status('Voice input keeps failing (code " + error + "). Check your internet and the Google app.',true)");
                }
                schedule(failures < 3 ? 2000 : 8000);
            }
        }

        @Override
        public void onReadyForSpeech(Bundle params) {
            main.removeCallbacks(noAnswer);
            main.postDelayed(noAnswer, longSession ? 120000 : 20000);
        }

        @Override
        public void onBeginningOfSpeech() {
            sound = true;
            skip = false;
            report("hearing you (" + service + ")");
        }

        @Override public void onRmsChanged(float level) { }
        @Override public void onBufferReceived(byte[] buffer) { }
        @Override
        public void onEndOfSpeech() {
            main.removeCallbacks(noAnswer);
            main.postDelayed(noAnswer, 6000);
            main.removeCallbacks(dontWait);
            main.postDelayed(dontWait, 1200);
            js("window.__end&&__end()");
        }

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

        @Override
        public void onStop(String id, boolean interrupted) {
            finished(id, "end");
        }

        private void finished(String id, String how) {
            main.post(() -> {
                // a sentence that was cut off must not open the mic over the next one
                if (!id.equals(utterance)) return;
                main.removeCallbacks(speechOver);
                speaking = false;
                js("__tts(" + quote(id) + ",'" + how + "')");
                schedule(100);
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
        if (request == UNLOCK) {
            asking = false;
            if (result != RESULT_OK) {
                if (turningOff) turningOff = false;
                else finish();
                return;
            }
            unlocked = true;
            leftAt = System.currentTimeMillis();
            web.setVisibility(View.VISIBLE);
            if (turningOff) {
                turningOff = false;
                commands.lockOn(false);
                protect(false);
                say("App lock is off.");
            }
            schedule(300);
        } else if (request == PICK_FILE && fileAnswer != null) {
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

    // ---------- app lock ----------

    /** Shows the phone's own lock screen; Jarvis never sees the PIN or fingerprint. */
    private void askUnlock() {
        KeyguardManager guard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        Intent ask = guard.createConfirmDeviceCredentialIntent("Jarvis", "Confirm it is you");
        if (ask == null) { // the screen lock has since been removed
            unlocked = true;
            web.setVisibility(View.VISIBLE);
            return;
        }
        asking = true;
        startActivityForResult(ask, UNLOCK);
    }

    private void protect(boolean on) {
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        protect(commands.lockOn());
        if (!commands.lockOn() || asking) return;
        // a quick trip to a file picker or the dialer does not lock it again
        if (unlocked && System.currentTimeMillis() - leftAt < 60000) return;
        unlocked = false;
        web.setVisibility(View.INVISIBLE);
        askUnlock();
    }

    @Override
    protected void onStop() {
        leftAt = System.currentTimeMillis();
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        hushBeeps(false); // in case the app was closed while quiet
        otherSound = ((AudioManager) getSystemService(AUDIO_SERVICE)).isMusicActive();
        failures = 0;
        stumbles = 0;
        schedule(500);
    }

    @Override
    protected void onPause() {
        visible = false;
        stopRecognizer();
        hushBeeps(false);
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
        /** Serves the app's own files. Nothing under HOME ever goes to the internet. */
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri url = request.getUrl();
            if (!url.toString().startsWith(HOME)) return null;
            String name = String.valueOf(url.getLastPathSegment());
            try {
                String type = name.endsWith(".js") ? "text/javascript" : "text/html";
                return new WebResourceResponse(type, "UTF-8", getAssets().open(name));
            } catch (IOException missing) {
                return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
            }
        }

        /** Android can kill the screen to free memory; start afresh instead of crashing. */
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            recreate();
            return true;
        }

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
        public boolean onConsoleMessage(ConsoleMessage message) {
            Log.i("JARVIS", message.message() + " (line " + message.lineNumber() + ")");
            return true;
        }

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
                // the stop tone comes a moment late
                main.postDelayed(() -> {
                    if (!micOn) hushBeeps(false);
                }, 600);
                js("__mic(false,'stopped')");
            });
        }

        /** The command is already understood: drop this session and listen afresh. */
        @JavascriptInterface
        public void micDrop() {
            main.post(() -> {
                lastPartial = "";
                if (longSession) {
                    skip = true;
                } else {
                    stopRecognizer();
                    schedule(50);
                }
            });
        }

        @JavascriptInterface
        public void speak(String id, String text, String name, float rate, float pitch) {
            main.post(() -> {
                if (!voiceReady) {
                    // the phone's voice is still starting; say it when ready
                    waitingSpeech = () -> speak(id, text, name, rate, pitch);
                    return;
                }
                speaking = true;
                utterance = id;
                stopRecognizer();
                main.removeCallbacks(speechOver);
                main.postDelayed(speechOver, 5000 + (long) (text.length() * 150 / Math.max(0.5f, rate)));
                // changing voice is slow on many phones, so only do it when it changes
                boolean punjabi = text.matches("(?s).*[\\u0A00-\\u0A7F].*");
                String wanted = punjabi ? "punjabi" : name;
                if (!wanted.equals(voiceName)) {
                    voiceName = wanted;
                    if (punjabi) {
                        if (voice.setLanguage(new java.util.Locale("pa", "IN")) < TextToSpeech.LANG_AVAILABLE) {
                            voiceName = null;
                            report("no Punjabi voice on this phone. Add it in phone Settings, search Text-to-speech, install voice data.");
                        }
                    } else voice.setLanguage(java.util.Locale.UK);
                    try {
                        for (Voice v : voice.getVoices()) if (v.getName().equals(name)) voice.setVoice(v);
                    } catch (Exception ignored) {
                        // some speech engines cannot list voices; the default is used
                    }
                }
                voice.setSpeechRate(rate);
                voice.setPitch(pitch);
                Runnable talk = () -> {
                    if (!id.equals(utterance)) return; // stopped or replaced meanwhile
                    hushBeeps(false);
                    if (voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
                        speaking = false;
                        js("__tts(" + quote(id) + ",'error')");
                        schedule(400);
                    }
                };
                SharedPreferences store = getSharedPreferences("jarvis", MODE_PRIVATE);
                boolean hushed = store.getBoolean("muted" + AudioManager.STREAM_MUSIC, false);
                main.postDelayed(talk, hushed ? 400 : 0);
            });
        }

        @JavascriptInterface
        public void stopSpeech() {
            main.post(() -> {
                waitingSpeech = null;
                utterance = "";
                main.removeCallbacks(speechOver);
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
                    if (code.matches("(en|fil|tl)(-.*)?")) {
                        list.put(new JSONObject().put("name", v.getName()).put("lang", code)
                                .put("online", v.isNetworkConnectionRequired()));
                    }
                }
            } catch (Exception ignored) {
                // an empty list means the default voice
            }
            return list.toString();
        }

        @JavascriptInterface
        public void ready() {
            main.post(() -> {
                screenReady = true;
                Log.i("JARVIS", "screen ready");
            });
        }

        @JavascriptInterface
        public void backupScreen() {
            showBackup();
        }

        @JavascriptInterface
        public void mainScreen() {
            main.post(() -> {
                backupShown = false;
                screenReady = false;
                web.loadUrl(HOME + "index.html");
                main.postDelayed(useBackup, 12000);
            });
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
        public boolean locked() {
            return commands.lockOn();
        }

        @JavascriptInterface
        public boolean needsFolder() {
            return Build.VERSION.SDK_INT < 30;
        }

        @JavascriptInterface
        public String setLock(boolean on) {
            KeyguardManager guard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (on) {
                if (!guard.isDeviceSecure()) return "Set a screen lock on your phone first.";
                commands.lockOn(true);
                main.post(() -> {
                    unlocked = true;
                    leftAt = System.currentTimeMillis();
                    protect(true);
                });
                return "App lock is on.";
            }
            if (!commands.lockOn()) return "App lock is already off.";
            // turning it off needs the same proof as getting in
            main.post(() -> {
                turningOff = true;
                askUnlock();
            });
            return "Confirm it's you.";
        }

        @JavascriptInterface
        public String status() {
            return commands.status();
        }

        @JavascriptInterface
        public void weather(String city, String before) {
            new Thread(() -> js("__say(" + quote((before + " " + Weather.report(city)).trim()) + ")")).start();
        }

        @JavascriptInterface
        public void see(String question, String jpeg) {
            new Thread(() -> {
                String answer;
                try {
                    answer = Brain.see(commands.key(), question, jpeg);
                } catch (Brain.Problem problem) {
                    answer = problem.getMessage();
                }
                say(answer);
            }).start();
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
