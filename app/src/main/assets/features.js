// Sums, coins and dice, and clearing the chat history.
(function(){
  // a tiny calculator of its own: spoken words are never run as code
  function sum(text){
    let t=text.toLowerCase().replace(/[?!]+$|\.$/g,"").replace(/^(what is|what's|whats|calculate|work out|how much is)\s+/,"").replace(/,(?=\d{3})/g,"")
      .replace(/(\d+(?:\.\d+)?)\s*(?:%|percent)\s+of\s+/g,"$1 / 100 * ")
      .replace(/\bplus\b/g,"+").replace(/\bminus\b/g,"-").replace(/\b(?:times|multiplied by)\b|×|(?<=\d\s)x(?=\s\d)/g,"*").replace(/\b(?:divided by|over)\b|÷/g,"/");
    if(!/^\s*\d+(\.\d+)?(\s*[-+*\/]\s*\d+(\.\d+)?)+\s*$/.test(t))return null;
    const parts=t.match(/\d+(\.\d+)?|[-+*\/]/g),stack=[+parts[0]];
    for(let i=1;i<parts.length;i+=2){
      const op=parts[i],n=+parts[i+1];
      if(op==="*")stack.push(stack.pop()*n);else if(op==="/")stack.push(stack.pop()/n);else stack.push(op==="-"?-n:n);
    }
    const total=stack.reduce((a,b)=>a+b,0);
    return Number.isFinite(total)?`That's ${Math.round(total*1e6)/1e6}.`:"I can't divide by zero, sir.";
  }
  const roll=(a,b)=>a+Math.floor(Math.random()*(b-a+1));
  let clearAsked=0;
  const openTasks=()=>items.filter(x=>x.kind==="task"&&!x.done).map(x=>x.text);
  const tasksLine=()=>{const t=openTasks();return t.length?`You have ${t.length} ${t.length===1?"task":"tasks"} waiting. First: ${t[0]}.`:"Your task list is clear."};
  function weather(city,before){
    if(city){cfg.city=city;keep()}
    if(!cfg.city)return (before+" Tell me your city once: say “weather in Manila”, for example.").trim();
    Native.weather(cfg.city,before);return "";
  }
  function briefing(){
    const now=new Date(),h=now.getHours();
    const hello=h<12?"Good morning":h<18?"Good afternoon":"Good evening";
    const line=`${hello}, sir. It's ${now.toLocaleTimeString([],{hour:"numeric",minute:"2-digit"})} on ${now.toLocaleDateString([],{weekday:"long",month:"long",day:"numeric"})}. ${tasksLine()}`;
    return cfg.city?weather("",line):line;
  }
  // one photo when asked, then the camera is closed again
  async function look(question){
    let stream;
    try{
      stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:"environment"}});
      const v=document.createElement("video");v.muted=true;v.srcObject=stream;await v.play();
      await new Promise(r=>setTimeout(r,900)); // let the picture brighten
      const scale=Math.min(1,1024/Math.max(v.videoWidth,v.videoHeight)),c=document.createElement("canvas");
      c.width=Math.round(v.videoWidth*scale);c.height=Math.round(v.videoHeight*scale);
      c.getContext("2d").drawImage(v,0,0,c.width,c.height);
      Native.see("You are JARVIS, a courteous butler. Answer in at most three short spoken sentences, plain text. Do not identify anyone from their face. "+question,c.toDataURL("image/jpeg",.75).split(",")[1]);
    }catch(e){window.__say("I couldn't use the camera, sir. Check the camera permission.")}
    finally{if(stream)stream.getTracks().forEach(t=>t.stop())}
  }
  window.standby=false;
  window.Features=q=>{
    const t=q.toLowerCase().replace(/[.?!]+$/,"").trim();
    let m;
    if(/^(flip|toss) (a )?coin$/.test(t))return roll(0,1)?"Heads.":"Tails.";
    if(/^roll (a |the )?(dice|die)$/.test(t))return `You rolled a ${roll(1,6)}.`;
    if((m=t.match(/^(?:pick|give me) a (?:random )?number (?:between|from) (\d+) (?:and|to) (\d+)$/))&&+m[2]>=+m[1])return `${roll(+m[1],+m[2])}.`;
    if(/^(clear|delete|erase) (the |my )?(chat|conversation)( history)?$/.test(t)){clearAsked=Date.now();return "That erases our whole conversation. Say “confirm clear” to go ahead."}
    if(/^confirm clear$/.test(t)&&Date.now()-clearAsked<30000){
      clearAsked=0;
      for(const c of items.filter(x=>x.kind==="chat"))remove(c.id);
      chat=[];render();return "Conversation cleared.";
    }
    if(/^(good morning|brief me|(give me )?(my |the )?(daily |morning )?briefing)( jarvis| sir)?$/.test(t))return briefing();
    if(m=t.match(/^(?:what(?:'s| is|s) the |how(?:'s| is|s) the )?weather(?: like)?(?: today)?(?: (?:in|for|at) (.+?))?(?: today)?$/))return weather(m[1]||"","");
    if(m=t.match(/^(?:my city is|set my city to) (.+)$/))return weather(m[1],"Noted.");
    if(/^((suit|system|full) status|status( report)?|(run )?(a )?(system )?diagnostics?)$/.test(t))return "All systems checked, sir. "+Native.status()+" "+tasksLine();
    if(/^(scan( this| that| it)?|what am i (looking at|holding)|what(?:'s| is|s) (this|that|in front of me)|identify (this|that))$/.test(t)){
      if(!Native.hasKey())return "I need an AI key to see, sir. Open Menu, then Connections.";
      look("What is in this picture?");return "Scanning.";
    }
    if(/^(read this|read (this|that) (to me|for me|out))$/.test(t)){
      if(!Native.hasKey())return "I need an AI key to see, sir. Open Menu, then Connections.";
      look("Read out the main text in this picture.");return "Let me take a look.";
    }
    if(/^(go to sleep|open sleep|sleep mode|stand ?by( mode)?)$/.test(t)){window.standby=true;return "Standing by. Say “wake up” when you need me."}
    if(/^((initiate |activate )?(the )?(goodnight|good night|bedtime) protocol|good night( jarvis| sir)?)$/.test(t)){
      Native.run("turn off the flashlight");
      return "Good night, sir. "+tasksLine()+" Say “wake me at 7 am” if you'd like an alarm.";
    }
    if(/^(stealth mode|silent (mode|protocol))( on)?$/.test(t)){
      cfg.voiceOn=false;cfg.chat=true;keep();render();return "Stealth mode. I'll answer on screen; say “stealth mode off” to hear me again.";
    }
    if(/^(stealth mode|silent (mode|protocol)) off$/.test(t)){cfg.voiceOn=true;keep();return "Voice restored, sir."}
    return sum(t);
  };
})();
