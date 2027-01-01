// Punjabi (Gurmukhi). Turns what was said into the app's English commands and answers in Punjabi.
(function(){
  // the recogniser writes the same word several ways: ignore nukta, addak and tippi/bindi differences
  const spell=s=>s.normalize("NFD").replace(/[\u0A3C\u0A71]/g,"").replace(/\u0A70/g,"\u0A02");
  const fold=s=>spell(s).replace(/[।॥.?!,]+/g," ").replace(/\s+/g," ").trim();
  const rx=s=>new RegExp(spell(s),"i");
  const whole=s=>new RegExp("^(?:"+spell(s)+")$","i");
  const NUM={"ਇਕ":1,"ਦੋ":2,"ਤਿੰਨ":3,"ਚਾਰ":4,"ਪੰਜ":5,"ਛੇ":6,"ਸੱਤ":7,"ਅੱਠ":8,"ਨੌਂ":9,"ਦਸ":10,"ਪੰਦਰਾਂ":15,"ਵੀਹ":20,"ਤੀਹ":30,"ਸੱਠ":60};
  const NUMS=Object.fromEntries(Object.entries(NUM).map(([k,v])=>[fold(k),v]));
  const APPS=Object.fromEntries(Object.entries({"ਯੂਟਿਊਬ":"youtube","ਯੂ ਟਿਊਬ":"youtube","ਫੇਸਬੁੱਕ":"facebook","ਵਟਸਐਪ":"whatsapp","ਵਟਸਐੱਪ":"whatsapp","ਵਾਟਸਐਪ":"whatsapp","ਕੈਮਰਾ":"camera","ਮੈਸੇਂਜਰ":"messenger","ਇੰਸਟਾਗ੍ਰਾਮ":"instagram","ਗੂਗਲ":"google","ਨਕਸ਼ੇ":"maps","ਮੈਪ":"maps","ਸਪੋਟੀਫਾਈ":"spotify","ਟਿਕਟੌਕ":"tiktok","ਜੀਮੇਲ":"gmail","ਕ੍ਰੋਮ":"chrome","ਸੈਟਿੰਗ":"settings","ਸੈਟਿੰਗਜ਼":"settings","ਗੈਲਰੀ":"gallery","ਕੈਲਕੂਲੇਟਰ":"calculator","ਘੜੀ":"clock","ਫ਼ੋਨ":"phone","ਸੁਨੇਹੇ":"messages"}).map(([k,v])=>[fold(k),v]));

  const digits=s=>s.replace(/[੦-੯]/g,d=>"੦੧੨੩੪੫੬੭੮੯".indexOf(d));
  // written out here because not every phone carries Punjabi date names
  const DAYS="ਐਤਵਾਰ ਸੋਮਵਾਰ ਮੰਗਲਵਾਰ ਬੁੱਧਵਾਰ ਵੀਰਵਾਰ ਸ਼ੁੱਕਰਵਾਰ ਸ਼ਨੀਵਾਰ".split(" ");
  const MONTHS="ਜਨਵਰੀ ਫ਼ਰਵਰੀ ਮਾਰਚ ਅਪ੍ਰੈਲ ਮਈ ਜੂਨ ਜੁਲਾਈ ਅਗਸਤ ਸਤੰਬਰ ਅਕਤੂਬਰ ਨਵੰਬਰ ਦਸੰਬਰ".split(" ");
  const clock=d=>`${d.getHours()%12||12}:${String(d.getMinutes()).padStart(2,"0")}`;
  const today=d=>`${DAYS[d.getDay()]}, ${d.getDate()} ${MONTHS[d.getMonth()]}`;
  const OK="ਠੀਕ ਹੈ ਜੀ।";
  // what the phone answered, in Punjabi; anything unexpected is passed on as it is
  const said=r=>r===null?null:/^(Opening|Timer set|Done|Noted|Searching)/.test(r)?OK:/^Light on/.test(r)?"ਟਾਰਚ ਚਾਲੂ ਹੈ ਜੀ।":/^Light off/.test(r)?"ਟਾਰਚ ਬੰਦ ਹੈ ਜੀ।":/^Press call/.test(r)?"ਕਾਲ ਦਾ ਬਟਨ ਦਬਾਓ ਜੀ।":/^Press send/.test(r)?"ਭੇਜਣ ਵਾਲਾ ਬਟਨ ਦਬਾਓ ਜੀ।":r;

  const listIt=kind=>{
    const found=items.filter(x=>x.kind===kind&&!x.done).map(x=>x.text),word=kind==="task"?"ਕੰਮ":"ਨੋਟ";
    return found.length?`${found.length} ${word} ਹਨ ਜੀ: ${found.slice(-5).join("। ")}।`:`ਕੋਈ ${word} ਨਹੀਂ ਹੈ ਜੀ।`;
  };
  const keepIt=(kind,text)=>{save({id:newId(),kind,text});return kind==="memory"?"ਯਾਦ ਰੱਖਾਂਗਾ ਜੀ।":kind==="note"?"ਨੋਟ ਕਰ ਲਿਆ ਜੀ।":"ਕੰਮ ਜੋੜ ਦਿੱਤਾ ਜੀ।"};
  const please="(?: ਜੀ| ਜਰਾ| ਪਲੀਜ਼)*";
  const DO="(?:ਕਰੋ|ਕਰ|ਕਰ ਦਿਓ|ਕਰ ਦੇ|ਕਰ ਦਿਉ|ਕਰਦੇ)";

  const RULES=[
    [whole("(?:ਸਤਿ ਸ੍ਰੀ ਅਕਾਲ|ਸਤ ਸ੍ਰੀ ਅਕਾਲ|ਨਮਸਤੇ|ਹੈਲੋ)"+please),()=>"ਸਤਿ ਸ੍ਰੀ ਅਕਾਲ ਜੀ।"],
    [rx("(?:ਕੀ ਹਾਲ|ਕਿਵੇਂ ਹੋ|ਕਿੱਦਾਂ)"),()=>"ਮੈਂ ਚੜ੍ਹਦੀ ਕਲਾ ਵਿੱਚ ਹਾਂ ਜੀ।"],
    [rx("(?:ਧੰਨਵਾਦ|ਸ਼ੁਕਰੀਆ|ਮਿਹਰਬਾਨੀ)"),()=>"ਕੋਈ ਗੱਲ ਨਹੀਂ ਜੀ।"],
    [rx("ਟਾਈਮਰ"),t=>{
      const m=t.match(rx("(\\d+) ?(ਸਕਿੰਟ|ਮਿੰਟ|ਘੰਟ)"));
      if(!m)return "ਕਿੰਨੇ ਮਿੰਟ ਦਾ ਟਾਈਮਰ ਜੀ?";
      const unit=fold(m[2])===fold("ਸਕਿੰਟ")?"second":fold(m[2])===fold("ਮਿੰਟ")?"minute":"hour";
      return said(Native.run(`set a timer for ${m[1]} ${unit}s`));
    }],
    [rx("(?:ਸਮਾਂ|ਟਾਈਮ).*(?:ਕੀ|ਦੱਸ|ਹੋਇਆ)|ਕਿੰਨੇ ਵੱਜ"),()=>"ਹੁਣ "+clock(new Date())+" ਵੱਜੇ ਹਨ ਜੀ।"],
    [rx("(?:ਤਾਰੀਖ|ਤਰੀਕ|ਕਿਹੜਾ ਦਿਨ|ਕੀ ਦਿਨ)"),()=>"ਅੱਜ "+today(new Date())+" ਹੈ ਜੀ।"],
    [rx("ਬੈਟਰੀ"),()=>{const r=battery?Math.round(battery.level*100):(Native.run("battery")||"").match(/\d+/)?.[0];return r===undefined?"ਬੈਟਰੀ ਪੜ੍ਹੀ ਨਹੀਂ ਜਾ ਸਕੀ ਜੀ।":`ਬੈਟਰੀ ${r} ਪ੍ਰਤੀਸ਼ਤ ਹੈ ਜੀ।`}],
    [rx("(?:ਟਾਰਚ|ਫਲੈਸ਼ਲਾਈਟ|ਬੱਤੀ)"),t=>said(Native.run(rx("ਬੰਦ|ਬੁਝਾ").test(t)?"turn off the flashlight":"turn on the flashlight"))],
    [rx("(?:ਆ|ਅ)ਵਾਜ਼.*(?:ਵਧਾ|ਉੱਚੀ)"),()=>said(Native.run("volume up"))],
    [rx("(?:ਆ|ਅ)ਵਾਜ਼.*(?:ਘਟਾ|ਘੱਟ|ਹੌਲੀ|ਨੀਵੀਂ)"),()=>said(Native.run("volume down"))],
    [rx("(?:ਮੀਨੂ|ਮੈਨਿਊ).*ਬੰਦ"),()=>{control("close menu");return OK}],
    [rx("(?:ਮੀਨੂ|ਮੈਨਿਊ)"),()=>{control("open menu");return "ਇਹ ਰਿਹਾ ਮੀਨੂ ਜੀ।"}],
    [whole("(?:ਮਾਈਕ ਬੰਦ "+DO+"|ਸੁਣਨਾ ਬੰਦ "+DO+")"+please),()=>{control("mic off");return OK}],
    [whole("(?:ਮੇਰੇ )?ਕੰਮ (?:ਦੱਸੋ|ਪੜ੍ਹੋ|ਕੀ ਹਨ|ਸੁਣਾਓ)"+please),()=>listIt("task")],
    [whole("(?:ਮੇਰੇ )?ਨੋਟ(?:ਸ)? (?:ਦੱਸੋ|ਪੜ੍ਹੋ|ਕੀ ਹਨ|ਸੁਣਾਓ)"+please),()=>listIt("note")],
    [whole("(?:ਨਵਾਂ )?ਕੰਮ (?:ਜੋੜੋ|ਲਿਖੋ|ਸ਼ਾਮਲ ਕਰੋ) (.+)"),(t,m)=>keepIt("task",m[1])],
    [whole("(.+?) (?:ਨੂੰ )?(?:ਕੰਮਾਂ|ਕੰਮ) (?:ਵਿੱਚ|ਚ) (?:ਜੋੜੋ|ਲਿਖੋ|ਪਾਓ|ਸ਼ਾਮਲ ਕਰੋ)"+please),(t,m)=>keepIt("task",m[1])],
    [whole("(?:ਨੋਟ ਕਰੋ|ਨੋਟ ਲਿਖੋ|ਲਿਖ ਲਓ) (?:ਕਿ )?(.+)"),(t,m)=>keepIt("note",m[1])],
    [whole("(?:ਯਾਦ ਰੱਖੋ|ਯਾਦ ਰੱਖਣਾ) (?:ਕਿ )?(.+)"),(t,m)=>keepIt("memory",m[1])],
    // Punjabi puts the action last: "ਮਾਂ ਨੂੰ ਕਾਲ ਕਰੋ", "ਯੂਟਿਊਬ ਖੋਲ੍ਹੋ"
    [whole("(.+?) ਨੂੰ (?:ਕਾਲ|ਫ਼ੋਨ) (?:"+DO+"|ਲਾਓ|ਲਗਾਓ|ਲਾ ਦਿਓ)"+please),(t,m)=>said(Native.run("call "+m[1]))??"ਮੈਂ ਕਾਲ ਨਹੀਂ ਲਗਾ ਸਕਿਆ ਜੀ।"],
    [whole("(.+?) (?:ਖੋਲ(?:੍ਹ)?(?:ੋ| ਦਿਓ| ਦੇ| ਦਿਉ)?|ਚਲਾਓ|ਓਪਨ "+DO+")"+please),(t,m)=>{
      const app=APPS[fold(m[1])]||m[1];
      return said(Native.run("open "+app))??`ਮੈਨੂੰ ${m[1]} ਐਪ ਨਹੀਂ ਲੱਭੀ ਜੀ।`;
    }]
  ];

  const useLanguage=code=>{
    cfg.lang=code;keep();userStopped=false;
    if(dict){dict.stop();setTimeout(listen,400)}
  };

  window.Punjabi={
    has:t=>/[\u0A00-\u0A7F]/.test(t),
    active:()=>cfg.lang.startsWith("pa"),
    wake:/(?:(?:ਹੇ|ਹੈ|ਓਏ|ਹਾਏ|ਓਕੇ)\s+)?ਜਾਰ(?:ਵਿ|ਵੀ|ਵ)(?:ਸ਼|ਸ|ਜ਼|ਜ)[,।!?.]*/,
    stop:t=>whole("(?:ਜਾਰਵਿਸ )?(?:ਰੁਕੋ|ਰੁਕ ਜਾਓ|ਚੁੱਪ|ਚੁੱਪ ਕਰੋ|ਬਸ|ਬੱਸ)(?: ਜੀ| ਜਾਰਵਿਸ)?").test(fold(t)),
    // a Punjabi reply, "" when there is nothing to say, or null to carry on as usual
    handle(q){
      const en=q.toLowerCase().replace(/[.?!]+$/,"").trim();
      const t=digits(fold(q)).replace(/\S+/g,w=>NUMS[w]??w);
      if(/^(please )?(speak|talk|listen)( to me)?( in)? punjabi$|^punjabi( mode)?$/.test(en)||whole("ਪੰਜਾਬੀ (?:ਬੋਲੋ|ਵਿੱਚ ਬੋਲੋ)").test(t)){useLanguage("pa-IN");return "ਹੁਣ ਮੈਂ ਪੰਜਾਬੀ ਸੁਣਾਂਗਾ ਜੀ।"}
      if(/^(please )?(speak|talk|listen)( to me)?( in)? english$|^english( mode)?$/.test(en)||rx("(?:ਅੰਗਰੇਜ਼ੀ|ਇੰਗਲਿਸ਼) (?:ਵਿੱਚ )?(?:ਬੋਲ|ਸੁਣ)").test(t)){useLanguage("");return "Back to English, sir."}
      if(!this.has(q))return null;
      // matching ignores spelling marks, but what gets saved or looked up keeps them
      const original=q.replace(/[।॥.?!,]+/g," ").trim().split(/\s+/),words=t.split(" ");
      const asSaid=part=>{
        const w=part.split(" ");
        for(let i=0;i+w.length<=words.length;i++)if(words.slice(i,i+w.length).join(" ")===part)return original.slice(i,i+w.length).join(" ");
        return part;
      };
      for(const [pattern,act] of RULES){
        const m=t.match(pattern);
        if(m){const r=act(t,m.map((g,i)=>i&&g?asSaid(g):g));if(r!==null)return r}
      }
      return null;
    }
  };
})();
