// Makes sense of what the recogniser heard: picks the best guess, fixes a misheard name,
// understands everyday wording, asks when something is missing and remembers the last command.
(function(){
  const distance=(a,b)=>{
    let row=[...Array(b.length+1).keys()];
    for(let i=1;i<=a.length;i++){
      let prev=row[0];row[0]=i;
      for(let j=1;j<=b.length;j++){const keep=row[j];row[j]=Math.min(row[j]+1,row[j-1]+1,prev+(a[i-1]===b[j-1]?0:1));prev=keep}
    }
    return row[b.length];
  };
  // "hey jervis", "hey charvis", "a jar of is" all mean Jarvis
  const NAME=/^\s*(hey|hi|ok|okay|a|hay)?[ ,]*(jar ?of ?is|jar ?vis|[a-z]{4,8})\b[,.!?]*/i;
  const fixWake=t=>{
    const m=t.match(NAME);if(!m)return t;
    const word=m[2].toLowerCase().replace(/ /g,""),greeting=(m[1]||"").toLowerCase();
    const close=/^(jarofis|jarvis|charvis|gervais|jervis|jarves|jarvus|jarviz|javis|jarwis|yarvis|jarbis)$/.test(word)||(/^(hey|hi|ok|okay|hay)$/.test(greeting)&&distance(word,"jarvis")<=2);
    return close?"Jarvis"+t.slice(m[0].length):t;
  };
  const COMMAND=/^(?:jarvis[ ,]*)?(?:please |can you |could you )?(navigate|directions|play|wake|weather|scan|status|brief|alarm|flip|roll|open|launch|start|call|text|message|send|set|turn|switch|search|google|add|note|remember|remind|create|make|what|whats|what's|tell|show|read|volume|louder|quieter|stop|close|menu|hologram|speak)\b/i;
  const pick=(first,others)=>{
    const all=[first,...(others||[])].filter(Boolean).map(fixWake);
    const score=t=>(/^jarvis\b/i.test(t)?2:0)+(COMMAND.test(t)?1:0);
    return all.reduce((best,t)=>score(t)>score(best)?t:best,all[0]||"");
  };

  const natural=t=>{
    t=t.replace(/^(?:i want to|i wanna|i would like to|i'd like to|i need to|let's|lets) /i,"");
    t=t.replace(/\bhalf an hour\b/i,"30 minutes").replace(/\b(?:an|one) hour\b/i,"1 hour").replace(/\ba minute\b/i,"1 minute");
    let m;
    if(m=t.match(/^give (.+?) a (?:call|ring)$/i))return "call "+m[1];
    if(m=t.match(/^(?:make a (?:phone )?call to|ring|phone) (.+)$/i))return "call "+m[1];
    if(m=t.match(/^call (.+) up$/i))return "call "+m[1];
    if(m=t.match(/^send (.+?) (?:a )?(?:text|message|sms) (?:saying|that says|that) (.+)$/i))if(!/^(a|an)$/i.test(m[1]))return `text ${m[1]} saying ${m[2]}`;
    if(m=t.match(/^tell (?!me\b|us\b)(.+?) that (.+)$/i))return `text ${m[1]} saying ${m[2]}`;
    if(m=t.match(/^remind me in (\d+ (?:second|minute|hour)s?) to (.+)$/i))return `remind me to ${m[2]} in ${m[1]}`;
    if(m=t.match(/^(?:timer|count ?down|wake me(?: up)? in|timer for|count down for) (\d+) (second|minute|hour)s?$/i))return `set a timer for ${m[1]} ${m[2]}s`;
    if(m=t.match(/^(?:take me to|go to|bring up|pull up|fire up|start up|launch up) (?:the )?(.+)$/i))return "open "+m[1];
    if(/^(?:increase|raise|boost) (?:the )?volume$|^volume (?:higher|more)$|^turn it up$/i.test(t))return "volume up";
    if(/^(?:decrease|lower|reduce) (?:the )?volume$|^volume (?:lower|less)$|^turn it down$/i.test(t))return "volume down";
    return t;
  };

  const MISSING=[
    [/^(call|dial)(?: someone| somebody)?$/i,"call ","Who shall I call, sir?"],
    [/^(text|message)(?: someone| somebody)?$|^send (?:a )?(?:text|message)$/i,"text ","Who is it for, and what should it say?"],
    [/^open(?: an? app| something)?$/i,"open ","Which app, sir?"],
    [/^(?:set |start )?(?:a )?timer$/i,"set a timer for ","For how long, sir?"],
    [/^(?:search|google)(?: for)?(?: something)?$/i,"search ","What shall I search for?"],
    [/^(?:create|make|generate|save)(?: me)?(?: a| an)?(?: new)?(?: text)? (?:file|document)$/i,"create a file called ","What shall I call the file, sir?"],
    [/^(?:create|make|add)(?: me)?(?: a| an)?(?: new)? folder$/i,"create a folder called ","What shall I call the folder, sir?"],
    [/^add (?:a )?task$/i,"add task ","What is the task, sir?"],
    [/^(?:take|add|make) (?:a )?note$/i,"note that ","What shall I note?"]
  ];
  let waiting=null,last=null;

  window.Voice={fixWake,pick,natural,
    // returns a reply, or null to carry on as usual
    local(q,run){
      let t=tidy(q);
      const now=Date.now();
      if(waiting&&now<waiting.until){
        const w=waiting;waiting=null;
        if(/^(never ?mind|cancel|forget it|nothing|stop)$/i.test(t))return "Very good, sir.";
        t=tidy(w.start+t);
      }
      for(const [pattern,start,question] of MISSING)if(pattern.test(t)){waiting={start,until:now+20000};awake=now+30000;return question}
      if(last&&now-last.when<60000){
        let m;
        if(last.kind==="torch"&&(m=t.match(/^(?:turn|switch) it (on|off)(?: again)?$/i)))t=`turn ${m[1]} the flashlight`;
        else if(/^(again|do (?:that|it) again|one more time|repeat that)$/i.test(t))t=last.text;
        else if(last.kind==="volume"&&/^(more|even more|a (?:bit|little) more|higher|lower)$/i.test(t))t=/lower/i.test(t)?"volume down":last.text;
      }
      // "turn on the flashlight and open YouTube"; never split words that are being saved or sent
      const parts=/^(text|message|send|tell|note|remember|remind|add|create|make|generate|save|write|search|google)\b/i.test(t)?[t]:t.split(/\s+(?:and then|then|and)\s+(?=(?:open|turn|set|call|volume|start|switch)\b)/i);
      const replies=[];
      for(const part of parts){
        const reply=run(part);
        if(reply===null){if(parts.length===1)return null;replies.push(`I couldn't do “${part}”.`);continue}
        const kind=/flashlight|torch/i.test(part)?"torch":/volume|louder|quieter/i.test(part)?"volume":"other";
        if(!/^(again|never ?mind|thank|hello|hi)/i.test(part))last={kind,text:part,when:now};
        replies.push(reply);
      }
      return replies.join(" ");
    }
  };
})();
