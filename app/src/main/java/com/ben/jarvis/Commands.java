package com.ben.jarvis;

import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.SecretKey;
import javax.crypto.KeyGenerator;
import javax.crypto.Cipher;
import java.security.KeyStore;
import java.security.Key;
import android.util.Base64;
import android.security.keystore.KeyProperties;
import android.security.keystore.KeyGenParameterSpec;
import android.content.ActivityNotFoundException;
import android.Manifest;
import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.app.ActivityManager;
import android.content.IntentFilter;
import android.os.StatFs;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.BatteryManager;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Built-in voice commands. No internet or AI key is needed for these. */
class Commands {
    private final MainActivity app;
    private final SharedPreferences store;
    private String waitingForFolder, waitingForContacts;
    private Map<String, ResolveInfo> installed;
    private long listedAt;
    private ArrayList<String> expected;

    Commands(MainActivity app) {
        this.app = app;
        store = app.getSharedPreferences("jarvis", Context.MODE_PRIVATE);
    }

    private static Matcher match(String regex, String text) {
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(text);
        return m.matches() ? m : null;
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    String run(String said) {
        String c = said.trim().replaceAll("[.?!]+$", "")
                .replaceFirst("(?i)^(please |can you |could you )+", "").replaceFirst("(?i) please$", "");
        Matcher m;
        try {
            String clock = "(\\d{1,2})(?::(\\d{2}))? ?([ap]\\.? ?m\\.?)?(?: o.?clock)?";
            if ((m = match("(?:set (?:an? )?alarm|alarm|wake me(?: up)?)(?: (?:for|at))? " + clock, c)) != null)
                return alarm(m.group(1), m.group(2), m.group(3), "Jarvis");
            if ((m = match("remind me to (.+) at " + clock, c)) != null)
                return alarm(m.group(2), m.group(3), m.group(4), m.group(1));
            if ((m = match("(?:navigate|directions|drive)(?: me)? to (.+)", c)) != null) return navigate(m.group(1));
            if ((m = match("play (.+?)(?: on youtube)?", c)) != null) {
                app.startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(m.group(1)))));
                return "Searching YouTube for " + m.group(1) + ".";
            }
            if ((m = match("(?:create|make|add|generate) (?:me )?(?:a |an )?(?:new )?folder(?: called| named)? (.+)", c)) != null)
                return create(c, m.group(1), null);
            if ((m = match("(?:create|make|write|generate|save) (?:me )?(?:a |an )?(?:new )?(?:blank |empty )?(?:text |word )?(?:file|document)(?: called| named)? (.+?)(?: (?:saying|that says|with|containing) (.+))?", c)) != null)
                return create(c, m.group(1), m.group(2) == null ? "" : m.group(2));
            if ((m = match("(?:open|launch|start) (.+)", c)) != null) return open(m.group(1));
            if ((m = match("(?:call|dial|phone) (.+)", c)) != null) return phone(c, m.group(1), null);
            if ((m = match("(?:text|message|send a (?:text|message) to) (.+?) (?:saying|that says) (.+)", c)) != null)
                return phone(c, m.group(1), m.group(2));
            if ((m = match("(?:search|google)(?: the (?:web|internet))?(?: for)? (.+)", c)) != null) {
                app.startActivity(new Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, m.group(1)));
                return "Searching, sir.";
            }
            if ((m = match("(?:set )?(?:a )?timer (?:for )?(\\d+) (second|minute|hour)s?", c)) != null) {
                int seconds = Integer.parseInt(m.group(1))
                        * (m.group(2).startsWith("h") ? 3600 : m.group(2).startsWith("m") ? 60 : 1);
                app.startActivity(new Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true));
                return "Timer set, sir.";
            }
            if ((m = match("remember (?:that )?(.+)", c)) != null) {
                String all = store.getString("memory", "");
                store.edit().putString("memory", all + m.group(1) + "\n").apply();
                return "Noted, sir.";
            }
            if (match("what do you remember|show (?:my )?(?:memory|memories)", c) != null) {
                String all = store.getString("memory", "").trim();
                return all.isEmpty() ? "Nothing yet, sir." : all;
            }
            if (match("(?:forget|delete|clear) (?:everything|(?:all )?(?:my )?memories)", c) != null)
                return "Say confirm forget to erase my memory, sir.";
            if (match("confirm forget", c) != null) {
                store.edit().remove("memory").apply();
                return "Forgotten, sir.";
            }
            if (match("(?:turn )?(?:the )?volume up|turn up the volume|louder", c) != null) return volume(AudioManager.ADJUST_RAISE);
            if (match("(?:turn )?(?:the )?volume down|turn down the volume|quieter", c) != null) return volume(AudioManager.ADJUST_LOWER);
            if ((m = match("(?:turn )?(on|off) (?:the )?(?:flashlight|torch)|(?:turn )?(?:the )?(?:flashlight|torch) (on|off)|turn (?:the )?(?:flashlight|torch) (on|off)", c)) != null) {
                String word = m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
                return torch(word.equalsIgnoreCase("on"));
            }
            if (match("(?:what(?:'s| is) the |what )?time(?: is it)?", c) != null)
                return "It is " + new SimpleDateFormat("h:mm a", Locale.UK).format(new Date()) + ", sir.";
            if (match("(?:what(?:'s| is) )?(?:the |today's )?date(?: today)?", c) != null)
                return "Today is " + new SimpleDateFormat("EEEE, d MMMM", Locale.UK).format(new Date()) + ".";
            if (match("(?:what(?:'s| is) (?:my |the )?)?battery(?: level)?", c) != null) {
                BatteryManager battery = (BatteryManager) app.getSystemService(Context.BATTERY_SERVICE);
                return "Battery at " + battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent, sir.";
            }
            if (match("what can you do|help", c) != null)
                return "Try: open YouTube. Call Mum. Text Mum saying on my way. Create a folder called School. "
                        + "Create a file called list saying buy milk. Set a timer for 5 minutes. Turn on the flashlight.";
        } catch (Exception e) {
            return "I'm afraid that failed, sir.";
        }
        return null;
    }

    private String open(String wanted) {
        PackageManager pm = app.getPackageManager();
        String target = plain(wanted.replaceFirst("(?i)^the ", "").replaceFirst("(?i) app$", ""));
        ResolveInfo best = null;
        int bestScore = 0;
        for (Map.Entry<String, ResolveInfo> entry : apps(pm).entrySet()) {
            ResolveInfo info = entry.getValue();
            String name = entry.getKey();
            int score = name.equals(target) ? 3
                    : target.length() >= 3 && name.startsWith(target) ? 2
                    : target.length() >= 3 && name.contains(target) ? 1 : 0;
            if (score > bestScore) {
                best = info;
                bestScore = score;
            }
        }
        // a slightly misheard name, such as "spotted fly" for Spotify
        if (best == null && target.length() >= 5) {
            int closest = target.length() >= 8 ? 3 : 2;
            for (Map.Entry<String, ResolveInfo> entry : apps(pm).entrySet()) {
                int apart = distance(entry.getKey(), target);
                if (apart < closest) {
                    best = entry.getValue();
                    closest = apart;
                }
            }
        }
        if (best == null) return null;
        Intent start = pm.getLaunchIntentForPackage(best.activityInfo.packageName);
        if (start == null) return "That app won't open, sir.";
        app.startActivity(start);
        return "Opening " + best.loadLabel(pm) + ".";
    }

    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int previous = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int keep = row[j];
                row[j] = Math.min(Math.min(row[j] + 1, row[j - 1] + 1), previous + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                previous = keep;
            }
        }
        return row[b.length()];
    }

    /** Words the recogniser should expect: the assistant's name and the installed apps. */
    ArrayList<String> words() {
        if (expected != null && System.currentTimeMillis() - listedAt < 600000) return expected;
        ArrayList<String> list = new ArrayList<>();
        list.add("Jarvis");
        list.add("Hey Jarvis");
        PackageManager pm = app.getPackageManager();
        for (ResolveInfo info : apps(pm).values()) {
            if (list.size() >= 60) break;
            list.add("open " + info.loadLabel(pm));
        }
        expected = list;
        return list;
    }

    /** Reading every app's name takes a moment, so the list is kept for a minute. */
    private synchronized Map<String, ResolveInfo> apps(PackageManager pm) {
        if (installed == null || System.currentTimeMillis() - listedAt > 60000) {
            installed = new LinkedHashMap<>();
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo info : pm.queryIntentActivities(launcher, 0))
                installed.putIfAbsent(plain(info.loadLabel(pm).toString()), info);
            listedAt = System.currentTimeMillis();
        }
        return installed;
    }

    /** content == null makes a folder, otherwise a text file. */
    private static String cleanName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|]", "").trim().replaceFirst("^\\.+", "").trim();
    }

    /** Android 11 and later let an app make its own things in Downloads without asking. */
    private String createInDownloads(String name, String content) throws Exception {
        String clean = cleanName(name);
        if (clean.isEmpty()) return "I need a name for that, sir.";
        File home = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Jarvis");
        if (!home.isDirectory() && !home.mkdirs()) return "I couldn't reach your Downloads folder, sir.";
        if (content == null) {
            File folder = new File(home, clean);
            if (!folder.isDirectory() && !folder.mkdirs()) return "I couldn't create that folder, sir.";
            return "Folder " + clean + " created in Downloads, Jarvis, sir.";
        }
        int dot = clean.lastIndexOf('.');
        String base = dot > 0 ? clean.substring(0, dot) : clean;
        String ending = dot > 0 ? clean.substring(dot) : ".txt";
        File file = new File(home, base + ending);
        // never write over something that is already there
        for (int n = 2; file.exists(); n++) file = new File(home, base + " " + n + ending);
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
        return "File " + file.getName() + " saved in Downloads, Jarvis, sir.";
    }

    private String create(String command, String name, String content) throws Exception {
        if (Build.VERSION.SDK_INT >= 30) return createInDownloads(name, content);
        String saved = store.getString("folder", null);
        if (saved == null) {
            waitingForFolder = command;
            app.chooseFolder();
            return "Choose where I may keep your files, sir.";
        }
        String clean = cleanName(name);
        if (clean.isEmpty()) return "I need a name for that, sir.";
        Uri tree = Uri.parse(saved);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String type = content == null ? DocumentsContract.Document.MIME_TYPE_DIR : "text/plain";
        Uri made = DocumentsContract.createDocument(app.getContentResolver(), parent, type, clean);
        if (made == null) return "I couldn't create that, sir.";
        if (content != null) {
            try (OutputStream out = app.getContentResolver().openOutputStream(made)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
        }
        return (content == null ? "Folder " : "File ") + clean + " created, sir.";
    }

    String save(String name, String content) {
        try {
            if (Build.VERSION.SDK_INT < 30 && store.getString("folder", null) == null) {
                app.chooseFolder();
                return "Choose a folder, sir, then tap Save again.";
            }
            return create("", name, content);
        } catch (Exception e) {
            return "I couldn't save that, sir.";
        }
    }

    /** Sets a real alarm in the phone's clock, which rings even when Jarvis is closed. */
    private String alarm(String hours, String minutes, String half, String label) {
        int hour = Integer.parseInt(hours);
        int minute = minutes == null ? 0 : Integer.parseInt(minutes);
        if (half != null) {
            if (hour < 1 || hour > 12) return "That isn't a time I know, sir.";
            hour = hour % 12 + (half.toLowerCase(Locale.ROOT).startsWith("p") ? 12 : 0);
        }
        if (hour > 23 || minute > 59) return "That isn't a time I know, sir.";
        app.startActivity(new Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                .putExtra(AlarmClock.EXTRA_MESSAGE, label)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true));
        return String.format(Locale.ROOT, "Alarm set for %d:%02d %s.", (hour + 11) % 12 + 1, minute, hour < 12 ? "AM" : "PM");
    }

    private String navigate(String place) {
        try {
            app.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place))));
        } catch (ActivityNotFoundException noMaps) {
            app.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))));
        }
        return "Opening directions to " + place + ".";
    }

    /** Battery, heat, space and memory, like a suit readout. */
    String status() {
        Intent battery = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        String power = "Power unknown";
        if (battery != null) {
            int percent = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100
                    / Math.max(1, battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            boolean charging = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            power = "Power at " + percent + " percent" + (charging ? " and charging" : "")
                    + ", core temperature " + Math.round(battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f)
                    + " degrees";
        }
        StatFs disk = new StatFs(Environment.getDataDirectory().getPath());
        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        return power + ". " + disk.getAvailableBytes() / 1_000_000_000L + " gigabytes of storage free, "
                + memory.availMem * 100 / Math.max(1, memory.totalMem) + " percent of memory free.";
    }

    boolean lockOn() {
        return store.getBoolean("lock", false);
    }

    void lockOn(boolean on) {
        store.edit().putBoolean("lock", on).apply();
    }

    /** The key that locks away the AI key never leaves the phone's secure hardware. */
    private SecretKey vaultKey() throws Exception {
        KeyStore vault = KeyStore.getInstance("AndroidKeyStore");
        vault.load(null);
        Key existing = vault.getKey("jarvis-ai-key", null);
        if (existing != null) return (SecretKey) existing;
        KeyGenerator maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        maker.init(new KeyGenParameterSpec.Builder("jarvis-ai-key",
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return maker.generateKey();
    }

    boolean hasKey() {
        return !key().isEmpty();
    }

    void setKey(String key) {
        store.edit().remove("key").remove("sealed").apply();
        if (key.isEmpty()) return;
        try {
            Cipher seal = Cipher.getInstance("AES/GCM/NoPadding");
            seal.init(Cipher.ENCRYPT_MODE, vaultKey());
            byte[] hidden = seal.doFinal(key.getBytes(StandardCharsets.UTF_8));
            store.edit().putString("sealed", Base64.encodeToString(seal.getIV(), Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(hidden, Base64.NO_WRAP)).apply();
        } catch (Exception e) {
            // better to ask for the key again than to keep it readable
        }
    }

    String key() {
        String plain = store.getString("key", "");
        if (!plain.isEmpty()) { // saved by an older version: lock it away now
            setKey(plain);
            return plain;
        }
        String[] sealed = store.getString("sealed", "").split(":");
        if (sealed.length != 2) return "";
        try {
            Cipher open = Cipher.getInstance("AES/GCM/NoPadding");
            open.init(Cipher.DECRYPT_MODE, vaultKey(), new GCMParameterSpec(128, Base64.decode(sealed[0], Base64.NO_WRAP)));
            return new String(open.doFinal(Base64.decode(sealed[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    String folderChosen(Uri tree) {
        app.getContentResolver().takePersistableUriPermission(tree,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        store.edit().putString("folder", tree.toString()).apply();
        String next = waitingForFolder;
        waitingForFolder = null;
        return next == null ? "I'll keep your files there, sir." : run(next);
    }

    /** Opens the dialer or the message screen. You press call or send yourself. */
    private String phone(String command, String who, String message) {
        String number = who.replaceAll("[\\s()-]", "");
        if (!number.matches("\\+?\\d{3,}")) {
            if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                waitingForContacts = command;
                app.askContacts();
                return "I need your contacts for that, sir.";
            }
            Map<String, String> found = new LinkedHashMap<>();
            Uri uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(who));
            String[] columns = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER};
            try (Cursor cursor = app.getContentResolver().query(uri, columns, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) found.putIfAbsent(cursor.getString(0), cursor.getString(1));
            }
            if (found.isEmpty()) return "I find no contact called " + who + ", sir.";
            String chosen = null;
            for (String name : found.keySet()) if (name.equalsIgnoreCase(who)) chosen = name;
            if (chosen == null && found.size() > 1)
                return "Which one, sir? " + String.join(", ", found.keySet()) + ". Say the full name.";
            number = found.get(chosen != null ? chosen : found.keySet().iterator().next());
        }
        Intent intent = message == null
                ? new Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
                : new Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", message);
        app.startActivity(intent);
        return message == null ? "Press call when ready, sir." : "Press send when ready, sir.";
    }

    String contactsAnswered(boolean granted) {
        String next = waitingForContacts;
        waitingForContacts = null;
        if (!granted) return "Very well, sir. You can still give me a number.";
        return next == null ? "Thank you, sir." : run(next);
    }

    private String volume(int direction) {
        AudioManager audio = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        return "Done, sir.";
    }

    private String torch(boolean on) throws Exception {
        CameraManager cameras = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        for (String id : cameras.getCameraIdList()) {
            Boolean flash = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            if (flash != null && flash) {
                cameras.setTorchMode(id, on);
                return on ? "Light on, sir." : "Light off, sir.";
            }
        }
        return "This phone has no flashlight, sir.";
    }
}
