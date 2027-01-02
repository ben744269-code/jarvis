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
    return sum(t);
  };
})();
