'use strict';
const assert=require('node:assert/strict');
const {run}=require('./mf-harness.cjs');
(async()=>{
 const code=`const axios=require('axios');module.exports={platform:'contract',search(){return {data:[]}},async getMediaSource(){
  if(!axios.interceptors||!axios.AxiosError)throw Error('not real axios');
  const c=axios.create({baseURL:'https://media.example.com',timeout:1500});
  const r=await c.get('/bytes',{params:{a:['x','y']},headers:{Range:'bytes=0-3'},responseType:'arraybuffer'});
  const b=new Uint8Array(r.data);if(b.length!==4||b[0]!==255||b[3]!==128)throw Error('binary lost');
  if(r.headers['content-range']!=='bytes 0-3/100'||r.status!==206)throw Error('headers lost');
  const t=await c.get('/text',{responseType:'text'});if(t.data!=='{"a":1}')throw Error('text was parsed');
  try{await c.get('/error');throw Error('status accepted');}catch(e){if(!axios.isAxiosError(e)||e.response.status!==403||e.response.data.message!=='no')throw e;}
  return {url:'https://media.example.com/pass.mp3'};
 }};`;
 const r=await run(code,'play',{item:{}},{respond:v=>{
  if(v.url.includes('/bytes')){assert.ok(v.url.includes('a[]=' )||v.url.includes('a%5B%5D='));assert.equal(v.headers.range,'bytes=0-3');return {status:206,bodyBase64:Buffer.from([255,0,10,128]).toString('base64'),headers:{'content-range':'bytes 0-3/100'}};}
  if(v.url.includes('/error'))return {status:403,body:'{"message":"no"}'};
  return {status:200,body:'{"a":1}'};
 }});
 assert.equal(r.error,undefined,r.error);assert.equal(r.value.url,'https://media.example.com/pass.mp3');
 const fixture=`module.exports={platform:'qishui',supportedSearchType:['sheet'],search(q,page,type){
  if(type!=='sheet'||this.platform!=='qishui')throw Error('wrong plugin method or type');
  return {data:[{id:7,title:'歌单',platform:'wrong'}]};
 },getMusicSheetInfo(item){return {sheetItem:{title:'原歌单',coverImg:'https://cdn.example.com/album.jpg'},musicList:[null,{title:'missing id'},{id:42,title:'同一首',artwork:'https://cdn.example.com/song.jpg',extra:{mediaId:'exact-42',data:'x'.repeat(9000)}}]};},
 getArtistWorks(){return {data:[{id:'artist-song',title:'歌手曲目',artwork:'https://cdn.example.com/artist.jpg'}]};},
 getMediaSource(item,quality){if(item.id!=='42'||item.platform!==this.platform||item.extra.mediaId!=='exact-42'||item.extra.data.length!==9000||quality!=='super')throw Error('wrong raw item');
 return {url:'https://media.example.com/play',cek:'a'.repeat(32),headers:{'user-agent':'probe'}};}};`;
 const list=(await run(fixture,'search',{query:'列表',type:'playlist'})).value.rows[0];
 assert.equal(list.id,'7');assert.equal(list.platform,'qishui');
 const detail=(await run(fixture,'entity',{item:list,type:'playlist'})).value;
 assert.equal(detail.rows.length,1);assert.equal(detail.cover,'https://cdn.example.com/album.jpg');
 assert.equal(detail.rows[0].artwork,'https://cdn.example.com/song.jpg');
 const artist=(await run(fixture,'entity',{item:{id:'a'},type:'artist'})).value.rows[0];
 assert.equal(artist.platform,'qishui');assert.equal(artist.id,'artist-song');
 const play=(await run(fixture,'play',{item:detail.rows[0],quality:'super'})).value;
 assert.equal(play.cek,'a'.repeat(32));assert.equal(play.headers['user-agent'],'probe');
 const variables=`const field=env.getUserVariables().cookie||'';const check=()=>{if(field!==(env.userVariables.cookie||'')||field!==(process.env.getUserVariables().cookie||''))throw Error('inconsistent variable APIs');return field?'configured':'anonymous';};
 module.exports={platform:'variables',userVariables:[{key:'cookie',name:'会话',hint:'可选'}],search(){return {data:[{id:1,title:check()}]};},getArtistWorks(){return {data:[{id:1,title:check()}]};},getLyric(){return {rawLrc:check()};},getMediaSource(){return {url:'https://media.example.com/'+check()};}};`;
 const settings={vars:{cookie:'fake-answer-qa'},respond(){throw Error('unexpected network');}};
 assert.deepEqual((await run(variables,'inspect')).value.vars,[{key:'cookie',name:'会话',hint:'可选'}]);
 assert.equal((await run(variables,'search',{},settings)).value.rows[0].title,'configured');
 assert.equal((await run(variables,'entity',{type:'artist',item:{id:'a'}},settings)).value.rows[0].title,'configured');
 assert.equal((await run(variables,'lyric',{item:{}},settings)).value.text,'configured');
 assert.equal((await run(variables,'play',{item:{}},settings)).value.url,'https://media.example.com/configured');
 assert.equal((await run(variables,'search')).value.rows[0].title,'anonymous');
 console.log('PASS bundled axios and MusicFree search, detail, playback, lyrics, CEK and per-job variables');
})().catch(e=>{console.error(e);process.exitCode=1;});
