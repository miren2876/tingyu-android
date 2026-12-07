(() => {
  'use strict';
  addEventListener('message', event => {
    const port = event.ports[0];
    if (!port) return;
    const worker = new Worker('worker.js');
    let finished = false;
    const done = message => {
      if(finished)return;
      finished=true; clearTimeout(timer); worker.terminate();
      port.postMessage(message);
    };
    const timer=setTimeout(()=>done(JSON.stringify({error:'音源脚本运行超时。'})),12000);
    worker.onmessage=({data})=>{
      if(typeof data!=='string'||data.length>300000) { done(JSON.stringify({error:'脚本返回的数据过大。'})); return; }
      let message;
      try { message=JSON.parse(data); } catch { done(JSON.stringify({error:'脚本返回无效。'})); return; }
      if(message && message.type==='http') port.postMessage(data);
      else done(data);
    };
    worker.onerror=()=>done(JSON.stringify({error:'音源脚本无法运行。'}));
    port.onmessage=({data})=>{if(!finished)worker.postMessage(data);};
    worker.postMessage(event.data);
  },{once:true});
})();
