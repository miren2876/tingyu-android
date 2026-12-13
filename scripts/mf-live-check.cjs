'use strict';
// Opt-in network check for the original subscription files; no sessions or account cookies.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {run}=require('./mf-harness.cjs');
const [name='netease',type='music',quality='super']=process.argv.slice(2);
assert.match(name,/^(netease|qishui)$/);assert.match(type,/^(music|artist|playlist)$/);assert.match(quality,/^(super|high|standard|low)$/);
const dir=path.resolve('.build/mf-live/final');fs.mkdirSync(dir,{recursive:true});
const code=fs.readFileSync(`.build/hebi-src/musicfree-plugins-master/plugins/${name}-source.plugin.js`,'utf8');
const credit='云汐',title={music:'难言之隐',artist:'洛春赋',playlist:'离人赋'}[type];
const ident={netease:'netease_2161550992',qishui:{music:'qishui_7374855266792425523',artist:'qishui_7214190184404649988',playlist:'qishui_7163715426034124833'}[type]}[name];
(async()=>{
 const s=await run(code,'search',{query:type==='music'?`${title} ${credit}`:credit,type},{timeout:12000});
 assert.ok(s.value?.rows?.length,s.error||'empty search');
 let rows=s.value.rows,entity=null;
 console.log('SEARCH',name,type,rows.length,Math.max(...s.requests.map(r=>r.bytes),0)+' bytes');
 if(type!=='music'){
  for(const candidate of type==='artist'?rows.filter(row=>(row.name||row.title)===credit):rows.slice(0,3)){
   const d=await run(code,'entity',{item:candidate,type},{timeout:30000});
   if(d.value?.rows?.some(row=>row.id===ident)){entity={item:candidate,...d.value};rows=d.value.rows;break;}
  }
  assert.ok(entity,'expected recording not found in details');
  assert.ok(rows.every(row=>typeof row.artwork==='string'&&row.artwork.startsWith('https://')),'some detail rows lack artwork');
  console.log('DETAIL',type,rows.length,'with artwork');
 }
 const item=rows.find(row=>row.id===ident);assert.ok(item,'expected recording missing');
 assert.equal(item.title,title);assert.equal(item.artist,credit);
 const p=await run(code,'play',{item,quality},{timeout:30000});
 assert.ok(p.value?.url,p.error||'plugin returned no media');
 fs.writeFileSync(path.join(dir,`${name}-${type}.json`),JSON.stringify({name,type,quality,item,rows,entity,media:p.value},null,2));
 console.log('MEDIA',name,type,title,credit,'duration',item.duration,'CEK supplied',Boolean(p.value.cek));
})().catch(error=>{console.error(error.message);process.exitCode=1;});
