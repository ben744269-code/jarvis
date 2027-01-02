"""Starts the app in an Android emulator, presses every button and fails on any error."""
import json, subprocess, sys, time, urllib.request
import websocket  # pip install websocket-client

def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True).stdout

adb("install", "-r", "-g", "app/build/outputs/apk/release/app-release.apk")
adb("logcat", "-c")
adb("shell", "svc", "power", "stayon", "true")  # a sleeping screen hides the app
adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
adb("shell", "am", "start", "-W", "-n", "com.ben.jarvis/.MainActivity")
time.sleep(20)
pid = adb("shell", "pidof", "com.ben.jarvis").strip()
assert pid, "app is not running:\n" + adb("logcat", "-d", "-s", "AndroidRuntime")
adb("forward", "tcp:9222", f"localabstract:webview_devtools_remote_{pid}")
page = json.load(urllib.request.urlopen("http://localhost:9222/json"))[0]
ws = websocket.create_connection(page["webSocketDebuggerUrl"], suppress_origin=True, timeout=30)
count = 0

def js(code):
    global count
    count += 1
    ws.send(json.dumps({"id": count, "method": "Runtime.evaluate",
                        "params": {"expression": code, "returnByValue": True, "awaitPromise": True}}))
    while True:
        try:
            reply = json.loads(ws.recv())
        except Exception:
            print(adb("logcat", "-d", "-s", "AndroidRuntime:*", "JARVIS:*", "DEBUG:*", "chromium:*"))
            print("\n".join(l for l in adb("logcat", "-d").splitlines() if "ben.jarvis" in l and ("died" in l or "Kill" in l or "crash" in l.lower())))
            print("pid now:", adb("shell", "pidof", "com.ben.jarvis"))
            raise
        if reply.get("id") == count:
            result = reply["result"]
            assert "exceptionDetails" not in result, f"{code}: {result['exceptionDetails']}"
            return result["result"].get("value")

failed = []
def check(name, code):
    try:
        ok = js(code)
    except AssertionError as e:
        ok = False
        print(e)
    print("PASS" if ok else "FAIL", name)
    if not ok:
        failed.append(name)
    time.sleep(0.5)

print("page:", page["url"])
js("window.errors=[];addEventListener('error',e=>errors.push(e.message));addEventListener('unhandledrejection',e=>errors.push(String(e.reason)))")
check("app helper file loaded", "!!window.claude && !!window.speechSynthesis")
check("storage and mic connected", "!!col && !!dict")
check("menu button", "$('#gear').click(); !$('#sheet').hidden")
for tab in "voice task note memory apps file command look link about".split():
    check(tab + " tab", f"$('[data-v={tab}]').click(); $('#body').children.length>0")
check("close button", "$('#close').click(); $('#sheet').hidden")
check("add a task", "ask('add task buy milk').then(()=>new Promise(r=>setTimeout(()=>r(items.some(x=>x.text==='buy milk')),300)))")
check("task saved on phone", "localStorage.getItem('jarvis-db').includes('buy milk')")
check("task Done button", "$('#gear').click();$('[data-v=task]').click();$('#body .row button').click(); new Promise(r=>setTimeout(()=>r(items.find(x=>x.kind==='task').done===true),300))")
check("theme picker", "$('[data-v=look]').click();const s=$('#body select');s.value='blue';s.onchange();document.documentElement.dataset.look==='blue'")
check("voice toggles", "$('[data-v=voice]').click();const n=document.querySelectorAll('#body button');n.forEach(b=>b.textContent!=='Clear'&&b.click());n.length>5")
check("back closes menu", "__back() && $('#sheet').hidden")
check("hologram opens", "$('#gear').click();$('#holobtn').click(); !$('#holo').hidden && $('#tiles').children.length>0")
check("hologram closes", "$('#holoclose').click(); $('#holo').hidden")
check("mic ring", "$('#core').click(); true")
check("mic check line", "__diag('test'); $('#diag').textContent==='Mic check: test'")
check("phone command reaches Android", "Native.run('what time is it').startsWith('It is')")
PHRASES = ["what's the time right now", "tell me the time", "what day is it", "how's my battery", "hello",
           "thank you", "how are you", "add buy eggs to my tasks", "what are my tasks", "set a timer for five minutes",
           "can you turn the flashlight on for me", "turn up the volume a bit", "never mind"]
for phrase in PHRASES:
    check("understands: " + phrase, f"control({json.dumps(phrase)}) !== null")
check("no key answers at once", "ask('why is the sky blue').then(()=>!busy && chat.at(-1).text.includes('without an AI key'))")
PUNJABI = ["ਸਤਿ ਸ੍ਰੀ ਅਕਾਲ", "ਸਮਾਂ ਕੀ ਹੋਇਆ ਹੈ", "ਅੱਜ ਕੀ ਤਾਰੀਖ਼ ਹੈ", "ਬੈਟਰੀ ਕਿੰਨੀ ਹੈ", "ਮੇਰੇ ਕੰਮ ਦੱਸੋ"]
for phrase in PUNJABI:
    check("Punjabi: " + phrase, f"/[\\u0A00-\\u0A7F]/.test(Punjabi.handle({json.dumps(phrase)})||'')")
SPOKEN = ["give mum a call", "take me to youtube", "half an hour timer", "set a timer", "ten minutes",
          "turn on the flashlight", "turn it off", "do that again", "volume up and turn on the flashlight"]
for phrase in SPOKEN:
    check("spoken: " + phrase, f"Voice.local({json.dumps(phrase)}, control) !== null")
check("misheard name", "Voice.fixWake('hey charvis open youtube') === 'Jarvis open youtube'")
check("best guess is used", "Voice.pick('open you tube', ['hey jarvis open youtube']) === 'Jarvis open youtube'")
adb("shell", "rm", "-rf", "/sdcard/Download/Jarvis")
check("make a folder", "Native.run('create a folder called School').startsWith('Folder School created')")
check("make a file", "control('create a file called list saying buy milk').includes('saved in Downloads')")
check("make a new document", "control('make me a new document called plan').includes('saved in Downloads')")
check("ask for a file name", "Voice.local('create a file', control).startsWith('What shall I call')")
check("then make it", "Voice.local('groceries', control).includes('groceries.txt saved')")
check("AI-written file is saved", "Native.saveFile('letter.txt','Dear sir').includes('saved in Downloads')")
made = adb("shell", "ls", "/sdcard/Download/Jarvis")
print(made)
for wanted in ["School", "list.txt", "plan.txt", "groceries.txt", "letter.txt"]:
    ok = wanted in made.split()
    print("PASS" if ok else "FAIL", "on the phone:", wanted)
    if not ok:
        failed.append(wanted)
assert "buy milk" in adb("shell", "cat", "/sdcard/Download/Jarvis/list.txt")
check("replies vary", "new Set([...Array(30)].map(()=>Human.say('Done, sir.'))).size>1")
check("small talk", "control('tell me a joke').length>10")
check("short command acts early", "Human.complete('Jarvis turn on the flashlight') && !Human.complete('Jarvis set a timer for 1')")
check("early action works", "Human.heardSoFar('Jarvis what time is it',()=>true,heard); new Promise(r=>setTimeout(()=>r(chat.slice(-2).some(c=>/\\d:\\d\\d/.test(c.text))),900))")
check("phone command while the AI is busy", "busy=true; ask('what time is it').then(()=>{const ok=/\\d:\\d\\d/.test(chat.at(-1).text); busy=false; return ok})")
check("AI can work the phone", "const said=phoneActions([{type:'phone',command:'turn on the flashlight'},{type:'phone',command:'add task from the AI'}]); new Promise(r=>setTimeout(()=>r(said.length>5 && items.some(x=>x.text==='from the AI')),500))")
check("cancel gives up on the AI", "busy=true; ask('cancel').then(()=>!busy)")
check("sums", "control('what is 15% of 200').includes('30') && control('12 times 8 plus 4').includes('100')")
check("coin", "/Heads|Tails/.test(control('flip a coin'))")
# the timer tried earlier leaves the clock app in front, so come back first
adb("shell", "am", "force-stop", "com.google.android.deskclock")
adb("shell", "am", "start", "-n", "com.ben.jarvis/.MainActivity")
time.sleep(4)
adb("logcat", "-c")
check("alarm", "control('set an alarm for 7:30 pm')==='Alarm set for 7:30 PM.'")
time.sleep(3)
starts = [l for l in adb("logcat", "-d").splitlines() if "android.intent.action.SET_ALARM" in l]
print("\n".join(starts[-3:]))
check("alarm reaches the clock app", json.dumps(bool(starts) and not any("blocked" in l for l in starts)))
adb("shell", "am", "start", "-n", "com.ben.jarvis/.MainActivity")
time.sleep(3)
check("AI key is saved and read back", "Native.setKey('test-key-not-real'); const had=Native.hasKey(); Native.setKey(''); had && !Native.hasKey()")
check("app lock needs a screen lock", "Native.setLock(true).startsWith('Set a screen lock') && !Native.locked()")
check("PDF reader is inside the app", "lib('pdf.min.js').then(()=>lib('mammoth.browser.min.js')).then(()=>!!window.pdfjsLib && !!window.mammoth)")
check("outside code is blocked", "lib('https://cdnjs.cloudflare.com/ajax/libs/jquery/3.7.1/jquery.min.js').then(()=>false,()=>true)")

# new things to say
check("status report", "control('status report').includes('storage free')")
check("standby ignores talk", "control('go to sleep'); heard('Jarvis what time is it'); const quiet=standby; heard('Jarvis wake up'); quiet && !standby")
check("briefing", "/Good (morning|afternoon|evening)/.test(control('brief me'))")
def said(code, pattern, wait=15):
    js("window.heardBack=[];window.realSay=window.realSay||window.__say;window.__say=t=>{heardBack.push(t);realSay(t)}")
    js(code)
    for _ in range(wait):
        time.sleep(1)
        if js(f"heardBack.some(t=>/{pattern}/.test(t))"):
            return True
    print("heard back:", js("JSON.stringify(heardBack)"))
    return False
check("real weather arrives", json.dumps(said("control('weather in Manila')", "degrees")))
js("Native.setKey('not-a-real-key')")
check("camera photo reaches Google", json.dumps(said("control('scan this')", "Google|AI|key", 30)))
js("Native.setKey('')")
def music_muted():
    part = adb("shell", "dumpsys", "audio").split("- STREAM_MUSIC:", 1)[-1][:200]
    return "Muted: true" in part
js("userStopped=false; listen()")
time.sleep(6)
check("no beeps while listening", json.dumps(music_muted()))
adb("shell", "input", "keyevent", "3")
time.sleep(3)
check("sound comes back after leaving", json.dumps(not music_muted()))
adb("shell", "am", "start", "-n", "com.ben.jarvis/.MainActivity")
time.sleep(4)

# the app lock, with a real screen lock on the emulator
def front():
    lines = adb("shell", "dumpsys", "window").splitlines()
    return " | ".join(l.strip() for l in lines if "mCurrentFocus" in l or "mDreamingLockscreen" in l)
def enter_pin():
    time.sleep(3)
    adb("shell", "input", "text", "1234")
    adb("shell", "input", "keyevent", "66")
    time.sleep(4)
adb("shell", "locksettings", "set-pin", "1234")
check("app lock turns on", "Native.setLock(true)==='App lock is on.' && Native.locked()")
adb("shell", "input", "keyevent", "3")
time.sleep(65)
adb("shell", "am", "start", "-n", "com.ben.jarvis/.MainActivity")
time.sleep(5)
asked = front()
print("in front:", asked)
print(adb("logcat", "-d", "-s", "AndroidRuntime"))
enter_pin()
back = front()
print("in front:", back)
check("locked app asks for the PIN", json.dumps("com.ben.jarvis" not in asked))
check("PIN opens the app", json.dumps("com.ben.jarvis/com.ben.jarvis.MainActivity" in back))
check("turning the lock off asks first", "Native.setLock(false)===\"Confirm it's you.\" && Native.locked()")
enter_pin()
check("app lock turns off", "!Native.locked()")
adb("shell", "locksettings", "clear", "--old", "1234")
check("no script errors", "errors.length===0 || (console.log(errors.join(' | ')), false)")

js("Native.backupScreen()")
time.sleep(4)
check("backup screen", "location.href.endsWith('backup.html') && !!document.getElementById('mic')")
js("document.getElementById('text').value='what time is it';document.getElementById('send').click()")
check("backup command", "document.getElementById('out').textContent.startsWith('It is')")

log = adb("logcat", "-d", "-s", "JARVIS", "AndroidRuntime")
print(log[-4000:])
if "FATAL EXCEPTION" in log:
    failed.append("crash")
sys.exit(f"failed: {failed}" if failed else 0)
