const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const M=require('../web/model.js');
const app=fs.readFileSync(path.join(__dirname,'../web/app.js'),'utf8').replace(/\r\n/g,'\n');
function section(start,end){
  const a=app.indexOf(start),b=app.indexOf(end,a+start.length);
  assert(a>=0&&b>a,`missing ${start}`);
  return app.slice(a,b);
}
const bridge=section('  const nativeState =','  let catalog =')+section('  function reloadLibraryState(){','  function store(next) {');
const KEY='tingyu:library:v1';
const legacy=JSON.stringify({liked:['legacy'],playlists:[{id:'one',title:'家中收藏',tracks:['legacy']}],lyrics:{legacy:'[00:00]歌词'},translations:{legacy:'[00:00]译文'},wifiOnly:true});
function boot(canonical='',stored=legacy){
  let raw=canonical,old=stored,attempts=0,writes=0,renders=0;
  const reads=[];
  const native={readLibraryState:()=>raw,writeLibraryState:(expected,value)=>{
    attempts++;
    if(!expected||expected!==raw)return false;
    raw=value;return true;
  }};
  const storage={getItem:key=>{reads.push(key);return key===KEY?old:null;},setItem:(_key,value)=>{writes++;old=value;}};
  const ctx={M,native,localStorage:storage,KEY,readCatalog:()=>{},render:()=>renders++};
  const session=vm.runInNewContext(`${bridge}\nlet data=fromStorage();\n({read:()=>JSON.stringify(data),write:next=>writeState(next)})`,ctx);
  return {session,reads,saved:()=>raw,old:()=>old,writes:()=>writes,attempts:()=>attempts,frames:()=>renders,set:next=>{raw=next;}};
}
for(const unavailable of ['',null]){
  const preview=boot(unavailable);
  assert.equal(JSON.parse(preview.session.read()).playlists[0].title,'家中收藏');
  assert.deepEqual(preview.reads,[KEY]);
  assert.equal(preview.saved(),unavailable);
  assert.throws(()=>preview.session.write(M.state(legacy)),/not saved/);
  assert.equal(preview.attempts(),0);
  assert.equal(preview.writes(),0);
  assert.equal(preview.old(),legacy);
}
const broken=boot('','not-json');
assert.equal(broken.saved(),'');
assert.throws(()=>broken.session.write(M.state(legacy)),/not saved/);
assert.equal(broken.attempts(),0);
const nativeState=JSON.stringify({...M.state(legacy),localBackupMask:9,sourceGroups:[['netease-a','qq-a']],clearedDownloads:['offline-old']});
const first=boot(nativeState);
assert.deepEqual(first.reads,[]);
assert.equal(JSON.parse(first.session.read()).translations.legacy,'[00:00]译文');
assert.equal(JSON.parse(first.session.read()).localBackupMask,9);
first.session.write({...JSON.parse(first.session.read()),liked:['legacy','new']});
assert.deepEqual(JSON.parse(first.saved()).sourceGroups,[['netease-a','qq-a']]);
assert.deepEqual(JSON.parse(first.saved()).clearedDownloads,['offline-old']);
assert.equal(first.writes(),0);
const current=JSON.stringify({...JSON.parse(first.saved()),liked:['restored'],sourceGroups:[]});
first.set(current);
assert.throws(()=>first.session.write(JSON.parse(first.session.read())),/not saved/);
assert.equal(first.saved(),current);
assert.deepEqual(JSON.parse(first.session.read()).liked,['restored']);
assert.deepEqual(JSON.parse(first.session.read()).sourceGroups,[]);
assert.equal(first.frames(),1);
const partial=boot(JSON.stringify(M.state(legacy)));
assert.equal(Object.hasOwn(JSON.parse(partial.session.read()),'clearedDownloads'),false);
assert.deepEqual(partial.reads,[]);
console.log('PASS WebView handoff: no classic seeding, read-only recovery, canonical local fields, stale edit reloads.');
