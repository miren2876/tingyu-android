'use strict';
const assert=require('node:assert/strict');
const {readFileSync}=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const src=readFileSync(path.join(__dirname,'../web/sandbox/worker.js'),'utf8');
const {run}=require('./mf-harness.cjs');
function execute(mode,op,code,args={},capture=null,vars=null){
  return run(code,op,args,{mode,vars,respond:value=>{
    if(capture)capture.push(value);
    assert.match(value.url,/^https:\/\/media\.example\.com\//);
    return {status:200,headers:{'content-type':'application/json'},body:'{"answer":"stub"}'};
  }});
}
(async()=>{
  const mf=`const axios=require('axios');module.exports={platform:'验收音源',async search(q){const r=await axios.get('https://media.example.com/search',{params:{q}});return {data:[{id:'one',title:r.data.answer}]};}, getMediaSource(){return {url:'https://media.example.com/demo.mp3'};},getLyric(){return {rawLrc:'[00:01]自测歌词'};}};`;
  const info=await execute('musicfree','inspect',mf);assert.equal(info.value.name,'验收音源');assert.equal(info.value.lyric,true);
  assert.equal((await execute('musicfree','search',mf,{query:'样例'})).value.rows[0].title,'stub');
  assert.equal((await execute('musicfree','play',mf)).value.url,'https://media.example.com/demo.mp3');
  assert.equal((await execute('musicfree','lyric',mf)).value.text,'[00:01]自测歌词');
  const lx=`/** @name 验收 LX */\nlx.on(lx.EVENT_NAMES.request, ({source,action,info})=>{if(source!=='demo'||info.musicInfo.id!=='song'||info.type!=='128k')throw Error('unexpected request');return action==='musicUrl'?'https://media.example.com/demo.mp3':{lyric:'[00:01]样例'};});lx.send(lx.EVENT_NAMES.inited,{sources:{demo:{name:'例子',actions:['musicUrl','lyric'],qualitys:['128k']}}});`;
  assert.equal((await execute('lx','inspect',lx)).value.providers[0].key,'demo');
  assert.equal((await execute('lx','play',lx,{provider:'demo',item:{id:'song'}})).value.url,'https://media.example.com/demo.mp3');
  assert.equal((await execute('lx','lyric',lx,{provider:'demo',item:{id:'song'}})).value.text,'[00:01]样例');
  assert.match((await execute('lx','play',lx,{provider:'other',item:{}})).error,/不支持所选平台/);
  const tiers=`lx.on('request',({source,info})=>{if(source==='first'&&info.type==='flac')throw Error('no lossless');return 'https://media.example.com/'+source+'-'+info.type+'.mp3';});lx.send('inited',{sources:{first:{actions:['musicUrl'],qualitys:['flac','128k']},second:{actions:['musicUrl'],qualitys:['flac']}}});`;
  const strict=await execute('lx','play',tiers,{provider:'first',fallback:['second'],quality:'flac',item:{},exact:true});
  assert.match(strict.error,/no lossless/,'strict worker must neither downgrade nor switch provider');
  assert.equal((await execute('lx','play',tiers,{provider:'first',quality:'flac',item:{}})).value.url,'https://media.example.com/first-128k.mp3','existing checks still allow legacy fallback');
  const compat=`if(typeof global!=='undefined')throw Error('node global leaked into lx sandbox');
lx.on('request',async ({source})=>{
    if(source!=='compat')throw Error('bad source');
    const hex=lx.utils.buffer.from('ab','hex').toString('hex');
    const joined=lx.utils.buffer.bufToString(lx.utils.buffer.concat([lx.utils.buffer.from('a'),lx.utils.buffer.from('b')]),'utf8');
    const roundtrip=await new Promise((ok,no)=>{
      lx.utils.zlib.deflate(lx.utils.buffer.from('hello'),(e,packed)=>{
        if(e)return no(e);
        lx.utils.zlib.inflate(packed,(e2,back)=>e2?no(e2):ok(back.toString('utf8')));
      });
    });
    const handle=lx.request('https://media.example.com/j',{},()=>{});
    const parsed=await new Promise((ok,no)=>lx.request('https://media.example.com/j',{},(e,r)=>{if(e)return no(e);ok(r&&r.body&&r.body.answer);}));
    if(hex!=='ab'||joined!=='ab'||roundtrip!=='hello'||typeof handle?.abort!=='function'||parsed===undefined)throw Error('compat mismatch '+JSON.stringify({hex,joined,roundtrip,abortable:typeof handle?.abort,parsed:parsed===undefined?null:parsed}));
    return 'https://media.example.com/compat.mp3';
  });lx.send('inited',{sources:{compat:{actions:['musicUrl'],qualitys:['128k']}}});`;
  assert.equal((await execute('lx','play',compat,{provider:'compat',item:{}})).value.url,'https://media.example.com/compat.mp3','zlib roundtrip, Buffer helpers, abort handle and parsed JSON body behave like lx-music');
  const failedInit=`lx.send('inited',{status:false,msg:'签名不可用'});`;
  assert.match((await execute('lx','play',failedInit,{provider:'x',item:{}})).error,/签名不可用/,'a script reporting init failure surfaces its message');
  const varProbe=`if(typeof getUserVariables!=='function'||getUserVariables().sessionid!=='abc'||!global.userVariables||global.userVariables.sessionid!=='abc')throw Error('musicfree user variables missing');module.exports={platform:'v',async search(){return {data:[]};},getMediaSource(){return {url:'https://media.example.com/a.mp3'};}};`;
  assert.equal((await execute('musicfree','inspect',varProbe,{},null,{sessionid:'abc'})).value.name,'v','musicfree plugins receive their user variables');
  assert.match((await execute('musicfree','inspect',"require('child_process')")).error,/暂不支持/);
  assert.match((await execute('json','inspect','module.exports = {"format":"tingyu-sources-v1","tracks":[]}')).error,/只支持已确认的音源插件/);
  assert.match((await execute('unknown','inspect','throw Error("must not run")')).error,/只支持已确认的音源插件/);
  const headSent=[];
  await execute('lx','play',`lx.on('request',async()=>{await new Promise((ok,no)=>lx.request('https://media.example.com/probe',{method:'head'},e=>e?no(e):ok()));return 'https://media.example.com/demo.mp3';});lx.send('inited',{sources:{demo:{actions:['musicUrl'],qualitys:['128k']}}});`,{provider:'demo',item:{}},headSent);
  assert.equal(headSent.at(-1).method,'HEAD','LX HEAD requests must not be turned into downloads');
  const sent=[];
  const posted=await execute('musicfree','search',`const axios=require('axios');module.exports={platform:'p',async search(){const r=await axios.post('https://media.example.com/api',{a:1},{headers:{'User-Agent':'lx-music','Cookie':'secret=1','Authorization':'Bearer x'}});return {data:[{id:'one',title:String(r.data.answer)}]};},getMediaSource(){return {url:'https://media.example.com/a.mp3',headers:{'User-Agent':'lx-music','Cookie':'nope'}};}};`,{},sent);
  assert.equal(posted.value.rows.length,1);
  assert.equal(sent[0].method,'POST');
  assert.equal(sent[0].body,'{"a":1}');
  assert.equal(sent[0].headers['user-agent'],'lx-music');
  assert.equal(sent[0].headers.cookie,'secret=1','plugin Cookie header is forwarded for platform auth');
  assert.ok(!('authorization' in sent[0].headers),'authorization header never forwarded');
  const media=await execute('musicfree','play',`module.exports={platform:'p',search(){return {data:[]}},getMediaSource(){return {url:'https://media.example.com/a.mp3',headers:{'User-Agent':'lx-music','Cookie':'nope'}};}};`);
  assert.equal(media.value.headers['user-agent'],'lx-music');
  assert.equal(media.value.headers.cookie,'nope','plugin media Cookie header is kept');
  console.log('PASS: MusicFree search/play/lyrics, LX events, POST headers, zlib/Buffer/abort/JSON parity, init failure, data-only routing and rejected dependencies.');
})().catch(e=>{console.error(e);process.exitCode=1;});
