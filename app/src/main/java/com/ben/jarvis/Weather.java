package com.ben.jarvis;

import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Scanner;

/** Today's weather from open-meteo.com, which needs no key. Only the city name is sent. */
class Weather {
    static String report(String city) {
        try {
            JSONObject found = get("https://geocoding-api.open-meteo.com/v1/search?count=1&name="
                    + URLEncoder.encode(city, "UTF-8"));
            if (!found.has("results")) return "I couldn't find a place called " + city + ", sir.";
            JSONObject place = found.getJSONArray("results").getJSONObject(0);
            JSONObject sky = get("https://api.open-meteo.com/v1/forecast?latitude=" + place.getDouble("latitude")
                    + "&longitude=" + place.getDouble("longitude")
                    + "&current=temperature_2m,weather_code&daily=temperature_2m_max,precipitation_probability_max"
                    + "&timezone=auto&forecast_days=1");
            JSONObject now = sky.getJSONObject("current");
            JSONObject today = sky.getJSONObject("daily");
            String text = "In " + place.getString("name") + " it's " + Math.round(now.getDouble("temperature_2m"))
                    + " degrees and " + describe(now.getInt("weather_code")) + ", with a high of "
                    + Math.round(today.getJSONArray("temperature_2m_max").getDouble(0));
            int rain = today.getJSONArray("precipitation_probability_max").optInt(0, -1);
            return text + (rain < 0 ? "." : " and a " + rain + " percent chance of rain.");
        } catch (Exception e) {
            return "I couldn't get the weather, sir. Check your internet.";
        }
    }

    /** The World Meteorological Organization's weather codes, in plain words. */
    private static String describe(int code) {
        if (code == 0) return "clear";
        if (code <= 3) return "partly cloudy";
        if (code <= 48) return "foggy";
        if (code <= 57) return "drizzling";
        if (code <= 67 || (code >= 80 && code <= 82)) return "raining";
        if (code <= 77 || code == 85 || code == 86) return "snowing";
        return "stormy";
    }

    private static JSONObject get(String address) throws Exception {
        HttpURLConnection http = (HttpURLConnection) new URL(address).openConnection();
        http.setConnectTimeout(8000);
        http.setReadTimeout(8000);
        try (InputStream in = http.getInputStream(); Scanner all = new Scanner(in, "UTF-8").useDelimiter("\\A")) {
            return new JSONObject(all.next());
        }
    }
}
