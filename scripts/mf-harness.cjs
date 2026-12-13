'use strict';
const fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const root=path.resolve(__dirname,'../web/sandbox');
const worker=fs.readFileSync(path.join(root,'worker.js'),'utf8');
function run(code,op,args={},options={}){
 const requests=[],logs=[],timers=new Set(),controllers=new Set();
 let finish,deadline,closed=false;
 const result=new Promise(resolve=>{finish=v=>{if(closed)return;closed=true;clearTimeout(deadline);for(const t of timers){clearTimeout(t);clearInterval(t);}for(const c of controllers)c.abort();resolve({...v,requests,logs});};});
 const setTimer=(fn,ms,...a)=>{const t=setTimeout(fn,ms,...a);timers.add(t);return t;};
 const self={postMessage(raw){
  const v=JSON.parse(raw);if(v.type==='console'){logs.push(v.text);return;}if(v.type!=='http'){finish(v);return;}
  const rec={host:new URL(v.url).host,method:v.method,status:0,bytes:0};requests.push(rec);
  const controller=new AbortController();controllers.add(controller);
  const respond=r=>{if(!closed)self.onmessage({data:JSON.stringify({type:'http-result',key:v.key,...r})});};
  Promise.resolve().then(async()=>{
   if(options.respond)return options.respond(v);
   const response=await fetch(v.url,{method:v.method,headers:v.headers,body:v.method==='POST'?v.body:undefined,redirect:'follow',signal:controller.signal});
   const bytes=Buffer.from(await response.arrayBuffer());rec.status=response.status;rec.bytes=bytes.length;
   if(bytes.length>4*1024*1024)throw Error('response limit');
   return {status:response.status,headers:Object.fromEntries(response.headers),url:response.url,bytes:bytes.length,
    ...(v.binary?{bodyBase64:bytes.toString('base64')}:{body:bytes.toString('utf8')})};
  }).then(respond,e=>{rec.error=e.message;respond({error:e.message});}).finally(()=>controllers.delete(controller));
 }};
 const ctx=vm.createContext({self,location:{href:'https://tingyu-source.invalid/worker.js'},navigator:{userAgent:'TingyuTest'},URL,URLSearchParams,Blob,Response,TextEncoder,TextDecoder,DecompressionStream,CompressionStream,atob,btoa,crypto:require('node:crypto').webcrypto,setTimeout:setTimer,clearTimeout,setInterval:(fn,ms)=>{const t=setInterval(fn,ms);timers.add(t);return t;},clearInterval,queueMicrotask});
 ctx.importScripts=n=>{if(!['mf-libs.js','crypto-js.js','he.js'].includes(n))throw Error('unexpected script');vm.runInContext(fs.readFileSync(path.join(root,n),'utf8'),ctx,{timeout:8000});};
 deadline=setTimeout(()=>finish({error:'harness timeout'}),options.timeout||35000);
 try{vm.runInContext(worker,ctx,{timeout:10000});self.onmessage({data:JSON.stringify({mode:options.mode||'musicfree',op,code,args,vars:options.vars||{}})});}catch(e){finish({error:e.message});}
 return result;
}
module.exports={run};
