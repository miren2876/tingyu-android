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
    // 聚合源会按平台×音质逐个试后端，几十次请求很正常；12 秒必然掐断。
    const timer=setTimeout(()=>done(JSON.stringify({error:'音源脚本运行超时。'})),60000);
    worker.onmessage=({data})=>{
      if(typeof data!=='string'||data.length>2*1024*1024) { done(JSON.stringify({error:'脚本返回的数据过大。'})); return; }
      let message;
      try { message=JSON.parse(data); } catch { done(JSON.stringify({error:'脚本返回无效。'})); return; }
      // http 与 console 都是中转消息，必须继续放行；只有真正的结果才结束 worker。
      if(message && (message.type==='http'||message.type==='console')) port.postMessage(data);
      else done(data);
    };
    worker.onerror=()=>done(JSON.stringify({error:'音源脚本无法运行。'}));
    port.onmessage=({data})=>{if(!finished)worker.postMessage(data);};
    worker.postMessage(event.data);
  },{once:true});
})();
