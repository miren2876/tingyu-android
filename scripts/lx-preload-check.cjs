'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const zlib=require('node:zlib');
const {run}=require('./mf-harness.cjs');
const preload=fs.readFileSync(path.join(__dirname,'../web/sandbox/lx/user-api-preload.js'),'utf8');
const url='https://media.example.com/fixture.wav';
const info="{sources:{wy:{actions:['musicUrl','lyric'],qualitys:['flac','128k']}}}";
function setup(){
  const signals=[];
  const context=vm.createContext({
    __lx_native_call__: (_key,signal,raw)=>signals.push([signal,JSON.parse(raw)]),
    __lx_native_call__set_timeout: ()=>{},
    __lx_native_call__utils_zlib: (kind,raw)=>{
      try{
        const bytes=Buffer.from(JSON.parse(raw));
        return JSON.stringify([...zlib[kind==='deflate'?'deflateSync':'inflateSync'](bytes)]);
      }catch{return 'null';}
    },
  });
  vm.runInContext(preload,context);context.lx_setup('fixture','lx','LX','','','','','');
  return {context,signals};
}
async function isolate(code){
  const {context,signals}=setup();
  vm.runInContext(code,context);
  const args={requestKey:'local',data:{source:'wy',action:'musicUrl',info:{type:'flac',musicInfo:{id:'fixture'}}}};
  context.__lx_native__('fixture','request',JSON.stringify(args));
  await new Promise(resolve=>setImmediate(resolve));
  assert.ok(signals.find(([kind,payload])=>kind==='init'&&payload.status&&payload.info.sources.wy), 'music source admitted');
  return signals.find(([kind])=>kind==='response')?.[1];
}
(async()=>{
  for(const handler of [`()=>${JSON.stringify(url)}`,`async()=>${JSON.stringify(url)}`,`async()=>{
    const input=lx.utils.buffer.from('fixture');
    const zipped=await new Promise((yes,no)=>lx.utils.zlib.deflate(input,(error,value)=>error?no(error):yes(value)));
    const back=await new Promise((yes,no)=>lx.utils.zlib.inflate(zipped,(error,value)=>error?no(error):yes(value)));
    if(back.toString()!=='fixture')throw Error('wrong bytes');
    return ${JSON.stringify(url)};
  }`]){
    const code=`lx.on('request',${handler});lx.send('inited',${info});`;
    const actual=await isolate(code);
    const worker=await run(code,'play',{provider:'wy',quality:'flac',item:{id:'fixture'},exact:true},
      {mode:'lx',respond:()=>{throw Error('unexpected network fixture request');}});
    assert.equal(worker.value?.url,url,worker.error);
    assert.equal(actual?.status,true);
    assert.equal(actual.result.data.url,worker.value.url);
    assert.equal(actual.result.data.type,worker.value.type);
  }
  const lyricCode=`lx.on('request',async ({action})=>action==='lyric'?{lyric:'[00:01]fixture',tlyric:'[00:01]translation'}:${JSON.stringify(url)});lx.send('inited',${info});`;
  const {context:lyricContext,signals:lyricSignals}=setup();
  vm.runInContext(lyricCode,lyricContext);
  lyricContext.__lx_native__('fixture','request',JSON.stringify({requestKey:'lyric',data:{source:'wy',action:'lyric',info:{type:'128k',musicInfo:{id:'fixture'}}}}));
  await new Promise(resolve=>setImmediate(resolve));
  const lyricResponse=lyricSignals.find(([kind])=>kind==='response')?.[1];
  const lyricWorker=await run(lyricCode,'lyric',{provider:'wy',item:{id:'fixture'}},{mode:'lx',respond:()=>{throw Error('unexpected network fixture request');}});
  assert.equal(lyricWorker.value.text,'[00:01]fixture',lyricWorker.error);
  assert.equal(lyricResponse?.result?.data?.lyric,lyricWorker.value.text);
  assert.equal(lyricResponse?.result?.data?.tlyric,lyricWorker.value.translation);
  const invalid=await isolate(`lx.on('request',async()=>{await lx.utils.zlib.inflate([1,2,3]);return ${JSON.stringify(url)};});lx.send('inited',${info});`);
  assert.equal(invalid?.status,false,'invalid data must not appear successful');
  const {context,signals}=setup();
  vm.runInContext(`lx.on('request',()=>${JSON.stringify(url)});lx.send('inited',{status:false,sources:{wy:{actions:['musicUrl']}}});`,context);
  assert.equal(signals.find(([kind])=>kind==='init')?.[1].status,false,'failed initialization is not an initialized source');
  console.log('PASS isolated LX preload: matches Worker for sync, promise, compressed and failed fixture paths.');
})().catch(err=>{console.error(err);process.exitCode=1;});
