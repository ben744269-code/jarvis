// Makes replies sound less like a machine, and acts on short commands without waiting for silence.
(function(){
  const lastPick={};
  const any=list=>{
    let i=Math.floor(Math.random()*list.length);
    const key=list[0];
    if(list.length>1&&i===lastPick[key])i=(i+1)%list.length;
    lastPick[key]=i;return list[i];
  };
  const SWAPS=[
    [/^Opening (.+)\.$/,m=>any([`Opening ${m[1]} now.`,`Sure, here's ${m[1]}.`,`Right away. ${m[1]} coming up.`])],
    [/^Done, sir\.$/,()=>any(["There you go.","All set, sir.","Done."])],
    [/^Light on, sir\.$/,()=>any(["Light's on.","There's your light, sir.","Torch is on."])],
    [/^Light off, sir\.$/,()=>any(["Light's off.","Off it goes, sir.","Torch is off."])],
    [/^Timer set, sir\.$/,()=>any(["Your timer's running.","Timer's set. I've got my eye on it.","Done, the clock's ticking."])],
    [/^It is (.+), sir\.$/,m=>any([`It's ${m[1]}.`,`It's just ${m[1]}, sir.`,`Right now it's ${m[1]}.`])],
    [/^Today is (.+)\.$/,m=>any([`It's ${m[1]}.`,`Today's ${m[1]}, sir.`])],
    [/^Battery at (\d+) percent, sir\.$/,m=>+m[1]<=20?`You're down to ${m[1]} percent, sir. I'd find a charger.`:any([`You're at ${m[1]} percent.`,`Battery's on ${m[1]} percent, sir.`])],
    [/^Noted, sir\.$/,()=>any(["Got it.","Noted.","I've written that down, sir."])],
    [/^Added, sir\.$/,()=>any(["It's on your list.","Added.","Got it, that's on the list."])],
    [/^Very good, sir\.$/,()=>any(["No problem.","Very good, sir.","All right."])],
    [/^Sir\?$/,()=>any(["Yes?","I'm listening.","Sir?","Go ahead."])],
    [/^At your service, sir\.$/,()=>any(["Hello! What can I do for you?","Hi there. I'm listening.","At your service, sir."])],
    [/^My pleasure, sir\.$/,()=>any(["You're welcome.","Any time.","My pleasure, sir."])],
    [/^All systems running nicely, sir\.$/,()=>any(["I'm doing well, thanks for asking. How about you?","Running nicely. How's your day going?"])]
  ];
  const CHAT=[
    [/^(who are you|whats your name|what is your name)$/,["I'm Jarvis. I look after your phone, and I try to be good company."]],
    [/^tell me (a|another) joke$|^make me laugh$/,["Why did the phone go to school? It wanted to be a smartphone.","I tried to catch some fog earlier. I mist.","I'd tell you a joke about a dead battery, but it has no charge."]],
    [/^(good job|well done|nice one|you are (great|awesome|the best))$/,["Thank you. I do try.","Kind of you to say, sir."]],
    [/^(are you (there|listening)|can you hear me)$/,["Loud and clear.","Yes, I'm right here."]]
  ];
  window.Human={
    say(reply){
      for(const [pattern,make] of SWAPS){const m=reply.match(pattern);if(m)return make(m)}
      return reply;
    },
    chat(n){for(const [pattern,list] of CHAT)if(pattern.test(n))return any(list);return null},
    // commands that are complete as soon as they are heard: nothing more could follow
    complete:t=>/^(what time is it|whats the time|what is the time|tell me the time|what day is it|whats the date|(turn )?(on|off) the (flashlight|torch)|turn the (flashlight|torch) (on|off)|volume (up|down)|turn (up|down) the volume|stop listening|open (youtube|facebook|camera|messenger|whatsapp|instagram|tiktok|spotify|gmail|calculator))$/i.test(t.replace(/^(hey |ok |okay )?jarvis[ ,]*/i,"").replace(/[.?!]+$/,"").trim())
  };
  let timer=null,waitingOn="";
  window.Human.heardSoFar=(text,ready,act)=>{
    text=Voice.fixWake(text.trim());
    if(text===waitingOn)return;
    clearTimeout(timer);waitingOn=text;
    if(!ready(text)||!Human.complete(text))return;
    // give it a moment in case the sentence carries on
    timer=setTimeout(()=>{waitingOn="";Native.micDrop();act(text)},450);
  };
  window.Human.cancel=()=>{clearTimeout(timer);waitingOn=""};
})();
