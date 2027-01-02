package com.ben.jarvis;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/** AI chat through Google's Gemini API, using the user's own key. */
class Brain {
    private static final String MODELS = "https://generativelanguage.googleapis.com/v1beta/models/";
    /** If Google's newest model is failing, the next one in line answers instead. */
    private static final String[] MODEL_NAMES = {"gemini-flash-latest", "gemini-3.5-flash", "gemini-3.5-flash-lite"};

    static class Problem extends Exception {
        Problem(String message) { super(message); }
    }

    static String ask(String key, String prompt) throws Problem {
        return both(key, prompt, null);
    }

    /** One photo, taken only when the user asks, and a spoken answer about it. */
    static String see(String key, String question, String jpeg) throws Problem {
        return both(key, question, jpeg);
    }

    private static String both(String key, String prompt, String jpeg) throws Problem {
        long giveUp = System.currentTimeMillis() + 12000; // no new model is tried after this
        for (int i = 0; ; i++) {
            try {
                try {
                    return send(MODEL_NAMES[i], key, prompt, jpeg, true);
                } catch (Refused first) {
                    // a model that does not accept the speed setting answers without it
                    return send(MODEL_NAMES[i], key, prompt, jpeg, false);
                }
            } catch (Refused second) {
                throw new Problem("Google refused that request, sir. Please check the key.");
            } catch (Unwell sick) {
                if (i + 1 >= MODEL_NAMES.length || System.currentTimeMillis() > giveUp) {
                    throw new Problem("Google's AI is having trouble right now, sir. Error " + sick.code
                            + ". Please try again in a few minutes.");
                }
            }
        }
    }

    private static class Refused extends Exception { }

    /** This model cannot answer just now; another may. */
    private static class Unwell extends Exception {
        final int code;
        Unwell(int code) { this.code = code; }
    }

    private static String send(String model, String key, String prompt, String jpeg, boolean quick)
            throws Problem, Refused, Unwell {
        if (key.isEmpty()) throw new Problem("I need an AI key for that, sir. Open Menu, then Connections.");
        try {
            JSONObject part = new JSONObject().put("text", prompt);
            JSONArray asked = new JSONArray().put(part);
            if (jpeg != null) {
                asked.put(new JSONObject().put("inline_data",
                        new JSONObject().put("mime_type", "image/jpeg").put("data", jpeg)));
            }
            JSONObject config = new JSONObject();
            if (jpeg == null) config.put("responseMimeType", "application/json");
            // think less, answer sooner
            if (quick) config.put("thinkingConfig", new JSONObject().put("thinkingLevel", "low"));
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", asked)))
                    .put("generationConfig", config);
            HttpURLConnection http = (HttpURLConnection) new URL(MODELS + model + ":generateContent").openConnection();
            http.setConnectTimeout(8000);
            http.setReadTimeout(18000);
            http.setDoOutput(true);
            http.setRequestProperty("Content-Type", "application/json");
            http.setRequestProperty("x-goog-api-key", key);
            try (OutputStream out = http.getOutputStream()) {
                out.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = http.getResponseCode();
            if (code == 429) throw new Problem("The free AI limit is used up for now, sir.");
            if (code == 400) throw new Refused();
            if (code == 401 || code == 403) throw new Problem("Google refused that key, sir. Please check it.");
            if (code == 404 || code >= 500) throw new Unwell(code);
            if (code != 200) throw new Problem("The AI service returned error " + code + ", sir.");
            try (InputStream in = http.getInputStream(); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                JSONArray parts = new JSONObject(all.next()).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts");
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < parts.length(); i++) text.append(parts.getJSONObject(i).optString("text"));
                return text.toString();
            }
        } catch (Problem | Refused | Unwell p) {
            throw p;
        } catch (Exception e) {
            throw new Problem("I couldn't reach the AI, sir. Check your internet.");
        }
    }
}
