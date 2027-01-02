# Jarvis

A voice assistant for Android. Say "Hey Jarvis" followed by a command.

## Install
1. On your phone, open **Releases** on this page and download `jarvis.apk`.
2. Open the file. If asked, allow your browser to install apps.
3. Open Jarvis and allow the microphone.

## Commands
open <app> · call <name> · text <name> saying <message> · create a folder called <name> ·
create a file called <name> saying <text> · set a timer for 5 minutes · volume up · turn on the flashlight ·
add task <text> · remind me to <text> in 10 minutes · note that <text> · remember <fact> ·
menu · hologram · boot up · theme gold · change your voice

## AI chat
In the app, open Menu, then Connections, and save your own free Gemini key from aistudio.google.com/apikey.
The key stays on your phone. Never commit it to this repository.

Jarvis listens only while it is on screen. You press call or send yourself.

## Backups
- If the main screen does not start, the app opens a simple backup screen by itself.
  You can also open it from Menu, Connections.
- The release keeps the build before the newest one as `jarvis-previous.apk`.
  Android only installs it after you uninstall the newer app, which erases saved tasks and notes.
- The `backup-simple` branch holds the first, simple version of the code.

## Updating the app
New builds install over the old one because they share one signing key, kept in the build cache.
If Android ever says "App not installed", uninstall Jarvis once and install the new file.

## Punjabi
Say "speak Punjabi", or choose it under Menu, Voice, Listening language. Say "ਅੰਗਰੇਜ਼ੀ ਬੋਲੋ" to go back.
Punjabi commands live in `app/src/main/assets/punjabi.js` (Gurmukhi script).

## Files
On Android 11 and later, files and folders are made in Downloads, in a folder named Jarvis.

## Security
- The AI key is encrypted with a key held by Android's keystore.
- The app runs only its own code; document readers are packed in at build time.
- Optional app lock: Menu, Connections, App lock.

## More things to say
- "Good morning" or "brief me", "weather in Manila", "status report"
- "Scan this", "what am I looking at", "read this" (one photo goes to Google's AI, only when you ask)
- "Go to sleep" and "wake up", "stealth mode", "goodnight protocol"
- Beeps: sounds are muted while the mic listens and come back when Jarvis talks or you leave the app.
