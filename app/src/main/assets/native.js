// Stands in for the browser features the web version used, backed by the Android app.
(function(){
  const waiting={};let nextId=1,finalCb,partialCb,stateCb;
  const utterances={};let voiceList=null;
  window.SpeechSynthesisUtterance=function(text){this.text=text};
  const synth={
    speak(u){const id=String(nextId++);utterances[id]=u;Native.speak(id,u.text,u.voice?u.voice.name:"",u.rate||1,u.pitch||1)},
    cancel(){for(const k in utterances)delete utterances[k];Native.stopSpeech()},
    getVoices(){if(!voiceList||!voiceList.length)voiceList=JSON.parse(Native.voices());return voiceList},
    onvoiceschanged:null
  };
  Object.defineProperty(window,"speechSynthesis",{value:synth,configurable:true});
  window.__tts=(id,what)=>{const u=utterances[id];if(!u)return;if(what==="start")u.onstart&&u.onstart();else{delete utterances[id];what==="end"?u.onend&&u.onend():u.onerror&&u.onerror({error:"synthesis-failed"})}};
  window.__voices=()=>{voiceList=null;synth.onvoiceschanged&&synth.onvoiceschanged()};
  window.__final=(t,others)=>finalCb&&finalCb({text:t,alternatives:others||[]});
  window.__partial=t=>partialCb&&partialCb({text:t});
  window.__mic=(on,reason)=>stateCb&&stateCb({state:on?"listening":"idle",reason});
  window.__ai=(id,ok,text)=>{const w=waiting[id];if(!w)return;delete waiting[id];ok?w.yes(text):w.no({code:"app",message:text})};

  const load=()=>{try{return JSON.parse(localStorage.getItem("jarvis-db"))||{}}catch(e){return{}}};
  const write=d=>localStorage.setItem("jarvis-db",JSON.stringify(d));
  const apis={
    db:{collection:()=>({
      get:async()=>({docs:Object.values(load()).map(v=>({data:()=>v}))}),
      doc:id=>({set:async v=>{const d=load();d[id]=v;write(d)},delete:async()=>{const d=load();delete d[id];write(d)}})
    })},
    user:{id:async()=>"me"},
    downloads:{save:async({filename,data})=>window.__say(Native.saveFile(filename,data))},
    dictation:{start:async o=>Native.micStart(o&&o.language||""),stop:()=>Native.micStop(),
      onFinal:f=>finalCb=f,onPartial:f=>partialCb=f,onState:f=>stateCb=f},
    sample:{limits:async()=>({}),json:prompt=>new Promise((yes,no)=>{
      const id=String(nextId++);
      waiting[id]={yes:t=>{try{yes(JSON.parse(t.replace(/^```(json)?|```$/g,"").trim()))}catch(e){yes({say:t,actions:[]})}},no};
      Native.ask(id,prompt);
    })}
  };
  window.claude={use:async n=>apis[n]||null};
})();
