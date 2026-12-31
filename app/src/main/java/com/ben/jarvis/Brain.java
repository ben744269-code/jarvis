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
    private static final String URL_TEXT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent";

    static class Problem extends Exception {
        Problem(String message) { super(message); }
    }

    static String ask(String key, String prompt) throws Problem {
        try {
            return send(key, prompt, true);
        } catch (Refused first) {
            // a model that does not accept the speed setting answers without it
            try {
                return send(key, prompt, false);
            } catch (Refused second) {
                throw new Problem("Google refused that request, sir. Please check the key.");
            }
        }
    }

    private static class Refused extends Exception { }

    private static String send(String key, String prompt, boolean quick) throws Problem, Refused {
        if (key.isEmpty()) throw new Problem("I need an AI key for that, sir. Open Menu, then Connections.");
        try {
            JSONObject part = new JSONObject().put("text", prompt);
            JSONObject config = new JSONObject().put("responseMimeType", "application/json");
            // think less, answer sooner
            if (quick) config.put("thinkingConfig", new JSONObject().put("thinkingLevel", "low"));
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", new JSONArray().put(part))))
                    .put("generationConfig", config);
            HttpURLConnection http = (HttpURLConnection) new URL(URL_TEXT).openConnection();
            http.setConnectTimeout(15000);
            http.setReadTimeout(60000);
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
            if (code != 200) throw new Problem("The AI service returned error " + code + ", sir.");
            try (InputStream in = http.getInputStream(); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
                JSONArray parts = new JSONObject(all.next()).getJSONArray("candidates").getJSONObject(0)
                        .getJSONObject("content").getJSONArray("parts");
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < parts.length(); i++) text.append(parts.getJSONObject(i).optString("text"));
                return text.toString();
            }
        } catch (Problem | Refused p) {
            throw p;
        } catch (Exception e) {
            throw new Problem("I couldn't reach the AI, sir. Check your internet.");
        }
    }
}
