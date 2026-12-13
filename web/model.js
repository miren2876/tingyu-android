(() => {
  const fold = value => String(value ?? '').normalize('NFKC').toLocaleLowerCase().trim();
  const collator = new Intl.Collator('zh-CN-u-co-pinyin', { numeric: true, sensitivity: 'base' });
  const uniq = items => [...new Set(items)];
  const validId = value => typeof value === 'string' && /^[a-z0-9-]{1,48}$/.test(value);
  const text = (value, size = 160) => typeof value === 'string' ? value.trim().slice(0, size) : '';
  const list = value => Array.isArray(value) ? value : [];
  function filter(tracks, query = '', order = '') {
    const words = fold(query).split(/\s+/).filter(Boolean);
    const rows = tracks.filter(t => words.every(word => fold(`${t.title} ${t.artist}`).includes(word)));
    if (order === 'reverse') rows.reverse();
    if (order === 'title' || order === 'artist') rows.sort((a, b) => collator.compare(a[order] || '', b[order] || ''));
    return rows;
  }
  function tracksById(catalog, ids) {
    const byId = catalog instanceof Map ? catalog : new Map(catalog.map(t => [t.id, t]));
    return uniq(ids).map(id => byId.get(id)).filter(Boolean);
  }
  function ordered(tracks, ids = []) {
    if (!Array.isArray(ids) || !ids.length) return tracks;
    const ranks = new Map(ids.map((id, index) => [id, index]));
    return [...tracks].sort((a,b) => (ranks.get(a.id) ?? ids.length) - (ranks.get(b.id) ?? ids.length));
  }
  function move(ids, from, to) {
    if (![from,to].every(i => Number.isInteger(i) && i >= 0 && i < ids.length) || from === to) return ids;
    const next = [...ids];
    next.splice(to, 0, next.splice(from, 1)[0]);
    return next;
  }
  function add(ids, selected) { return uniq([...ids, ...selected]); }
  function remove(ids, selected) { const rejected = new Set(selected); return ids.filter(id => !rejected.has(id)); }
  // 歌词和译文每首各 90K 字符，不封顶会先撑满 localStorage、把歌单和喜欢一起拖下水。
  // 上限取「曲目数」与「总字符」里更严的一条，超出时丢最早写入的（对象键顺序就是写入顺序），但保留正在播放的那首。
  const LYRIC_TRACKS = 120, LYRIC_CHARS = 2000000;
  function bounded(entries, limit, maxChars, keep) {
    const out = Object.create(null);
    const ids = Object.keys(entries || {});
    const forced = new Set((Array.isArray(keep) ? keep : [keep]).filter(id => typeof id === 'string' && id));
    let size = 0, count = 0;
    for (let i = ids.length - 1; i >= 0; i -= 1) {
      const id = ids[i], value = entries[id];
      if (typeof value !== 'string' || !value) continue;
      if (!forced.has(id) && (count >= limit || size + value.length > maxChars)) continue;
      out[id] = value; size += value.length; count += 1;
    }
    const ordered = Object.create(null);
    for (const id of ids) if (id in out) ordered[id] = out[id];
    return ordered;
  }
  function compact(value, keep) {
    if (!value || typeof value !== 'object') return value;
    const result = { ...value };
    if (value.lyrics && typeof value.lyrics === 'object') result.lyrics = bounded(value.lyrics, LYRIC_TRACKS, LYRIC_CHARS, keep);
    if (value.translations && typeof value.translations === 'object') result.translations = bounded(value.translations, LYRIC_TRACKS, LYRIC_CHARS, keep);
    return result;
  }
  const discoverSources=Object.freeze(['netease','qq','kuwo','kugou','qishui']);
  const roamSources=value=>uniq(list(value).filter(source=>discoverSources.includes(source)));
  const accountPlatforms=Object.freeze(['netease','qq','qishui']);
  const accountKey=value=>typeof value==='string'&&/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(value)?value:'';
  function state(raw, keep) {
    try {
      const data = JSON.parse(raw || '{}') || {};
      const playlists = list(data.playlists).filter(item => item && validId(item.id) && text(item.title, 32)).slice(0, 150);
      const lyrics = Object.create(null), translations = Object.create(null), manual = Object.create(null);
      for (const [id,value] of Object.entries(data.translations||{}))if(validId(id)&&typeof value==='string')translations[id]=value.slice(0,90000);
      const source=(value,fallback)=>value==='local'||discoverSources.includes(value)?value:fallback;
      const roam=roamSources(data.roamSources);
      for (const [id, value] of Object.entries(data.lyrics || {})) if (validId(id) && typeof value === 'string') lyrics[id] = value.slice(0, 90000);
      for (const [id, ids] of Object.entries(data.manual || {}).slice(0, 160)) if (validId(id) && Array.isArray(ids)) manual[id] = uniq(ids.filter(validId)).slice(0, 2000);
      return compact({ liked: uniq(list(data.liked).filter(validId)), playlists: playlists.map(p => ({id:p.id,title:text(p.title,32),tracks:uniq(list(p.tracks).filter(validId))})),
        hiddenLocal: uniq(list(data.hiddenLocal).filter(validId)), saved: data.saved === true, wifiOnly: data.wifiOnly !== false,
        lyrics, translations, showTranslation:data.showTranslation!==false, dailySource:source(data.dailySource,'local'), discoverSource:source(data.discoverSource,'netease'), roamSources:roam.length>=2?roam:['netease','qishui','qq'], manual, recent: uniq(list(data.recent).filter(validId)).slice(0, 60),
        searchHistory:uniq(list(data.searchHistory).map(word=>text(word,100)).filter(Boolean)).slice(0,12), lyricAuto:data.lyricAuto===true,
        localBackupMask:Number.isInteger(data.localBackupMask)&&data.localBackupMask>=1&&data.localBackupMask<=15?data.localBackupMask:1,
         ...(Array.isArray(data.sourceGroups)?{sourceGroups:data.sourceGroups}:{}),
         ...(Array.isArray(data.clearedDownloads)?{clearedDownloads:data.clearedDownloads}:{}),
        platformPlaylistOwners:Object.fromEntries(accountPlatforms.map(platform=>[platform,accountKey(data.platformPlaylistOwners?.[platform]??(platform==='qq'?data.qqPlaylistOwner:''))])),
         platformLists:Object.fromEntries(accountPlatforms.map(platform=>[platform,
          list(data.platformLists?.[platform]).filter(row=>row&&typeof row.id==='string'&&/^[0-9]{1,22}$/.test(row.id)).slice(0,200)
            .map(row=>({id:row.id,title:text(row.title,100)||'未命名歌单',count:Math.max(0,Number(row.count)||0),cover:typeof row.cover==='string'?row.cover.slice(0,300):'',stamp:typeof row.stamp==='string'?row.stamp.slice(0,40):''}))])) }, keep);
    } catch { return state('{}'); }
  }
  function exportLists(data, catalog) {
    const tracks = (ids, listId) => ordered(tracksById(catalog, ids), data.manual?.[listId]).map(({ title, artist }) => ({ title, artist }));
    return { format:'tingyu-playlists-v1', likes:tracks(data.liked, 'likes'), playlists:data.playlists.map(p => ({ title:p.title, tracks:tracks(p.tracks, p.id) })) };
  }
  function importLists(raw, catalog) {
    const doc = JSON.parse(raw.replace(/^\uFEFF/, ''));
    if (!doc || doc.format !== 'tingyu-playlists-v1' || !Array.isArray(doc.playlists) || doc.playlists.length > 150) throw Error('请选择听屿导出的 JSON 歌单文件。');
    let missed = 0;
    const identity = (title, artist) => JSON.stringify([fold(title), fold(artist)]);
    const matches = new Map();
    for (const t of catalog) {
      const key = identity(t.title, t.artist);
      matches.set(key, matches.has(key) ? null : t.id);
    }
    const lookup = rows => uniq(list(rows).slice(0, 2000).flatMap(row => {
      const id = row && matches.get(identity(row.title, row.artist));
      if (!id) { missed++; return []; }
      return [id];
    }));
    const playlists = doc.playlists.map(row => {
      if (!row || !text(row.title, 32) || !Array.isArray(row.tracks)) throw Error('歌单缺少名称或曲目列表。');
      return { title:text(row.title, 32), tracks:lookup(row.tracks) };
    });
    return { playlists, liked: lookup(doc.likes), missed };
  }
  function audioUrl(value) {
    try {
      const url = new URL(text(value, 2049));
      if (url.protocol === 'https:' && !url.username && !url.password && !url.hash && url.href.length <= 2048) return url.href;
    } catch {}
    throw Error('请输入有效的 HTTPS 音频直链，不含账号或密码。');
  }
  function importSources(raw) {
    const value = JSON.parse(raw.replace(/^\uFEFF/, ''));
    if (!value || value.format !== 'tingyu-sources-v1' || !Array.isArray(value.tracks) || !value.tracks.length || value.tracks.length > 100) throw Error('需要听屿音源 JSON（1–100 条音频）。');
    return value.tracks.map(row => {
      if (!row || !text(row.title)) throw Error('音源缺少歌曲名称。');
      return { title:text(row.title), artist:text(row.artist), url:audioUrl(row.url) };
    });
  }
  function importSourceFeed(raw, origin = '') {
    const value = JSON.parse(raw.replace(/^\uFEFF/, ''));
    if (value?.format === 'tingyu-sources-v1') return {kind:'tracks',rows:importSources(raw)};
    const plugins = Array.isArray(value) ? value : value?.plugins;
    if (!Array.isArray(plugins) || !plugins.length) throw Error('请选择含 plugins 列表的 MusicFree JSON，或听屿音源清单。');
    const rows = [], seen = new Set();
    let skipped = 0;
    for (const item of plugins) {
      try {
        if (rows.length>=100) { skipped++; continue; }
        const rawUrl = typeof item==='string' ? item : item?.url || item?.srcUrl;
        if(typeof rawUrl!=='string' || !rawUrl.trim())throw Error();
        const url=audioUrl(new URL(rawUrl,origin||undefined).href);
        if(seen.has(url))continue;
        seen.add(url);
        const protocol=String(item?.protocol||item?.type||'').toLowerCase();
        rows.push({url,name:text(item?.name||item?.platform,80)||new URL(url).hostname,version:text(item?.version,32),mode:protocol==='lx'?'lx':'auto'});
      }catch{skipped++;}
    }
    if(!rows.length)throw Error('这个订阅没有可用的 HTTPS 插件链接。');
    return {kind:'plugins',rows,skipped};
  }
  function importM3u(raw, catalog) {
    const lines = raw.replace(/^\uFEFF/,'').split(/\r?\n/);
    if (lines.some(line=>/^\s*#EXT-X-/i.test(line))) throw Error('这是 HLS 串流清单，不是可导入的 M3U 歌单。');
    const entries = [], seen = new Set();
    let title = '导入歌单', metadata = '', skipped = 0;
    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (/^#PLAYLIST:/i.test(line)) { title = text(line.slice(10),32) || title; continue; }
      if (/^#EXTINF:/i.test(line)) { const comma=line.indexOf(','); metadata = comma===-1 ? '' : text(line.slice(comma+1)); continue; }
      if (!line || line.startsWith('#')) continue;
      const display = metadata; metadata = '';
      if (entries.length >= 2000) { skipped++; continue; }
      let filename = line.split(/[\\/]/).at(-1).split(/[?#]/)[0];
      try { filename = decodeURIComponent(filename); } catch {}
      filename = filename.replace(/\.[a-z\d]{2,7}$/i,'');
      const separator = display.indexOf(' - '), artist = separator < 0 ? '' : text(display.slice(0,separator));
      const song = text(separator < 0 ? display : display.slice(separator+3)) || text(filename) || '网络音频';
      let entry, key;
      if (/^https:\/\//i.test(line)) {
        try { const url=audioUrl(line); entry={title:song,artist,url}; key=url; } catch {}
      } else if (!/^[a-z][\w+.-]*:\/\//i.test(line) || /^file:\/\//i.test(line)) {
        const matches = catalog.filter(t=>t.kind !== 'demo' && [fold(song),fold(filename)].includes(fold(t.title)) && (!artist || fold(t.artist)===fold(artist)));
        if (matches.length===1) { entry={id:matches[0].id,title:matches[0].title,artist:matches[0].artist}; key=entry.id; }
      }
      if (!entry) { skipped++; continue; }
      if (!seen.has(key)) { seen.add(key); entries.push(entry); }
    }
    if (!entries.length) throw Error('歌单中没有可加入曲目。先导入本机对应歌曲，或使用有效的 HTTPS 音频直链。');
    return {title,entries,skipped};
  }
  function roamQueue(groups) {
    const seen=new Set(), ids=new Set(), queue=[];
    const length=Math.max(0,...groups.map(group=>group.length));
    for(let i=0;i<length;i++)for(const group of groups){
      const track=group[i];if(!validId(track?.id)||ids.has(track.id))continue;
      const key=track.title&&track.artist?`${fold(track.title)}\n${fold(track.artist)}`:'';
      if(key&&seen.has(key))continue;
      ids.add(track.id);if(key)seen.add(key);queue.push(track);
    }
    return queue;
  }
  function daily(tracks, liked, recent, day) {
    const available=tracks.filter(t=>t.kind!=='demo'), pool=available.length ? available : tracks;
    const familiar=new Set(tracksById(pool,[...liked,...recent.slice(0,8)]).map(t=>fold(t.artist)).filter(a=>a && a!=='未知歌手'));
    const score=t=>{let n=2166136261;for(const c of `${day}:${t.id}`)n=Math.imul(n^c.charCodeAt(0),16777619);return n>>>0;};
    return [...pool].sort((a,b)=>Number(familiar.has(fold(b.artist)))-Number(familiar.has(fold(a.artist))) || score(a)-score(b)).slice(0,20);
  }
  function lrc(raw) {
    const offset = Number(raw.match(/\[offset:([+-]?\d+)\]/i)?.[1] || 0);
    return raw.split(/\r?\n/).flatMap(line => {
      const tags = [...line.matchAll(/\[(\d{1,3}):([0-5]\d)(?:[.:](\d{1,3}))?\]/g)];
      const lineText = line.replace(/^(\[[^\]]+\])+/, '').trim();
      return lineText ? tags.map(([, min, sec, ms]) => ({time:Math.max(0, Number(min)*60000 + Number(sec)*1000 + Number((ms || '0').padEnd(3, '0')) + offset), text:lineText})) : [];
    }).sort((a,b) => a.time-b.time);
  }
  function lyricLines(original,translation){
    const lines=lrc(original), second=lrc(translation||'');
    let index=0;
    return lines.map(row=>{
      while(index<second.length&&second[index].time<row.time-450)index++;
      const alt=second[index];
      return alt&&Math.abs(alt.time-row.time)<=450?{...row,translation:second[index++].text}:row;
    });
  }
  const model = { state, compact, filter, tracksById, ordered, move, add, remove, exportLists, importLists, audioUrl, importSources, importSourceFeed, importM3u, daily, discoverSources, roamSources, roamQueue, accountPlatforms, accountKey, lrc, lyricLines };
  if (typeof module !== 'undefined') module.exports = model;
  else window.TingyuModel = model;
})();
