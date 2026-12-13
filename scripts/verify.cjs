const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const model = require('../web/model.js');
const songs = [
  {id:'b', title:'潮声 10', artist:'海平面', kind:'file'},
  {id:'c', title:'潮声 2', artist:'海平面', kind:'url'},
  {id:'a', title:'微光', artist:'听屿'}
];
assert.deepEqual(model.filter(songs,' 海平面 潮声 ', 'title').map(t=>t.id), ['c','b']);
assert.deepEqual(model.filter(songs,'找不到'), []);
assert.deepEqual(model.filter(songs,'','reverse').map(t=>t.id), ['a','c','b']);
assert.equal(songs[0].id, 'b');
const songIndex = new Map(songs.map(track => [track.id, track]));
assert.deepEqual(model.tracksById(songIndex, ['c','missing','a','c']), [songs[1], songs[2]], 'catalog index preserves order, aliases and deduplication');
assert.deepEqual(model.add(['b'],['c','c','b']), ['b','c']);
assert.deepEqual(model.remove(['b','a','c'],['a']), ['b','c']);
assert.equal(model.state('{').wifiOnly, true);
assert.deepEqual(model.state('{"hiddenLocal":["c","c","<script>"]}').hiddenLocal, ['c']);
assert.deepEqual(model.move(['a','b','c'], 2, 0), ['c','a','b']);
assert.deepEqual(model.move(['a','b','c'], 0, 3), ['a','b','c']);
assert.deepEqual(model.ordered(songs, ['c','missing','a']).map(t=>t.id), ['c','a','b']);
assert.deepEqual(model.ordered(songs, []).map(t=>t.id), ['b','c','a']);
assert.deepEqual(model.state('{"manual":{"likes":["c","a","c","?"]}}').manual.likes, ['c','a']);
assert.equal(songs[0].id, 'b', 'manual ordering keeps the source intact');
const source = {...model.state(''), liked:['a'], playlists:[{id:'p1',title:'夜里',tracks:['b','c']} ]};
const exported = model.exportLists(source, songs);
assert.deepEqual(model.importLists(JSON.stringify(exported),songs), {playlists:[{title:'夜里',tracks:['b','c']}],liked:['a'],missed:0});
const reorderedBackup = model.exportLists({...source, manual:{p1:['c','b']}},songs);
assert.deepEqual(model.importLists(JSON.stringify(reorderedBackup),songs).playlists[0].tracks, ['c','b']);
assert.deepEqual(source.playlists[0].tracks, ['b','c']);
assert.equal(model.importLists(JSON.stringify(exported),[]).missed,3);
assert.equal(model.importLists(JSON.stringify(exported),[...songs,{...songs[0],id:'ambiguous'}]).missed,1);
assert.throws(()=>model.importLists('{"format":"other"}',songs));
assert.equal(model.audioUrl('https://media.example.com/audio.wav'),'https://media.example.com/audio.wav');
for (const url of ['http://media.example.com/a','file:///x','content://provider/file','javascript:alert(1)','https://user:pass@media.example.com/a','https://media.example.com/a#local']) assert.throws(()=>model.audioUrl(url));
assert.equal(model.importSources(JSON.stringify({format:'tingyu-sources-v1',tracks:[{title:'曲目',url:'https://media.example.com/a.mp3'}]}))[0].title,'曲目');
assert.throws(()=>model.importSources(JSON.stringify({format:'tingyu-sources-v1',tracks:[]})));
const feed=model.importSourceFeed(JSON.stringify({plugins:[{name:'Audiomack',url:'https://gitee.com/maotoumao/MusicFreePlugins/raw/v0.1/dist/audiomack/index.js',version:'0.0.2'},{name:'重复',url:'https://gitee.com/maotoumao/MusicFreePlugins/raw/v0.1/dist/audiomack/index.js'},{name:'相对链接',url:'./source.js',protocol:'lx'},{name:'不允许执行URL',url:'javascript:alert(1)'}]}),'https://example.org/config/plugins.json');
assert.equal(feed.kind,'plugins'); assert.equal(feed.skipped,1);
assert.deepEqual(feed.rows.map(row=>[row.name,row.mode]),[['Audiomack','auto'],['相对链接','lx']]);
assert.equal(feed.rows[1].url,'https://example.org/config/source.js');
assert.equal(model.importSourceFeed('{"format":"tingyu-sources-v1","tracks":[{"title":"旧格式","url":"https://example.org/a.mp3"}]}').kind,'tracks');
assert.throws(()=>model.importSourceFeed('{"plugins":[{"url":"https://user:password@example.org/a.js"}]}'),/没有可用/);
assert.deepEqual(model.remove(['保留','删这一条','也保留'],['删这一条']),['保留','也保留']);
const m3u=model.importM3u('\uFEFF#EXTM3U\n#PLAYLIST:海边\n#EXTINF:10,海平面 - 潮声 10\nD:\\Music\\潮声 10.flac\n#EXTINF:20,远方 - 归途\nhttps://media.example.com/a.mp3\nhttps://media.example.com/a.mp3\nhttp://example.com/no.mp3\ncontent://provider/no',songs);
assert.deepEqual(m3u,{title:'海边',entries:[{id:'b',title:'潮声 10',artist:'海平面'},{title:'归途',artist:'远方',url:'https://media.example.com/a.mp3'}],skipped:2});
assert.throws(()=>model.importM3u('#EXTM3U\n#EXT-X-TARGETDURATION:10\nhttps://example.com/segment.ts',songs),/HLS/);
assert.throws(()=>model.importM3u('C:\\Private\\未导入.mp3',songs),/没有可加入/);
const largeM3u=model.importM3u('#EXTM3U\n'+Array.from({length:713},(_,i)=>`https://media.example.com/song-${i}.mp3`).join('\n'),[]);
assert.equal(largeM3u.entries.length,713,'a playlist file can preview more than 500 entries');
assert.equal(largeM3u.skipped,0);
const daily=model.daily([...songs,{id:'demo-1',kind:'demo',title:'测试',artist:'随包'}],['a'],[],'2026-12-06');
assert.equal(daily[0].id,'a'); assert.equal(daily.length,3);
assert.deepEqual(model.state('{"roamSources":["qq","local","qq","netease","unknown"]}').roamSources,['qq','netease']);
assert.deepEqual(model.state('{"roamSources":["qq"]}').roamSources,['netease','qishui','qq']);
assert.deepEqual(model.roamQueue([[songs[0],songs[1]],[songs[2],{...songs[0],id:'other-source'}]]).map(t=>t.id),['b','a','c']);
assert.deepEqual(model.roamQueue([[],[songs[2]],[]]).map(t=>t.id),['a']);
assert.deepEqual(model.state(JSON.stringify({searchHistory:['空','空','  ','新']})).searchHistory,['空','新']);
assert.deepEqual(model.lrc('[offset:-100]\n[00:02.05][00:01.2]你好\n[00:00.01]开始'),[{time:0,text:'开始'},{time:1100,text:'你好'},{time:1950,text:'你好'}]);
assert.deepEqual(model.lyricLines('[00:01]a\n[00:05]b','[00:01.19]译文 A\n[00:08]other'),[{time:1000,text:'a',translation:'译文 A'},{time:5000,text:'b'}]);
assert.equal(model.state(JSON.stringify({dailySource:'netease',discoverSource:'qishui',showTranslation:false})).dailySource,'netease');
assert.equal(model.state(JSON.stringify({discoverSource:'invalid'})).discoverSource,'netease');
assert.equal(model.state(JSON.stringify({discoverSource:'audius'})).discoverSource,'netease');
assert.ok(!model.discoverSources.includes('audius'));
const previousOwner='11111111-1111-3111-8111-111111111111';
const previousState=model.state(JSON.stringify({qqPlaylistOwner:previousOwner,platformLists:{qq:[{id:'12',title:'原预览'}]},playlists:[{id:'local-list',title:'本地保留',tracks:[]}]}));
assert.deepEqual(previousState.platformPlaylistOwners,{netease:'',qq:previousOwner,qishui:''});
assert.equal(previousState.platformLists.qq[0].title,'原预览');
assert.equal(previousState.playlists[0].title,'本地保留');
assert.equal(model.accountKey('a'.repeat(36)),'');
assert.equal(model.state(JSON.stringify({qqPlaylistOwner:previousOwner,platformPlaylistOwners:{qq:''}})).platformPlaylistOwners.qq,'');
const web = path.join(__dirname, '../web');
const svg = fs.readFileSync(path.join(web,'icons.svg'),'utf8');
for (const file of ['app.js','source-manager.js','source-variables.js']) {
  const code = fs.readFileSync(path.join(web,file),'utf8');
  new (require('node:vm').Script)(code,{filename:file});
  for (const [,icon] of code.matchAll(/\bicon\('([a-z-]+)'/g)) assert.ok(svg.includes(`id="ic-tabler-${icon}-outline"`), `Missing symbol: ${icon}`);
}
for (const file of ['index.html','app.js','model.js','source-manager.js','tokens.css','app.css','manage.css','android.css','source-manager.css','icons.svg']) assert.ok(fs.statSync(path.join(web,file)).size > 0, file);
const demo = process.argv[2];
if (demo) for (const [id, seconds] of [['wave',16],['night',20],['fog',16]]) {
  const wave = fs.readFileSync(path.join(demo,`demo-${id}.wav`));
  assert.equal(wave.toString('ascii',0,4),'RIFF');
  assert.equal(wave.length,44 + 2*24000*seconds);
  assert.equal(wave.readUInt32LE(40),wave.length-44);
  assert.ok(wave.subarray(10000,20000).some(x=>x!==0),'Audio samples are not silence');
}
console.log('PASS: query/sort, deduplication, scoped removal, playlist round-trip, URL boundaries, LRC and asset checks' + (demo?' plus 3 PCM waveform files.':'.'));
