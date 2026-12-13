'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const root=path.resolve(__dirname,'../web/sandbox');
function execute(code,mode='musicfree',op='inspect',args={}){return new Promise((resolve,reject)=>{
 const timer=setTimeout(()=>reject(Error('Plugin timeout')),10000);
 const self={postMessage(raw){const result=JSON.parse(raw);if(result.type==='console')return;if(result.type==='http'){clearTimeout(timer);reject(Error('Unexpected network during inspection'));return;}clearTimeout(timer);resolve(result);}};
 const ctx=vm.createContext({self,location:{href:'https://media.example.com/worker.js'},navigator:{userAgent:'TingyuTest'},URL,URLSearchParams,TextEncoder,TextDecoder,atob,btoa,crypto,Blob,Response,CompressionStream,DecompressionStream});
 ctx.importScripts=(name)=>{assert.ok(['crypto-js.js','he.js','mf-libs.js'].includes(name));vm.runInContext(fs.readFileSync(path.join(root,name),'utf8'),ctx,{timeout:3000});};
 vm.runInContext(fs.readFileSync(path.join(root,'worker.js'),'utf8'),ctx,{timeout:3000});self.onmessage({data:JSON.stringify({code,mode,op,args})});
});}
(async()=>{
 const fixture=`const c=require('crypto-js'),he=require('he'),day=require('dayjs'),qs=require('qs'),big=require('big-integer'),cheerio=require('cheerio'),axios=require('axios');if(typeof axios.create!=='function'||!axios.interceptors||typeof axios.interceptors.request.use!=='function')throw Error('axios semantics missing');if(day('2026-12-09').format('YYYY-MM-DD')!=='2026-12-09'||qs.stringify({a:1})!=='a=1'||big(2).pow(10).toString()!=='1024'||typeof cheerio.load!=='function')throw Error('mf libs missing');module.exports={platform:'dep-test',search(){return {data:[]}},getMediaSource(){return {url:'https://example.org/a.mp3'}},version:c.MD5('abc').toString(),getLyric(){return {rawLrc:he.decode('A &amp; B &#x4e2d;')}}};`;
 assert.equal((await execute(fixture)).value.version,'900150983cd24fb0d6963f7d28e17f72');
 assert.equal((await execute(fixture,'musicfree','lyric')).value.text,'A & B 中');
 const routing=`module.exports={platform:'qq',search(q){return {data:[{id:'plugin-id',title:'目标歌',artist:'歌手',duration:200,extra:{mediaMid:'private-id'}}]}},getMediaSource(item,quality){if(item.extra.mediaMid!=='private-id')throw Error('lost raw fields');return {url:'https://example.org/'+quality+'.mp3'};}};`;
 const found=(await execute(routing,'musicfree','search',{query:'目标歌 歌手'})).value.rows[0];
 for(const quality of ['low','standard','high','super'])assert.equal((await execute(routing,'musicfree','play',{item:found,quality})).value.url,'https://example.org/'+quality+'.mp3');
 assert.match((await execute(routing,'musicfree','play',{item:{id:'wrong'}})).error,/mediaMid|undefined/);
 const dir=process.argv[2];if(dir)for(const file of fs.readdirSync(dir).filter(x=>x.endsWith('.plugin.js'))){const r=await execute(fs.readFileSync(path.join(dir,file),'utf8'));assert.ok(r.value?.platform,`${file}: ${r.error}`);console.log('INSPECT PASS '+file+' '+r.value.platform);}
 console.log('PASS bundled crypto-js/he, sandbox dependencies'+(dir?', seven supplied subscription plugins':''));
})().catch(e=>{console.error(e);process.exitCode=1;});
