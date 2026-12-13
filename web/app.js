(() => {
  'use strict';
  const M = window.TingyuModel, native = window.TingyuNative;
  const root = document.querySelector('#screen'), chrome = document.querySelector('#chrome');
  const dialog = document.querySelector('#panel'), content = document.querySelector('#panel-content');
  const KEY = 'tingyu:library:v1', localBackupKey = 'tingyu:local-backup-mask:v1';
  const idle = {status:'idle', id:'', position:0, duration:0, queue:[], mode:'all', sleep:0};
  const preview = [
    {id:'demo-wave',title:'潮声之后',duration:16000,cover:'assets/ai-photo-scenery-03.jpg'},
    {id:'demo-night',title:'城市微光',duration:20000,cover:'assets/ai-photo-scenery-02.jpg'},
    {id:'demo-fog',title:'晨雾来信',duration:16000,cover:'assets/ai-photo-scenery-01.jpg'}
  ].map(track => ({...track,artist:'听屿 · 原创试听',kind:'demo',offline:true}));
  const cssPaths = /^assets\/ai-photo-scenery-0[123]\.jpg$/;
  const sortOptions = {order:'歌单顺序', title:'按歌名', artist:'按歌手', reverse:'歌单倒序'};
  const modes = {all:['列表循环','repeat'], one:['单曲循环','repeat'], shuffle:['随机播放','arrows-shuffle'], order:['顺序播放','repeat-off']};
  const modeInfo = () => modes[playing.mode] || modes.all;
  const pages = new Set(['home','discover','library','search','playlist','player','settings','play-reporting','sources','accounts','sync','scan','custom-sources','storage','downloads','charts','backup','webdav','backup-scope']);
  const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[c]);
  const icon = (name, small = false) => `<svg class="icon${small ? ' icon-sm' : ''}" aria-hidden="true"><use href="icons.svg#ic-tabler-${name}-outline"></use></svg>`;
  const attrs = (op, value) => `data-op="${op}"${value === undefined ? '' : ` data-value="${esc(value)}"`}`;
  const trace = (message) => { try { native?.trace?.(message); } catch {} };
  const perfSamples = Object.fromEntries(['render','fillPlaylist','syncPlayerFrame','tab-home','tab-discover','tab-library'].map(name=>[name,{samples:[],cursor:0}]));
  const samplePerf=(name,ms)=>{const m=perfSamples[name];m.samples[m.cursor++%128]=ms;};
  const measurePerf = (name,run) => (...args) => {
    const start=performance.now();
    try { return run(...args); }
    finally { samplePerf(name,performance.now()-start); }
  };
  function reportPerf(){
    for(const [name,{samples}] of Object.entries(perfSamples))if(samples.length){
      const sorted=samples.slice().sort((a,b)=>a-b),quantile=q=>sorted[Math.ceil(sorted.length*q)-1].toFixed(2);
      trace(`perf ${name} n=${sorted.length} p50=${quantile(.5)}ms p95=${quantile(.95)}ms`);
    }
  }
  const action = (op, label, value, cls = 'secondary-btn', glyph = '', extra = '') => `<button type="button" class="${cls}" ${attrs(op,value)} ${extra}>${glyph ? icon(glyph,true) : ''}${esc(label)}</button>`;
  const glyphButton = (op, name, label, value, cls = '', extra = '') => `<button type="button" class="icon-btn ${cls}" ${attrs(op,value)} aria-label="${esc(label)}" ${extra}>${icon(name)}</button>`;
  const routeLink = (to, text, cls = '', glyph = '') => `<a href="#${esc(to)}" class="${cls}">${glyph ? icon(glyph,true) : ''}${esc(text)}</a>`;
  const remoteCover = value => /^https?:\/\/(?:[a-z0-9-]+\.)*(?:music\.126\.net|gtimg\.cn|qpic\.cn|douyinpic\.com|douyincdn\.com|byteimg\.com|pstatp\.com|audius\.co|kuwo\.cn|kugou\.com|musicapp\.migu\.cn|migu\.cn)\//i.test(value);
  const sourceCovers=new Map();
  const sourceCoverPath=id=>typeof id==='string'&&/^[a-z0-9-]{1,48}$/.test(id)?'cover/'+id+'/source.jpg':'';
  const validCover=value=>cssPaths.test(value)||/^cover\/[a-z0-9-]{1,48}\/(?:[0-9a-f]{1,8}|source)\.jpg$/.test(value)||remoteCover(value);
  function realCover(track){
    const supplied=track?.cover||'';
    if(cssPaths.test(supplied))return supplied;
    return sourceCovers.get(track?.id)||(validCover(supplied)?supplied:'');
  }
  // 网易云封面支持 ?param=NyN 直接取缩略图；列表用 200，详情用 500，省掉大量原图下载。
  const sizedCover = (raw, size) => {
    if (typeof raw !== 'string' || !raw) return raw;
    // https 页面里的 http 图片会被 WebView 当混合内容拦掉，先升级协议。
    const url = raw.replace(/^http:\/\//i, 'https://');
    if (!size || !/music\.126\.net/.test(url) || /[?&]param=/.test(url)) return url;
    return url + (url.includes('?') ? '&' : '?') + 'param=' + size + 'y' + size;
  };
  // 远程封面交给 native 抓取并缓存（WebView 直连远程图在本机网络上会失败）。
  const cover = (track, size = 200) => {
    const raw = realCover(track);
    if (!raw) return 'assets/ai-photo-scenery-01.jpg';
    if (/^(?:cover|assets)\//.test(raw)) return raw;
    return 'cover/pl?u=' + encodeURIComponent(sizedCover(raw, size));
  };
  // 按需加载：图片进入视口才请求 native，从上到下逐个出现，不用等全部下载完。
  const initial = track => [...String(track?.title || '').trim()][0] || '';
  const letter = (text, cls = '') => `<span class="thumb-fallback${text?' cover-letter':''}${cls?' '+esc(cls):''}" aria-hidden="true">${text?esc(text):icon('music',true)}</span>`;
  const img = (track, cls = '', size = 200) => initial(track)&&!realCover(track) ? letter(initial(track),cls) : `<img class="${esc(cls)}" alt="" data-cover-initial="${esc(initial(track))}" loading="lazy" decoding="async" src="${cover(track,size)}">`;
  const thumb = (track, cls = '', size = 200) => realCover(track) ? img(track,cls,size) : letter(initial(track),cls);
  document.addEventListener('error', e=>{
    const target=e.target;
    if(target instanceof HTMLImageElement && target.dataset.coverInitial)target.outerHTML=letter(target.dataset.coverInitial,target.className);
  }, true);
  const kind = track => ({demo:'内置试听',file:'本地文件',url:'导入音源',audius:'已保存的在线曲目',script:'JS 音源',netease:'网易云 · 曲目资料',qq:'QQ 音乐 · 曲目资料',kuwo:'酷我 · 曲目资料',kugou:'酷狗 · 曲目资料',migu:'咪咕 · 曲目资料',qishui:'汽水 · 曲目资料'})[track?.kind]||'';
  const reference = track => ['netease','qq','kuwo','kugou','migu','qishui'].includes(track?.kind);
  // Catalog entries don't know the actual audio entitlement until the resolver runs.
  const trialOnly = track => track?.kind === 'qishui' && !qishuiFull;
  const trialBadge = track => trialOnly(track) ? '<span class="trial-tag">试听</span>' : '';
  const hasTrial = tracks => (Array.isArray(tracks) ? tracks : []).some(trialOnly);
  const remoteTracks=new Map();
  const findTrack=id=>remoteTracks.get(id)||byId.get(id);
  const qualityLabel=()=>({auto:'自动',flac:'无损',high:'高 320k',medium:'中 192k',standard:'标准 128k'})[playQuality()]||'自动';
  const fmtBytes=v=>{const n=Number(v)||0;return n>=1073741824?(n/1073741824).toFixed(2)+' GB':n>=1048576?Number((n/1048576).toFixed(1))+' MB':n>=1024?Math.round(n/1024)+' KB':n+' B';};
  const priorityNames={origin:'歌曲原平台',kg:'酷狗',kw:'酷我',tx:'QQ 音乐',wy:'网易云',mg:'咪咕',qs:'汽水'};
  const currentQuality=()=>{
    if(playing.id&&playing.status==='loading')return `${qualityLabel()} · 正在寻找`;
    const q=({flac:'无损','320k':'320k','192k':'192k','128k':'128k',low:'低于 128k',unknown:'音质未识别'})[playing.quality];
    if(q){const [adapter,id,provider]=String(playing.audioSource||'').split(':');
      const source=adapter==='native'?priorityNames[id]:adapter==='lx'||adapter==='mf'?scripts().find(p=>p.id===id)?.name||priorityNames[provider]:priorityNames[adapter];
      return source?`${q} · ${source}`:q;}
    return playing.id&&['playing','paused'].includes(playing.status)?'原始音频':qualityLabel();
  };
  const canCache = track => track && ['file','url','netease','qq','qishui','audius'].includes(track.kind);
  function playQuality(){const v=String(native?.quality?.()||'auto');return ['auto','flac','high','medium','standard'].includes(v)?v:'auto';}
  const time = ms => { const n = Math.floor(Math.max(0, Number(ms) || 0) / 1000); return `${Math.floor(n / 60)}:${String(n % 60).padStart(2,'0')}`; };
  const parse = (raw, fallback) => { try { return JSON.parse(raw) ?? fallback; } catch { return fallback; } };
  const nativeState = typeof native?.readLibraryState==='function' && typeof native?.writeLibraryState==='function';
  let libraryStamp = null;
  const sourceGroupKey='tingyu:source-groups:v1';
  const clearedDownloadsKey='tingyu:downloads:cleared:v1';
  function fromStorage(){
    if(nativeState){
      try{
        const saved=native.readLibraryState();
        if(saved){libraryStamp=saved;return M.state(saved);}
      }catch{}
    }
    // Until Android confirms the handoff, show any recoverable old data without writing it back.
    try{return M.state(localStorage.getItem(KEY));}catch{return M.state('');}
  }
  let catalog = [], catalogById = new Map(), byId = new Map(), data = fromStorage(), playing = idle;
  let page = 'home', listId = '', query = '', sorting = 'order', searching = false, selecting = false, searchTab = 'songs';
  let selected = new Set(), libraryTab = 'created', playerTab = 'cover', discoverId = '', followDiscover = '';
  let onSubmit = null, panelAction = null, toastTimer, seeking = false, lastError = '';
  const mediaScan = {phase:'idle', percent:0, rows:[], total:0, chosen:new Set(), limit:80, message:''};
  let lyricRequest = '', lyricAutomatic = false;
  const lyricResults = new Map(), autoLookups = new Set();
  let lyricChoices = null;
  let searchScope='all', publicSeq=0;
  let searchOnline = {q:'',busy:false,tracks:[],entities:[],error:'',hint:'',failed:[],stale:false};
  const searchCache = new Map();
  let qishuiFull = false;
  const discoverFeeds=new Map();
  let dailyFeed={source:'',ready:false,busy:false,tracks:[],error:''};
  let discoverFilter='all', roamRequest=null, roamNote='';
  const publicRequests = new Map();
  let queueRows = [], playedRows = [], queueKey = '';
  const recentTracks=()=>M.tracksById(byId,[...new Set([...playedRows.map(t=>t.id),...data.recent])]);
  let queueBatch = false, queuePicked = new Set(), queueDrag = null;
  const names = () => M.tracksById([...byId.values()], playing.queue || []);
  const current = () => byId.get(playing.id) || catalog[0];
  const active = () => playing.status === 'playing' || playing.status === 'loading';
  const artist = track => track?.artist || '未知歌手';

  function toast(message) {
    const node = document.querySelector('#toast');
    clearTimeout(toastTimer); node.textContent = message; node.hidden = false;
    toastTimer = setTimeout(() => { node.hidden = true; }, 3600);
  }
  function useNative(fn) {
    if (!native) { toast('请在 Android 安装包内使用此功能。'); return; }
    try { return fn(native); } catch { toast('操作未完成，请重试。'); }
  }
  function reloadLibraryState(){
    if(!nativeState)return;
    const raw=native.readLibraryState();
    if(raw&&raw!==libraryStamp){libraryStamp=raw;data=M.state(raw);readCatalog();render();}
  }
  function writeState(next) {
    const raw=JSON.stringify(next);
    if(nativeState){
      if(libraryStamp===null||!native.writeLibraryState(libraryStamp,raw)){
        reloadLibraryState();
        throw Error('Library state was not saved');
      }
      libraryStamp=raw;
    }else localStorage.setItem(KEY,raw);
    data=next;
    return true;
  }
  const quotaError = error => String(error?.name || '') === 'QuotaExceededError' || error?.code === 22 || /quota|exceed/i.test(String(error?.message || ''));
  function store(next) {
    const limited = [playing.id, current()?.id].filter(Boolean);
    try { return writeState(M.compact(next, limited)); }
    catch (error) {
      if (!quotaError(error)) { toast('保存失败，原数据未改动。'); return false; }
      quotaFull(next);
      return false;
    }
  }
  // 歌词最占空间。存储满时先淘汰旧歌词，绝不为写入而丢掉歌单或喜欢。
  function pruneLyrics(source = data) {
    const keep = new Set([playing.id, current()?.id, ...source.liked.slice(0, 80), ...source.recent.slice(0, 40)].filter(Boolean));
    const lyrics = {}, translations = {};
    for (const id of Object.keys(source.lyrics || {})) if (keep.has(id)) lyrics[id] = source.lyrics[id];
    for (const id of Object.keys(source.translations || {})) if (keep.has(id)) translations[id] = source.translations[id];
    return { lyrics, translations, removed: Object.keys(source.lyrics || {}).length - Object.keys(lyrics).length };
  }
  function quotaFull(next) {
    const count = Object.keys(data.lyrics || {}).length, kb = Math.max(1, Math.round(Object.values(data.lyrics || {}).reduce((n, text) => n + text.length, 0) / 1024));
    panel('本机存储满了', `<div class="dialog-copy"><p>歌词把本机存储占满了：已保存 ${count} 首、约 ${kb} KB。这次对歌单、喜欢和搜索历史的修改没有写入。</p><p>清理旧歌词可以腾出空间——正在播放、最近播放和喜欢的歌曲的歌词会保留，歌单和喜欢不会丢。</p><div class="utility-actions">${action('close-panel','先不清理')}${action('panel-action','清理旧歌词','prune','primary-btn')}</div></div>`, null, key => {
      if (key !== 'prune') return;
      const pruned = pruneLyrics();
      const merged = M.compact({ ...next, lyrics: pruned.lyrics, translations: pruned.translations }, [playing.id, current()?.id].filter(Boolean));
      try {
        writeState(merged); dialog.close(); render();
        toast(`已清理 ${pruned.removed} 首旧歌词，这次修改也保存了。`);
      } catch { toast('清掉歌词后仍然存不下，请在系统设置里清理听屿的存储空间。'); }
    });
  }
  function requestPublic(type, value, receive) {
    const id = ++publicSeq;
    publicRequests.set(id,{receive,parts:[]});
    try { native.publicCatalog(type,value,id); }
    catch { publicRequests.delete(id); receive({tracks:[],error:'公开曲库需要在 Android 安装包内使用。'}); }
  }
  function receivePublicPart(result){
    const pending=publicRequests.get(result.request),rows=result.tracks;
    if(!pending||!Array.isArray(rows)||rows.length>100||result.offset!==pending.parts.length||pending.parts.length+rows.length>2000)return;
    pending.parts.push(...rows);
  }
  function receivePublic(result) {
    const pending=publicRequests.get(result.request);
    if(!pending)return;
    publicRequests.delete(result.request);
    const {receive,parts}=pending;
    if(!result.error&&Number.isInteger(result.trackCount)&&result.trackCount!==parts.length){receive({...result,tracks:[],error:'没有收到完整歌单预览，请重新读取。'});return;}
    const tracks=Array.isArray(result.tracks)?result.tracks:parts;
    for(const track of tracks){if(!track||typeof track.id!=='string')continue;remoteTracks.delete(track.id);remoteTracks.set(track.id,track);}
    while(remoteTracks.size>1200)remoteTracks.delete(remoteTracks.keys().next().value);
    receive({...result,tracks,error:result.error||''});
  }
  function rememberNetwork(method, values) {
    if (!values.length) return [];
    if (!native) throw Error('请在 Android 安装包内使用此功能。');
    const result = parse(native[method](JSON.stringify(values)),{});
    if (!Array.isArray(result.ids) || result.ids.length!==values.length) throw Error(result.error || '未能保存音源。');
    readCatalog();
    return result.ids;
  }
  function playPublic(id,open=true){
    const item=findTrack(id);if(!item){toast('曲目已失效，请重新加载。');return;}
    if(dialog.open)dialog.close();
    play([item],id,open);
  }
  function readCatalog() {
    const list = native ? parse(native.catalog(), null) : preview;
    const remembered=parse(native?.resolvedArtwork?.(),null);
    if(Array.isArray(remembered)){
      sourceCovers.clear();for(const id of remembered){const path=sourceCoverPath(id);if(path)sourceCovers.set(id,path);}
    }
    catalog = Array.isArray(list) ? list.filter(t => t && typeof t.title === 'string' && /^[a-z0-9-]+$/.test(t.id)) : [];
    catalogById=new Map(catalog.map(t=>[t.id,t]));
    playedRows=parse(native?.playedTracks?.(),[]);
    combineTracks();
  }
  function combineTracks() { byId = new Map([...playedRows,...queueRows,...catalog].map(t => [t.id,t])); }
  let qishuiPlayback=null;
  function play(tracks, id = tracks[0]?.id, open = false, radio = false, origin = '') {
    let ids=tracks.filter(playable).map(t=>t.id);
    if (!ids.includes(id)) { toast('当前没有可播放歌曲。'); return false; }
    const view=page==='playlist'?browsePages.get(listId):null;
    if(!platformScopeValid(view?.accountScope))return false;
    if (ids.length > 400) ids=ids.slice(Math.max(0,ids.indexOf(id)-20),Math.max(0,ids.indexOf(id)-20)+400);
    const queueOrigin=origin||(page==='playlist'?getList(listId)?.title:page==='search'?'搜索结果':'')||'';
    const feed=view?.request?.kind==='qishui-feed'&&view.tracks.some(track=>track.id===id)?view:null;
    const token=feed?crypto.randomUUID().replaceAll('-',''):'';
    const accepted=useNative(n=>n.play(JSON.stringify(ids),id,radio,queueOrigin,token));
    if(accepted===true)qishuiPlayback=feed?{view:feed,token,attemptedFor:'',blocked:false}:null;
    if (open && accepted===true) go('player');
    return accepted===true;
  }
  function playerCommand(op, value = 0) { useNative(n => n.control(op, value)); }
  function togglePlayback() { playing.id ? playerCommand('toggle') : play(catalog); }
  function offline(ids, save = true) {
    const eligible = ids.filter(id=>{const track=findTrack(id);return save?canCache(track):track?.offline&&track.kind!=='demo';});
    if (eligible.length) return useNative(n=>{n.offline(JSON.stringify(eligible),save,data.wifiOnly);return true;});
    toast('内置试听已可离线播放。');return false;
  }
  let playerFrame;
  function syncPlayerFrame(){
    if(!native)return true;
    const snapshot=native.player();if(playerFrame===snapshot)return false;
    playerFrame=snapshot;
    playing={...idle,...parse(snapshot,idle)};
    const learned=sourceCoverPath(playing.id);if(learned&&playing.sourceCover===learned)sourceCovers.set(playing.id,learned);
    const signature=JSON.stringify(playing.queue||[]);
    if(signature!==queueKey){queueKey=signature;queueRows=parse(native.queueTracks?.(),queueRows);combineTracks();}
    return true;
  }
  function updatePlayer(force=false,synced=false){
    if(page==='play-reporting')updateReportResults();
    if(!synced&&!syncPlayerFrame()&&!force)return;
    const sleepLabel=root.querySelector('#sleep-state');
    if(sleepLabel&&sleepLabel.textContent!==sleepStatus())sleepLabel.textContent=sleepStatus();
    const radioButton=root.querySelector('[data-op="discover-play"]');
    if(radioButton){
      const following=followsDiscovery()&&playing.id===radioButton.dataset.value;
      const on=following&&active(),label=on?'暂停连播':following?'继续连播':'开始连播';
      radioButton.querySelector('span').textContent=label;
      radioButton.querySelector('use').setAttribute('href',`icons.svg#ic-tabler-player-${on?'pause':'play'}-outline`);
    }
    const track = current(), playLabel = active() ? '暂停播放' : '开始播放';
    const sourceTag=root.querySelector('.player-source-pill span');if(sourceTag){const name=activeSourceName(track);if(sourceTag.textContent!==name)sourceTag.textContent=name;}
    const qualityTag=root.querySelector('.quality-tag');
    if(qualityTag){const text=currentQuality();if(qualityTag.textContent!==text)qualityTag.textContent=text;}
    for (const button of document.querySelectorAll('[data-op="toggle"]')) {
      button.setAttribute('aria-label', playLabel);
      button.querySelector('use')?.setAttribute('href', `icons.svg#ic-tabler-player-${active() ? 'pause' : 'play'}-outline`);
    }
    {
      const link=chrome.querySelector('.mini-track'), key=artworkKey(track);
      if(link&&link.dataset.artKey!==key){link.firstElementChild.outerHTML=img(track);link.dataset.artKey=key;}
      const title=chrome.querySelector('.mini-copy strong'),who=chrome.querySelector('.mini-meta'),label=track?.title||'还没有歌曲';
      if(title&&title.textContent!==label)title.textContent=label;
      const meta=!track?'听屿':playing.status==='loading'?stageText():artist(track);
      if (who && who.textContent !== meta) who.textContent = meta;
    }
    const duration = Number(playing.duration) || track?.duration || 0;
    chrome.querySelector('.mini-player')?.style.setProperty('--progress', String(Math.max(0, Math.min(1, playing.position / duration || 0))));
    const range = document.querySelector('#seek');
    if (range && playing.id) {
      range.disabled = !playing.duration || playing.status === 'loading' || playing.status === 'error';
      range.max = duration || 1;
      if (!seeking) { range.value = playing.position || 0; document.querySelector('#time-now').textContent = time(playing.position); }
      document.querySelector('#time-end').textContent = time(duration);
    }
    const issue=playIssue();
    const msg = document.querySelector('#player-message');
    if (msg) {
      const text = issue ? issue.text : (playing.status === 'loading' ? stageText() : '');
      const tone = issue ? issue.tone : '';
      if (msg.textContent !== text) msg.textContent = text;
      if ((msg.dataset.tone || '') !== tone) { if (tone) msg.dataset.tone = tone; else msg.removeAttribute('data-tone'); }
      msg.hidden = !text;
      const fix = document.querySelector('#player-fix');
      if (fix) {
        const href = tone === 'source' ? '#sources' : tone === 'auth' ? '#accounts' : '';
        if (href) { fix.hidden = false; fix.setAttribute('href', href); fix.textContent = tone === 'auth' ? '去账号页' : '去音源设置'; }
        else fix.hidden = true;
      }
    }
    const [modeLabel, modeGlyph] = modeInfo();
    const modeName = `播放模式：${modeLabel}`;
    const modeButton = document.querySelector('.player-mode');
    if (modeButton && modeButton.getAttribute('aria-label') !== modeName) {
      modeButton.setAttribute('aria-label', modeName);
      modeButton.querySelector('use').setAttribute('href', `icons.svg#ic-tabler-${modeGlyph}-outline`);
      modeButton.querySelector('.mode-one').hidden = playing.mode !== 'one';
    }
    const modeText = document.querySelector('.player-bottom [data-op="mode"]');
    if (modeText && modeText.textContent !== modeLabel) modeText.textContent = modeLabel;
    const lines = document.querySelectorAll('[data-time]');
    let now = null;
    for (const line of lines) if (Number(line.dataset.time) <= playing.position) now = line; else break;
    if(lyricGestureId&&lyricGestureId!==playing.id)resetLyricGesture();
    if(now!==root.querySelector('.lyric.current')){
      root.querySelector('.lyric.current')?.classList.remove('current');
      if(now){now.classList.add('current');if(!lyricGestureId)centerLyric(now);}
    }
    if (playing.error && playing.error !== lastError) toast(playing.error);
    lastError = playing.error || '';
  }

  let lyricGestureId='',lyricSeekTimer,lyricSeekTarget=null;
  function centerLyric(line){
    if(!line)return;
    const list=line.parentElement,frame=list.getBoundingClientRect(),row=line.getBoundingClientRect();
    list.scrollTop+=row.top+row.height/2-frame.top-frame.height/2;
  }
  function resetLyricGesture(follow=false){
    clearTimeout(lyricSeekTimer);lyricGestureId='';lyricSeekTarget=null;
    const cue=root.querySelector('#lyric-cue');if(cue)cue.hidden=true;
    root.querySelector('.lyric.preview')?.classList.remove('preview');
    if(follow)centerLyric(root.querySelector('.lyric.current'));
  }
  function showLyricCue(list){
    if(!lyricGestureId||lyricGestureId!==playing.id||!list?.isConnected)return;
    const frame=list.getBoundingClientRect(),middle=frame.top+frame.height/2;
    let hit=null,dist=Infinity;
    for(const line of list.querySelectorAll('[data-time]')){
      const r=line.getBoundingClientRect(),d=Math.abs(r.top+r.height/2-middle);
      if(d<dist){hit=line;dist=d;}
    }
    if(!hit)return;
    list.querySelector('.lyric.preview')?.classList.remove('preview');hit.classList.add('preview');
    lyricSeekTarget=Math.min(playing.duration,Math.max(0,Number(hit.dataset.time)));
    const cue=root.querySelector('#lyric-cue');cue.hidden=false;cue.querySelector('time').textContent=time(lyricSeekTarget);
    cue.querySelector('button').setAttribute('aria-label',`跳到 ${time(lyricSeekTarget)} 的歌词`);
    clearTimeout(lyricSeekTimer);lyricSeekTimer=setTimeout(()=>resetLyricGesture(true),4200);
  }
  function beginLyricGesture(event){
    const list=event.target.closest('.player-lyrics[data-timed]');
    if(!list||!playing.id||!playing.duration||playing.status==='loading'||playing.status==='error')return;
    lyricGestureId=playing.id;requestAnimationFrame(()=>showLyricCue(list));
  }
  for(const evt of ['wheel','pointerdown'])root.addEventListener(evt,beginLyricGesture,{passive:true});
  root.addEventListener('keydown',e=>{if(['ArrowUp','ArrowDown','PageUp','PageDown','Home','End'].includes(e.key))beginLyricGesture(e);});
  root.addEventListener('scroll',e=>{if(e.target.matches?.('.player-lyrics[data-timed]')&&lyricGestureId)showLyricCue(e.target);},true);
  function seekFromLyric(){
    if(lyricGestureId!==playing.id||lyricSeekTarget===null)return;
    const target=lyricSeekTarget;resetLyricGesture();playerCommand('seek',target);
  }
  function titleBar(label, back, right = '') {
    return `<header class="subheader"><a href="#${back}" ${attrs('back',back)} class="icon-btn" aria-label="返回">${icon('chevron-left')}</a><span class="playlist-top-title">${esc(label)}</span>${right || '<span class="icon-btn" aria-hidden="true"></span>'}</header>`;
  }
  function heading(title, desc = '') { return `<header class="utility-heading"><h1>${esc(title)}</h1>${desc ? `<p>${esc(desc)}</p>` : ''}</header>`; }
  function headingRow(title, right = '') { return `<div class="section-head"><h2>${esc(title)}</h2>${right}</div>`; }
  function empty(title, note = '', extra = '') { return `<div class="empty-message"><h3>${esc(title)}</h3>${note ? `<p>${esc(note)}</p>` : ''}${extra}</div>`; }
  function group(to, name, note, symbol) {
    return `<a href="#${esc(to)}" class="group-row"><span class="row-icon">${icon(symbol)}</span><div class="grow"><h3>${esc(name)}</h3><p>${esc(note)}</p></div>${icon('chevron-right',true)}</a>`;
  }
  const songTier=t=>({flac:'无损','320k':'320k','192k':'192k','128k':'128k',low:'低码率'})[t?.id===playing.id?playing.quality:t?.quality]||(t?.kind==='demo'?'无损':'待识别');
  function songRow(track, scope = 'all') {
    const manage=scope==='downloads'&&downloadSelecting,checked=manage?downloadSelection.has(track.id):selected.has(track.id);
    const keyboard = selecting && scope === 'playlist' && usesListOrder() ? ' aria-keyshortcuts="Alt+ArrowUp Alt+ArrowDown"' : '';
    const check=manage?` role="checkbox" aria-checked="${checked}" aria-label="选择 ${esc(track.title)}"`:'';
    const meta=scope==='downloads'?downloadSongMeta(track):`${esc(artist(track))}${track.offline&&track.kind!=='demo'?' · 已下载':''}${trialBadge(track)}`;
    return `<li class="pl-song" data-song="${esc(track.id)}" data-selected="${(manage||selecting)&&checked}"><button class="pl-song-main" type="button" ${manage?attrs('download-mark',track.id):attrs(selecting?'mark':'song',`${scope}:${track.id}`)}${keyboard}${check}>${thumb(track)}<span class="pl-song-text"><strong>${esc(track.title)}</strong><small>${meta}</small></span>${manage?`<span class="download-check" aria-hidden="true">${checked?icon('check',true):''}</span>`:''}</button>${manage?'':selecting?glyphButton('mark','check',`选择 ${track.title}`,`${scope}:${track.id}`,'pl-check',`aria-pressed="${checked}"`):glyphButton('song-menu','dots',`${track.title}的操作`,track.id,'muted')}</li>`;
  }
  const songRows = (tracks,scope) => tracks.map(track => songRow(track,scope)).join('');
  const songList = (tracks,scope) => `<ul class="pl-song-list" aria-label="歌曲列表">${songRows(tracks,scope)}</ul>`;
  function album(to,art,title,note) { return `<a href="#${esc(to)}" class="album"><div class="album-cover">${thumb({cover:art,title})}</div><h3>${esc(title)}</h3><p>${esc(note)}</p></a>`; }
  function listRow(id,title,tracks,subtitle = '') {
    return `<a href="#playlist/${esc(id)}" class="playlist-row">${thumb({cover:tracks[0]?.cover,title})}<div class="grow"><h3>${esc(title)}</h3><p>${tracks.length} 首${subtitle ? ` · ${esc(subtitle)}` : '歌曲'}</p></div>${icon('chevron-right',true)}</a>`;
  }
  const artworkKey = track => (track?.id||'')+'|'+realCover(track);
  function mini() {
    const track = current();
    return `<div class="mini-player"><a href="#player" class="mini-track" data-art-key="${esc(artworkKey(track))}" aria-label="打开完整播放器">${img(track)}<span class="mini-copy"><strong>${esc(track?.title || '还没有歌曲')}</strong><span class="mini-meta">${esc(track ? artist(track) : '听屿')}</span></span></a><div class="mini-controls" aria-label="播放控制">${glyphButton('prev','player-skip-back','上一首')}${glyphButton('toggle',active()?'player-pause':'player-play',active()?'暂停播放':'开始播放',undefined,'mini-toggle')}${glyphButton('next','player-skip-forward','下一首')}${glyphButton('queue','menu','播放队列')}</div><span class="mini-progress" aria-hidden="true"></span></div>`;
  }
  const navPage=()=>sourcePage()||page==='downloads'?'library':page==='playlist'&&!['featured','daily'].includes(listId)?'library':['search','playlist'].includes(page)?'home':page;
  function nav() {
    const selectedPage=navPage();
    return `<nav class="tabbar" aria-label="主导航">${[['home','home','听音乐'],['discover','compass','发现'],['library','music','我的']].map(([id,glyph,label])=>`<a href="#${id}" class="tab-${id}" ${selectedPage === id ? 'aria-current="page"' : ''}>${icon(glyph)}<span>${label}</span></a>`).join('')}</nav>`;
  }
  const dailyTracks=()=>M.daily(catalog.filter(t=>!reference(t)),data.liked,data.recent,new Date().toDateString());
  const resumableTrack=()=>['paused','playing','loading'].includes(playing.status)?byId.get(playing.id):null;
  function home() {
    const feed=getList('daily'),daily=feed.tracks,now=resumableTrack();
    const recent=recentTracks().filter(track=>track.id!==now?.id).slice(0,4);
    const hot=discoverFeed('netease'),next=hot.tracks.slice(0,4),liked=M.tracksById(catalogById,data.liked);
    const headline=data.dailySource!=='local'||catalog.some(t=>t.kind!=='demo')?'今日为你':'把日子，<br>调成慢半拍。';
    const dailyHint=feed.busy?'正在读取推荐…':feed.error?'推荐暂未返回 · 查看详情':data.dailySource==='local'?`${daily.length} 首 · 每日更新顺序`:'查看公开精选';
    const resume=now?`<button type="button" class="surface group-row home-resume" ${attrs('resume-current',now.id)}>${thumb(now)}<span class="grow"><strong>${esc(now.title)}</strong><small>${esc(artist(now))} · ${playing.status==='paused'?'停在':'进度'} ${time(playing.position)}</small></span><span class="row-icon">${icon('player-play',true)}</span></button>`:'';
    return `<main class="main"><header class="masthead"><div><p class="eyebrow">听屿 · 让喜欢的声音留下来</p><h1>听音乐</h1></div><a href="#library" class="avatar" aria-label="打开我的音乐">屿</a></header>
      <a class="search-link" href="#search">${icon('search',true)}<span class="search-placeholder">搜索歌曲、歌手、歌单</span><span class="search-tip">找首歌</span></a>
      <a href="#playlist/daily" class="hero">${img({cover:daily[0]?.cover||feed.art||'assets/ai-photo-scenery-03.jpg'})}<div class="hero-content"><span class="hero-tag">${data.dailySource!=='local'?esc(dailyFeed.note||(sourceNames[data.dailySource]+' · 公开精选')):headline==='今日为你'?'根据你的曲库与最近播放':'听屿精选 · 原创试听'}</span><h2>${headline}</h2><div class="hero-bottom"><span>${dailyHint}</span><span class="hero-play">${icon('chevron-right')}</span></div></div></a>
      <nav class="shortcut-grid" aria-label="音乐快捷入口">${routeLink('playlist/daily','每日推荐','shortcut','headphones')}${routeLink('discover','在线发现','shortcut','compass')}${routeLink('sync','导入音乐','shortcut','plus')}</nav>
      ${resume||recent.length?`<section>${headingRow('继续听',routeLink('playlist/recent','最近播放','text-link'))}${resume}${recent.length?songList(recent,'recent'):''}</section>`:''}
      <section>${headingRow('合你心意的歌单',routeLink('library','更多','text-link'))}<div class="album-grid">${album('charts',hot.entities[0]?.cover,'音乐榜单','网易云公开榜单')}${album('playlist/likes',liked[0]?.cover,'心动收藏',`${liked.length} 首`)}${album('discover/roam','assets/ai-photo-scenery-03.jpg','音乐漫游','多平台持续发现')}</div></section>
      <section>${headingRow('今天，大家都在听',routeLink('charts','更多热歌','text-link'))}${next.length?songList(next,'chart-hot'):empty(hot.busy?'正在读取热歌':'暂无热歌',hot.error||'曲目来自网易云公开榜单。',hot.error?action('charts-refresh','重新读取',undefined,'text-link'):'')}</section></main>`;
  }
  function charts(){
    const feed=discoverFeed('netease'),rows=feed.entities;
    return utility('音乐榜单','来自网易云音乐的公开榜单。','home',rows.length?`<div class="surface">${rows.map((row,i)=>`<button type="button" class="playlist-row chart-row" ${attrs('chart-open',i)}>${playlistRowBody(row,row.subtitle||'网易云音乐 · 公开榜单')}</button>`).join('')}</div>`:empty(feed.busy?'正在读取榜单':'没有读到榜单',feed.error||'稍候再试。',action('charts-refresh','重新读取')));
  }
  const discoverFeed=(source=data.discoverSource)=>discoverFeeds.get(source)||{tracks:[],entities:[]};
  const discoverTracks=()=>data.discoverSource==='local'?dailyTracks():discoverFeed().tracks;
  const followsDiscovery=(tracks=discoverTracks())=>followDiscover===data.discoverSource&&playing.radio&&playing.status!=='error'&&queueKey===JSON.stringify(tracks.map(track=>track.id));
  function loadDaily(){
    const source=data.dailySource;
    if(source==='local'||(dailyFeed.source===source&&(dailyFeed.busy||dailyFeed.ready)))return;
    const state={source,busy:true,ready:false,tracks:[],title:'',cover:'',error:''};dailyFeed=state;
    if(page==='home'||(page==='playlist'&&listId==='daily'))redrawSoon();
    requestPublic('recommend-daily',source,result=>{
      if(dailyFeed!==state)return;
      dailyFeed={...state,...result,busy:false,ready:!result.error};
      if(page==='home'||(page==='playlist'&&listId==='daily'))redrawSoon();
    });
  }
  function loadDiscover(source=data.discoverSource,refresh=false){
    if(!M.discoverSources.includes(source))return Promise.resolve(null);
    const previous=discoverFeed(source);
    if(previous.pending)return previous.pending;
    if(previous.ready&&!refresh)return Promise.resolve(previous);
    let finish;
    const pending=new Promise(resolve=>finish=resolve),state={...previous,busy:true,error:'',pending};
    discoverFeeds.set(source,state);
    if(page==='discover'||source==='netease'&&['home','charts'].includes(page))redrawSoon();
    requestPublic('recommend-discover',source,result=>{
      if(discoverFeeds.get(source)!==state){finish(null);return;}
      const view=result.error?{...previous,error:result.error}:
        {...result,tracks:result.tracks.filter(track=>track?.id),entities:Array.isArray(result.entities)?result.entities:[],ready:true};
      discoverFeeds.set(source,view);finish(view);
      if(page==='discover'||source==='netease'&&['home','charts'].includes(page))redrawSoon();
    });
    return pending;
  }
  function loadDiscoverPage(){
    loadDiscover();
    loadDiscover(discoverFilter==='all'?'netease':discoverFilter);
    if(discoverFilter==='all'||discoverFilter==='qishui')loadQishuiScenes();
  }
  function playDiscover(id,tracks=discoverTracks()){
    if(!tracks.some(track=>track.id===id))return;
    discoverId=id;followDiscover=data.discoverSource;
    if(!play(tracks,id,false,true,`随心听 · ${sourceNames[data.discoverSource]}`))followDiscover='';
  }
  function discoverLists(){
    const sources=discoverFilter==='all'?M.discoverSources:[discoverFilter];
    const rows=sources.flatMap(source=>discoverFeed(source).entities.filter(row=>row?.id&&row.kind!=='artist').map(row=>({...row,platform:row.platform||source})));
    return [...new Map(rows.map(row=>[`${row.platform}:${row.id}`,row])).values()];
  }
  function discoverRoamPanel(){
    const current=data.roamSources;
    const rows=M.discoverSources.map(source=>`<label class="toggle-row">${esc(sourceNames[source])}<input type="checkbox" name="source" value="${source}" ${current.includes(source)?'checked':''}></label>`).join('');
    panel('配置漫游来源',`<p class="sheet-note">至少选两个来源，仅用于漫游，不改变默认推荐或音乐源顺序。</p><form class="dialog-copy" data-discover-roam><div class="surface discover-roam-options">${rows}</div><div class="utility-actions">${action('close-panel','取消')}<button class="primary-btn" type="submit">保存</button></div></form>`,fields=>{
      const next=M.roamSources(fields.getAll('source'));if(next.length<2)return;
      const ordered=current.filter(source=>next.includes(source)).concat(next.filter(source=>!current.includes(source)));
      if(store({...data,roamSources:ordered})){roamNote='';dialog.close();render();}
    });
  }
  async function startDiscoverRoam(){
    if(roamRequest||data.roamSources.length<2)return;
    const request=roamRequest={},sources=data.roamSources;
    roamNote='正在读取所选来源…';render();
    const feeds=await Promise.all(sources.map(source=>loadDiscover(source)));
    if(roamRequest!==request||page!=='discover')return;
    roamRequest=null;
    const groups=feeds.map(feed=>feed?.tracks||[]).filter(tracks=>tracks.length);
    const queue=M.roamQueue(groups);
    if(groups.length<2||queue.length<2)roamNote='暂时不足两个可用来源，当前播放不变。';
    else if(play(queue,queue[0].id,false,true,'聚合漫游')){
      followDiscover='';
      roamNote=groups.length<sources.length?`已用 ${groups.length} 个可用来源开启漫游 · ${Math.min(400,queue.length)} 首`:`已开始漫游 · ${Math.min(400,queue.length)} 首`;
    }else roamNote='未能开始漫游，当前播放不变。';
    render();
  }
  let discoverSlide=null;
  function stepDiscovery(delta,motion=true){
    const feed=discoverTracks(),following=followsDiscovery(feed);if(feed.length<2)return;
    const i=Math.max(0,feed.findIndex(t=>t.id===(following?playing.id:discoverId))),next=feed[(i+delta+feed.length)%feed.length];
    discoverId=next.id;discoverSlide=motion?{id:next.id,direction:delta<0?-1:1}:null;
    if(following&&active())playDiscover(next.id,feed);else followDiscover='';render();
  }
  let swipe=null,discoverSettling=null;
  const slideDeck=(deck,x)=>deck.style.transform='translateX('+x+'px)';
  function finishDiscoverSwipe(event,commit){
    const g=swipe;if(!g||event.pointerId!==g.id)return;swipe=null;
    if(!g.active||!g.deck.isConnected)return;
    const delta=commit&&Math.abs(g.dx)>=Math.min(82,g.width*.24)?(g.dx<0?1:-1):0;
    const finish=()=>{if(!g.deck.isConnected)return;if(delta)stepDiscovery(delta,false);else slideDeck(g.deck,0);};
    if(matchMedia('(prefers-reduced-motion: reduce)').matches||!g.deck.animate){finish();return;}
    const animation=g.deck.animate([{transform:'translateX('+g.dx+'px)'},{transform:'translateX('+(-delta*g.width)+'px)'}],{duration:145,easing:'ease-out',fill:'forwards'});
    discoverSettling=animation;
    animation.finished.then(()=>{if(discoverSettling!==animation)return;discoverSettling=null;finish();animation.cancel();},()=>{if(discoverSettling===animation)discoverSettling=null;});
  }
  root.addEventListener('pointerdown',event=>{
    const clip=event.target.closest?.('.discover-swipe-viewport'),deck=clip?.querySelector('.discover-deck');
    if(page!=='discover'||event.button!==0||event.isPrimary===false||discoverSettling||!deck||discoverTracks().length<2)return;
    swipe={id:event.pointerId,x:event.clientX,y:event.clientY,dx:0,width:clip.clientWidth,clip,deck,active:false};
  });
  root.addEventListener('pointermove',event=>{
    const g=swipe;if(!g||event.pointerId!==g.id||!g.deck.isConnected)return;
    const dx=event.clientX-g.x,dy=event.clientY-g.y;
    if(!g.active){
      if(Math.max(Math.abs(dx),Math.abs(dy))<8)return;
      if(Math.abs(dx)<Math.abs(dy)*1.25){swipe=null;return;}
      g.active=true;g.clip.setPointerCapture(event.pointerId);
    }
    g.dx=Math.min(g.width,Math.max(-g.width,dx));slideDeck(g.deck,g.dx);
    if(event.cancelable)event.preventDefault();
  });
  document.addEventListener('pointercancel',event=>finishDiscoverSwipe(event,false));
  document.addEventListener('pointerup',event=>finishDiscoverSwipe(event,true));
  function discover(){
    const source=data.discoverSource,online=source!=='local', state=discoverFeed(),feed=discoverTracks();
    const track=feed.find(t=>t.id===(followsDiscovery(feed)?playing.id:discoverId))||feed[0],liked=data.liked.includes(track?.id);
    const retry=action('discover-refresh','重新刷新',undefined,'secondary-btn');
    const showArt=(item,side='')=>`<div class="discover-art${side?' discover-neighbor '+side:''}" ${side?'aria-hidden="true"':`data-discover-swipe="${esc(item.id)}"`}>${img(item)}<div class="discover-song" ${side?'':'aria-live="polite"'}><h3>${esc(item.title)}</h3><p>${esc(artist(item))}${trialBadge(item)}</p></div></div>`;
    const index=feed.indexOf(track),prev=feed[(index+feed.length-1)%feed.length],next=feed[(index+1)%feed.length];
    const card=track?`<div class="discover-swipe-viewport"><div class="discover-deck">${feed.length>1?showArt(prev,'before'):''}${showArt(track)}${feed.length>1?showArt(next,'after'):''}</div></div>
      <div class="discover-playback" aria-label="随心听播放操作">${glyphButton('discover-step','player-skip-back','上一首推荐',-1,'soft-btn',feed.length<2?'disabled':'')}<button type="button" class="primary-btn" ${attrs('discover-play',track.id)}>${icon('player-play',true)}<span>开始连播</span></button>${glyphButton('discover-step','player-skip-forward','下一首推荐',1,'soft-btn',feed.length<2?'disabled':'')}</div>
      <div class="discover-actions">${action('discover-like',liked?'已喜欢':'喜欢',track.id,'text-link','heart',`aria-pressed="${liked}"`)}${action(online?'public-add':'song-add','加入歌单',track.id,'text-link','plus','aria-haspopup="dialog"')}${track.kind==='qishui'?action('open-platform-track','打开原平台',track.id,'text-link'):''}</div>
      ${state.error?`<p class="utility-note" role="status">刷新失败，已保留上一批推荐。${esc(state.error)}</p>${retry}`:''}`:
      `<div class="surface discover-status" role="status">${online?state.busy?empty('正在读取推荐',`正在读取 ${sourceNames[source]} 的推荐。`):empty(state.error?'暂时不能加载':'暂无公开曲目',state.error||'可以重新刷新。',retry):empty('音乐库还是空的','导入歌曲后会从本机曲库推荐。',routeLink('library','打开我的音乐库','secondary-btn'))}</div>`;
    const filters=['all','qishui',...M.discoverSources.filter(id=>id!=='qishui')].map(id=>action('discover-filter',id==='all'?'全部来源':sourceNames[id],id,'chip','check',`aria-pressed="${discoverFilter===id}"`)).join('');
    const roam=discoverFilter==='all'?`<section class="discover-roam"><header><span class="row-icon">${icon('arrows-shuffle')}</span><div><h2>聚合漫游</h2><p>多平台推荐，交替接着听</p></div></header><p class="discover-roam-sources">${esc(data.roamSources.map(id=>sourceNames[id]).join(' · '))}</p><div class="discover-roam-actions">${action('discover-roam-start',roamRequest?'读取中…':'开始漫游',undefined,'primary-btn','player-play',roamRequest?'disabled':'')}${action('discover-roam-config','配置来源',undefined,'secondary-btn','',roamRequest?'disabled':'aria-haspopup="dialog"')}</div>${roamNote?`<p class="discover-roam-sources" role="status">${esc(roamNote)}</p>`:''}</section>`:'';
    const picks=discoverLists(), filtered=discoverFeed(discoverFilter), anyMode=discoverFilter==='all'||discoverFilter==='qishui';
    const lists=picks.length?`<section class="utility-section discover-section"><h2>平台精选歌单</h2><div class="discover-list-grid">${picks.map((row,i)=>`<button type="button" class="discover-list-card" ${attrs('discover-list',i)}><span class="discover-list-art">${thumb(row,'discover-list-cover','240')}</span><strong>${esc(row.title)}</strong><small>${esc(sourceNames[row.platform])}</small></button>`).join('')}</div></section>`:
      discoverFilter==='all'?'':`<p class="surface discover-browse-empty" role="status">${filtered.busy?'正在读取平台精选…':filtered.error?esc(filtered.error):`${esc(sourceNames[discoverFilter])} 暂无可浏览的精选歌单。`}</p>`;
    return `<main class="main discover-main"><header class="masthead"><div><h1>发现</h1><p class="discover-subtitle">听歌模式与平台推荐</p></div><a href="#search" class="icon-btn soft-btn" aria-label="搜索音乐">${icon('search')}</a></header>
      <section class="discover-radio" aria-label="随心听">${headingRow('随心听',track?`<span class="small muted">${feed.indexOf(track)+1} / ${feed.length} 首</span>`:'')}${card}</section><nav class="discover-filters" aria-label="筛选平台模式与歌单">${filters}</nav>${roam}${anyMode?discoverModeCards():''}${lists}
      <div class="discover-links">${action('discover-source',`推荐来源：${sourceNames[data.discoverSource]}`,'discover','text-link','settings')}${track&&online&&!state.error?action('discover-refresh',state.busy?'刷新中…':'刷新推荐',undefined,'text-link','',state.busy?'disabled':''):''}${discoverFilter!=='all'&&filtered.error?action('discover-browse-retry','重试平台精选',discoverFilter,'text-link'):''}</div></main>`;
  }
  let editingPlaylists=false;
  function editPlaylistMenu(id){
    const row=data.playlists.find(list=>list.id===id);if(!row)return;
    panel(row.title,`<div class="quality-options">${action('playlist-rename','改名',id,'quality-option')}${action('playlist-delete','删除歌单',id,'quality-option destructive','trash')}</div>`);
  }
  function renamePlaylist(id){
    const row=data.playlists.find(list=>list.id===id);if(!row)return;
    panel('修改歌单名称',`<form class="dialog-fields"><label>歌单名称<input name="title" maxlength="32" required value="${esc(row.title)}"></label>${formSubmit('保存')}</form>`,fields=>{
      const title=String(fields.get('title')||'').trim();if(!title)throw Error('歌单名称不能为空。');
      if(store({...data,playlists:data.playlists.map(list=>list.id===id?{...list,title}:list)})){dialog.close();render();toast('名称已更新。');}
    });
  }
  function deletePlaylist(id){
    const row=data.playlists.find(list=>list.id===id);if(!row)return;
    panel('删除歌单？',`<div class="dialog-copy"><p>删除「${esc(row.title)}」？不会删除歌曲文件、离线副本或其他歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认删除',id,'primary-btn destructive')}</div></div>`,null,target=>{
      const manual={...data.manual};delete manual[target];
      if(store({...data,manual,playlists:data.playlists.filter(list=>list.id!==target)})){
        dialog.close();if(!data.playlists.length)editingPlaylists=false;
        if(page==='playlist'&&listId===target)go('library',true);else render();
        toast('歌单已删除，歌曲仍在曲库。');
      }
    });
  }
  function libraryList() {
    if(libraryTab==='created'){
      if(!data.playlists.length)return `<div class="surface library-empty">${empty('还没有自建歌单','先创建歌单，再把喜欢的歌曲加进来。',action('new-list','新建歌单',undefined,'primary-btn'))}</div>`;
      const rows=data.playlists.map(row=>`<div class="playlist-editor-row">${listRow(row.id,row.title,M.tracksById(catalogById,row.tracks))}${editingPlaylists?glyphButton('playlist-edit-entry','dots',`编辑 ${row.title}`,row.id,'muted','aria-haspopup="dialog"'):''}</div>`).join('');
      return `<div class="surface owned-list${editingPlaylists?' is-editing':''}">${rows}</div>`;
    }
    return data.saved ? listRow('featured','把日子，调成慢半拍。',getList('featured').tracks,'听屿精选') : empty('还没有收藏歌单','收藏一张歌单，它就会出现在这里。',routeLink('home','去听音乐','secondary-btn'));
  }
  function setLibraryTab(tab){
    if(tab===libraryTab||!['created','saved'].includes(tab))return;
    libraryTab=tab;editingPlaylists=false;render(`[data-op=library-tab][data-value=${tab}]`);
  }
  function library() {
    const local=getList('local').tracks.length,state=platformState(),recent=recentTracks().length;
    const linked=accountPlatforms.filter(platform=>state?.[platform]?.connected).length;
    return `<main class="main"><header class="masthead"><h1>我的音乐</h1><a href="#settings" class="icon-btn soft-btn" aria-label="打开设置">${icon('settings')}</a></header>
      <a href="#accounts" class="profile" aria-label="打开平台账号"><span class="profile-avatar">屿</span><div class="grow"><h2>本地音乐库</h2><p>${linked?`已连接 ${linked} 个平台 · 歌单同步`:'未连接平台 · 仅本地保存'}</p></div><span class="icon-btn">${icon('chevron-right')}</span></a>
      <div class="library-grid library-overview"><a href="#playlist/likes" class="library-tile library-likes">${icon('heart')}<div><h3>我喜欢的音乐</h3><p><strong>${M.tracksById(catalogById,data.liked).length}</strong> 首</p></div></a>
        <a href="#playlist/recent" class="library-tile library-recent"><h3>最近播放</h3><p data-library-recent>${recent?recent+' 首':'还没有播放记录'}</p></a>
        <a href="#downloads" class="library-tile library-downloads"><h3>下载</h3><p data-download-caption>${esc(downloadCaption())}</p></a></div>
      <div class="surface">${group('playlist/local','本地音乐',`${local} 首 · 设备文件、直链与已下载`,'music')}${group('sync','导入与备份','本机音乐、公开歌单与本地备份','plus')}</div>
      <section>${headingRow('我的歌单',`<div class="library-edit-actions">${libraryTab==='created'&&data.playlists.length?action('playlist-edit-toggle',editingPlaylists?'完成':'编辑歌单',undefined,'text-link') : ''}${!editingPlaylists?glyphButton('new-list','plus','新建歌单'):''}</div>`)}<div class="chips" role="group" aria-label="歌单筛选">${action('library-tab','我创建的','created',`chip ${libraryTab==='created'?'selected':''}`,'',`aria-pressed="${libraryTab==='created'}"`)}${action('library-tab','我收藏的','saved',`chip ${libraryTab==='saved'?'selected':''}`,'',`aria-pressed="${libraryTab==='saved'}"`)}</div>
      <div id="library-lists" class="source-card" aria-live="polite">${libraryList()}</div></section>
      ${platformSection(state)}</main>`;
  }
  let downloadFrame='',downloadRows=[];
  const savedDownloads=()=>catalog.filter(t=>t.kind!=='demo'&&t.offline);
  const downloadSelection=new Set();
  let downloadSelecting=false;
  function dismissedDownloads(){
    if(Array.isArray(data.clearedDownloads))return new Set(data.clearedDownloads);
    try{
      const ids=parse(localStorage.getItem(clearedDownloadsKey),[]);
      return new Set(Array.isArray(ids)?ids.filter(id=>typeof id==='string'&&/^[a-z0-9-]{1,48}$/.test(id)):[]);
    }catch{return new Set();}
  }
  const listedDownloads=()=>{const hidden=dismissedDownloads();return savedDownloads().filter(track=>!hidden.has(track.id));};
  function clearDownloadRecords(ids){
    if(typeof native?.hideDownloadRecords!=='function'){toast('请在 Android 安装包内清除下载记录。');return null;}
    if(!Array.isArray(data.clearedDownloads))reloadLibraryState();
    const result=parse(useNative(n=>n.hideDownloadRecords(JSON.stringify(ids))),null);
    if(!result||result.error){toast(result?.error||'未能清除记录，音频文件已保留。');return null;}
    reloadLibraryState();return result.count;
  }
  function resetDownloadSelection(){downloadSelecting=false;downloadSelection.clear();}
  function confirmDownloadBatch(remove){
    const ids=listedDownloads().filter(t=>!downloadSelecting||downloadSelection.has(t.id)).map(t=>t.id);
    if(!ids.length)return;
    const title=remove?`删除这 ${ids.length} 个文件？`:`清除这 ${ids.length} 条下载记录？`;
    const note=remove?'此操作不可撤销。只删除听屿保存的下载副本，不影响原始音频、播放记录或歌单。':'只从下载页移除记录，不删除音频文件。仍可在「本地音乐」找到这些歌曲。';
    panel(title,`<div class="dialog-copy"><p>${note}</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action',remove?'确认删除':'清除记录','confirm',remove?'primary-btn destructive':'primary-btn')}</div></div>`,null,()=>{
      const approved=new Set(ids),current=listedDownloads().filter(t=>approved.has(t.id)).map(t=>t.id);
      const count=remove?0:clearDownloadRecords(current);if(count===null)return;
      dialog.close();resetDownloadSelection();render();
      if(remove){for(let i=0;i<current.length;i+=350)offline(current.slice(i,i+350),false);}
      else toast(`已清除 ${count} 条下载记录，文件已保留`);
    });
  }
  function downloadCaption(){
    const pending=downloadRows.filter(t=>['queued','downloading','saving'].includes(t.state)).length,files=savedDownloads().length;
    return pending?pending+' 首待完成':downloadRows.some(t=>t.state==='failed')?(files?'已下载 '+files+' 首 · 有失败':'有下载失败'):files?'已下载 '+files+' 首':'还没有下载';
  }
  function readDownloadFrame(){
    const raw=native?.downloadTasks?.()||'[]';if(raw===downloadFrame)return false;
    downloadFrame=raw;const rows=parse(raw,[]);downloadRows=Array.isArray(rows)?rows:[];return true;
  }
  function visibleDownloadTasks(done=savedDownloads()){
    const savedIds=new Set(done.map(t=>t.id));
    return downloadRows.filter(row=>row.state!=='completed'&&!savedIds.has(row.id));
  }
  function taskRows(active){
    if(!active.length)return '<p class="download-note">暂无下载任务</p>';
    return `<ul class="surface download-tasks" aria-label="下载任务">${active.map(row=>{
      const label={queued:'等待下载',downloading:'下载中',saving:'正在保存',failed:'下载失败'}[row.state]||'等待下载';
      const total=Number(row.total)||0,bytes=Math.max(0,Number(row.bytes)||0),moving=['downloading','saving'].includes(row.state)&&!row.note?.includes('获取');
      const value=total>0?`max="${total}" value="${Math.min(bytes,total)}"`:'';
      const note=row.note?.trim().replace(/^([^。！？]+)。$/, '$1');
      return `<li class="download-task">${thumb(findTrack(row.id)||row)}<div class="grow"><h3>${esc(row.title)}</h3><p>${label}${bytes?' · '+fmtBytes(bytes)+(total>0?' / '+fmtBytes(total):''):''}</p>${moving?`<progress ${value} aria-label="下载进度：${esc(row.title)}"></progress>`:''}${note?`<p>${esc(note)}</p>`:''}</div>${row.state==='failed'?action('download-retry','重试',row.id,'chip'):''}</li>`;
    }).join('')}</ul>`;
  }
  function downloadSongMeta(track){
    return `<span class="download-artist">${esc(artist(track))}</span> <span aria-hidden="true">·</span> <span class="download-chip">已下载</span>`;
  }
  function downloadsPage(){
    const saved=savedDownloads(),done=listedDownloads(),tasks=visibleDownloadTasks(saved);
    const visibleIds=new Set(done.map(track=>track.id));
    for(const id of downloadSelection)if(!visibleIds.has(id))downloadSelection.delete(id);
    if(!done.length)resetDownloadSelection();
    const count=downloadSelection.size;
    const actions=downloadSelecting?`${action('download-select-all',count===done.length?'取消全选':'全选',undefined,'text-link')}${action('download-select-exit','取消多选',undefined,'text-link')}`:
      `${action('download-clear-records','清除下载记录',undefined,'text-link')}${action('download-select','多选',undefined,'text-link')}${action('download-delete-files','删除文件',undefined,'text-link download-delete')}`;
    const batch=downloadSelecting?`<div class="surface download-batch" role="group" aria-label="处理选中的下载"><p role="status">已选 ${count} 首</p><div class="download-actions">${action('download-clear-records','清除记录',undefined,'text-link','',count?'':'disabled')}${action('download-delete-files','删除文件',undefined,'text-link download-delete','',count?'':'disabled')}</div></div>`:'';
    const noFiles=saved.length?empty('暂无下载记录','已清除的记录不在此处显示，文件仍可在「本地音乐」中找到',routeLink('playlist/local','去本地音乐','secondary-btn')):
      empty('还没有下载歌曲','从歌曲右侧的三个点选择「下载」。下载完成后，也会显示在本地音乐。',routeLink('search','去找歌','secondary-btn'));
    const header=utilityHeader('下载','library').replace('class="playlist-top-title"','class="playlist-top-title" role="heading" aria-level="1"');
    return `${header}<main class="utility-main downloads-main">
      <section class="download-section" aria-labelledby="download-location-title"><h2 id="download-location-title">保存位置</h2><div class="surface download-location">${settingRow('新下载保存到',downloadFolder(),'download-menu')}</div><p class="download-note">在应用专用目录里的文件可在听屿内播放。想在文件管理器里找到，选择共享文件夹即可，原文件不会移动。</p></section>
      <section class="download-section" aria-labelledby="download-tasks-title"><div class="download-section-head"><h2 id="download-tasks-title">下载任务</h2>${action('download-clear-history','清除记录',undefined,'text-link','',tasks.length?'':'hidden')}</div><div data-download-tasks>${taskRows(tasks)}</div></section>
      <section class="download-section" aria-labelledby="download-completed-title"><div class="download-section-head"><h2 id="download-completed-title">已下载 · ${done.length} 首</h2>${done.length?`<div class="download-actions">${actions}</div>`:''}</div>${done.length?`<ul class="pl-song-list surface download-completed" aria-label="已下载歌曲">${songRows(done,'downloads')}</ul>${batch}`:noFiles}</section></main>`;
  }
  function updateDownloadCaption(){
    const tile=root.querySelector('[data-download-caption]');
    if(tile){const text=downloadCaption();if(tile.textContent!==text)tile.textContent=text;}
  }
  function refreshDownloads(){
    if((page!=='library'&&page!=='downloads')||!readDownloadFrame())return;
    updateDownloadCaption();
    const list=root.querySelector('[data-download-tasks]');if(list){
      const retry=document.activeElement?.dataset.op==='download-retry'?document.activeElement.dataset.value:'';
      const tasks=visibleDownloadTasks();root.querySelector('[data-op="download-clear-history"]').hidden=!tasks.length;
      list.innerHTML=taskRows(tasks);if(retry)[...list.querySelectorAll('[data-op="download-retry"]')].find(button=>button.dataset.value===retry)?.focus({preventScroll:true});
    }
  }
  function getList(id) {
    if(browsePages.has(id))return browsePages.get(id);
    if (id==='featured') return {id,title:'把日子，调成慢半拍。',label:'精选歌单',source:'听屿编辑部',art:'assets/ai-photo-scenery-03.jpg',tracks:catalog.filter(t=>t.kind==='demo'),desc:'海风、落日，和刚刚好的旋律。'};
    if(id==='daily'){const online=data.dailySource!=='local';return {id,title:online&&dailyFeed.title?dailyFeed.title:'今日为你',label:'每日推荐',source:sourceNames[data.dailySource],art:online?(dailyFeed.tracks[0]?.cover||dailyFeed.cover||''):'assets/ai-photo-scenery-03.jpg',tracks:online?dailyFeed.tracks:dailyTracks(),busy:online&&dailyFeed.busy,error:online?dailyFeed.error:'',desc:online?(dailyFeed.note||'平台公开精选'):'根据已加入的歌曲、喜欢和最近播放在本机生成。'};}
    if (id==='likes') return {id,title:'我喜欢的音乐',label:'我的音乐',source:'本地音乐库',glyph:'heart',tracks:M.tracksById(catalogById,data.liked),removable:true};
    if (id==='local') return {id,title:'本地音乐',label:'我的音乐',source:'设备音频、已导入链接与已下载歌曲',glyph:'music',tracks:catalog.filter(t=>t.kind!=='demo'&&(t.kind==='file'||t.kind==='url'||t.offline)&&!data.hiddenLocal.includes(t.id)),removable:true};
    if (id==='downloads') return {id,title:'下载',label:'我的音乐',source:'本应用保存的文件',glyph:'download',tracks:savedDownloads(),removable:true};
    if (id==='recent') return {id,title:'最近播放',label:'我的音乐',source:'本机播放记录',glyph:'headphones',tracks:recentTracks()};
    const owned = data.playlists.find(p=>p.id===id);
    return owned ? {...owned,label:'我的歌单',source:'本地歌单',tracks:M.tracksById(catalogById,owned.tracks),removable:true} : {id,title:'歌单不可用',label:'歌单',source:'本地音乐库',tracks:[]};
  }
  const inListOrder = list => M.ordered(list.tracks, data.manual[list.id]);
  const playlistQueue = (list=getList(listId)) => M.filter(inListOrder(list), '', sorting);
  const visible = list => M.filter(playlistQueue(list), query);
  const picked = (shown=visible()) => shown.filter(t=>selected.has(t.id)).map(t=>t.id);
  function playlist() {
    const list = getList(listId);
    const pullSlot=list.request?`<div class="pull-slot${list.refreshing?' is-loading':''}" role="status" ${list.refreshing?'':'aria-hidden="true"'}><span class="pull-pill"><span class="pull-badge" aria-hidden="true"><svg class="icon pull-arrow"><use href="icons.svg#ic-tabler-arrow-down-outline"></use></svg><span class="pull-spinner"></span></span><span class="pull-label">${list.refreshing?'正在刷新…':''}</span></span></div>`:'';
    const searchbar = searching ? `<label class="searchbox playlist-find">${icon('search',true)}<input id="list-query" type="search" maxlength="100" placeholder="搜索歌名、歌手" aria-label="在歌单中搜索" value="${esc(query)}"></label>` : `<span class="playlist-top-title">${esc(list.label)}</span>`;
    const searchToggle = searching ? action('list-search','取消',undefined,'icon-btn','','aria-label="取消搜索" aria-expanded="true"') : glyphButton('list-search','search','搜索歌单内歌曲',undefined,'','aria-expanded="false"');
    const ownMenu=data.playlists.some(row=>row.id===list.id)&&!searching&&!selecting?glyphButton('playlist-edit-entry','dots','歌单选项',list.id,'','aria-haspopup="dialog"'):'';
    const dailyMenu=list.id==='daily'&&!searching&&!selecting?glyphButton('recommend-source','adjustments',`每日推荐来源：${sourceNames[data.dailySource]}`,'daily','soft-btn daily-source-toggle','aria-haspopup="dialog" aria-expanded="false"'):'';
    const back=list.back||(['featured','daily'].includes(list.id)?'home':'library');
    const local = list.id==='local';
    const extra=list.id==='featured'?action('save-list',data.saved?'已收藏':'收藏歌单',undefined,'secondary-btn','plus')
      :list.request?.kind==='qishui-feed'?action('qishui-more',list.busyMore?'正在取下一批…':list.moreError?'再试一批':'再听一批',undefined,'secondary-btn','plus',list.busy||list.busyMore||!list.tracks.length?'disabled':'')
      :list.browse&&list.tracks.length?action('save-browse','导入这个列表',undefined,'secondary-btn','plus'):'';
    const playAll = action('play-list','播放全部',undefined,local?'secondary-btn':'primary-btn','player-play',list.tracks.length?'':'disabled');
    const scan = local ? routeLink('scan','扫描本机音乐','primary-btn','search') : '';
    const localTools = local ? `<div class="chips source-card local-tools">${action('pick','手动导入','audio','chip','plus')}${data.hiddenLocal.length?action('restore-local','恢复隐藏歌曲',undefined,'chip'):''}</div>` : '';
    return `<div class="playlist-page${selecting?' is-selecting':''}">${pullSlot}<header class="subheader${dailyMenu?' daily-playlist-header':''}"><a href="#${back}" ${attrs('back',back)} class="icon-btn" aria-label="返回">${icon('chevron-left')}</a>${searchbar}${dailyMenu||ownMenu?`<div class="header-actions">${searchToggle}${dailyMenu}${ownMenu}</div>`:searchToggle}</header><main>
      <section class="playlist-heading"><div class="playlist-summary">${(list.avatar&&!list.art&&!list.tracks[0]?.cover)||['local','recent'].includes(list.id)?`<span class="playlist-art pl-art-icon ${list.avatar?'entity-avatar':''}">${icon(list.glyph||'user')}</span>`:thumb({cover:list.art||list.tracks[0]?.cover,title:list.title},`cover playlist-art${list.avatar?' entity-avatar':''}`,500)}<div class="grow"><p>${esc(list.source)}</p><h1>${esc(list.title)}</h1><p>${list.tracks.length} 首歌曲</p></div></div>
      ${list.desc ? `<p class="playlist-description">${esc(list.desc)}</p>` : ''}${hasTrial(list.tracks)&&!qishuiFull?`<p class="playlist-description">带「试听」标记的曲目来自汽水公开曲库，免登录只能听约 30–60 秒。也可启用洛雪或 MusicFree 作为候选；实际可播版本以取流结果为准。</p>`:''}<div class="playlist-actions${local?' playlist-local-actions':''}">${scan}${playAll}${extra}</div>${localTools}</section>
      <section class="tracklist" aria-label="歌单曲目"><div class="tracklist-head"><div><h2>歌曲</h2><p id="result-count" aria-live="polite"></p></div><div id="list-tools" class="playlist-tools"></div></div><p id="playlist-reorder-hint" class="playlist-reorder-hint" hidden></p><div id="list-results"></div></section></main></div>`;
  }
  const PLAYLIST_BATCH=200;
  let playlistVisibleLimit=PLAYLIST_BATCH,playlistWindowKey='',playlistMoreObserver=null;
  function stopPlaylistAppend(){playlistMoreObserver?.disconnect();playlistMoreObserver=null;}
  const playlistMoreLabel=left=>`加载更多 · 还剩 ${left} 首`;
  function bindPlaylistAppend(results,tracks,mounted){
    const more=results.querySelector('[data-playlist-more]'),list=results.querySelector('.pl-song-list');
    if(!more||!list)return;
    const append=manual=>{
      if(page!=='playlist'||dialog.open||!more.isConnected)return;
      const end=Math.min(tracks.length,mounted+PLAYLIST_BATCH),first=mounted;
      if(end<=first)return;
      list.insertAdjacentHTML('beforeend',songRows(tracks.slice(first,end),'playlist'));
      playlistVisibleLimit=mounted=end;
      if(manual&&document.activeElement===more)list.children[first]?.querySelector('.pl-song-main')?.focus({preventScroll:true});
      if(end===tracks.length){stopPlaylistAppend();more.parentElement.remove();}
      else more.textContent=playlistMoreLabel(tracks.length-end);
    };
    more.addEventListener('click',()=>append(true));
    if(typeof IntersectionObserver==='function'){
      playlistMoreObserver=new IntersectionObserver(entries=>{
        if(entries.some(entry=>entry.isIntersecting)&&document.activeElement!==more)append(false);
      },{rootMargin:'0px 0px 180px'});
      playlistMoreObserver.observe(more);
    }
  }
  function fillPlaylist() {
    endReorder();stopPlaylistAppend();
    const list = getList(listId), shown = visible(list), chosen = picked(shown);
    const key=JSON.stringify([listId,sorting,query]);
    if(key!==playlistWindowKey){playlistWindowKey=key;playlistVisibleLimit=PLAYLIST_BATCH;}
    // Drag sorting needs every physical row as a drop target.
    const mounted=Math.min(shown.length,selecting&&usesListOrder()?shown.length:playlistVisibleLimit);
    const results=document.querySelector('#list-results');
    const hint = document.querySelector('#playlist-reorder-hint');
    hint.hidden = !selecting || list.tracks.length < 2;
    hint.textContent = usesListOrder() ? '长按歌曲上下拖动排序，轻点仍可勾选。' : '切回完整歌单顺序后可长按拖动。';
    const refs = new Set(shown.map(t=>t.id));
    selected = new Set([...selected].filter(id=>refs.has(id)));
    const all = shown.length > 0 && chosen.length === shown.length;
    document.querySelector('#result-count').textContent = selecting ? `已选 ${chosen.length} 首` : query.trim()?`${shown.length} 条结果`:`${list.tracks.length} 首`;
    const tools = document.querySelector('#list-tools');
    const keepFocus = tools.contains(document.activeElement) ? document.activeElement.dataset.op : '';
    tools.innerHTML = `${action('sort',sorting==='order'?'排序':sortOptions[sorting],undefined,'playlist-tool','arrow-down',list.tracks.length>1?'':'disabled')}${selecting?action('all',all?'取消全选':'全选',undefined,'playlist-tool','',shown.length?'':'disabled'):''}${action('select',selecting?'完成':'多选',undefined,'playlist-tool','',`aria-pressed="${selecting}" ${!selecting&&!shown.length?'disabled':''}`)}`;
    if (keepFocus) tools.querySelector(`[data-op="${keepFocus}"]`)?.focus({preventScroll:true});
    const qishuiMode=list.request?.kind==='qishui-feed';
    const listNote=list.refreshError?`${qishuiMode?'未取得新推荐，已保留上次推荐。':'刷新失败，已保留原有曲目。'}${list.refreshError}`:
      qishuiMode&&list.busy&&list.tracks.length?'正在更新汽水推荐，以下是上次的曲目。':
      list.browse&&list.skipped?`还有 ${list.skipped} 首未显示。${list.tracks.length>=1000?'单个歌单最多显示 1000 首。':'可下拉重试。'}`:'';
    const qishuiActions=`<div class="utility-actions">${action('browse-retry','重试该模式',listId,'secondary-btn')}${action('discover-qishui-public','查看汽水公开精选',undefined,'secondary-btn')}</div>`;
    const failed = empty(qishuiMode?'暂未能读取汽水推荐':'加载失败',list.error,qishuiMode?qishuiActions:list.request?`<div class="utility-actions">${action('browse-retry','重新读取',listId,'secondary-btn')}${routeLink(list.back||'library',list.back==='search'?'返回搜索':'返回我的音乐','secondary-btn')}</div>`:listId==='daily'?action('daily-refresh','重新读取'):routeLink('search','返回搜索','secondary-btn'));
    const browseEmpty = qishuiMode?empty('汽水暂未返回推荐','可以重试该模式，或查看单独的公开精选。',qishuiActions):list.browse ? empty(list.avatar?'这个歌手暂时没有可显示的歌曲':'这个歌单里没有可显示的曲目',list.skipped?`平台返回了 ${list.skipped} 首，但都未能读取。可换个来源或稍后重试。`:'平台没有返回可显示的曲目。',list.request?action('browse-retry','重新读取',listId,'secondary-btn'):'') : '';
    results.innerHTML = [listNote,list.moreError].filter(Boolean).map(note=>`<p class="search-note" role="status">${esc(note)}</p>`).join('')+(qishuiMode&&list.refreshError?qishuiActions:'')+(list.busy&&!list.tracks.length
      ? '<p class="search-note" role="status">正在读取详情…</p>'
      : list.error ? failed
      : shown.length ? songList(shown.slice(0,mounted),'playlist')+(mounted<shown.length?`<div class="utility-actions"><button type="button" class="secondary-btn" data-playlist-more>${playlistMoreLabel(shown.length-mounted)}</button></div>`:'')
      : query.trim() ? empty('没有找到歌曲','换个歌名或歌手试试。',action('clear-query','清除搜索'))
      : browseEmpty || empty('歌单还是空的',listId==='likes'?'点亮歌曲旁的爱心，就会出现在这里。':listId==='downloads'?'从歌曲菜单选择「离线保存」。':'从本地导入音频，或将歌曲加到歌单。',listId==='local'?action('pick','导入音频','audio'):routeLink('search','去找歌曲','secondary-btn')));
    bindPlaylistAppend(results,shown,mounted);
    if (!selecting) return;
    const disabled = chosen.length ? '' : 'disabled';
    chrome.innerHTML = `<div class="playlist-batch" aria-label="批量操作">${action('add-to','加入歌单',undefined,'','plus',disabled)}${listId==='likes'?'':action('like-selected','加入喜欢',undefined,'','heart',disabled)}${list.removable?action('remove-selected',listId==='likes'?'取消喜欢':listId==='downloads'?'移除副本':'移出歌单',undefined,'is-destructive','trash',disabled):action('cache-selected','下载',undefined,'','download',disabled)}</div>`;
  }
  const sourceChips = (op, active, options) => options.map(([id,label])=>action(op,label,id,`chip ${active===id?'selected':''}`,'',`aria-pressed="${active===id}"`)).join('');
  const sourceNames={all:'全部来源',local:'本机',netease:'网易云',qq:'QQ 音乐',kuwo:'酷我',kugou:'酷狗',migu:'咪咕',qishui:'汽水音乐'};
  const sourceCodes={netease:'wy',qq:'tx',kuwo:'kw',kugou:'kg',migu:'mg',qishui:'qs'};
  const querySources=['all',...Object.keys(sourceCodes)];
  const recommendSources=['local',...M.discoverSources];
  const builtInSongSearch=['netease','qq','kuwo','kugou','migu','qishui'];
  const builtInEntitySearch={artists:['netease','qq','kuwo','kugou','migu','qishui'],lists:['netease','qq','kuwo','kugou','migu','qishui']};
  let searchSubmitted='', searchReturn=null, browseSeq=0;
  const browsePages=new Map();
  function choiceSheet(title,rows,current,choose,help='',anchor=null){
    panel(title,`${help?`<p class="sheet-note">${esc(help)}</p>`:''}<div class="choice-group" role="radiogroup" aria-label="${esc(title)}">${rows.map(([key,label,note])=>`<button type="button" class="choice-row${key===current?' selected':''}" ${attrs('panel-action',key)} role="radio" aria-checked="${key===current}"><span class="grow"><strong>${esc(label)}</strong>${note?`<small>${esc(note)}</small>`:''}</span>${key===current?icon('check',true):''}</button>`).join('')}</div>`,null,key=>{if(rows.some(row=>row[0]===key))choose(key);},anchor);
  }
  const utilityHeader=(label,back)=>titleBar(label,back).replace('class="subheader"','class="subheader utility-header"');
  function settingRow(label,value,op,target){
    const body=`<span>${esc(label)}</span><span class="quality-value"><span${op==='sleep'?' id="sleep-state"':''}>${esc(value)}</span>${icon('chevron-right',true)}</span>`;
    return op?`<button type="button" class="control-row" ${attrs(op,target)} aria-haspopup="dialog">${body}</button>`:
      `<a class="control-row" href="#${esc(target)}">${body}</a>`;
  }
  function accountConnected(platform){return Boolean(parse(native?.accountState?.(),{})?.[platform]?.connected);}
  function recommendNote(id){
    if(id==='local')return '根据本机曲库与播放记录';
    if(id==='netease')return accountConnected('netease')?'按你的网易云账号推荐':'未登录网易云 · 通用推荐（登录后更贴合你）';
    if(['qq','kuwo','kugou','qishui'].includes(id))return '平台公开精选，不是账号个性化推荐';
    return '公开推荐';
  }
  function pickRecommendation(which,button){
    const daily=which==='daily',field=daily?'dailySource':'discoverSource';
    const anchor=daily&&button?.classList.contains('daily-source-toggle')?button:null;
    choiceSheet(daily?'每日推荐来源':'在线发现来源',recommendSources.map(id=>[id,sourceNames[id],anchor?'':recommendNote(id)]),data[field],id=>{
      if(id===data[field]){dialog.close();return;}
      if(!store({...data,[field]:id}))return;
      if(daily)dailyFeed={source:'',tracks:[]};else{discoverId='';followDiscover='';}
      dialog.close();
      if(anchor&&id!=='local')loadDaily();else render();
    },anchor?'只改变每日推荐，不影响当前播放':'',anchor);
  }
  function searchSourceName(){return sourceNames[searchScope]||scripts().find(x=>x.id===searchScope)?.name||'全部来源';}
  const scriptSource=()=>scripts().find(p=>p.id===searchScope&&p.mode==='musicfree'&&p.active)||null;
  function pickSearchSource(){
    const ability=id=>id==='all'?'同时查本机和支持当前分类的公开曲库':id==='qishui'?'公开单曲、歌手和歌单':builtInEntitySearch.lists.includes(id)?'公开单曲、歌手和歌单':builtInEntitySearch.artists.includes(id)?'公开单曲和歌手':'公开单曲';
    const rows=querySources.map(id=>[id,sourceCodes[id]?sourceNames[id]+' · '+sourceCodes[id]:sourceNames[id],ability(id)]);
    for(const p of scripts())if(p.mode==='musicfree'&&p.active)rows.push([p.id,p.name,'单曲搜索 · 关键词会发送给该音源']);
    if(!rows.some(row=>row[0]===searchScope))rows.push([searchScope,searchSourceName(),'当前来源']);
    choiceSheet('搜索来源',rows,searchScope,id=>{dialog.close();if(id===searchScope)return;searchScope=id;runSearch();});
  }
  function searchControls(){
    return `<a class="source-link" ${attrs('search-source')} aria-haspopup="dialog" aria-label="搜索来源：${esc(searchSourceName())}">${icon('music',true)}<span>音源：${esc(searchSourceName())}</span>${icon('chevron-right',true)}</a><nav class="result-tabs" aria-label="搜索结果类型">${[['songs','单曲'],['artists','歌手'],['lists','歌单']].map(([id,label])=>action('search-tab',label,id,searchTab===id?'selected':'','',`aria-current="${searchTab===id?'page':'false'}"`)).join('')}</nav>`;
  }
  function searchPage(){
    return `<form id="search-form" class="search-head" role="search"><a href="#home" ${attrs('back','home')} class="icon-btn" aria-label="返回">${icon('chevron-left')}</a><label class="searchbox">${icon('search',true)}<input id="global-query" name="q" type="search" maxlength="100" enterkeyhint="search" placeholder="歌曲、歌手、歌单" aria-label="搜索音乐" value="${esc(query)}"></label><button class="search-submit" type="submit">搜索</button></form><main class="main search-main">${searchSubmitted?searchControls():''}<div id="global-results" aria-live="polite"></div></main>`;
  }
  function publicRows(tracks){
    const rows=tracks.map(t=>{
      const script=t.kind==='script',source=script?'JS 音源 · 仅播放':sourceNames[t.kind]||kind(t)||'本机';
      return `<li class="search-song-row"><button type="button" class="search-song-play" ${attrs(script?'script-play':'public-play',t.id)}>${thumb(t)}<span class="search-song-copy"><strong title="${esc(t.title)}">${esc(t.title)}</strong><small><span class="search-song-artist">${esc(artist(t))}</span><span class="search-song-platform"> · ${esc(source)}</span>${trialBadge(t)}</small></span></button>${script?'':glyphButton('song-menu','dots',`更多：${t.title}`,t.id,'search-song-menu')}</li>`;
    }).join('');
    return `<ul class="surface search-song-card" aria-label="匹配歌曲">${rows}</ul>`;
  }
  const norm=s=>String(s||'').normalize('NFKC').trim().toLowerCase();
  function localSearch(q,tab,scope){
    const imported=scope==='all'?catalog:scope==='local'?catalog.filter(t=>!reference(t)&&t.kind!=='audius'):catalog.filter(t=>t.kind===scope);
    const pool=scope==='qishui'?Array.from(new Map([...imported,...(data.discoverSource==='qishui'?discoverFeed('qishui').tracks:[]),...(data.dailySource==='qishui'?dailyFeed.tracks:[])].map(t=>[t.id,t])).values()):imported;
    if(tab==='songs')return {tracks:M.filter(pool,q),entities:[]};
    if(tab==='artists'){
      const seen=new Map();
      for(const t of pool)for(const name of artist(t).split(' / ')){
        if(!name||name==='未知歌手'||name.startsWith('发布者：')||!norm(name).includes(norm(q)))continue;
        const k=norm(name), item=seen.get(k)||{id:k,title:name,platform:'local',kind:'artist',subtitle:'已加入曲目',local:[]};
        item.local.push(t);seen.set(k,item);
      }
      return {tracks:[],entities:[...seen.values()]};
    }
    const lists=scope==='all'||scope==='local'?['featured','likes',...data.playlists.map(x=>x.id)]:data.playlists.filter(p=>M.tracksById(pool,p.tracks).length).map(p=>p.id);
    return {tracks:[],entities:lists.map(getList).filter(list=>norm(list.title).includes(norm(q))).map(list=>({id:list.id,title:list.title,platform:'local',kind:'playlist',cover:list.tracks[0]?.cover||list.art,subtitle:`${list.tracks.length} 首 · 已加入`} ))};
  }
  // 不支持某种分类的来源要说清楚，不留给用户一个空列表。
  function searchHint(){
    const plugin=scriptSource();
    if(plugin&&searchTab!=='songs')return '';
    if(searchTab!=='songs'&&searchScope!=='all'&&!builtInEntitySearch[searchTab]?.includes(searchScope))return `${sourceNames[searchScope]}暂未提供公开的${searchTab==='artists'?'歌手':'歌单'}搜索。这里显示已加入的内容，也可以把来源换成「全部来源」。`;
    return '';
  }
  function searchCaption(count){
    const unit=searchTab==='songs'?'首':searchTab==='artists'?'位歌手':'个歌单';
    return `<p class="small muted search-caption">「${esc(searchSubmitted)}」· ${esc(searchSourceName())} · ${count} ${unit}${searchOnline.stale?' · 正在刷新':''}</p>`;
  }
  function fillSearch(){
    const target=root.querySelector('#global-results');if(!target)return;
    if(!searchSubmitted){
      target.innerHTML=data.searchHistory.length?`${headingRow('最近搜索',action('search-history-clear','清空',undefined,'text-link'))}<div class="chips search-history-chips">${data.searchHistory.map(word=>action('search-history',word,word,'chip','','aria-haspopup="dialog" aria-describedby="recent-search-hint"')).join('')}</div><p id="recent-search-hint" class="small muted search-history-hint">长按一条记录可删除。</p>`:empty('找一首歌','输入歌曲、歌手或歌单。搜索后可切换分类和来源。');return;
    }
    const result=searchOnline;
    const rows=searchTab==='songs'?result.tracks||[]:result.entities||[];
    const count=rows.length;
    const list=searchTab==='songs'
      ?publicRows(result.tracks)
      :`<div class="surface">${result.entities.map((row,i)=>`<button type="button" class="group-row lyric-pick entity-row" ${attrs('search-entity',i)}>${row.cover?img(row,`entity-thumb${row.kind==='artist'?' entity-avatar':''}`):`<span class="row-icon">${icon(row.kind==='artist'?'user':'music')}</span>`}<div class="grow"><h3>${esc(row.title)}</h3><p>${esc(row.subtitle||sourceNames[row.platform]||'本机')}</p></div>${icon('chevron-right',true)}</button>`).join('')}</div>`;
    let body='';
    if(result.hint)body+=`<div class="search-state" role="status"><p>${esc(result.hint)}</p><div class="utility-actions">${action('search-source','换个来源',undefined,'secondary-btn')}${searchTab!=='songs'?action('search-tab','只看单曲','songs','secondary-btn'):''}</div></div>`;
    if(result.error)body+=`<div class="search-state is-error" role="status"><h3>${count?'部分来源未返回':'这一次没有查到'}</h3><p>${esc(result.error)}</p><div class="utility-actions">${action('search-retry',result.failed?.length?'重试失败来源':'重试',undefined,'secondary-btn')}</div></div>`;
    if(result.busy)body+=`<p class="search-note" role="status">${count?'正在查询来源，可继续浏览已有结果…':'正在查询来源…'}</p>`;
    if(count)body+=list+(hasTrial(rows)&&!result.hint?`<p class="small muted search-caption">带「试听」标记的是汽水公开曲目，免登录只能听约 30–60 秒。${routeLink('sources','启用 LX 音源','text-link')}后可整首播放。</p>`:'');
    else if(!result.busy&&!result.hint&&!result.error)body+=empty('没有找到结果','换个歌名或歌手试试，也可以把来源换成「全部来源」。',`<div class="utility-actions">${action('search-retry','重新查询',undefined,'secondary-btn')}${action('search-source','换个来源',undefined,'secondary-btn')}</div>`);
    const more=Object.values(result.nextPages||{}).some(n=>n>0);
    target.innerHTML=(count?searchCaption(count):'')+body+(more?'<div class="utility-actions">'+action('search-more',result.busy?'加载中…':'加载更多',undefined,'secondary-btn','',result.busy?'disabled':'')+'</div>':'');
  }
  let historyPress=null, suppressHistory='';
  function clearHistoryPress(){if(historyPress)clearTimeout(historyPress.timer);historyPress=null;}
  function historyMenu(word){
    if(!data.searchHistory.includes(word)||dialog.open)return;
    suppressHistory=word;
    panel('搜索记录',`<div class="dialog-copy"><p>${esc(word)}</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','删除这条记录',word,'primary-btn destructive')}</div></div>`,null,key=>{
      if(store({...data,searchHistory:M.remove(data.searchHistory,[key])})){dialog.close();if(page==='search')fillSearch();}
    });
  }
  root.addEventListener('pointerdown',event=>{
    const button=event.target.closest('[data-op="search-history"]');
    if(event.button!==0||!button)return;
    clearHistoryPress();suppressHistory='';
    historyPress={x:event.clientX,y:event.clientY,timer:setTimeout(()=>{clearHistoryPress();if(button.isConnected&&page==='search')historyMenu(button.dataset.value);},480)};
  });
  document.addEventListener('pointermove',event=>{if(historyPress&&Math.hypot(historyPress.x-event.clientX,historyPress.y-event.clientY)>9)clearHistoryPress();},{passive:true});
  for(const name of ['pointerup','pointercancel'])document.addEventListener(name,clearHistoryPress);
  root.addEventListener('contextmenu',event=>{const item=event.target.closest('[data-op="search-history"]');if(item){event.preventDefault();clearHistoryPress();historyMenu(item.dataset.value);}});
  root.addEventListener('keydown',event=>{if(event.key==='ContextMenu'||(event.shiftKey&&event.key==='F10')){const item=event.target.closest('[data-op="search-history"]');if(item){event.preventDefault();historyMenu(item.dataset.value);}}});
  function submitSearch(){
    const field=root.querySelector('#global-query');if(!field)return;
    const keyword=field.value.trim();
    if(!keyword){searchSubmitted='';query='';render('#global-query');return;}
    query=keyword;searchSubmitted=keyword;
    store({...data,searchHistory:M.add([keyword],data.searchHistory).slice(0,12)});
    runSearch();
  }
  function refreshSourceFlags(){
    qishuiFull=sourceManager.groupOn('lx')&&scripts().some(p=>p.mode==='lx'&&p.active&&(p.providers||[]).some(x=>x.key==='qs'));
  }
  function searchKey(q=searchSubmitted,tab=searchTab,scope=searchScope){return `${q}\u0001${tab}\u0001${scope}`;}
  function cacheSearch(key,state){
    if(!state||state.hint)return;
    searchCache.set(key,{q:state.q,tracks:state.tracks||[],entities:state.entities||[],error:state.error||'',failed:state.failed||[],tab:state.tab,nextPages:{...state.nextPages}});
    while(searchCache.size>60)searchCache.delete(searchCache.keys().next().value);
  }
  // 每次查询都先给出一屏明确状态（缓存/说明/加载中），再补真实结果，切换分类或来源不丢关键词。
  function runSearch(){
    if(!searchSubmitted)return;
    scriptSearch=null;
    const key=searchKey(), cached=searchCache.get(key);
    if(cached)searchOnline={...cached,busy:false,hint:'',stale:true};
    const hint=searchHint();
    if(hint){
      const local=localSearch(searchSubmitted,searchTab,searchScope);
      searchOnline={q:searchSubmitted,tracks:local.tracks,entities:local.entities,busy:false,error:'',hint,failed:[],stale:false};
      if(page==='search')render();return;
    }
    const plugin=scriptSource();
    if(plugin){
      const pending={q:searchSubmitted,tracks:[],entities:[],busy:true,error:'',hint:'',failed:[],stale:false};
      searchOnline=pending;scriptSearch={request:++publicSeq,pending};if(page==='search')render();
      const type=searchTab==='artists'?'artist':searchTab==='lists'?'playlist':'music';
      useNative(n=>type==='music'?n.searchScript(plugin.id,searchSubmitted,scriptSearch.request):n.searchScriptType(plugin.id,searchSubmitted,type,scriptSearch.request));return;
    }
    const local=localSearch(searchSubmitted,searchTab,searchScope);
    const pool=searchTab==='songs'?builtInSongSearch:builtInEntitySearch[searchTab]||[];
    const providers=pool.filter(id=>searchScope==='all'||searchScope===id);
    const pending={...local,q:searchSubmitted,tab:searchTab,busy:false,error:'',hint:'',failed:[],stale:false,nextPages:{}};
    searchOnline=pending;
    fetchSearchPages(pending,providers.map(provider=>[provider,1]),key);
    if(page==='search')render();
  }
  function fetchSearchPages(pending,pages,key){
    if(!pages.length){cacheSearch(key,pending);return;}
    const failed=new Map((pending.failed||[]).map(item=>[item.provider,item]));
    pending.busy=true;pending.error='';let remaining=pages.length;
    for(const [provider,number] of pages){
      const kind='platform-search';
      const request=kind==='platform-search'?JSON.stringify({source:sourceCodes[provider],type:pending.tab,query:pending.q,page:number}):pending.q;
      requestPublic(kind,request,result=>{
        if(searchOnline!==pending)return;
        if(result.error){
          failed.set(provider,{provider,number,message:sourceNames[provider]+'：'+result.error});
          pending.nextPages[provider]=0;
        }else{
          failed.delete(provider);
          const before=pending.tracks.length+pending.entities.length;
          const typed=new Map(pending.tracks.map(t=>[t.id,t]));for(const t of result.tracks||[])if(t?.id)typed.set(t.id,t);
          pending.tracks=[...typed.values()];
          for(const row of result.entities||[])if(row?.id&&!pending.entities.some(e=>e.id===row.id&&e.platform===row.platform))pending.entities.push(row);
          const more=Number(result.nextPage);
          pending.nextPages[provider]=(more>number&&more<=30&&(number===1||pending.tracks.length+pending.entities.length>before))?more:0;
        }
        if(--remaining===0){
          pending.busy=false;pending.failed=[...failed.values()];
          pending.error=pending.failed.map(item=>item.message).join('；');cacheSearch(key,pending);
        }
        if(page==='search')fillSearch();
      });
    }
  }
  function retrySearch(){
    const pending=searchOnline;if(pending.busy)return;
    if(!pending.failed?.length){runSearch();return;}
    fetchSearchPages(pending,pending.failed.map(({provider,number})=>[provider,number]),searchKey());fillSearch();
  }
  function searchMore(){
    const pending=searchOnline;if(pending.busy)return;
    fetchSearchPages(pending,Object.entries(pending.nextPages||{}).filter(([,n])=>n>0),searchKey());fillSearch();
  }
  function searchEntity(index){
    const row=searchOnline.entities?.[Number(index)];if(!row)return;
    if(row.platform==='local'&&row.kind==='playlist'){go(`playlist/${row.id}`);return;}
    searchReturn={q:searchSubmitted,scope:searchScope,tab:searchTab,result:searchOnline};
    openBrowseRow(row,'search');
  }
  function openBrowseRow(row,back){
    const id=`browse-${++browseSeq}`, avatar=row.kind==='artist', scriptEntity=row.platform==='script'&&row.plugin;
    const view={id,title:row.title,label:avatar?'歌手':'歌单详情',source:scriptEntity?sourceNames[row.plugin]||'音源插件':sourceNames[row.platform]||'已加入曲目',art:row.cover||'',avatar,browse:true,back,tracks:row.local||[],error:'',skipped:0};
    const kind=scriptEntity?'script-entity':row.kind==='artist'?(row.platform==='netease'?'wy-artist-tracks':'platform-artist'):'platform-detail';
    if(!row.local)view.request={kind,value:scriptEntity?JSON.stringify({plugin:row.plugin,type:row.kind,item:row.raw}):kind==='platform-detail'?JSON.stringify({platform:row.platform,id:row.id,browse:true}):kind==='platform-artist'?JSON.stringify({platform:row.platform,id:row.id,name:row.title}):row.id};
    browsePages.set(id,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${id}`);
    loadBrowse(id);
  }
  function loadBrowse(id,refresh=false,playNow=false){
    const view=browsePages.get(id);if(!view?.request||!platformScopeValid(view.accountScope))return;
    const visible=()=>page==='playlist'&&listId===id;
    if(refresh){
      view.refreshing=true;
      if(visible())showPull(root.querySelector('.pull-slot'),0,true);
    }
    if(view.busy)return;
    const qishuiMode=view.request.kind==='qishui-feed';
    view.busy=true;view.error='';view.refreshError='';
    if(visible()&&!refresh&&(!view.tracks.length||qishuiMode))render();
    requestPublic(view.request.kind,view.request.value,result=>{
      if(browsePages.get(id)!==view)return;
      const refreshed=view.refreshing;
      view.busy=view.refreshing=false;
      if(!platformScopeValid(view.accountScope))return;
      if(result.error){
        if(!view.tracks.length)view.error=result.error;
        else if(refreshed||qishuiMode||view.accountScope)view.refreshError=result.error;
      }else if(qishuiMode&&!result.tracks.length&&view.tracks.length){
        view.refreshError='平台暂未返回新推荐。';
      }else{
        view.tracks=result.tracks;view.skipped=result.skipped||0;view.desc=result.note||view.desc;
        if(result.cover)view.art=result.cover;
        if(qishuiMode){
          view.moreError='';view.personal=result.personal===true;
          const nick=qishuiNickname();
          view.source=view.personal?`汽水音乐${nick?` · ${nick}`:''}`:providerNames.qishui;
        }
        saveBrowseCache(view);
      }
      if(refreshed)trace(`歌单刷新 ${result.error?'失败':`完成 ${view.tracks.length} 首`}`);
      if(visible()&&!(playNow&&!result.error&&result.tracks.length&&view.tracks.length&&play(view.tracks,view.tracks[0].id,true)))render();
    });
  }
  function translationControl(value){
    const on=Boolean(value&&data.showTranslation);
    return `<button type="button" class="icon-btn lyric-lang" ${attrs('toggle-translation')} role="switch" aria-label="${value?'歌词翻译':'当前歌词暂无译文'}" aria-checked="${on}" ${value?'':'disabled'}><svg class="icon" aria-hidden="true"><use href="icons.svg#ic-tingyu-translate-outline"></use></svg></button>`;
  }
  const stageText=()=>({resolve:'正在向音源取播放地址…',platform:'正在连接平台…',download:'正在准备音频…',buffering:'正在缓冲音频…'})[playing.stage]||'正在打开音频…';
  // 原生把「仅提供约 N 秒试听」「未授权」「音源失败」都写在 error 里，这里保留原文分层次显示，不统一成「播放失败」。
  function playIssue(){
    const error=String(playing.error||'').trim(), notice=String(playing.notice||'').trim();
    const text=error||notice;
    if(!text)return null;
    const tone = !error ? 'note'
      : /试听/.test(text) ? 'trial'
      : /授权|未登录|登录|会员|会话/.test(text) ? 'auth'
      : /音源|脚本|取链|域名|播放地址|在线/.test(text) ? 'source'
      : 'error';
    return {text,tone};
  }
  const sourceId=id=>typeof id==='string'&&/^[a-z0-9-]{1,48}$/.test(id);
  function sourceGroups(){
    if(Array.isArray(data.sourceGroups))return data.sourceGroups;
    try{const rows=JSON.parse(localStorage.getItem(sourceGroupKey)||'[]');return rows.filter(g=>Array.isArray(g)&&g.length>1&&g.length<=8&&g.every(sourceId)).slice(0,64);}catch{return [];}
  }
  function editSourceGroups(action,track,other,groups){
    if(typeof native?.editSourceGroups!=='function'){toast('请在 Android 安装包内编辑音源关联。');return false;}
    if(!Array.isArray(data.sourceGroups)){
      reloadLibraryState();
      if(!Array.isArray(data.sourceGroups)){toast('旧音源关联尚未迁入，原记录保留。请稍后重试。');return false;}
    }
    const result=useNative(n=>n.editSourceGroups(action,track,other,JSON.stringify(groups)));
    if(result!==''){if(result)toast(result);reloadLibraryState();return false;}
    reloadLibraryState();return true;
  }
  const providerLabel=code=>({wy:'网易云音乐',tx:'QQ 音乐',qs:'汽水音乐',kw:'酷我音乐',kg:'酷狗音乐',mg:'咪咕音乐'})[code]||'原平台';
  function playerSourceName(key,actual=false){
    const [group,id,provider]=String(key||'').split(':');
    if(group==='native')return providerLabel(id);
    if(group==='lx'){const script=id?scripts().find(item=>item.id===id)?.name:'';return actual&&provider?providerLabel(provider)+' · '+(script||'洛雪'):'洛雪';}
    if(group==='mf'){const script=scripts().find(item=>item.id===id);return script?.name||'MusicFree';}
    if(group==='direct'||group==='url')return '导入音源';
    return '';
  }
  function activeSourceName(track=current()){
    return playerSourceName(playing.audioSource,true)||(playing.status==='loading'?'正在解析音源':!track?'选择音源':reference(track)||track.kind==='script'?'音源未确认':track.kind==='demo'?'内置试听':'本地音频');
  }
  const sourceChoices=id=>parse(native?.playerSourceChoices?.(id),{})||{};
  const sourceOptionKey=source=>String(source||'').startsWith('lx:')?'lx':source;
  function playerSources(track=current()){
    if(!track){toast('先选择一首歌曲。');return;}
    const groupsAtOpen=sourceGroups();
    const st=sourceChoices(track.id),currentKey=sourceOptionKey(playing.audioSource),links=groupsAtOpen.find(g=>g.includes(track.id))||[];
    const rows=(Array.isArray(st.keys)?st.keys:[]).filter(key=>playerSourceName(key)).map(key=>({key,linked:null}));
    for(const id of links){
      const item=byId.get(id);if(!item||id===track.id)continue;
      const key='native:'+sourceCodes[item.kind],pair=sourceChoices(id);
      if(Array.isArray(pair.keys)&&pair.keys.includes(key)){
        const at=rows.findIndex(row=>row.key===key);if(at>=0)rows.splice(at,1);
        rows.push({key,linked:item});
      }
    }
    const details=[playing.quality?currentQuality():'',time(playing.duration||track.duration)].filter(Boolean).join(' · ');
    const choiceRows=rows.map(({key,linked},index)=>{
      const on=currentKey===key;
      const note=on?'当前来源'+(details?' · '+details:''):linked?'本机合并的版本':key==='lx'?'按已启用的洛雪脚本顺序解析':'尝试查找同一录音';
      return `<button type="button" class="player-source-row${on?' is-active':''}" ${attrs('panel-action',index)} ${on?'aria-current="true"':''}><span class="player-source-symbol">${icon(key==='lx'?'code':'music',true)}</span><span class="player-source-text"><strong>${esc(playerSourceName(key))}</strong><small>${esc(note)}</small></span><span class="player-source-end">${on?icon('check',true):'播放'}</span></button>`;
    }).join('');
    const linkedRows=links.filter(id=>id!==track.id).map(id=>{const row=byId.get(id);return `<li><span>${esc(row?playerSourceName('native:'+sourceCodes[row.kind]):'已失效的来源')}</span>${action('panel-action','拆分','split:'+id,'text-link')}</li>`;}).join('');
    panel('选择音源',`<div data-player-sources><p class="sheet-note">${esc(track.title)} · ${esc(artist(track))}</p><div class="player-source-list">${choiceRows||empty('没有其他可用音源','当前是本机音频，或没有可用于这首歌的已启用音源。')}</div>${rows.length?`<label class="toggle-row player-prefer-source"><span>以后优先用所选音源</span><input type="checkbox" name="prefer-source"></label>`:''}
      ${st.preferred?`<p class="sheet-note">首选：${esc(playerSourceName(st.preferred))} ${action('panel-action','恢复原顺序','reset','text-link')}</p>`:''}${reference(track)?action('panel-action','合并到…','merge','text-link','git-merge'):''}${linkedRows?`<ul class="player-linked-sources" aria-label="本机关联">${linkedRows}</ul>`:''}<p class="sheet-note">会保留当前歌曲和进度。所选音源不可用时继续尝试其他已启用来源，换源不转移会员权益。</p></div>`,null,key=>{
      syncPlayerFrame();if(playing.id!==track.id){dialog.close();toast('歌曲已切换，请重新选择。');return;}
      if(key==='merge'){playerSourceMerge(track);return;}
      if(key==='reset'){useNative(n=>n.resetPlayerSource());playerSources(track);return;}
      if(key.startsWith('split:')){
        if(editSourceGroups('split',track.id,key.slice(6),groupsAtOpen))playerSources(track);
        return;
      }
      const row=rows[Number(key)];if(!row)return;
      const remember=Boolean(content.querySelector('[name="prefer-source"]')?.checked);
      useNative(n=>n.selectPlayerSource(track.id,row.key,row.linked?.id||'',remember));dialog.close();
    });
  }
  function playerSourceMerge(track){
    const groups=sourceGroups(),from=groups.find(g=>g.includes(track.id))||[track.id];
    const choices=[...new Map([...catalog,...(searchOnline.tracks||[]),...names()].map(t=>[t.id,t])).values()].filter(t=>reference(t)&&t.kind!==track.kind&&!from.includes(t.id)&&norm(t.title)===norm(track.title)).slice(0,20);
    const rows=choices.map((t,index)=>`<label class="source-merge-option"><input type="radio" name="target" required value="${index}"><span><strong>${esc(t.title)}</strong><small>${esc(artist(t))} · ${esc(providerLabel(sourceCodes[t.kind]))}</small></span></label>`).join('');
    panel('合并到…',`<form class="dialog-fields" data-source-merge><p class="sheet-note">把「${esc(track.title)} · ${esc(artist(track))}」与同一录音的其他来源关联。仅在本机生效，可在换源面板拆分，不删除歌曲或歌单。</p><div class="source-merge-list">${rows||empty('没有可合并的不同来源','先在搜索中找到这首歌的其他平台版本。不同录音不会关联。')}</div><div class="utility-actions">${action('panel-action','返回音源','back','secondary-btn')}${rows?formSubmit('合并'):''}</div></form>`,form=>{
      syncPlayerFrame();const target=choices[Number(form.get('target'))];if(!target||form.get('target')===null||playing.id!==track.id)return;
      if(editSourceGroups('merge',track.id,target.id,groups)){readCatalog();playerSources(track);toast('已在本机关联，可拆分。');}
    },()=>playerSources(track));
  }
  function player() {
    const track = current(), duration = playing.duration || track?.duration || 0;
    const lyric = track ? data.lyrics[track.id] || '' : '';
    const translation=track?data.translations[track.id]||'':'';
    const lines=M.lyricLines(lyric,translation);
    const lyricBody=lines.length?lines.map(line=>`<p class="lyric" data-time="${line.time}">${esc(line.text)}${data.showTranslation&&line.translation?`<small>${esc(line.translation)}</small>`:''}</p>`).join(''):lyric?`<p class="plain-lyrics">${esc(lyric)}${translation&&data.showTranslation?`\n\n${esc(translation)}`:''}</p>`:empty('暂无歌词','可匹配同名 LRC 或主动查找在线歌词。');
    const status=lyricRequest===track?.id?'正在查找这个版本的歌词…':lyricResults.get(track?.id)||'';
    const translationHint = '';
    const art=playerTab==='cover'?img(track,'player-cover'):`<div class="lyric-stage"><section class="player-lyrics" aria-label="歌曲歌词" ${lines.length?'data-timed tabindex="0"':''}>${lyricBody}</section><div id="lyric-cue" class="lyric-cue" hidden><time>0:00</time><span></span>${glyphButton('lyric-seek','player-play','跳到这句歌词')}</div>${status?`<p class="lyric-status" role="status">${esc(status)}</p>`:''}${translationHint}</div>`;
    return `${titleBar('正在播放','home',glyphButton('player-more','dots','播放设置')).replace('<span class="playlist-top-title">正在播放</span>',`<button type="button" class="player-source-pill" ${attrs('player-sources')} aria-haspopup="dialog" aria-label="选择音源">${icon('music',true)}<span>${esc(activeSourceName(track))}</span>${icon('chevron-down',true)}</button>`)}<main class="player-main"><div class="player-display-row"><nav class="player-tabs" role="tablist" aria-label="显示方式">${[['cover','歌曲'],['lyrics','歌词']].map(([id,label])=>action('player-tab',label,id,'','',`role="tab" aria-selected="${id===playerTab}"`)).join('')}</nav></div>${art}
<div class="player-info"><div class="grow"><h1>${esc(track?.title||'还没有歌曲')}</h1><p>${esc(track?artist(track):'听屿')}<button type="button" class="quality-tag" data-op="set-quality" aria-label="选择音质">${esc(currentQuality())}</button></p></div><div class="player-info-actions">${translationControl(translation)}${glyphButton('add-current','plus','加入歌单')}${glyphButton('like','heart',data.liked.includes(track?.id)?'取消喜欢':'喜欢这首歌',track?.id,data.liked.includes(track?.id)?'is-liked':'',`aria-pressed="${data.liked.includes(track?.id)}"`)}</div></div>
      <div class="progress-control"><input id="seek" type="range" min="0" max="${duration||1}" value="${playing.position||0}" aria-label="播放进度" ${playing.id&&playing.duration?'':'disabled'}><div class="progress-times"><span id="time-now">${time(playing.position)}</span><span id="time-end">${time(duration)}</span></div></div>
      <div class="player-controls"><button type="button" class="icon-btn player-mode" data-op="mode" aria-label="播放模式：${modeInfo()[0]}">${icon(modeInfo()[1])}<span class="mode-one" aria-hidden="true" ${playing.mode==='one'?'':'hidden'}>1</span></button>${glyphButton('prev','player-skip-back','上一首')}${glyphButton('toggle',active()?'player-pause':'player-play',active()?'暂停播放':'开始播放',undefined,'play-toggle')}${glyphButton('next','player-skip-forward','下一首')}${glyphButton('queue','menu','播放队列')}</div>
      <div class="player-bottom">${action('mode',modeInfo()[0],undefined,'')}<a id="player-fix" class="text-link" href="#sources" hidden>去音源设置</a>${routeLink('discover','去发现下一首','text-link','chevron-right')}</div><p id="player-message" class="controls-message" aria-live="polite" hidden></p></main>`;
  }
  function utility(label, desc, back, html) { return `${titleBar(label,back)}<main class="utility-main">${heading(label,desc)}${html}</main>`; }
  function scanPage() {
    const s = mediaScan;
    let body;
    if (s.phase === 'busy') {
      body = `<div class="surface media-scan-card" aria-live="polite"><div class="media-scan-orb is-scanning" aria-hidden="true">${icon('search')}</div><h2>正在扫描本机音乐</h2><p class="note-block" id="scan-progress-copy">${s.percent === null ? '等待读取系统音乐库，首次需授权。' : `已扫描 ${s.percent}%`}</p><progress id="scan-progress" max="100" aria-label="扫描进度" ${s.percent === null ? '' : `value="${s.percent}"`}></progress></div>`;
    } else if (s.phase === 'ready' || s.phase === 'adding') {
      const rows = s.rows.slice(0,s.limit);
      const added = s.rows.filter(t=>t.existing).length;
      const disabled = s.phase === 'adding' ? 'disabled' : '';
      body = `<div class="scan-summary"><div><h2>扫描结果</h2><p class="small muted">找到 ${s.total} 首 · ${added} 首已加入</p></div>${action('scan-start','重新扫描',undefined,'text-link','',disabled)}</div>`;
      if (s.rows.length < s.total) body += `<p class="utility-note">显示前 ${s.rows.length} 首系统索引曲目。</p>`;
      if (s.message) body += `<p class="utility-note" role="status">${esc(s.message)}</p>`;
      if (!rows.length) body += empty('没有发现可选音乐','系统还未索引的歌曲可以通过文件选择器手动导入。',action('pick','手动导入','audio'));
      else {
        body += `<ul class="scan-results" aria-label="扫描到的歌曲">${rows.map(t=>`<li><label class="sync-choice">${img(t)}<span class="grow"><strong>${esc(t.title)}</strong><small>${esc(artist(t))}${t.existing?' · 已在本地':t.duration?` · ${time(t.duration)}`:''}</small></span><input class="check-hit" type="checkbox" aria-label="选中 ${esc(t.title)}" data-scan-id="${esc(t.id)}" ${t.existing||disabled?'disabled':''} ${s.chosen.has(t.id)?'checked':''}></label></li>`).join('')}</ul>`;
        if (rows.length < s.rows.length) body += action('scan-more',`显示更多（${rows.length}/${s.rows.length}）`,undefined,'text-link','',disabled);
        body += `<footer class="scan-footer">${action('scan-all','全选',undefined,'secondary-btn','',disabled)}${action('scan-add','加入本地音乐',undefined,'primary-btn','plus',disabled)}</footer>`;
      }
    } else {
      body = `<div class="surface media-scan-card"><div class="media-scan-orb" aria-hidden="true">${icon('music')}</div><h2>${s.phase==='error'?'暂时无法扫描':'查找本机歌曲'}</h2><p class="note-block">${esc(s.message || '读取 Android 音乐库，扫描不会复制文件或自动加入。')}</p>${action('scan-start',s.phase==='error'?'重试扫描':'开始扫描',undefined,'primary-btn','search')}</div><p class="utility-note">首次需要系统音频权限。没有被系统识别的文件仍可${action('pick','手动导入','audio','text-link')}。</p>`;
    }
    return utility('扫描本机音乐','扫描后勾选需要加入听屿的歌曲。','playlist/local',body);
  }
  function updateScanSelection() {
    const add = root.querySelector('[data-op="scan-add"]'), all = root.querySelector('[data-op="scan-all"]');
    if (!add || !all) return;
    const s = mediaScan, count = s.chosen.size, available = s.rows.filter(t=>!t.existing).length;
    add.textContent = s.phase==='adding' ? '正在加入…' : `加入本地音乐（${count}）`;
    add.disabled = !count || s.phase==='adding';
    all.textContent = count > 0 && count===available ? '取消全选' : '全选未加入';
    all.disabled = !available || s.phase==='adding';
  }
  const downloadFolder = () => native?.downloadDirectory?.() || '应用专用目录';
  function cacheUsage(){
    const stats=parse(native?.cacheStats?.(),{});
    const sizes=[stats.audio,stats.covers,stats.offline];
    if(!sizes.every(value=>Number.isSafeInteger(value)&&value>=0))return null;
    return {...stats,total:sizes.reduce((sum,value)=>sum+value,0)};
  }
  const cacheLimitLabel=value=>value===null?'—':value===0?'不限制':`${value} MB`;
  const preferenceSection=(title,rows,note='')=>`<section class="utility-section"><h2>${title}</h2><div class="surface preferences-fields">${rows}</div>${note?`<p class="utility-note">${esc(note)}</p>`:''}</section>`;
  function settings() {
    const row=settingRow,section=preferenceSection;
    const stats=cacheUsage();
    const exclusive=`<label class="toggle-row preference-toggle"><span>独占播放<small id="exclusive-playback-help">关闭后不抢音频焦点，可与游戏同时出声。</small></span><input id="exclusive-playback" type="checkbox" role="switch" ${native?.exclusivePlayback?.()!==false?'checked':''} ${native?.setExclusivePlayback?'':'disabled'} aria-label="独占播放" aria-describedby="exclusive-playback-help"></label>`;
    const wifi=`<label class="toggle-row">仅在 Wi-Fi 下下载<input id="wifi" type="checkbox" role="switch" ${data.wifiOnly?'checked':''} aria-label="仅在 Wi-Fi 下下载"></label>`;
    return `${utilityHeader('听屿','library')}<main class="utility-main settings-main">${heading('设置','管理播放、账号和本地存储。')}
      ${section('播放',row('音乐源','顺序、插件与换源',null,'sources')+row('播放上报','平台与授权',null,'play-reporting')+row('在线播放音质',qualityLabel(),'set-quality')+row('睡眠定时',sleepStatus(),'sleep')+exclusive)}
      ${section('账号与歌单',row('平台账号','登录与歌单同步',null,'accounts')+row('导入与备份','本机音乐、歌单与备份',null,'sync'))}
      ${section('下载与存储',wifi+row('下载保存目录',downloadFolder(),'download-menu')+row('清理缓存',stats?fmtBytes(stats.total):'—',null,'storage'),'离线保存保留平台提供的原始音质，不转码。')}
      ${section('关于与诊断',row('诊断日志','排查播放问题','diagnostics')+row('关于听屿','版本与音源协议','about'),`听屿 ${native?.version?.()||'0.2.0'} · Android 内测版`)}</main>`;
  }
  const reportRows=[['netease','网易云音乐'],['qq','QQ 音乐'],['qishui','汽水 · 播放统计'],['qishui-history','汽水 · 最近播放']];
  const reportLabel=state=>({waiting:'等待实播',skipped:'未发送',receipt:'接口有回执',failed:'未确认接收',unconfirmed:'未确认接收'})[state]||'暂无记录';
  function updateReportResults(){
    const all=parse(native?.reportStatus?.(),{});
    for(const [key] of reportRows){
      const line=root.querySelector('[data-report-result="'+key+'"]'), row=all[key];if(!line)continue;
      const badge=line.querySelector('.quality-value'), note=line.querySelector('small');
      const label=reportLabel(row?.state), detail=typeof row?.note==='string'?row.note:'';
      if(badge.textContent!==label)badge.textContent=label;
      if(note.textContent!==detail)note.textContent=detail;
      note.hidden=!detail;
    }
  }
  function playReportingPage() {
    const toggle=(key,label,note)=>`<label class="toggle-row preference-toggle"><span>${esc(label)}<small id="report-help-${key}">${esc(note)}</small></span><input type="checkbox" role="switch" data-report-option="${key}" ${native?.reportOption?.(key)===true?'checked':''} ${native?.setReportOption?'':'disabled'} aria-label="${esc(label)}" aria-describedby="report-help-${key} play-reporting-help"></label>`;
    return `${utilityHeader('设置','settings')}<main class="utility-main" id="play-reporting-settings">
      <header class="utility-heading"><h1>播放上报</h1><p id="play-reporting-help">按实际播放曲目的平台上报，需关联对应账号。<br>不补报历史，平台回执不等于入账。</p></header>
      ${preferenceSection('网易云音乐',toggle('netease','网易云播放记录','有效播放按实际收听时长计算。'))}
      ${preferenceSection('QQ 音乐',toggle('qq','QQ 音乐播放统计','上报本人编号、曲目和实际播放时长。'))}
      ${preferenceSection('汽水音乐',toggle('qishuiReport','汽水播放上报','进度、时长、播放计数和最近播放；账号推荐附近期曲目与实播时长。')+
        toggle('qishuiReportScripts','包含同曲目的脚本音源','需开启上方授权，且确认是同一首汽水全曲。'),'合并后需重新开启，使用已关联账号与设备标识。')}
      <section class="utility-section"><h2>最近上报结果</h2><div class="surface preferences-fields">${reportRows.map(([key,label])=>`<div class="control-row report-result" data-report-result="${key}"><div class="grow"><span>${esc(label)}</span><small hidden></small></div><span class="quality-value" role="status">暂无记录</span></div>`).join('')}</div>
      <p class="utility-note">有回执只代表接口响应；是否记入账号，请查看对应平台记录。</p>${accountConnected('qishui')?action('account-tracks','核对汽水最近播放','qishui:recent','secondary-btn'):''}</section>
    </main>`;
  }
  function storagePage() {
    const stats=cacheUsage();
    const {audio=0,covers=0,offline=0,total=0}=stats||{};
    const limitMb=Number.isSafeInteger(stats?.limitMb)&&stats.limitMb>=0?stats.limitMb:null;
    const maxLimit=Math.max(4096,limitMb||0), limitInput=limitMb===null?'disabled':`value="${limitMb}"`;
    const limitUse=limitMb>0?`（已用 ${Math.round(audio*100/(limitMb*1048576))}%）`:'';
    const lyricsCount=Object.keys(data.lyrics||{}).length;
    const parts=[['audio','播放缓存',audio],['covers','封面缓存',covers],['offline','离线文件',offline]];
    const shown=v=>stats?fmtBytes(v):'—';
    const dot=(cls,label,detail)=>`<span><i class="dot ${cls}"></i>${esc(label)} ${esc(detail)}</span>`;
    const row=(key,label,detail)=>`<div class="control-row cache-row"><div class="grow"><h3>${esc(label)}</h3><p>${esc(detail)}</p></div><button type="button" class="secondary-btn" ${attrs('cache-clear',key)} aria-label="清理${esc(label)}">清理</button></div>`;
    // SVG geometry is not an inline style, so the existing WebView CSP stays enforced.
    let offset=0;
    const segments=total?parts.map(([key,,size])=>{
      const x=offset;offset+=size;
      return size?`<rect class="storage-seg ${key}" x="${x*100/total}" width="${size*100/total}" height="10"/>`:'';
    }).join(''):'';
    const summary=!stats?'暂未读取缓存占用':total?'全部缓存占用分布':'当前没有缓存文件';
    return `${utilityHeader('设置','settings')}<main class="utility-main">${heading('清理缓存','总占用看全部，上限只管播放缓存。')}
      <section class="utility-section"><h2>总占用</h2><div class="surface storage-card">
        <div class="storage-total"><strong>${esc(shown(total))}</strong><span>播放 + 封面 + 离线 合计</span></div>
        <div class="storage-bar" role="img" aria-label="${summary}">${segments?`<svg viewBox="0 0 100 10" preserveAspectRatio="none" aria-hidden="true">${segments}</svg>`:''}</div>
        <div class="storage-legend">${parts.map(([key,label,size])=>dot(key,label,shown(size))).join('')}${dot('lyrics','歌词',`${lyricsCount} 首，不计体积`)}</div>
        <p class="utility-note">${!stats?'暂未读到缓存大小，可以返回后重试。':'播放缓存指播过的曲目自动留存的音频副本，只有它受下面的上限约束；封面和离线文件计入总占用，歌词只按首数统计，不计入这里的文件体积。'}</p>
      </div></section>
      <section class="utility-section"><h2>缓存明细</h2><div class="surface preferences-fields">
        ${row('audio','播放缓存',stats?`${shown(audio)} · ${Number(stats.audioCount)||0} 首 · 受上限约束${limitUse}`:'暂未读到占用')}
        <div class="cache-limit">
          <div class="cache-limit-head"><span>播放缓存上限</span><strong data-cache-limit-value>${cacheLimitLabel(limitMb)}</strong></div>
          <div class="cache-slider-slot"><input class="cache-slider" type="range" min="0" max="${maxLimit}" step="1" ${limitInput} data-cache-limit aria-label="播放缓存上限"></div>
          <div class="cache-limit-foot"><span>0 表示不限制</span><label class="cache-limit-input"><input type="number" min="0" max="${maxLimit}" step="1" ${limitInput} data-cache-limit-input aria-label="自定义上限 MB"> MB</label></div>
          <p class="utility-note">上限只统计播放缓存的字节；超出时先清理较早保存的副本，封面与离线文件不受影响。</p>
        </div>
        ${row('covers','封面缓存',`${shown(covers)} · 不计入上限`)}
        ${row('offline','离线文件',`${shown(offline)} · 手动保存，不计入上限`)}
        ${row('lyrics','歌词',`${lyricsCount} 首 · 不计入上限`)}
      </div><p class="utility-note">离线文件是你主动保存的，删掉后需要重新下载；播放缓存删掉只影响下次是否需要联网取流。</p></section></main>`;
  }
  const scripts=()=>parse(native?.scripts?.(),[]);
  let scriptSearch=null;
  const playable=track=>!!track;
  const sourcePage=()=>page==='sources'||page==='custom-sources';
  const sourceManager=window.createSourceManager({native,scripts,parse,esc,icon,attrs,action,glyphButton,titleBar,heading,dialog,content,panel,toast,useNative,
    names:priorityNames,sourceCodes,current,requestPublic,nextRequest:()=>++publicSeq,subscriptionCards});
  const sourceVariables=window.createSourceVariableEditor({native,scripts,esc,attrs,panel,dialog,content,toast,nextRequest:()=>++publicSeq,back:sourceManager.detail});
  function editSourceDomains(id){
    const p=scripts().find(item=>item.id===id);if(!p)return;
    panel('允许域名',`<form class="dialog-fields"><p class="utility-note">只填写你信任的公网域名，每行一个。不填写地址、账号或密钥。导入域名会保留。</p><label>允许此音源访问<textarea name="hosts" maxlength="1800" rows="5">${esc((p.hosts||[]).join('\n'))}</textarea></label>${formSubmit('保存域名')}</form>`,fields=>{useNative(n=>n.sourceDomains(id,String(fields.get('hosts')||'')));dialog.close();});
  }
  let requestedSourceUpdate='';
  function sourceUpdateLink(id){
    const p=scripts().find(item=>item.id===id);if(!p)return;
    panel('更新链接',`<form class="dialog-fields" data-script-update-link><p class="utility-note">${p.updateHost?'已设置：'+esc(p.updateHost)+'。':''}填写发布者的公开 HTTPS 脚本直链。保存后会检查版本，不会运行脚本。</p><label>HTTPS 更新地址<input name="url" type="url" maxlength="4096" placeholder="https://…/source.js" required></label><p class="utility-note" role="status"></p>${formSubmit('保存并检查')}</form>`,fields=>{
      const form=content.querySelector('[data-script-update-link]');form.querySelector('[type=submit]').disabled=true;
      useNative(n=>n.setScriptUpdateUrl(id,String(fields.get('url')||'')));
    });
  }
  function sourceUpdatePreview(info){
    if(info.id!==requestedSourceUpdate||!sourcePage()||dialog.open)return;requestedSourceUpdate='';
    panel('确认更新音源',`<div class="dialog-copy" data-script-preview><p><strong>${esc(info.name)}</strong> · ${esc(info.from)} → ${esc(info.version)}</p><p class="note-block">来自 ${esc(info.host)}。确认后在隔离环境校验；失败时保留原版本，启停状态不变。</p><p role="status" class="utility-note"></p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认更新',undefined,'primary-btn')}</div></div>`,null,()=>{
      const view=content.querySelector('[data-script-preview]');view.querySelector('[role=status]').textContent='正在隔离校验…';view.querySelector('[data-op=panel-action]').disabled=true;useNative(n=>n.installScript(info.token));
    });
  }
  function scriptImportForm(item={}) {
    panel('在线导入',`<form data-script-import class="dialog-fields"><label>音源地址<input name="url" type="url" required maxlength="4096" placeholder="https://…/plugins.json 或 source.js" value="${esc(item.url||'')}"></label><details class="source-advanced"><summary>高级选项</summary><label>音源格式<select name="mode">${[['auto','自动识别'],['musicfree','MusicFree'],['lx','洛雪／LX'],['json','静态 JS 清单']].map(([id,name])=>`<option value="${id}" ${id===item.mode?'selected':''}>${name}</option>`).join('')}</select></label><label>脚本额外允许的域名<input name="hosts" maxlength="360" value="${esc(item.domains||'')}" placeholder="如 api.example.com"></label></details><p class="utility-note" role="status">支持 HTTPS 的 JS 或 JSON。先查看内容，再确认导入。</p>${formSubmit('读取并预览')}</form>`,fields=>{
      if(!native)throw Error('请在 Android 安装包内导入音源。');
      const form=content.querySelector('[data-script-import]');form.querySelector('[type="submit"]').disabled=true;
      form.querySelector('[role="status"]').textContent='正在读取音源，未运行脚本。';
      try{native.fetchScript(String(fields.get('url')),String(fields.get('mode')),String(fields.get('hosts')||''));}
      catch{form.querySelector('[type="submit"]').disabled=false;throw Error('未能开始读取链接。');}
    });
  }
  function sourceImportMenu() {
    panel('添加自定义音源',`<div class="quality-options">${action('script-import','在线链接',undefined,'quality-option','download')}${action('source-local-file','本地脚本 / 清单',undefined,'quality-option','music')}</div>`);
  }
  function previewSourceFeed(text,origin='',domains='') {
    const feed=M.importSourceFeed(text,origin);
    if(feed.kind==='tracks') {
      panel('确认导入曲目',`<div class="dialog-copy"><p>将加入 ${feed.rows.length} 首。导入不会执行脚本。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认导入',undefined,'primary-btn')}</div></div>`,null,()=>{
        rememberNetwork('saveSources',feed.rows);dialog.close();render();toast('音源清单已保存。');
      });
      return;
    }
    panel('订阅音源',`<p class="sheet-note">共 ${feed.rows.length} 个插件${feed.skipped?`，跳过 ${feed.skipped} 个无效条目`:''}。全部导入会逐个在隔离环境校验；失败保留旧版本，不自动启用。${origin?'保存订阅地址，之后可一键更新。':'本地清单只批量导入，不保存在线订阅。'}</p><div class="utility-actions">${action('panel-action','全部导入'+(origin?'并订阅':''),'all','primary-btn')}</div><div class="quality-options">${feed.rows.map((row,i)=>`<button type="button" class="quality-option lyric-pick" ${attrs('panel-action',i)}><span>${esc(row.name)}<small>${esc(new URL(row.url).hostname)}${row.version?` · ${esc(row.version)}`:''}</small></span>${icon('chevron-right',true)}</button>`).join('')}</div>`,null,i=>{if(i==='all'){subscriptionProgress();useNative(n=>n.importSubscription(text,origin,domains));return;}const row=feed.rows[Number(i)];if(row)scriptImportForm({...row,domains});});
  }
  function subscriptionProgress(state={}){
    const done=Boolean(state.done),failed=state.failures||[];
    panel(done?'订阅处理完成':'正在导入订阅',`<div class="dialog-copy" data-subscription-progress><p role="status">${done?`${state.cancelled?'已取消。':''}成功 ${state.success||0} 个，失败 ${failed.length} 个。`:`${state.completed||0} / ${state.total||'…'} · ${esc(state.name||'正在读取清单…')}`}</p>${failed.length?`<ul>${failed.map(x=>`<li>${esc(x)}</li>`).join('')}</ul>`:''}<p class="utility-note">旧插件与启用状态保留。失败项可用「更新订阅」重试。</p><div class="utility-actions">${done?action('close-panel','完成',undefined,'primary-btn'):action('panel-action','取消剩余任务','cancel','secondary-btn')}</div></div>`,null,()=>{useNative(n=>n.cancelSubscription());const p=content.querySelector('[role=status]');if(p)p.textContent='当前插件完成后取消…';});
  }
  function subscriptionCards(){
    let rows=[];try{rows=JSON.parse(native?.subscriptions?.()||'[]');}catch{}
    return rows.length?`<section class="utility-section"><h2>已订阅</h2>${rows.map(row=>`<article class="utility-card"><h3>${esc(new URL(row.url).hostname)}</h3><p class="utility-note">${esc(row.url)} · ${row.count} 个插件</p><div class="utility-actions">${action('subscription-update','更新订阅',row.id,'secondary-btn')}${action('subscription-remove','取消订阅',row.id,'text-link')}</div></article>`).join('')}</section>`:'';
  }
  function scriptPreview(info) {
    if(info.local ? !sourcePage() : !dialog.open||!content.querySelector('[data-script-import]'))return;
    const mode={musicfree:'MusicFree',lx:'洛雪／LX',json:'静态清单'}[info.mode];
    panel(info.replace?'确认替换脚本':'确认导入音源',`<div class="dialog-copy" data-script-preview><p>${esc(mode)} · ${esc(info.origin)}${info.replace?' · 保留开关与顺序':''}</p><p class="note-block">允许域名：${esc((info.hosts||[]).join('、')||'未声明')}。${info.mode==='json'?'仅解析清单，不执行脚本。':'确认后在隔离环境校验脚本，搜索词或曲目信息仅交给该脚本。请只导入信任的来源。'}</p><p class="small muted">SHA-256：${esc(String(info.sha256).slice(0,16))}…</p><p role="status" class="utility-note"></p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action',info.replace?'确认替换':'确认导入',undefined,'primary-btn')}</div></div>`,null,()=>{
      const view=content.querySelector('[data-script-preview]');view.querySelector('[role="status"]').textContent='正在隔离校验…';
      view.querySelector('[data-op="panel-action"]').disabled=true;useNative(n=>n.installScript(info.token));
    });
  }
  const providerNames={netease:'网易云音乐',qq:'QQ 音乐',kuwo:'酷我音乐',kugou:'酷狗音乐',qishui:'汽水音乐'};
  const accountPlatforms=M.accountPlatforms;
  const platformState=()=>parse(native?.accountState?.(),{});
  const platformOwner=(platform,state=platformState())=>state?.[platform]?.connected?M.accountKey(state[platform].accountKey):'';
  const platformScopeValid=(scope,state)=>!scope||Boolean(scope.owner&&platformOwner(scope.platform,state)===scope.owner);
  const ownedPlatformRows=(platform,owner)=>owner&&data.platformPlaylistOwners[platform]===owner?data.platformLists[platform]:[];
  const accountSteps={
    netease:[
      '扫码：点「扫码或网页登录」，用另一台已登录网易云 App 的设备「扫一扫」本机弹出的二维码，并在那台设备上确认。',
      '网页登录：同一个弹窗里可以切到网页登录，在本机内嵌网页用 163 账号登录（登录表单在 iframe 里，需允许第三方 Cookie）。',
      'Cookie 登录：已有本人账号的登录 Cookie 时，可直接在听屿的本机窗口粘贴并验证。'
    ],
    qq:['QQ 扫码用手机 QQ，微信扫码用微信「扫一扫」，在扫码设备上确认即可。','也可在本机使用 Cookie 登录；只有平台核验本人资料后才切换账号。'],
    qishui:['点「扫码登录」，用另一台设备上的汽水音乐扫码本机弹出的二维码，并在那台设备上确认。','已有本人账号的登录 Cookie 时，也可选「Cookie 登录」。']
  };
  const accountMark=id=>`<span class="account-emblem account-mark" data-platform="${esc(id)}" aria-hidden="true"></span>`;
  function accounts(){
    const state=parse(native?.accountState?.(),{});
    const rows=accountPlatforms.map(id=>{
      const row=state[id]||{},name=providerNames[id];
      const status=row.connected?(row.nickname||'已连接')+(id==='qq'&&row.audience==='web'?' · 网页会话':''):
        row.needsLogin?'登录需更新':row.stored?'已保存 · 待验证':'未登录';
      const login=row.needsLogin?'重新登录':row.stored?'管理':'登录';
      const controls=row.connected?`<div class="account-row-actions">${action('account-disconnect','退出',id,'account-logout','',`aria-label="退出${esc(name)}" aria-haspopup="dialog"`)}${glyphButton('account-menu','dots',`${name}的更多操作`,id,'account-more muted','aria-haspopup="dialog"')}</div>`:
        action('account-access',login,id,'account-login','',`aria-label="${esc(login+name)}" aria-haspopup="dialog"`);
      return `<li class="account-row" data-account-platform="${esc(id)}">${accountMark(id)}<div class="account-caption"><h2>${esc(name)}</h2><p>${esc(status)}</p></div>${controls}</li>`;
    }).join('');
    return `${utilityHeader('设置','settings')}<main class="utility-main">${heading('平台账号','登录后，在「我的」查看对应平台的歌单。')}<ul class="surface account-list" aria-label="音乐平台">${rows}</ul><p class="utility-note">退出账号不会删除已导入的本地歌单。</p><section class="utility-section"><h2>不登录也能导入</h2><div class="surface"><button type="button" class="group-row" ${attrs('playlist-link')} aria-haspopup="dialog"><span class="row-icon">${icon('plus')}</span><div class="grow"><h3>通过分享链接导入</h3><p>导入公开歌单，无需连接账号</p></div>${icon('chevron-right',true)}</button></div></section></main>`;
  }
  function accountAccess(id){
    if(!accountPlatforms.includes(id))return;
    const state=parse(native?.accountState?.(),{})[id]||{},qishui=id==='qishui',qq=id==='qq';
    const login=qq?action('account-qq-qr','QQ 扫码','qq','primary-btn'):
      action(qishui?'account-login':'account-website',qishui?'扫码登录':'扫码或网页登录',id,'primary-btn');
    const other=(qq?action('account-qq-qr','微信扫码','wechat'):qishui?action('account-website','网页登录',id):'')+
      action('account-cookie','Cookie 登录',id)+(qishui?action('qishui-modes','播放模式'):'');
    const backup=qq?'<p class="utility-note">'+action('account-website','QQ 音乐 App 扫码（备用）',id)+'</p>':'';
    const stored=state.stored&&!state.connected?action('account-refresh','重新验证',id)+action('account-disconnect','退出',id,'account-logout'):'';
    panel('登录平台账号',`<div class="dialog-copy" data-account-access><div class="account-auth">${accountMark(id)}<h3>${esc(providerNames[id])}</h3><p class="utility-note">仅使用本人的账号登录。</p></div><div class="utility-actions">${login}${other}${stored}</div><details class="account-help"><summary>登录说明</summary><ol class="account-steps">${accountSteps[id].map(step=>`<li>${esc(step)}</li>`).join('')}</ol>${backup}</details></div>`);
  }
  function accountMenu(id){
    if(!accountPlatforms.includes(id))return;
    if(!accountConnected(id)){accountAccess(id);return;}
    const count=ownedPlatformRows(id,platformOwner(id)).length;
    const row=(op,label,value=id)=>action(op,label,value,'group-row');
    const extra=id==='qishui'?row('account-tracks','我喜欢的','qishui:liked')+row('account-tracks','最近播放','qishui:recent')+row('qishui-modes','播放模式'):'';
    panel(providerNames[id],`<p class="sheet-note">${count?`本机保存了 ${count} 个平台歌单`:'本机尚无已同步的歌单'}</p><div class="dialog-copy"><div class="surface account-menu-rows">${row('account-playlists','管理歌单同步')}${row('account-access','重新登录')}${extra}</div></div>`);
  }
  let accountListRequest=0, manualAccountRequest=null, accountSnapshot='';
  const platformSync=new Map(), platformTried=new Set(), platformErrors=new Map();
  const platformSyncKey=(platform,owner)=>`${platform}:${owner}`;
  function accountPlaylists(platform){
    const owner=platformOwner(platform);
    if(!owner){toast('请先验证此平台账号。');return;}
    const request=++accountListRequest;
    manualAccountRequest={platform,owner,request};
    panel(`${providerNames[platform]} · 我的歌单`,'<div class="dialog-copy" data-account-lists><p role="status">正在读取已授权的歌单…</p></div>');
    useNative(n=>n.accountPlaylists(platform,request));
  }
  // A cached response is equivalent to a sync only for the profile that produced it.
  function syncPlatformLists(platform,force=false,state=platformState()){
    const owner=platformOwner(platform,state), key=platformSyncKey(platform,owner);
    if(!owner||!native?.accountPlaylists||[...platformSync.values()].some(scope=>scope.platform===platform&&scope.owner===owner))return false;
    if(!force&&(data.platformPlaylistOwners[platform]===owner||platformTried.has(key)))return false;
    const request=++accountListRequest;
    platformTried.add(key);platformErrors.delete(key);platformSync.set(request,{platform,owner});
    const started=useNative(n=>{n.accountPlaylists(platform,request);return true;});
    if(!started){platformSync.delete(request);platformErrors.set(key,'未能开始同步，请重试。');}
    return Boolean(started);
  }
  function platformRows(state=platformState()){
    return accountPlatforms.flatMap(platform=>ownedPlatformRows(platform,platformOwner(platform,state)).map(row=>({...row,platform})));
  }
  let platformFilter='all', platformSyncedAt=0;
  function platformSection(state){
    const connected=accountPlatforms.filter(platform=>state?.[platform]?.connected);
    if(!connected.length)return '';
    const filter=connected.length===1?connected[0]:connected.includes(platformFilter)?platformFilter:'all';
    const displayed=filter==='all'?connected:[filter];
    const shown=platformRows(state).filter(row=>displayed.includes(row.platform));
    const chip=(id,label)=>action('platform-filter',label,id,`chip ${filter===id?'selected':''}`,'',`aria-pressed="${filter===id}"`);
    const chips=(connected.length>1?chip('all','全部'):'')+connected.map(platform=>chip(platform,providerNames[platform])).join('');
    const loading=[...platformSync.values()].some(scope=>displayed.includes(scope.platform)&&platformScopeValid(scope,state));
    const failure=displayed.map(platform=>platformErrors.get(platformSyncKey(platform,platformOwner(platform,state)))).find(Boolean);
    const rows=shown.map(row=>`<div class="playlist-editor-row"><button type="button" class="playlist-row" ${attrs('platform-open',`${row.platform}:${row.id}`)}>${playlistRowBody(row,`${row.count} 首 · ${providerNames[row.platform]}`)}</button></div>`).join('');
    const note=loading?'正在同步已连接的平台歌单…':failure?`同步失败：${failure}`:!shown.length?'还没有同步歌单。可到平台账号管理同步范围。':'';
    return `<section class="cloud-library" id="cloud-playlists">${headingRow('平台歌单',routeLink('accounts','管理账号','text-link'))}<div class="chips" role="group" aria-label="已登录的平台">${chips}</div>${rows?`<div class="surface owned-list">${rows}</div>`:''}${note?`<p class="utility-note" role="status">${esc(note)}</p>${loading?'':action('platform-sync','重新同步',filter,'text-link')}`:''}</section>`;
  }
  const CLOUD_CACHE_KEY='tingyu:cloudcache:v1';
  const cloudCache=new Map(Object.entries(parse(localStorage.getItem(CLOUD_CACHE_KEY),{})));
  const saveCloudCache=()=>{try{const entries=[...cloudCache.entries()].slice(-40);localStorage.setItem(CLOUD_CACHE_KEY,JSON.stringify(Object.fromEntries(entries)));}catch(error){}};
  const qishuiNickname=()=>{const name=platformState()?.qishui?.nickname;return typeof name==='string'?name.trim():'';};
  function saveBrowseCache(view){
    if(!view.cacheKey)return;
    cloudCache.delete(view.cacheKey);
    cloudCache.set(view.cacheKey,{tracks:view.tracks,cover:view.art,skipped:view.skipped,personal:view.personal===true});
    saveCloudCache();
  }
  const qishuiScenes={rows:[],busy:false,ready:false,error:''};
  let qishuiModeKey='default';
  function qishuiModes(){
    return [{key:'default',scene:'',title:'默认模式',note:'默认推荐 · 无需登录'},
      {key:'personal',scene:'',title:'按我的口味',note:'账号推荐 · 需签名服务'},
      ...qishuiScenes.rows.map(row=>({key:`scene-${row.id}`,scene:row.id,title:row.title,note:row.group||'按场景浏览推荐'}))];
  }
  function qishuiSceneStatus(){
    if(qishuiScenes.busy)return '<p class="utility-note" role="status">正在读取汽水场景…</p>';
    if(!qishuiScenes.error)return '';
    return `<p class="utility-note" role="status">汽水场景暂未读取：${esc(qishuiScenes.error)}</p>${action('qishui-scene-retry','重试读取场景',undefined,'text-link')}`;
  }
  function qishuiModePicker(){
    panel('汽水 · 播放模式',`<div class="dialog-copy" data-qishui-modes>${qishuiModes().map(row=>`<button type="button" class="playlist-row" ${attrs('discover-mode',row.key)}><div class="grow"><h3>${esc(row.title)}</h3><p>${esc(row.note)}</p></div>${icon('chevron-right',true)}</button>`).join('')}${qishuiSceneStatus()}</div>`);
  }
  function loadQishuiScenes(refresh=false){
    if(qishuiScenes.busy||qishuiScenes.ready&&!refresh)return;
    const paint=()=>{
      if(page==='discover'&&(discoverFilter==='all'||discoverFilter==='qishui'))redrawSoon();
      if(dialog.open&&content.querySelector('[data-qishui-modes]'))qishuiModePicker();
    };
    qishuiScenes.busy=true;qishuiScenes.error='';paint();
    requestPublic('qishui-scenes','',result=>{
      qishuiScenes.busy=false;qishuiScenes.error=result.error;
      if(!result.error){
        const rows=(Array.isArray(result.scenes)?result.scenes:[]).filter(row=>/^\d{1,10}$/.test(row?.id)&&Number(row.id)<=2147483647&&typeof row.title==='string'&&row.title.trim());
        qishuiScenes.rows=[...new Map(rows.map(row=>[String(row.id),{...row,id:String(row.id)}])).values()];
        qishuiScenes.ready=true;
      }
      paint();
    });
  }
  function openQishuiModes(){qishuiModePicker();loadQishuiScenes();}
  function discoverModeCards(){
    const modes=qishuiModes(),current=modes.find(row=>row.key===qishuiModeKey)||modes[0];
    const tabs=modes.map(row=>action('discover-mode',row.title,row.key,`discover-mode-tab${row.key===current.key?' is-on':''}`,'',`role="tab" aria-selected="${row.key===current.key}"`)).join('');
    return `<section class="discover-mode-section">${headingRow('汽水播放模式',`<span class="small muted">${esc(current.note)}</span>`)}<div class="discover-mode-switch" role="tablist" aria-label="汽水播放模式">${tabs}</div><div class="discover-mode-play-row"><button type="button" class="grow discover-mode-open" ${attrs('discover-mode-open',current.key)} aria-label="打开${esc(current.title)}歌单"><strong>${esc(current.title)}</strong><small>${esc(current.note)}</small>${icon('chevron-right',true)}</button><button type="button" class="primary-btn" ${attrs('discover-mode-play',current.key)}>${icon('player-play',true)}<span>播放此模式</span></button></div>${qishuiSceneStatus()}${accountConnected('qishui')?action('signer-setup','设置汽水签名器',undefined,'text-link','settings'):''}</section>`;
  }
  function selectQishuiMode(key,playNow=false){
    const row=qishuiModes().find(mode=>mode.key===key);if(!row)return;
    if(key==='personal'&&!accountConnected('qishui')){toast('按账号口味推荐需要先连接汽水账号。');go('accounts');return;}
    openQishuiFeed(row.scene,row.title,key==='personal'?'personal':'car',playNow);
  }
  function loadMoreQishui(target,automatic=false){
    const view=target||browsePages.get(listId);
    if(view?.request?.kind!=='qishui-feed'||view.busy||view.busyMore||!view.tracks.length||!platformScopeValid(view.accountScope))return;
    if(!automatic)syncPlayerFrame();
    const bound=qishuiPlayback?.view===view&&qishuiPlayback.token===playing.queueFeed?qishuiPlayback:null;
    if(automatic&&!bound)return;
    if(bound)bound.attemptedFor=playing.id;
    const visible=()=>page==='playlist'&&listId===view.id&&browsePages.get(view.id)===view;
    view.busyMore=true;view.moreError='';if(visible())render();
    requestPublic('qishui-feed',view.request.value,result=>{
      view.busyMore=false;
      if(browsePages.get(view.id)!==view&&(!bound||qishuiPlayback!==bound))return;
      if(!platformScopeValid(view.accountScope))return;
      const known=new Set(view.tracks.map(track=>track.id));
      const fresh=result.error?[]:result.tracks.filter(track=>track?.id&&!known.has(track.id)&&known.add(track.id));
      const current=bound&&qishuiPlayback===bound&&playing.queueFeed===bound.token;
      if(!fresh.length){
        view.moreError=result.error||'平台暂未返回新曲目。';
        if(current)bound.blocked=true;
        if(automatic&&current&&!visible())toast('暂未能续播：'+view.moreError);
      }else{
        view.tracks=view.tracks.concat(fresh);saveBrowseCache(view);
        if(current){bound.blocked=false;useNative(n=>n.appendQueue(JSON.stringify(fresh.map(track=>track.id)),bound.token));}
      }
      if(visible())render();
    });
  }
  function maybeExtendFeed(){
    const bound=qishuiPlayback;
    if(!bound||bound.blocked||playing.status!=='playing'||playing.queueFeed!==bound.token||bound.attemptedFor===playing.id||playing.queue.length>=400)return;
    const at=playing.queue.indexOf(playing.id);
    if(at>=0&&at>=playing.queue.length-2)loadMoreQishui(bound.view,true);
  }
  function openQishuiFeed(scene,name,source,playNow=false){
    const mode=source==='personal'?'personal':'car', suffix=scene||'default', key=`qishui-feed-${mode}-${suffix}`;
    const owner=platformOwner('qishui');
    if(mode==='personal'&&!owner){toast('请先验证汽水账号。');go('accounts');return;}
    const cacheKey=owner?`account:qishui:${owner}:feed-v2:${suffix}`:`qishui:feed-v2:${mode}:${suffix}`;
    const previous=browsePages.get(key);
    // Re-entering a mode reuses what was already read; only pull-to-refresh / 重试 fetch again.
    if(previous?.cacheKey===cacheKey){
      go(`playlist/${key}`);
      if(previous.busy||!previous.tracks.length){loadBrowse(key,false,playNow);return;}
      if(playNow&&!play(previous.tracks,previous.tracks[0].id,true))loadBrowse(key,false,true);
      else render();
      return;
    }
    // Old default-mode previews could actually contain personalized results. Never restore those from the old key.
    const cache=cloudCache.get(cacheKey),tracks=Array.isArray(cache?.tracks)?cache.tracks:[];
    const personal=Boolean(cache?.personal&&owner),nick=qishuiNickname();
    const view={id:key,cacheKey,accountScope:owner?{platform:'qishui',owner}:null,title:name||'汽水 · 默认模式',label:'汽水推荐',personal,source:personal?`汽水音乐${nick?` · ${nick}`:''}`:providerNames.qishui,art:cache?.cover||'',browse:true,back:page==='discover'?'discover':'accounts',tracks,skipped:0,error:'',
      request:{kind:'qishui-feed',value:JSON.stringify(owner?{scene:scene||'',source:mode,accountKey:owner}:{scene:scene||'',source:mode})}};
    if(tracks.length)useNative(n=>n.stageCachedPlaylist(JSON.stringify(tracks)));
    browsePages.set(key,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${key}`);
    if(tracks.length&&!playNow){render();return;}
    if(tracks.length&&playNow){if(!play(tracks,tracks[0].id,true))loadBrowse(key,false,true);return;}
    loadBrowse(key,false,playNow);
  }
  function openPrivateBrowse(scope,suffix,kind,params,title,label){
    if(!platformScopeValid(scope)){toast('平台账号已变更，请重新验证。');return;}
    const {platform,owner}=scope;
    const key=`cloud-${++browseSeq}`, cacheKey=`account:${platform}:${owner}:${suffix}`, cached=cloudCache.get(cacheKey);
    const tracks=Array.isArray(cached?.tracks)?cached.tracks:[];
    const view={id:key,cacheKey,accountScope:scope,title,label,source:providerNames[platform],art:cached?.cover||'',browse:true,back:'library',tracks,skipped:cached?.skipped||0,error:'',
      request:{kind,value:JSON.stringify({platform,accountKey:owner,...params})}};
    if(tracks.length)useNative(n=>n.stageCachedPlaylist(JSON.stringify(tracks)));
    browsePages.set(key,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${key}`);
    loadBrowse(key);
  }
  function openAccountTracks(platform,kind,title){
    if(!['liked','recent'].includes(kind))return;
    openPrivateBrowse({platform,owner:platformOwner(platform)},kind,'platform-account-tracks',{kind},title||'账号内容','已登录内容');
  }
  function openPlatformList(platform,id,title,owner=platformOwner(platform)){
    if(!accountPlatforms.includes(platform)||!/^\d{1,22}$/.test(id))return;
    openPrivateBrowse({platform,owner},`playlist:${id}`,'platform-detail',{id,mine:true,browse:true},title||'平台歌单','平台歌单');
  }
  function showAccountPlaylists(result){
    const pending=platformSync.get(result.request);
    if(pending)platformSync.delete(result.request);
    const scope=pending||(manualAccountRequest?.request===result.request?manualAccountRequest:null);
    if(!scope||scope.platform!==result.platform||!platformScopeValid(scope))return;
    const {platform,owner}=scope;
    const key=platformSyncKey(platform,owner);
    const error=result.error||(result.accountKey!==owner||!Array.isArray(result.rows)?'未能确认歌单属于当前平台账号，请重新同步。':'');
    const rows=error?[]:result.rows.filter(row=>/^\d{1,22}$/.test(row?.id)).slice(0,200).map(row=>({
      id:String(row.id),title:String(row.title||'未命名歌单').slice(0,100),count:Math.max(0,Number(row.count)||0),cover:String(row.cover||'').slice(0,300),stamp:String(row.stamp||'').slice(0,40)
    }));
    if(error)platformErrors.set(key,error);
    else {
      platformErrors.delete(key);
      if(!store({...data,platformPlaylistOwners:{...data.platformPlaylistOwners,[platform]:owner},platformLists:{...data.platformLists,[platform]:rows}}))return;
    }
    if(page==='library')render();
    if(pending||!dialog.open||!content.querySelector('[data-account-lists]'))return;
    if(error){content.querySelector('[role="status"]').textContent=error;return;}
    const options=rows.map((row,i)=>`<div class="playlist-editor-row"><button type="button" class="playlist-row" ${attrs('panel-action',i)}>${playlistRowBody(row,`${row.count} 首 · ${providerNames[platform]}`)}</button></div>`).join('');
    panel(`${providerNames[platform]} · 我的歌单`,`<div data-account-lists>${rows.length?`<div class="surface owned-list">${options}</div>`:empty('没有可读取的个人歌单','也可以从公开分享链接导入。')}</div>`,null,i=>{const row=rows[Number(i)];if(row&&platformScopeValid(scope))openPlatformList(platform,row.id,row.title,owner);});
  }
  const webDavSections=[[1,'歌单与喜欢'],[2,'JS 音源'],[4,'登录账号'],[8,'应用设置']];
  const webDavState=()=>parse(native?.webdavStatus?.(),{})||{};
  const webDavNames=mask=>webDavSections.filter(([bit])=>mask&bit).map(([,name])=>name).join('、')||'未选择';
  function webDavFields(name,mask,available=15){return webDavSections.filter(([bit])=>available&bit).map(([bit,label])=>`<label class="toggle-row"><span>${label}</span><input type="checkbox" name="${name}" value="${bit}" ${mask&bit?'checked':''}></label>`).join('');}
  const webDavMask=(form,key)=>form.getAll(key).reduce((mask,value)=>mask|Number(value),0)&15;
  const backupCount=mask=>webDavSections.filter(([bit])=>mask&bit).length;
  function localBackupMask(){
    if(nativeState)return data.localBackupMask;
    try{return (Number(localStorage.getItem(localBackupKey))&15)||1;}catch{return 1;}
  }
  function backupScope(){
    const local=listId==='local',st=local?{}:webDavState(),title=local?'备份内容':'同步内容';
    const group=(name,heading,mask,note)=>`<fieldset class="surface dav-scope-card"><legend>${heading}</legend><p class="utility-note">${note}</p>${webDavFields(name,mask)}</fieldset>`;
    return `${utilityHeader(title,local?'backup/local':'webdav')}<main class="utility-main backup-main"><form id="backup-scope-form" class="dav-scope-form">${local?group('local','选择要备份的数据',localBackupMask(),'只备份勾选内容，不包含音频。账号默认不选；多类备份会加密。'):
      group('manual','手动推送',st.mask||1,'仅在你主动点击推送时使用。')+group('automatic','自动同步',st.autoMask??1,'App 运行中按间隔推送这些内容。默认不备份登录账号。')}${formSubmit('保存范围')}</form></main>`;
  }
  function saveBackupScope(form){
    if(listId==='local'){
      const mask=webDavMask(form,'local');if(!mask){toast('至少选择一类备份内容。');return;}
      if(nativeState){if(!store({...data,localBackupMask:mask}))return;}
      else try{localStorage.setItem(localBackupKey,String(mask));}catch{toast('无法保存备份范围。');return;}
      go('backup/local',true);return;
    }
    const st=webDavState(),mask=webDavMask(form,'manual'),auto=webDavMask(form,'automatic');
    if(!mask||st.auto&&!auto){toast('请选择使用中的备份范围。');return;}
    useNative(n=>n.webdavOptions(mask,auto,Boolean(st.auto)));go('webdav',true);
  }
  function webDavPreview(row){
    if(!row.mask||(row.local?page!=='backup':page!=='webdav'))return;
    panel(row.local?'恢复本地备份':'恢复 WebDAV 备份',`<form class="dialog-fields"><p class="sheet-note">只恢复勾选的类别。保留同名本地歌单及已有登录，补充未保存的曲目；设置只在明确选择后应用，恢复的 JS 音源默认关闭。</p><div class="surface dav-choices">${webDavFields('restore',row.mask&1,row.mask)}</div><div class="utility-actions">${action('close-panel','取消')}${formSubmit('确认恢复')}</div></form>`,form=>{
      const mask=webDavMask(form,'restore');if(!mask)throw Error('至少选择一类。');
      useNative(n=>n.webdavRestore(row.token,mask));dialog.close();
    });
  }
  const davIntervals=[[15,'15 分钟'],[60,'1 小时'],[360,'6 小时'],[1440,'24 小时']];
  const davIntervalName=minutes=>davIntervals.find(([time])=>time===Number(minutes))?.[1]||'1 小时';
  function pickDavInterval(){
    const selected=String(webDavState().interval||60);
    choiceSheet('同步间隔',davIntervals.map(([minutes,label])=>[String(minutes),label,'']),selected,key=>{dialog.close();useNative(n=>n.webdavInterval(Number(key)));});
  }
  function backup(){
    const mask=localBackupMask();
    return `${utilityHeader('本地备份','sync')}<main class="utility-main backup-main"><section class="surface backup-config" aria-labelledby="local-backup-heading"><h2 id="local-backup-heading">${icon('download',true)}本地备份</h2>
      <p class="note-block">导出选中的内容，不包含音频。仅歌单时兼容旧版 JSON；多类备份会使用口令加密。</p>
      <div class="backup-options">${settingRow('备份内容',`已选 ${backupCount(mask)} 项`,null,'backup-scope/local')}</div>
      <div class="utility-actions dav-actions">${action('pick','导入备份','local-backup','secondary-btn','upload')}${action('local-export','导出备份',undefined,'primary-btn','download')}</div>
      <p class="utility-note" data-backup-note role="status"></p></section></main>`;
  }
  let davSaving=false,davDirty=false;
  function webdav(){
    const st=webDavState(),disabled=!st.configured||st.busy?'disabled':'',manual=st.mask||1;
    const field=(label,key,options='')=>`<label class="backup-field"><span>${esc(label)}</span><input class="backup-field-value" name="${key}" ${options}></label>`;
    const logs=Array.isArray(st.logs)?st.logs.filter(line=>typeof line==='string').slice(-24):[];
    return `${utilityHeader('WebDAV 同步','sync')}<main class="utility-main backup-main"><section class="surface backup-config" aria-labelledby="dav-config-heading"><h2 id="dav-config-heading">${icon('settings',true)}连接配置</h2>
      <form id="webdav-config-form" autocomplete="off"><div class="backup-fields">${field('服务器地址','server',`type="url" value="${esc(st.server||'')}" placeholder="https://…/webdav" required maxlength="2048"`)}${field('用户名（可选）','user',`value="${esc(st.user||'')}" maxlength="250"`)}${field('密码（可选）','pass',`type="password" maxlength="1000" placeholder="${st.hasPassword?'已保存，留空保留':'没有密码可留空'}"`)}${st.hasPassword?'<label class="backup-password-choice"><input type="checkbox" name="clearPassword">清除已保存的登录密码</label>':''}${field('备份路径','path',`value="${esc(st.path||'')}" placeholder="/Tingyu/ 或留空" maxlength="512"`)}${field('加密备份口令','key',`type="password" minlength="10" maxlength="1024" placeholder="${st.configured?'地址和用户名不变可留空':'至少 10 位，恢复时需要'}" ${st.configured?'':'required'}`)}</div>
      <p class="utility-note">使用 HTTPS 和已存在的目录。填好后先保存，再拉取或推送；密码不会在页面回读。</p><div class="dav-save">${formSubmit('保存配置')}</div></form>
      <div class="backup-options"><button type="button" class="control-row dav-toggle" ${attrs('webdav-toggle')} role="switch" aria-checked="${Boolean(st.auto)}" aria-label="自动同步" ${st.busy?'disabled':''}><span><strong>自动同步</strong><small>应用运行时按间隔推送，遇到远端冲突不覆盖</small></span><span class="dav-switch" aria-hidden="true"></span></button>
      ${settingRow('同步间隔',davIntervalName(st.interval),'webdav-interval')}${settingRow('同步内容',`手动 ${backupCount(manual)} 项 · 自动 ${backupCount(st.autoMask??1)} 项`,null,'backup-scope/webdav')}</div>
      <div class="utility-actions dav-actions">${action('webdav-preview','拉取',undefined,'secondary-btn','download',disabled)}${action('webdav-upload','推送',undefined,'primary-btn','upload',disabled)}</div></section>
      <section class="surface backup-log" aria-labelledby="dav-log-title"><h2 id="dav-log-title">同步日志</h2><p class="utility-note" role="status" data-webdav-note>${esc(st.note||(st.configured?'可拉取预览或推送加密备份':'先保存连接配置'))}</p><ul data-webdav-logs ${logs.length?'':'hidden'}>${logs.map(line=>`<li>${esc(line)}</li>`).join('')}</ul></section></main>`;
  }
  function refreshBackupStatus(st=webDavState()){
    const plain=root.querySelector('[data-backup-note]');if(plain)plain.textContent=st.note||'';
    const form=root.querySelector('#webdav-config-form');if(!form)return;
    const note=root.querySelector('[data-webdav-note]'),log=root.querySelector('[data-webdav-logs]'),sw=root.querySelector('[data-op="webdav-toggle"]');
    note.textContent=davDirty&&!davSaving?'配置已修改，请先保存。':st.note||(st.configured?'可拉取预览或推送加密备份':'先保存连接配置');
    const rows=Array.isArray(st.logs)?st.logs.filter(line=>typeof line==='string').slice(-24):[];
    log.innerHTML=rows.map(line=>`<li>${esc(line)}</li>`).join('');log.hidden=!rows.length;
    sw.setAttribute('aria-checked',String(Boolean(st.auto)));sw.disabled=Boolean(st.busy||davSaving||davDirty);
    root.querySelector('[data-op="webdav-interval"] .quality-value span').textContent=davIntervalName(st.interval);
    root.querySelector('a[href="#backup-scope/webdav"] .quality-value span').textContent=`手动 ${backupCount(st.mask||1)} 项 · 自动 ${backupCount(st.autoMask??1)} 项`;
    for(const el of root.querySelectorAll('[data-op="webdav-preview"], [data-op="webdav-upload"]'))el.disabled=!st.configured||Boolean(st.busy||davSaving||davDirty);
    form.querySelector('button[type="submit"]').disabled=Boolean(st.busy||davSaving);
  }
  function saveDavForm(form){
    if(davSaving)return;
    const fields=new FormData(form);const config=Object.fromEntries(['server','user','pass','path','key'].map(key=>[key,String(fields.get(key)||'')]));
    config.clearPassword=fields.has('clearPassword');
    davSaving=true;refreshBackupStatus();
    if(!useNative(n=>{n.webdavSaveConfig(JSON.stringify(config));return true;})){davSaving=false;refreshBackupStatus();}
  }
  root.addEventListener('input',event=>{if(event.target.closest('#webdav-config-form')){davDirty=true;refreshBackupStatus();}});
  root.addEventListener('focusin',event=>{if(event.target.matches('#webdav-config-form input[type="password"]'))native?.webdavPrivacy?.(true);});
  root.addEventListener('focusout',event=>{if(event.target.matches('#webdav-config-form input[type="password"]')&&!event.relatedTarget?.matches?.('#webdav-config-form input[type="password"]'))native?.webdavPrivacy?.(false);});
  function sync() {
    return utility('导入与备份','先预览歌单，再决定是否加入听屿。','library',`<section class="utility-section"><h2>导入本机音乐</h2><div class="surface">${group('scan','扫描本机音乐','查找系统已识别的音乐，勾选后加入','search')}<button type="button" class="group-row" ${attrs('pick','audio')}><span class="row-icon">${icon('plus')}</span><div class="grow"><h3>选择音频文件</h3><p>也可从系统文件选择器一次选多首</p></div>${icon('chevron-right',true)}</button><button type="button" class="group-row" ${attrs('pick','audio-folder')}><span class="row-icon">${icon('folder')}</span><div class="grow"><h3>选择音乐文件夹</h3><p>导入该目录及子目录中的音频</p></div>${icon('chevron-right',true)}</button></div></section><section class="utility-section"><h2>导入歌单</h2><div class="utility-card"><p class="note-block">支持网易云、QQ 音乐和汽水等公开歌单，或导入听屿备份与 M3U 文件。不会覆盖已有歌单。</p><div class="utility-actions">${action('pick','选择歌单文件','collection','primary-btn','plus')}${action('playlist-link','从公开链接导入')}</div></div></section><section class="utility-section"><h2>备份与还原</h2><div class="surface">${group('backup/local','本地备份','导出或导入歌单备份','download')}${group('webdav','WebDAV','配置连接、拉取或推送加密备份','settings')}</div></section>`);
  }

  const mainTabs=new Set(['home','discover','library']),savedTabs=new Map();
  let activeTab=null,lastDark=null,routeRevision=0,queuedRender=0;
  function redrawSoon(){
    if(queuedRender)return;
    const revision=routeRevision;
    queuedRender=requestAnimationFrame(()=>{queuedRender=0;if(revision===routeRevision)render();});
  }
  function mountScreen(html){
    const tab=mainTabs.has(page)?page:'';
    if(tab&&activeTab?.name===tab&&activeTab.html===html)return true;
    if(activeTab&&activeTab.name!==tab){
      if(activeTab.name==='discover')root.querySelector('.discover-deck')?.style.removeProperty('transform');
      const nodes=document.createDocumentFragment();nodes.append(...root.childNodes);
      savedTabs.set(activeTab.name,{html:activeTab.html,nodes});
    }
    // Only reuse a subtree after freshly projecting the same model and account state.
    const saved=savedTabs.get(tab),reuse=saved?.html===html;
    if(reuse)root.replaceChildren(saved.nodes);else root.innerHTML=html;
    savedTabs.delete(tab);activeTab=tab?{name:tab,html}:null;
    return reuse;
  }
  function paintChrome(show){
    if(!show){if(chrome.firstChild)chrome.replaceChildren();return;}
    const bar=chrome.querySelector('.tabbar');
    if(!bar||!chrome.querySelector('.mini-player')){chrome.innerHTML=mini()+nav();return;}
    const href='#'+navPage();
    for(const link of bar.querySelectorAll('a')){
      if(link.getAttribute('href')===href){if(link.getAttribute('aria-current')!=='page')link.setAttribute('aria-current','page');}
      else if(link.hasAttribute('aria-current'))link.removeAttribute('aria-current');
    }
  }
  function render(focus = '') {
    if(page==='webdav'&&root.querySelector('#webdav-config-form')){refreshBackupStatus();return;}
    endReorder();stopPlaylistAppend();resetLyricGesture();syncPlayerFrame();
    const dark = page==='player';
    const bodyClass= `${native?'native-app ':''}${dark?'night ':''}${page==='playlist'&&selecting?'is-selecting':''}`.trim();
    if(document.body.className!==bodyClass)document.body.className=bodyClass;
    if(dark!==lastDark){lastDark=dark;native?.theme(dark);}
    if(page==='downloads')readDownloadFrame();
    const views = {home,charts,discover,library,downloads:downloadsPage,playlist,search:searchPage,player,settings,'play-reporting':playReportingPage,sources:sourceManager.overview,'custom-sources':()=>sourceManager.custom(listId),accounts,sync,backup,webdav,'backup-scope':backupScope,scan:scanPage,storage:storagePage};
    const reused=mountScreen(`${native?'':'<div class="web-status" aria-hidden="true"><span>9:41</span><span>▴ 5G</span></div>'}${views[page]()}`);
    if(reused&&page==='library')updateDownloadCaption();
    paintChrome((sourcePage()||['home','discover','library','search','playlist'].includes(page))&&!selecting);
    if (page==='playlist') fillPlaylist();
    if (page==='search') fillSearch();
    if(page==='discover'){
      const card=root.querySelector('[data-discover-swipe]');
      if(discoverSlide&&discoverSlide.id===card?.dataset.discoverSwipe){
        const {direction}=discoverSlide;discoverSlide=null;
        if(!matchMedia('(prefers-reduced-motion: reduce)').matches)card.animate?.([{transform:`translateX(${direction*48}px)`,opacity:.55},{transform:'translateX(0)',opacity:1}],{duration:240,easing:'cubic-bezier(.2,.7,.2,1)'});
      }
      const chip=root.querySelector('.discover-filters [aria-pressed="true"]');
      if(chip&&discoverFilter!=='all')chip.parentElement.scrollLeft=chip.offsetLeft-chip.parentElement.offsetLeft;
    }
    if (page==='scan') updateScanSelection();
    updatePlayer(true,true);
    if (focus) document.querySelector(focus)?.focus({preventScroll:true});
  }
  function locationRoute() {
    const began=performance.now(),revision=++routeRevision,previous=page;
    if(queuedRender){cancelAnimationFrame(queuedRender);queuedRender=0;}
    const [next,arg] = (location.hash.slice(1) || new URLSearchParams(location.search).get('view') || 'home').split('/');
    const returning=page==='playlist'&&browsePages.has(listId)&&next==='search';
    if(next!=='library')editingPlaylists=false;
    if(next!=='discover'){discoverSlide=null;swipe=null;discoverSettling?.cancel();discoverSettling=null;if(roamRequest){roamRequest=null;roamNote='';}}
    page = next==='backup'&&arg==='webdav'?'webdav':next==='playlist'&&arg==='downloads'?'downloads':pages.has(next)?next:'home'; listId = arg || 'featured';requestedSourceUpdate='';
    if(previous==='webdav'&&page!=='webdav'){davSaving=false;davDirty=false;native?.webdavPrivacy?.(false);}
    resetDownloadSelection();
    if(page==='downloads')readCatalog();
    if(page==='playlist'&&!platformScopeValid(browsePages.get(listId)?.accountScope)){go('library',true);return;}
    query=''; sorting='order'; searching=false; selecting=false; selected.clear(); searchTab='songs'; playerTab='cover'; seeking=false;playlistWindowKey='';
    if(page==='search'){
      if(returning&&searchReturn){query=searchSubmitted=searchReturn.q;searchScope=searchReturn.scope;searchTab=searchReturn.tab;searchOnline=searchReturn.result;searchReturn=null;}
      else {searchSubmitted='';searchScope=querySources.includes(arg)||scripts().some(p=>p.id===arg&&p.mode==='musicfree'&&p.active)?arg:'all';}
    }
    if(page==='discover'&&arg==='roam')discoverFilter='all';
    if(dialog.open)dialog.close();window.scrollTo(0,0);
    render(page==='search'?'#global-query':'');
    if(mainTabs.has(page)){
      const tab=page;
      requestAnimationFrame(()=>requestAnimationFrame(()=>{
        if(revision!==routeRevision)return;
        samplePerf('tab-'+tab,performance.now()-began);
        if(tab==='home'){
          loadDiscover('netease');if(data.dailySource!=='local')loadDaily();
        }else if(tab==='discover'){
          loadDiscoverPage();if(arg==='roam')root.querySelector('.discover-roam')?.scrollIntoView({block:'center'});
        }else{
          refreshDownloads();
          if(Date.now()-platformSyncedAt>300000){
            platformSyncedAt=Date.now();platformTried.clear();const state=platformState();
            if(accountPlatforms.map(platform=>syncPlatformLists(platform,true,state)).some(Boolean))redrawSoon();
          }
        }
      }));
    }else if(page==='charts')loadDiscover('netease');
    else if(page==='playlist'&&listId==='daily')loadDaily();
  }
  function go(path, replace = false) {
    if(location.hash===`#${path}`) return;
    const depth = replace?0:(history.state?.depth||0)+1;
    history[replace?'replaceState':'pushState']({depth},'',`#${path}`); locationRoute();
  }
  function toggleFind() {
    searching = !searching;
    if(!searching) query='';
    render(searching?'#list-query':'[data-op="list-search"]');
  }
  function back(fallback = 'home') {
    if(dialog.open) { dialog.close(); return true; }
    if(page==='downloads'&&downloadSelecting){resetDownloadSelection();render('[data-op="download-select"]');return true;}
    if(page==='storage') { go('settings',true); return true; }
    if(page==='playlist' && searching) { toggleFind(); return true; }
    if(selecting) { selecting=false; selected.clear(); render('[data-op="select"]'); return true; }
    if(history.state?.depth>0) { history.back(); return true; }
    if(page!=='home') { go(fallback,true); return true; }
    return false;
  }
  window.tingyuBack = () => back(page==='play-reporting'?'settings':page==='playlist' && listId!=='featured'?'library':'home');
  function paintQueueDrag(d){
    if(queueDrag!==d||!d.from.isConnected||!dialog.open){if(queueDrag===d)finishQueueDrag(false);return;}
    const bounds=d.scroll.getBoundingClientRect(),edge=38;
    const velocity=d.y<bounds.top+edge?-Math.min(14,(bounds.top+edge-d.y)/3):d.y>bounds.bottom-edge?Math.min(14,(d.y-bounds.bottom+edge)/3):0;
    if(velocity)d.scroll.scrollTop+=velocity;
    const y=Math.max(bounds.top+1,Math.min(bounds.bottom-1,d.y));
    const baseY=y+d.scroll.scrollTop-d.top,index=d.boxes.findIndex(box=>baseY>=box.top&&baseY<box.bottom);
    if(index>=0)d.to=index;
    d.rows.forEach((row,i)=>{const dy=i===d.start?d.y-d.down+d.scroll.scrollTop-d.top:(d.to>d.start&&i>d.start&&i<=d.to?-d.height:d.to<d.start&&i>=d.to&&i<d.start?d.height:0);
      row.dataset.shift=String(dy);row.style.setProperty('--queue-shift',dy+'px');});
    d.frame=requestAnimationFrame(()=>paintQueueDrag(d));
  }
  let queueDrop=null;
  function clearQueueOffsets(d){
    d.rows.forEach(row=>{row.classList.remove('is-dragging','is-settling');row.style.removeProperty('--queue-shift');delete row.dataset.shift;});
  }
  function finishQueueDrag(commit){
    const d=queueDrag;if(!d)return;queueDrag=null;clearTimeout(d.timer);cancelAnimationFrame(d.frame);
    if(!commit||!d.lift||d.to===d.start||!d.from.isConnected||!d.rows[d.to]?.isConnected){clearQueueOffsets(d);return;}
    d.from.classList.remove('is-dragging');d.from.classList.add('is-settling');
    d.from.style.setProperty('--queue-shift',((d.to-d.start)*d.height)+'px');
    // Keep the dragged order on screen until the authoritative snapshot replaces it.
    queueDrop={rows:d,before:queueKey,timer:setTimeout(()=>{queueDrop=null;clearQueueOffsets(d);},1400)};
    moveQueueWithUndo(d.from.dataset.qid,d.rows[d.to].dataset.qid);
  }
  document.addEventListener('pointerdown',e=>{
    const grip=e.target.closest?.('[data-op="queue-grip"]'),from=grip?.closest('.q-row'),scroll=from?.closest('.queue-scroller');
    if(!dialog.open||queueDrop||!scroll||grip.disabled||e.button!==0)return;
    e.preventDefault();finishQueueDrag(false);grip.setPointerCapture?.(e.pointerId);
    const rows=[...scroll.querySelectorAll('.q-row')],start=rows.indexOf(from);
    const d=queueDrag={pointer:e.pointerId,from,rows,boxes:rows.map(row=>row.getBoundingClientRect()),start,to:start,scroll,down:e.clientY,y:e.clientY,top:scroll.scrollTop,height:from.getBoundingClientRect().height,lift:false,frame:0};
    d.timer=setTimeout(()=>{if(queueDrag!==d||!from.isConnected)return;d.lift=true;from.classList.add('is-dragging');paintQueueDrag(d);},180);
  });
  document.addEventListener('pointermove',e=>{if(queueDrag?.pointer===e.pointerId)queueDrag.y=e.clientY;});
  document.addEventListener('pointerup',e=>{if(queueDrag?.pointer===e.pointerId)finishQueueDrag(true);});
  document.addEventListener('pointercancel',e=>{if(queueDrag?.pointer===e.pointerId)finishQueueDrag(false);});
  dialog.addEventListener('close',()=>{finishQueueDrag(false);if(queueDrop){clearTimeout(queueDrop.timer);clearQueueOffsets(queueDrop.rows);queueDrop=null;}});
  dialog.addEventListener('keydown',e=>{
    const grip=e.target.closest?.('[data-op="queue-grip"]');
    if(!grip||grip.disabled||!['ArrowUp','ArrowDown'].includes(e.key))return;
    e.preventDefault();
    const from=grip.closest('.q-row'), to=e.key==='ArrowUp'?from?.previousElementSibling:from?.nextElementSibling;
    if(to?.dataset.qid)moveQueueWithUndo(from.dataset.qid,to.dataset.qid);
  });
  const PULL_READY=52;
  let pull=null;
  function showPull(slot,distance,loading=false){
    if(!slot)return;
    const visible=distance>4||loading;
    slot.classList.toggle('is-pulling',distance>4&&!loading);
    slot.classList.toggle('is-ready',distance>=PULL_READY&&!loading);
    slot.classList.toggle('is-loading',loading);
    slot.style.height=distance>4&&!loading?`${Math.round(distance)}px`:'';
    slot.querySelector('.pull-arrow').style.transform=distance>4&&!loading?`rotate(${Math.min(180,Math.round(distance*3.4))}deg)`:'';
    slot.querySelector('.pull-label').textContent=loading?'正在刷新…':distance>=PULL_READY?'松开刷新':'下拉刷新';
    if(visible)slot.removeAttribute('aria-hidden');else slot.setAttribute('aria-hidden','true');
  }
  function atScrollTop(target){
    for(let el=target;el&&el!==document.body;el=el.parentElement)
      if(el.scrollTop>2&&/^(auto|scroll)$/.test(getComputedStyle(el).overflowY))return false;
    return (document.scrollingElement?.scrollTop||0)<=2;
  }
  document.addEventListener('touchstart',event=>{
    if(pull){showPull(pull.slot,0);pull=null;}
    const view=page==='playlist'&&browsePages.get(listId);
    if(!view?.request||view.refreshing||selecting||searching||dialog.open||event.touches.length!==1)return;
    const slot=event.target.closest?.('.playlist-page')?.querySelector('.pull-slot');
    if(!slot||!atScrollTop(event.target))return;
    const touch=event.touches[0];
    pull={slot,listId,identifier:touch.identifier,x:touch.clientX,y:touch.clientY,distance:0};
  },{passive:true});
  document.addEventListener('touchmove',event=>{
    if(!pull?.slot.isConnected||event.touches.length!==1)return;
    const touch=event.touches[0], dy=touch.clientY-pull.y;
    if(touch.identifier!==pull.identifier)return;
    pull.distance=dy>Math.abs(touch.clientX-pull.x)?Math.min(92,dy*.56):0;
    if(pull.distance>4&&event.cancelable)event.preventDefault();
    showPull(pull.slot,pull.distance);
  },{passive:false});
  for(const type of ['touchend','touchcancel'])document.addEventListener(type,event=>{
    if(!pull||!Array.from(event.changedTouches).some(t=>t.identifier===pull.identifier))return;
    const old=pull;pull=null;
    if(type==='touchend'&&old.slot.isConnected&&page==='playlist'&&listId===old.listId&&old.distance>=PULL_READY){
      if(event.cancelable)event.preventDefault();
      loadBrowse(old.listId,true);
    }else showPull(old.slot,0);
  },{passive:false});
  window.addEventListener('popstate',locationRoute);

  function panel(title, html, submit = null, press = null, anchor = null) {
    document.querySelector('#panel-title').textContent=title;
    content.innerHTML=html; onSubmit=submit; panelAction=press;
    const head=dialog.querySelector('.sheet-heading'), close=head.querySelector(':scope > [data-op="close-panel"]');
    head.querySelector('[data-queue-tools]')?.remove();
    const queueView=content.querySelector('[data-queue-view]'), tools=queueView?.querySelector('[data-queue-tools]');
    if(tools)close.before(tools);
    close.setAttribute('aria-label',queueView?'关闭播放队列':'关闭');
    dialog.classList.toggle('queue-dialog',Boolean(queueView));
    const sourceDetail=Boolean(content.querySelector('[data-source-detail], [data-source-variables]'));
    dialog.classList.toggle('source-dialog',sourceDetail);
    dialog.classList.toggle('daily-source-popup',Boolean(anchor));
    if(anchor){
      dialog.style.setProperty('--daily-source-top',`${Math.round(anchor.getBoundingClientRect().bottom+8)}px`);
      anchor.setAttribute('aria-expanded','true');
      dialog.addEventListener('close',()=>anchor.setAttribute('aria-expanded','false'),{once:true});
    }
    if(!dialog.open){dialog.showModal();if(sourceDetail||anchor||queueView)document.querySelector('#panel-title').focus();}
  }
  function sortPanel() {
    const list = getList(listId);
    const hasManual = Boolean(data.manual[list.id]?.length);
    const choices = Object.entries(sortOptions).map(([id,label]) => `<button type="button" class="quality-option" ${attrs('panel-action',id)} aria-current="${sorting===id}"><span>${esc(id==='order' && hasManual ? '歌单顺序（自定义）' : label)}</span>${icon('check',true)}</button>`).join('');
    const reset = hasManual ? action('panel-action','恢复默认顺序','reset','quality-option') : '';
    panel('歌曲排序', `<div class="quality-options">${choices}${reset}</div><p class="sheet-note sort-help">自定义顺序：点「多选」，再长按歌曲拖动。</p>`, null, id => {
      if (id === 'reset') {
        const manual = {...data.manual}; delete manual[list.id];
        if (!store({...data,manual})) return;
      }
      sorting = id === 'reset' ? 'order' : id;
      dialog.close();
      fillPlaylist();
    });
  }

  let reorderPress = null, suppressMarkClick = false;
  const usesListOrder = () => sorting === 'order' && !query.trim();
  const canReorder = () => page === 'playlist' && selecting && usesListOrder() && !dialog.open;
  function movePlaylistSong(fromId, toId, keyboard = false) {
    if (!canReorder()) return false;
    const list = getList(listId), ids = inListOrder(list).map(track => track.id);
    const order = M.move(ids, ids.indexOf(fromId), ids.indexOf(toId));
    if (order === ids) return false;
    const manual = {...data.manual};
    if (order.every((id,i) => list.tracks[i].id === id)) delete manual[list.id]; else manual[list.id] = order;
    if (!store({...data,manual})) return false;
    fillPlaylist();
    if (keyboard) {
      const button = root.querySelector(`[data-song="${fromId}"] .pl-song-main`);
      button?.focus({preventScroll:true});
      button?.scrollIntoView({block:'nearest'});
    }
    toast('已保存歌单顺序。');
    return true;
  }
  function endReorder(commit = false) {
    const press = reorderPress;
    if (!press) return false;
    reorderPress = null;
    clearTimeout(press.timer);
    cancelAnimationFrame(press.frame);
    if (!press.lift) return false;
    suppressMarkClick = true;
    if(commit&&press.list===listId&&press.drop?.isConnected)movePlaylistSong(press.row.dataset.song,press.drop.dataset.song);
    press.row.classList.remove('song-drag-source');
    press.rows.forEach(row=>{row.style.removeProperty('--playlist-shift');});
    press.lift.remove();
    return true;
  }
  function armReorder(target, x, y, source, id) {
    const row = target.closest('#list-results .pl-song-main')?.closest('.pl-song');
    if (!canReorder() || !row || row.parentElement.children.length < 2 || reorderPress) return;
    const press = reorderPress = {row, list:listId, x, y, source, id, frame:0};
    // Until the hold activates, swiping on a song must keep scrolling as usual.
    press.timer = setTimeout(() => {
      if (reorderPress !== press || !canReorder() || !row.isConnected) { endReorder(); return; }
      const rect = row.getBoundingClientRect(), track = byId.get(row.dataset.song);
      if (!track) { endReorder(); return; }
      const lift = press.lift = document.createElement('div');
      lift.className = 'song-drag-lift'; lift.setAttribute('aria-hidden','true');
      lift.innerHTML = `${img(track)}<span class="pl-song-text"><strong>${esc(track.title)}</strong><small>${esc(artist(track))}</small></span>`;
      lift.style.left = `${rect.left}px`; lift.style.width = `${rect.width}px`; lift.style.transform = `translateY(${rect.top}px)`;
      press.rows=[...row.parentElement.children];press.boxes=press.rows.map(item=>item.getBoundingClientRect());press.top=scrollY;press.start=press.rows.indexOf(row);press.height=rect.height;press.grab=y-rect.top;
      row.classList.add('song-drag-source'); document.body.append(lift);
    }, 380);
  }
  function paintReorder(press) {
    press.frame = 0;
    if (reorderPress !== press || !canReorder() || !press.row.isConnected) { endReorder(); return; }
    const bottom = chrome.querySelector('.playlist-batch')?.getBoundingClientRect().top ?? innerHeight;
    const y = Math.max(1, Math.min(bottom - 1, press.y));
    press.lift.style.transform = `translateY(${y - press.grab}px)`;
    const baseY=y+scrollY-press.top,to=press.boxes.findIndex(box=>baseY>=box.top&&baseY<box.bottom);
    if(to>=0){
      press.drop=to===press.start?null:press.rows[to];
      press.rows.forEach((row,i)=>{const shift=i>press.start&&i<=to?-press.height:i>=to&&i<press.start?press.height:0;
        row.style.setProperty('--playlist-shift',shift+'px');});
    }
    const dy = y < 48 ? -10 : y > bottom - 48 ? 10 : 0;
    if (dy) {
      const before = scrollY;
      window.scrollBy(0,dy);
      if (scrollY !== before) press.frame = requestAnimationFrame(() => paintReorder(press));
    }
  }
  function advanceReorder(source,id,x,y) {
    const press = reorderPress;
    if (press?.source !== source || press.id !== id) return false;
    if (!press.lift) {
      if (Math.hypot(x - press.x, y - press.y) > 8) endReorder();
      return false;
    }
    press.y = y;
    if (!press.frame) paintReorder(press);
    return true;
  }
  function formField(name, label, attr = '') { return `<label>${esc(label)}<input name="${name}" ${attr}></label>`; }
  function formSubmit(label) { return `<button type="submit" class="primary-btn">${esc(label)}</button>`; }
  function newList(initial = [], done = null) {
    panel('新建歌单',`<form class="dialog-fields">${formField('title','歌单名称','required maxlength="32" placeholder="例如：周末不设闹钟"')}${done?action('queue-back','返回队列'):''}${formSubmit('创建歌单')}</form>`,fields=>{
      const title=String(fields.get('title')||'').trim();
      if(!title) return toast('请输入歌单名称。');
      if(data.playlists.length>=150) return toast('最多保存 150 个歌单。');
      const id=crypto.randomUUID().replaceAll('-','');
      if(store({...data,playlists:[...data.playlists,{id,title,tracks:initial}]})) { if(done)done();else{dialog.close();render();toast('已创建歌单。');} }
    });
  }
  function choosePlaylist(ids, fromQueue = false) {
    if(!ids.length) return toast('还没有选择歌曲。');
    const options=data.playlists.filter(p=>fromQueue||p.id!==listId).map(p=>{const included=ids.every(id=>p.tracks.includes(id));return action('panel-action',p.title+(included&&fromQueue?' · 已包含':''),p.id,'quality-option batch-target','music',included?'disabled':'');}).join('');
    panel('加入歌单',`<p class="sheet-note">已选 ${ids.length} 首，已有歌曲不会重复添加。</p><div class="quality-options">${options}${action('panel-action','新建歌单','new','quality-option','plus')}</div>${fromQueue?`<div class="dialog-copy">${action('queue-back','返回队列')}</div>`:''}`,null,target=>{
      if(target==='new') { newList(ids,fromQueue?()=>finishQueueBatch('已创建歌单并加入所选歌曲。'):null); return; }
      const playlist=data.playlists.find(p=>p.id===target);
      if(!playlist)return;
      const tracks=M.add(playlist.tracks,ids), count=tracks.length-playlist.tracks.length;
      if(store({...data,playlists:data.playlists.map(p=>p.id===target?{...p,tracks}:p)})) {if(fromQueue)finishQueueBatch(`已添加 ${count} 首。`);else{dialog.close();render();toast(`已添加 ${count} 首。`);}}
    });
  }
  function confirmRemove(ids) {
    const list=getList(listId);
    if(!list.removable||!ids.length||!ids.every(id=>list.tracks.some(t=>t.id===id))) return;
    const message=listId==='downloads'?'仅删除听屿保存的离线副本，不删除原始文件。':listId==='local'?'只在本地列表中隐藏，可用「恢复隐藏歌曲」撤回；不删除文件。':`只从「${list.title}」移除所选歌曲，不影响其他歌单或原文件。`;
    panel(listId==='likes'?'取消喜欢？':'移除歌曲？',`<div class="dialog-copy"><p>已选 ${ids.length} 首。${esc(message)}</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认移除','remove','primary-btn destructive')}</div></div>`,null,()=>{
      if(list.id==='downloads') offline(ids,false);
      else {
        const next=list.id==='likes' ? {...data,liked:M.remove(data.liked,ids)} : list.id==='local' ? {...data,hiddenLocal:M.add(data.hiddenLocal,ids)} : {...data,playlists:data.playlists.map(p=>p.id===list.id?{...p,tracks:M.remove(p.tracks,ids)}:p)};
        if(!store(next))return;
      }
      dialog.close();selecting=false;selected.clear();render('[data-op="select"]');
      if(list.id!=='downloads')toast(`已移除 ${ids.length} 首。`);
    });
  }
  const downloadTrackInfo=track=>kind(track)+' · '+(track.duration?time(track.duration):'时长待加载')+(trialOnly(track)?' · 免登录仅能试听':'');
  function songMenu(id) {
    const track=findTrack(id);if(!track)return;
    const canRemove=page==='playlist'&&data.playlists.some(row=>row.id===listId&&row.tracks.includes(id));
    const details=page==='downloads'&&track.offline?action('track-info','文件详情',id,'quality-option','music','aria-haspopup="dialog"'):action('track-info',downloadTrackInfo(track),id,'quality-option','music','disabled');
    panel(track.title,`<div class="quality-options">${action('like',data.liked.includes(id)?'取消喜欢':'加入喜欢',id,'quality-option','heart')}${action('song-add','加入歌单',id,'quality-option','plus')}${canRemove?action('song-remove-from-list','移出当前歌单',id,'quality-option destructive','trash'):''}${reference(track)?(!['netease','qishui'].includes(track.kind)?'':action('platform-lyric','查看平台歌词',id,'quality-option','music'))+action('open-platform-track','打开原平台',id,'quality-option','chevron-right'):''}${track.offline&&track.kind!=='demo'?action('song-uncache','删除下载文件',id,'quality-option destructive','trash'):canCache(track)?action('song-cache','下载',id,'quality-option','download'):''}${details}</div>`);
  }
  function confirmClearQueue(){
    syncPlayerFrame();
    const id=playing.id, order=queueKey;
    if(queueRemoval||!id||playing.queue.length<2)return;
    const title=byId.get(id)?.title||'当前歌曲';
    panel('清空队列？',`<div class="dialog-copy"><p>只保留「${esc(title)}」，不改变当前播放进度，也不会删除歌单或文件。</p><div class="utility-actions">${action('panel-action','取消','cancel')}${action('panel-action','确认清空','clear','primary-btn destructive')}</div></div>`,null,choice=>{
      if(choice==='cancel'){queue();return;}
      if(choice!=='clear')return;
      syncPlayerFrame();
      if(playing.id!==id||queueKey!==order){queueFeedback='队列或当前曲目已变更，请重新确认。';queue();return;}
      queueMoveUndo=null;queue();
      useNative(n=>n.queueEdit('clear',id,''));
    });
  }
  let queueFeedback='';
  const queueSelection=()=>names().filter(track=>queuePicked.has(track.id));
  const queueSavable=track=>track.kind!=='script'&&(catalog.some(item=>item.id===track.id)||track.kind==='audius'||reference(track));
  function queueLibraryIds(){
    const saved=new Set(catalog.map(track=>track.id));
    const eligible=queueSelection().filter(queueSavable), external=eligible.filter(track=>!saved.has(track.id));
    const ids=eligible.filter(track=>saved.has(track.id)).map(track=>track.id);
    return external.length?M.add(ids,rememberNetwork('keepPublic',external.map(track=>track.id))):ids;
  }
  function finishQueueBatch(message){queuePicked.clear();queueFeedback=message;queue();}
  let queueRemoval=null,queueMoveUndo=null,queueHintSeen=false;
  const resetQueueSwipe=window.bindQueueSwipe(dialog);
  dialog.addEventListener('close',resetQueueSwipe);
  const queueViewOpen=()=>dialog.open&&Boolean(content.querySelector('[data-queue-view]'));
  const queueContext=()=>JSON.stringify([playing.queueOrigin||'',playing.queueFeed||'']);
  const queueReduced=()=>matchMedia('(prefers-reduced-motion: reduce)').matches;
  function moveQueueWithUndo(id,target){
    if(queueRemoval)return;
    syncPlayerFrame();const order=playing.queue.slice(),i=order.indexOf(id),j=order.indexOf(target);
    if(i<0||j<0||i===j)return;
    const inverse=order[i+(i<j?1:-1)];
    // Predict the acknowledgement only; native still owns the actual move.
    order.splice(j,0,order.splice(i,1)[0]);
    queueMoveUndo={id,inverse,before:queueKey,after:JSON.stringify(order),context:queueContext()};
    useNative(n=>n.queueEdit('move',id,target));
  }
  const canUndoQueueMove=()=>queueMoveUndo&&queueMoveUndo.after===queueKey&&queueMoveUndo.context===queueContext();
  function dropQueueRemoval(note=''){
    if(queueRemoval)clearTimeout(queueRemoval.timer);
    queueRemoval=null;if(note)queueFeedback=note;
  }
  function reconcileQueueEdits(){
    const p=queueRemoval;
    if(p){
      if(p.sent&&!playing.queue.includes(p.id))dropQueueRemoval();
      else if(p.context!==queueContext()||playing.id===p.id||p.before!==queueKey)dropQueueRemoval(p.sent?'队列已变化，请查看当前列表':'队列已变化，未移出歌曲');
    }
    if(queueMoveUndo&&(queueMoveUndo.context!==queueContext()||![queueMoveUndo.before,queueMoveUndo.after].includes(queueKey)))queueMoveUndo=null;
  }
  function requestQueueRemoval(id,button){
    syncPlayerFrame();if(queueRemoval||id===playing.id||!playing.queue.includes(id))return;
    queueFeedback='';const p=queueRemoval={id,before:queueKey,context:queueContext(),sent:false,timer:0};
    const row=button.closest('.q-row');if(row&&!queueReduced()){
      row.classList.add('is-leaving');setTimeout(()=>{if(queueRemoval===p&&queueViewOpen())queue();},180);
    }else queue();
    p.timer=setTimeout(()=>{
      syncPlayerFrame();reconcileQueueEdits();
      if(queueRemoval!==p){if(queueViewOpen())queue();return;}
      p.sent=true;
      p.timer=setTimeout(()=>{
        syncPlayerFrame();reconcileQueueEdits();
        if(queueRemoval===p)dropQueueRemoval('未能确认移出，已刷新队列');
        if(queueViewOpen())queue();
      },1800);
      if(!useNative(n=>{n.queueEdit('remove',id,'');return true;}))dropQueueRemoval('未能移出队列');
      if(queueViewOpen())queue();
    },5000);
  }
  const queueTextCanvas=document.createElement('canvas').getContext('2d');
  function fitQueueTitles(scroller){
    if(!queueTextCanvas)return;
    for(const el of scroller.querySelectorAll('.q-title')){
      const width=el.clientWidth,title=el.title,css=getComputedStyle(el);
      queueTextCanvas.font=css.fontWeight+' '+css.fontSize+' '+css.fontFamily;
      const measure=text=>queueTextCanvas.measureText(text).width;
      let shown=title;
      if(width&&measure(title)>width){
        shown='…';
        for(const match of title.matchAll(/[\s（(]/gu)){
          const candidate=title.slice(0,match.index+1)+'…';if(measure(candidate)<=width)shown=candidate;
        }
      }
      if(el.textContent!==shown)el.textContent=shown;
    }
  }
  function updateQueueViewport(scroller){
    const max=scroller.scrollHeight-scroller.clientHeight;
    scroller.style.setProperty('--q-fade-top',scroller.scrollTop>1?'16px':'0px');
    scroller.style.setProperty('--q-fade-bottom',scroller.scrollTop<max-1?'16px':'0px');
    const row=scroller.querySelector('[data-current=true]'),jump=content.querySelector('[data-op="queue-jump"]');
    if(!jump)return;
    const r=row?.getBoundingClientRect(),box=scroller.getBoundingClientRect();
    jump.hidden=!r||max<=1||!(r.bottom<=box.top||r.top>=box.bottom);
  }
  window.addEventListener('resize',()=>{
    const scroller=queueViewOpen()&&content.querySelector('.queue-scroller');if(scroller){fitQueueTitles(scroller);updateQueueViewport(scroller);}
  });
  function jumpToQueueCurrent(){
    const scroller=content.querySelector('.queue-scroller'),row=scroller?.querySelector('[data-current=true]');if(!row)return;
    const top=scroller.scrollTop+row.getBoundingClientRect().top-scroller.getBoundingClientRect().top-(scroller.clientHeight-row.offsetHeight)/2;
    scroller.scrollTo({top,behavior:queueReduced()?'instant':'smooth'});
  }
  function queue() {
    syncPlayerFrame();if(queueDrop?.before===queueKey)return;reconcileQueueEdits();
    const tracks=names().filter(t=>t.id!==queueRemoval?.id),total=playing.queue.length-(queueRemoval?1:0),ids=new Set(tracks.map(t=>t.id));
    for(const id of queuePicked)if(!ids.has(id))queuePicked.delete(id);
    const previous=content.querySelector('.queue-scroller')?.scrollTop||0,oldFocus=dialog.contains(document.activeElement)?document.activeElement.dataset:null;
    finishQueueDrag(false);resetQueueSwipe();
    if(queueDrop){clearTimeout(queueDrop.timer);queueDrop=null;}
    const locked=Boolean(queueRemoval),tools=`<div class="q-tools" data-queue-tools role="group" aria-label="队列操作">${action('close-panel','完成',undefined,'q-done text-link')}<details class="q-more"><summary class="icon-btn" aria-label="更多操作" title="更多操作">${icon('dots')}</summary><div class="q-more-menu">${action('queue-clear','清空队列',undefined,'quality-option','',`aria-haspopup="dialog" ${locked||total<2||!playing.id?'disabled':''}`)}${action('queue-undo-order','撤销顺序调整',undefined,'quality-option','',!locked&&canUndoQueueMove()?'':'disabled')}${action('queue-batch',queueBatch?'结束多选':'多选',undefined,'quality-option','',`aria-pressed="${queueBatch}" ${tracks.length?'':'disabled'}`)}</div></details></div>`;
    const pending=tracks.filter(t=>songTier(t)==='待识别').length,groupPending=total>0&&pending*10>=total*9;
    let hint=false;if(tracks.length>1&&!locked&&!queueBatch&&!queueHintSeen){
      queueHintSeen=true;try{const key='tingyu:queue:grip-hint:v1';hint=!localStorage.getItem(key);if(hint)localStorage.setItem(key,'1');}catch{hint=true;}
    }
    const rows=tracks.map((track,index)=>{
      const id=track.id,picked=queuePicked.has(id),now=id===playing.id;
      const title=esc(track.title),meta=`<span class="q-artist">${esc(artist(track))}</span>`;
      const wave=now?`<span class="q-wave" data-playing="${playing.status==='playing'}" aria-hidden="true"><i></i><i></i><i></i></span>`:'';
      const tick=queueBatch?`<button type="button" class="icon-btn q-tick" ${attrs('queue-mark',id)} aria-pressed="${picked}" aria-label="选择《${title}》">${icon('check',true)}</button>`:'';
      const controls=queueBatch?'':`<span class="queue-row-actions"><button type="button" class="icon-btn q-grip${hint&&index===0?' q-grip-hint':''}" ${attrs('queue-grip',id)} aria-label="拖拽排序" title="拖拽排序：${title}" aria-keyshortcuts="ArrowUp ArrowDown" ${locked||tracks.length<2?'disabled':''}><svg class="icon" aria-hidden="true" viewBox="0 0 24 24"><path d="M4 7h16M4 12h16M4 17h16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg></button></span>`;
      const removable=!queueBatch&&!now&&!locked;
      const remove=removable?action('queue-remove','移除',id,'q-swipe-remove','',`aria-label="移出队列：${title}" aria-hidden="true" tabindex="-1"`):'';
      return `<li class="pl-song q-row" data-qid="${esc(id)}" data-current="${now}" data-selected="${picked}">${remove}<div class="q-row-face">${tick}<button type="button" class="pl-song-main" ${attrs(queueBatch?'queue-mark':'queue-song',id)} aria-label="${title}，${esc(artist(track))}${now?(playing.status==='playing'?'，正在播放':'，当前曲目'):''}" ${now?'aria-current="true"':''} ${queueBatch?`aria-pressed="${picked}"`:''} ${removable?'aria-keyshortcuts="ArrowLeft" aria-description="向左滑动或按左方向键显示移除按钮"':''}>${thumb(track)}${wave}<span class="pl-song-text"><strong class="q-title" title="${title}">${title}</strong><small>${meta}</small></span></button>${controls}</div></li>`;
    }).join('');
    const picked=queueSelection(),savable=picked.some(queueSavable);
    const bar=queueBatch&&tracks.length?`<footer class="q-batch" role="group" aria-label="所选歌曲的批量操作">${action('queue-like','加入喜欢',undefined,'','heart',savable?'':'disabled')}${action('queue-add','加入歌单',undefined,'','plus',savable?'':'disabled')}${action('queue-dl','下载',undefined,'','download',picked.some(canCache)?'':'disabled')}</footer>`:'';
    const info=tracks.length?`<div class="q-notes">${groupPending?action('queue-identify-info',`${pending} 首待识别 · 查看说明`,undefined,'q-identify', 'chevron-right'):''}<p>来自：${esc(playing.queueOrigin||(playing.radio?'连播队列':'当前队列'))}</p><p>${queueBatch?`已选 ${picked.length} 首`:'按住每行末尾的 ≡ 手柄拖动，也可用上下方向键调整顺序。左滑显示「移除」。'}</p></div>`:'';
    const list=tracks.length?`<ul class="pl-song-list q-list" aria-label="播放队列">${rows}</ul>`:total?empty('正在读取队列曲目','稍后可重新打开播放队列'):empty('播放队列为空','从歌单或音乐库选一首歌开始播放',routeLink('library','去我的音乐','secondary-btn'));
    const undo=queueRemoval?`<div class="q-undo-toast" role="status">${queueRemoval.sent?'正在移出队列':`已移出队列 · ${action('queue-unremove','撤销',undefined,'text-link')}`}</div>`:'';
    panel('当前播放',`<div data-queue-view>${tools}${info}<div class="q-scroll-wrap"><div class="queue-scroller">${list}</div>${glyphButton('queue-jump','player-play','回到当前',undefined,'q-jump','title="回到当前" hidden')}</div>${queueFeedback?`<p class="q-feedback" role="status">${esc(queueFeedback)}</p>`:''}${undo}${bar}</div>`);
    document.querySelector('#panel-title').innerHTML=`当前播放<span class="q-count"> · ${total} 首</span>`;
    const scroll=content.querySelector('.queue-scroller');scroll.scrollTop=previous;
    fitQueueTitles(scroll);updateQueueViewport(scroll);scroll.addEventListener('scroll',()=>updateQueueViewport(scroll),{passive:true});
    if(oldFocus?.op){const op=oldFocus.op==='queue-remove'?'queue-song':oldFocus.op;const next=[...dialog.querySelectorAll('[data-op]')].find(node=>node.dataset.op===op&&node.dataset.value===oldFocus.value);if(next&&!next.disabled)next.focus({preventScroll:true});}
  }
  const playlistRowBody=(row,note,arrow='chevron-right')=>`${thumb({cover:row.cover,title:row.title})}<div class="grow"><h3>${esc(row.title)}</h3><p>${esc(note)}</p></div>${icon(arrow,true)}`;
  function confirmSongImport(title,rows,skipped,resolve,note='',initialTarget=''){
    const selected=new Set(rows.keys()),pageSize=40;
    let target=initialTarget,query='',offset=0;
    const show=()=>{
      const destination=target==='likes'?'我喜欢的音乐':data.playlists.find(row=>row.id===target)?.title||'新建歌单';
      panel('选择要导入的歌曲',`<div class="dialog-copy import-sheet"><h3>${esc(title)}</h3><p>读取到 ${rows.length} 首${skipped?`，另有 ${skipped} 首未读取或不可用`:''}。只添加勾选内容，不覆盖已有歌曲。</p>${note?`<p class="utility-note">${esc(note)}</p>`:''}
        <button type="button" class="control-row destination-row import-target" ${attrs('panel-action','pick-target')} aria-haspopup="dialog"><span>导入到</span><span class="quality-value">${esc(destination)}${icon('chevron-right',true)}</span></button>
        <label class="form-field import-filter">查找歌曲<input type="search" maxlength="80" value="${esc(query)}" placeholder="搜索歌名或歌手"></label>
        <div class="import-selection"><span role="status" data-import-count></span><div class="utility-actions">${action('panel-action','全选','all','chip')}${action('panel-action','清空','none','chip')}</div></div>
        <div class="import-page" data-import-pages></div><div class="surface import-song-rows" data-import-songs></div>
        <div class="utility-actions import-commit">${action('close-panel','取消')}${action('panel-action','导入选中','confirm','primary-btn')}</div></div>`,null,key=>{
        if(key==='pick-target'){pickDestination();return;}
        if(key==='all'||key==='none'){selected.clear();if(key==='all')for(const i of rows.keys())selected.add(i);paint();return;}
        if(key==='prev'||key==='next'){offset=Math.max(0,offset+(key==='next'?pageSize:-pageSize));paint();return;}
        if(key!=='confirm'||!selected.size)return;
        if(target&&target!=='likes'&&!data.playlists.some(row=>row.id===target))throw Error('所选歌单已不存在，请重新选择。');
        if(!target&&data.playlists.length>=150)throw Error('歌单已达上限，可追加到已有歌单。');
        const ids=M.add([],resolve(rows.filter((_,i)=>selected.has(i))));if(!ids.length)throw Error('没有可加入的曲目。');
        const id=target||crypto.randomUUID().replaceAll('-','');
        let next,added=ids.length;
        if(id==='likes'){const liked=M.add(data.liked,ids);added=liked.length-data.liked.length;next={...data,liked};}
        else {
          const playlists=target?data.playlists.map(row=>{if(row.id!==id)return row;const tracks=M.add(row.tracks,ids);added=tracks.length-row.tracks.length;return {...row,tracks};}):[...data.playlists,{id,title:String(title||'导入歌单').slice(0,32),tracks:ids}];
          next={...data,playlists};
        }
        if(store(next)){libraryTab='created';editingPlaylists=false;dialog.close();go(`playlist/${id}`);toast(added?`导入完成 · 新增 ${added} 首`:'所选歌曲已存在，没有重复添加。');}
      });
      const sheet=content.querySelector('.import-sheet'),songs=sheet.querySelector('[data-import-songs]');
      function count(){
        sheet.querySelector('[data-import-count]').textContent=`已选 ${selected.size} / ${rows.length} 首`;
        sheet.querySelector('[data-value="confirm"]').disabled=!selected.size;
      }
      function paint(){
        const term=query.trim().toLocaleLowerCase(),matching=rows.map((track,i)=>({track,i})).filter(({track})=>!term||`${track.title} ${artist(track)}`.toLocaleLowerCase().includes(term));
        offset=Math.min(offset,Math.floor(Math.max(0,matching.length-1)/pageSize)*pageSize);
        songs.innerHTML=matching.slice(offset,offset+pageSize).map(({track,i})=>`<label class="choice-row import-song">${thumb(track)}<span class="grow"><strong>${esc(track.title)}</strong><small>${esc(artist(track))}</small></span><input type="checkbox" data-import-song="${i}" ${selected.has(i)?'checked':''} aria-label="选择${esc(track.title)}"></label>`).join('')||'<p class="utility-note">没有匹配的歌曲</p>';
        sheet.querySelector('[data-import-pages]').innerHTML=matching.length>pageSize?`${action('panel-action','上一页','prev','chip','',offset?'':'disabled')}<span>第 ${offset/pageSize+1} / ${Math.ceil(matching.length/pageSize)} 页</span>${action('panel-action','下一页','next','chip','',offset+pageSize<matching.length?'':'disabled')}`:'';
        songs.scrollTop=0;count();
      }
      sheet.querySelector('input[type="search"]').addEventListener('input',e=>{query=e.target.value;offset=0;paint();});
      songs.addEventListener('change',e=>{const i=Number(e.target.dataset.importSong);if(!Number.isInteger(i)||!rows[i])return;e.target.checked?selected.add(i):selected.delete(i);count();});
      paint();
    };
    function pickDestination(){
      const items=[{id:'',title:'新建歌单',note:'以原歌单名称保存',cover:rows[0]?.cover},
        {id:'likes',title:'我喜欢的音乐',note:`${data.liked.length} 首 · 不重复添加`,cover:M.tracksById(catalogById,data.liked)[0]?.cover},
        ...data.playlists.map(row=>({id:row.id,title:row.title,note:`${row.tracks.length} 首 · 不重复添加`,cover:M.tracksById(catalogById,row.tracks)[0]?.cover}))];
      panel('导入到哪个歌单',`<div class="dialog-copy"><div class="surface owned-list" role="radiogroup" aria-label="导入目标">${items.map(row=>`<div class="playlist-editor-row"><button type="button" class="playlist-row" role="radio" aria-checked="${row.id===target}" ${attrs('panel-action',row.id)}>${playlistRowBody(row,row.note,row.id===target?'check':'chevron-right')}</button></div>`).join('')}</div>${action('panel-action','返回选择歌曲','@back','secondary-btn wide-btn')}</div>`,null,key=>{if(key!=='@back'){if(!items.some(row=>row.id===key))return;target=key;}show();});
    }
    show();
  }
  function restoreBackup(text){
    const restored=M.importLists(text,catalog);
    const editChoices=(title,ids,key,name)=>`<div class="backup-choice"><label class="choice-row import-song">${thumb({title,cover:M.tracksById(catalogById,ids)[0]?.cover})}<span class="grow"><strong>${esc(title)}</strong><small>${ids.length} 首</small></span><input type="checkbox" name="${name}" value="${esc(key)}" checked></label>${ids.length?action('panel-action','选歌曲',key,'text-link','','aria-label="选歌曲：'+esc(title)+'"'):''}</div>`;
    panel('选择要导入的歌单',`<form class="dialog-fields"><p class="utility-note">勾选整张歌单，或点「选歌曲」逐首添加。原歌单不变。${restored.missed?`有 ${restored.missed} 条曲目未能在本机匹配。`:''}</p><div class="surface choice-group">${restored.playlists.map((row,i)=>editChoices(row.title,row.tracks,String(i),'playlist')).join('')}${restored.liked.length?editChoices('合并喜欢的歌曲',restored.liked,'likes','liked'):''}</div>${formSubmit('导入选中')}</form>`,fields=>{
      const playlists=fields.getAll('playlist').map(x=>restored.playlists[Number(x)]).filter(Boolean);
      const liked=fields.has('liked')?M.add(data.liked,restored.liked):data.liked;
      if(!playlists.length&&!fields.has('liked'))throw Error('请先勾选要导入的内容。');
      if(data.playlists.length+playlists.length>150)throw Error('歌单将超过 150 个上限，请少选几个。');
      if(store({...data,playlists:[...data.playlists,...playlists.map(row=>({...row,id:crypto.randomUUID().replaceAll('-','')}))],liked})){
        libraryTab='created';editingPlaylists=false;dialog.close();go('library');toast('已导入所选内容。');
      }
    },key=>{
      const saved=key==='likes'?{title:'我喜欢的音乐',tracks:restored.liked}:restored.playlists[Number(key)];
      if(!saved)return;
      const songs=M.tracksById(catalogById,saved.tracks);
      if(songs.length)confirmSongImport(saved.title,songs,0,selected=>selected.map(track=>track.id),'仅添加本机已匹配的曲目。',key==='likes'?'likes':'');
    });
  }
  function importPlaylistFile(text) {
    if (/^\s*\{/.test(text)) { restoreBackup(text); return; }
    const draft = M.importM3u(text,catalog);
    confirmSongImport(draft.title,draft.entries,draft.skipped,selected=>{
      const saved=rememberNetwork('savePlaylistSources',selected.filter(t=>t.url));
      let index=0;
      return selected.map(t=>t.id||saved[index++]);
    });
  }
  function playlistLinkForm(){
    const platforms=[['auto','自动识别'],...M.discoverSources.map(id=>[id,providerNames[id]||sourceNames[id]])];
    panel('从平台导入歌单',`<form class="dialog-fields import-link-form"><div class="form-field"><span>平台</span><input type="hidden" name="platform" value="auto"><button type="button" class="control-row import-platform" ${attrs('panel-action','pick-platform')} aria-expanded="false" aria-controls="import-platform-options" aria-label="选择平台"><span data-import-platform>自动识别</span>${icon('chevron-down',true)}</button><div class="surface choice-group import-platform-options" role="radiogroup" aria-label="平台" id="import-platform-options" hidden>${platforms.map(([id,label])=>`<button type="button" class="choice-row" role="radio" aria-checked="${id==='auto'}" ${attrs('panel-action',id)}><strong>${esc(label)}</strong>${icon('check',true)}</button>`).join('')}</div></div>
      <label>歌单链接或 ID<textarea name="url" required maxlength="850" rows="3" placeholder="粘贴歌单链接、含链接的分享文本，或歌单 ID"></textarea></label><p class="utility-note" role="status">公开歌单不用登录。读取后可勾选歌曲。</p>${formSubmit('读取歌单')}</form>`,fields=>{
      const status=content.querySelector('[role="status"]'),submit=content.querySelector('[type="submit"]');
      if(submit.disabled)return;
      submit.disabled=true;status.textContent='正在读取歌单…';
      requestPublic('platform-playlist',JSON.stringify({text:String(fields.get('url')).trim(),platform:String(fields.get('platform'))}),result=>{
        if(!dialog.open||!status.isConnected)return;
        submit.disabled=false;
        if(result.error||!result.tracks.length){status.textContent=result.error||'歌单没有可导入的曲目。';return;}
        confirmSongImport(result.title,result.tracks,result.skipped,selected=>rememberNetwork('keepPublic',selected.map(t=>t.id)),result.note);
      });
    },key=>{
      const form=content.querySelector('.import-link-form');if(!form||form.querySelector('[type="submit"]').disabled)return;
      const options=form.querySelector('#import-platform-options'),trigger=form.querySelector('.import-platform');
      if(key==='pick-platform'){options.hidden=!options.hidden;trigger.setAttribute('aria-expanded',String(!options.hidden));return;}
      const selected=platforms.find(([id])=>id===key);if(!selected)return;
      form.querySelector('[name="platform"]').value=key;
      form.querySelector('[data-import-platform]').textContent=selected[1];
      for(const button of options.querySelectorAll('[role="radio"]'))button.setAttribute('aria-checked',String(button.dataset.value===key));
      options.hidden=true;trigger.setAttribute('aria-expanded','false');trigger.focus();
    });
  }
  function sleepStatus() {
    if(playing.sleep>0)return `剩 ${Math.ceil(playing.sleep/60000)} 分钟`;
    if(playing.sleepPending>0)return `下次播放 · ${playing.sleepPending} 分钟`;
    return '关闭';
  }
  function sleepPanel() {
    const current=playing.sleep>0?'':String(playing.sleepPending||0);
    const rows=[0,15,30,45,60,90].map(n=>[String(n),n?`${n} 分钟`:'关闭','']);
    choiceSheet('睡眠定时',rows,current,value=>{
      playerCommand('sleep',Number(value));dialog.close();
      toast(Number(value)?(playing.status==='playing'?`将在 ${value} 分钟后暂停。`:`下次播放后计时 ${value} 分钟。`):'睡眠定时已关闭。');
    },`${sleepStatus()}。${playing.status==='playing'?'现在开始计时，到点暂停。':'开始播放后再计时，到点暂停。'}`);
  }
  let lyricPreview=null;
  function paintReferenceLyric(track,text='',status=''){
    lyricPreview=track;
    const translation=data.translations[track.id]||'',lines=text?M.lyricLines(text,translation):[];
    const body=text?`<div class="platform-lyric-text">${esc(lines.length?lines.map(line=>line.text+(data.showTranslation&&line.translation?'\n'+line.translation:'')).join('\n'):text+(translation&&data.showTranslation?'\n\n'+translation:''))}</div>`:`<p role="status">${esc(status||'正在读取平台歌词…')}</p>`;
    panel(`${track.title} · 歌词`,`<div class="dialog-copy" data-reference-lyric>${body}<div class="utility-actions">${action('edit-lyric','校对歌名和歌手',track.id,'secondary-btn','search')}${translationControl(translation)}</div></div>`);
  }
  function referenceLyric(id){
    const track=findTrack(id);if(!reference(track))return;
    if(lyricRequest){toast('正在查找另一首歌的歌词，请稍等。');return;}
    paintReferenceLyric(track,data.lyrics[id]||'');
    if(!data.lyrics[id]){lyricRequest=id;lyricAutomatic=false;lyricChoices=null;try{native.platformLyric(id);}catch{finishLyricError('无法读取平台歌词。');}}
  }
  function correctedLyric(id){
    const track=findTrack(id)||current();if(!track)return;
    if(lyricRequest){toast('正在查找歌词，请稍等。');return;}
    const singer=track.artist==='未知歌手'||track.artist?.startsWith('发布者：')?'':track.artist||'';
    panel('校对歌词关键词',`<form class="dialog-fields"><p class="utility-note">只把校对后的歌名、歌手及已知时长用于 LRCLIB 查找，不修改原曲目资料。</p><label>歌名<input name="title" maxlength="160" required value="${esc(track.title)}"></label><label>歌手<input name="artist" maxlength="160" value="${esc(singer)}" placeholder="不确定可以留空"></label>${formSubmit('按关键词匹配')}</form>`,fields=>{
      const title=String(fields.get('title')||'').trim(),singer=String(fields.get('artist')||'').trim();
      if(!title)throw Error('请输入歌名。');
      lyricRequest=track.id;lyricAutomatic=false;lyricChoices=null;
      if(reference(track))paintReferenceLyric(track,'','正在查找歌词版本…');else{lyricPreview=null;dialog.close();if(page==='player')render();}
      try{native.searchLyric(track.id,title,singer);}catch{finishLyricError('无法开始在线匹配。');}
    });
  }
  function requestLyrics(id, method, automatic=false) {
    if (!native) { toast('请在 Android 安装包内匹配歌词。'); return; }
    if (lyricRequest) return;
    lyricRequest=id; lyricAutomatic=automatic; lyricChoices=null;
    if(!automatic)dialog.close();
    if(page==='player')render();
    try { native.matchLyrics(id,method); }
    catch { finishLyricError('无法查找歌词，请重试。'); }
  }
  function maybeAutoLyric() {
    const track=current();
    if(!data.lyricAuto||page!=='player'||playerTab!=='lyrics'||dialog.open||lyricRequest||!playing.id||!track||track.kind==='demo'||data.lyrics[track.id]||autoLookups.has(track.id))return;
    autoLookups.add(track.id);requestLyrics(track.id,'online',true);
  }
  function finishLyricError(text) {
    const id=lyricRequest,automatic=lyricAutomatic;
    lyricRequest='';lyricAutomatic=false;
    if(id)lyricResults.set(id,text);
    if(id&&lyricPreview?.id===id&&dialog.open&&content.querySelector('[data-reference-lyric]'))paintReferenceLyric(lyricPreview,'',text);
    if(page==='player'&&(!id||id===current()?.id)&&!dialog.open)render();
    if(!automatic)toast(text);
  }
  function showLyricsChoices() {
    const draft=lyricChoices;
    if(!draft||(draft.id!==current()?.id&&draft.id!==lyricPreview?.id)){lyricMenu();return;}
    panel('选择歌词版本',`<p class="sheet-note">没有唯一确认的同版本结果。核对歌手、专辑和时长后选择，不会自动替换。</p><div class="quality-options">${draft.rows.map(row=>`<button type="button" class="quality-option lyric-pick" ${attrs('panel-action',row.key)}><span>${esc(row.title)}<small>${esc(row.artist)}${row.album?` · ${esc(row.album)}`:''} · ${time((row.seconds||0)*1000)} · ${row.synced?'滚动':'纯文本'}</small></span>${icon('chevron-right',true)}</button>`).join('')}${action('panel-action','重新匹配','retry','quality-option','search')}</div>`,null,key=>{
      const info=lyricPreview?.id===draft.id?lyricPreview:null;
      if(key==='retry'){lyricChoices=null;if(info)correctedLyric(info.id);else lyricMenu();return;}
      lyricRequest=draft.id;lyricAutomatic=false;if(info)paintReferenceLyric(info,'','正在载入所选歌词…');else dialog.close();
      useNative(n=>n.chooseLyric(draft.id,Number(key)));
    });
  }
  function lyricMenu() {
    const track=current(); if(!track||lyricRequest)return;
    panel('匹配歌词',`<p class="sheet-note">为「${esc(track.title)}」找歌词。在线曲库的音频不一定附带歌词。</p><div class="quality-options">${action('panel-action','在线匹配歌词','online','quality-option','search')}${action('edit-lyric','校对歌名和歌手',track.id,'quality-option','music')}${action('panel-action','匹配本地同名 LRC','local','quality-option','music')}${action('panel-action','选择歌词文件夹','folder','quality-option','search')}${data.lyricAuto?action('panel-action','关闭自动匹配','disable-auto','quality-option','music'):''}</div>`,null,method=>{
      if(method==='disable-auto'){if(store({...data,lyricAuto:false})){dialog.close();render();}return;}
      if(method!=='online'){requestLyrics(track.id,method);return;}
      panel('在线匹配歌词',`<div class="dialog-copy"><p>向 LRCLIB 发送歌名、歌手和已知时长用于匹配，不上传音频或文件路径。开启自动后，在歌词页会自动查找没有歌词的曲目。</p><div class="utility-actions">${action('panel-action','仅匹配本首','once')}${!data.lyricAuto?action('panel-action','匹配并开启自动','auto','primary-btn'):''}</div></div>`,null,value=>{
        if(value==='auto'&&!store({...data,lyricAuto:true}))return;
        autoLookups.add(track.id);requestLyrics(track.id,'online');
      });
    });
  }
  function downloadMenu() {
    panel('下载保存目录',`<p class="sheet-note">当前：${esc(downloadFolder())}。只影响新下载，不移动或删除已有文件。请选择系统允许的文件夹。</p><div class="quality-options">${action('panel-action','选择文件夹','pick','quality-option','download')}${action('panel-action','恢复应用专用目录','reset','quality-option','home')}</div>`,null,selection=>{
      dialog.close();
      useNative(n=>selection==='pick' ? n.pick('download-folder','') : n.resetDownloadDirectory());
    });
  }
  function playMenu() {
    const track=current();
    const hasChoices=lyricChoices?.id===track?.id&&lyricChoices?.rows?.length;
    panel('播放设置',`<p class="sheet-note">${esc(kind(track)||'暂无来源')}</p><div class="quality-options">${action(hasChoices?'lyric-choices':'lyric-options',hasChoices?'选择歌词版本':'匹配歌词',undefined,'quality-option','search',!track||lyricRequest?'disabled':'')}${action('lyrics','导入本地 LRC',undefined,'quality-option','music',track?'':'disabled')}${action('sleep','睡眠定时',undefined,'quality-option','headphones')}${canCache(track)?action('song-cache','下载',track?.id,'quality-option','download'):''}${routeLink('sources','播放音源管理','quality-option','settings')}</div>`);
  }
  function mark(id) {
    if(selected.has(id))selected.delete(id);else if(visible().some(t=>t.id===id))selected.add(id);
    fillPlaylist();
    document.querySelector(`.pl-song[data-song="${id}"] .pl-check`)?.focus({preventScroll:true});
  }

  function toggleLiked(id) {
    const track=byId.get(id);
    if(!track)return;
    if(track.kind==='script'){toast('JS 曲目仅在当前会话播放，暂不支持收藏。');return;}
    if((track.kind==='audius'||reference(track))&&!catalog.some(t=>t.id===id))try{[id]=rememberNetwork('keepPublic',[id]);}catch(error){toast(error.message);return;}
    const isLiked=data.liked.includes(id), liked=isLiked?M.remove(data.liked,[id]):M.add(data.liked,[id]);
    if(store({...data,liked})){dialog.close();render();toast(isLiked?'已取消喜欢。':'已加入「我喜欢的音乐」。');}
  }
  document.addEventListener('click',event=>{
    if(event.target===dialog&&dialog.classList.contains('daily-source-popup')){dialog.close();return;}
    const button=event.target.closest('[data-op]');
    if(!button) {
      const a=event.target.closest('a[href^="#"]');
      if(a){event.preventDefault();go(a.getAttribute('href').slice(1));}
      return;
    }
    event.preventDefault();
    const op=button.dataset.op, val=button.dataset.value;
    if(op==='queue-grip'){/* 拖动由 pointer 事件处理，点击不做事 */}
    else if(op==='back')back(val);
    else if(op==='close-panel')dialog.close();
    else if(op==='panel-action'){try { panelAction?.(val); } catch(error) { toast(error.message||'操作失败，请重试。'); }}
    else if(op==='player-sources')playerSources();
    else if(op==='webdav-interval')pickDavInterval();
    else if(op==='webdav-toggle'){
      const st=webDavState();if(!st.configured){toast('请先在本页保存 WebDAV 配置。');return;}
      if(!st.auto&&!(st.autoMask??1)){go('backup-scope/webdav');return;}
      useNative(n=>n.webdavOptions(st.mask||1,st.autoMask??1,!st.auto));
    }
    else if(op==='local-export'){
      const mask=localBackupMask();useNative(n=>mask===1?n.exportCollection(JSON.stringify(M.exportLists(data,catalog),null,2)):n.exportLocalBackup(mask));
    }
    else if(op==='webdav-preview')useNative(n=>n.webdavPreview());
    else if(op==='webdav-upload')useNative(n=>n.webdavBackup());
    else if(op==='pick')useNative(n=>n.pick(val,''));
    else if(op==='scan-start') {
      if (!native) { toast('请在 Android 安装包内扫描本机音乐。'); return; }
      if (['busy','adding'].includes(mediaScan.phase)) return;
      Object.assign(mediaScan,{phase:'busy', percent:null, rows:[], total:0, limit:80, message:''});
      mediaScan.chosen.clear(); render();
      try { native.scan(); }
      catch { mediaScan.phase = 'error'; mediaScan.message = '无法开始扫描，请重试。'; render(); }
    }
    else if(op==='scan-more'){mediaScan.limit += 80; render();}
    else if(op==='scan-all'){
      if (mediaScan.phase !== 'ready') return;
      const ids = mediaScan.rows.filter(t=>!t.existing).map(t=>t.id);
      mediaScan.chosen = new Set(mediaScan.chosen.size===ids.length ? [] : ids);
      root.querySelectorAll('[data-scan-id]').forEach(input => { input.checked = mediaScan.chosen.has(input.dataset.scanId); });
      updateScanSelection();
    }
    else if(op==='scan-add'){
      if (!native || mediaScan.phase !== 'ready' || !mediaScan.chosen.size) return;
      mediaScan.phase = 'adding'; mediaScan.message = ''; render();
      try { native.addScanned(JSON.stringify([...mediaScan.chosen])); }
      catch { mediaScan.phase = 'ready'; mediaScan.message = '无法加入音乐，请重试。'; render(); }
    }
    else if(op==='export')useNative(n=>n.exportCollection(JSON.stringify(M.exportLists(data,catalog),null,2)));
    else if(op==='new-list')newList();
    else if(op==='source-import')sourceImportMenu();
    else if(op==='source-local-file'){dialog.close();useNative(n=>n.pick('sources',''));}
    else if(op==='sm-search'){dialog.close();go('search/'+val);}
    else if(op.startsWith('sm-'))sourceManager.press(op,val);
    else if(op==='script-import')scriptImportForm();
    else if(op==='subscription-update'){subscriptionProgress();useNative(n=>n.updateSubscription(val));}
    else if(op==='subscription-remove')panel('取消订阅？','<p>只移除订阅地址，已导入的插件和启用状态不会删除。</p><div class="utility-actions">'+action('close-panel','返回')+action('panel-action','取消订阅',val,'primary-btn')+'</div>',null,id=>{dialog.close();useNative(n=>n.removeSubscription(id));});
    else if(op==='script-play'){toast('正在获取播放地址…');useNative(n=>n.playScript(val));}
    else if(op==='script-remove')panel('移除该音源？',`<div class="dialog-copy"><p>只移除这个 JS 脚本，不动其他音乐和歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','移除音源',val,'primary-btn destructive')}</div></div>`,null,id=>{dialog.close();useNative(n=>n.removeScript(id));});
    else if(op==='playlist-link')playlistLinkForm();
    else if(op==='queue'){queueBatch=false;queuePicked.clear();queueFeedback='';queue();}
    else if(op==='player-more')playMenu();
    else if(op==='lyric-options')lyricMenu();
    else if(op==='lyric-choices')showLyricsChoices();
    else if(op==='toggle-translation'){if(store({...data,showTranslation:!data.showTranslation})){if(dialog.open&&lyricPreview&&content.querySelector('[data-reference-lyric]'))paintReferenceLyric(lyricPreview,data.lyrics[lyricPreview.id]);else render();}}
    else if(op==='platform-lyric')referenceLyric(val);
    else if(op==='edit-lyric')correctedLyric(val);
    else if(op==='download-menu')downloadMenu();
    else if(op==='sleep')sleepPanel();
    else if(op==='prune-lyrics'){
      const count=Object.keys(data.lyrics||{}).length;
      if(!count){toast('还没有保存过歌词。');return;}
      panel('清理旧歌词',`<div class="dialog-copy"><p>当前保存了 ${count} 首歌词，每首最多 90000 字符。只保留正在播放、最近播放过的 40 首和喜欢的歌曲的歌词，其余删掉。</p><p>不影响歌单、喜欢和曲目本身。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','清理','prune','primary-btn')}</div></div>`,null,key=>{
        if(key!=='prune')return;
        const pruned=pruneLyrics();
        if(store({...data,lyrics:pruned.lyrics,translations:pruned.translations})){dialog.close();if(page==='settings'||page==='player')render();toast(pruned.removed?`已清理 ${pruned.removed} 首歌词。`:'没有可清理的歌词。');}
      });
    }
    else if(op==='lyrics'){if(current()){dialog.close();useNative(n=>n.pick('lyrics',current().id));}}
    else if(op==='toggle')togglePlayback();
    else if(op==='mode')playerCommand('mode');
    else if(op==='next'||op==='prev'){if(playing.id)playerCommand(op);else toast('请先播放一首歌。');}
    else if(op==='resume-current'){
      syncPlayerFrame();
      if(resumableTrack()?.id!==val){render();toast('当前播放已变化，请重试。');return;}
      if(playing.status==='paused')playerCommand('toggle');
      go('player');
    }
    else if(op==='player-tab'){playerTab=val;render();}
    else if(op==='like')toggleLiked(val);
    else if(op==='play-list'){
      const rows=playlistQueue().filter(playable);
      if(!rows.length&&playlistQueue().length)toast('当前列表没有可确认的可播源。');else play(rows,undefined,true);
    }
    else if(op==='song'){
      const [scope,id]=val.split(':');
      if(scope==='downloads'){play(listedDownloads(),id,true);return;}
      if(scope==='chart-hot'){play(discoverFeed('netease').tracks,id,true,false,'网易云热歌榜');return;}
      if(scope==='daily'){play(getList('daily').tracks,id,true,false,'每日推荐');return;}
      // 平台歌单的曲目不在本地歌单里，先按 id 找到它真正所属的列表，避免拿错队列播成别的歌。
      const browse=browsePages.get(listId)?.tracks||[];
      const pools=[browse,playlistQueue(),scope==='search'?M.filter(catalog,query):[],scope==='sources'?catalog.filter(t=>t.kind==='url'):[],getList('recent').tracks,catalog];
      const songs=pools.find(list=>Array.isArray(list)&&list.some(t=>t.id===id))||catalog;
      if(!play(songs,id,true)){
        const view=page==='playlist'?browsePages.get(listId):null;
        if(view?.request?.kind==='qishui-feed')loadBrowse(view.id,false,true);
      }
    }
    else if(op==='cache-limit'){
      const current=Number(parse(native?.cacheStats?.(),{}).limitMb)||800;
      choiceSheet('音乐缓存上限',[[300,'300 MB','占位小，适合存储紧张'],[500,'500 MB',''],[800,'800 MB','默认'],[1536,'1.5 GB','常听常缓存'],[0,'不限制','只在你手动清理时释放']].map(([v,l,h])=>[String(v),l,h]),String(current),id=>{useNative(n=>n.setCacheLimit(Number(id)));dialog.close();render();});
    }
    else if(op==='cache-menu'){
      const stats=parse(native?.cacheStats?.(),{});
      const row=(key,label,size)=>`<button type="button" class="quality-option cache-row" ${attrs('cache-clear',key)}><span>${esc(label)}<small>${esc(size)}</small></span>${icon('trash',true)}</button>`;
      panel('清理缓存',[
        '<p class="sheet-note">播放缓存让听过的歌下次直接本地播放；清掉后需要重新联网取流。</p>',
        '<div class="quality-options">',
        row('audio','播放缓存',fmtBytes(stats.audio)+(stats.audioCount?` · ${stats.audioCount} 首`:'')),
        row('covers','封面缓存',fmtBytes(stats.covers)),
        row('offline','管理离线文件',fmtBytes(stats.offline)),
        row('lyrics','歌词',`${Object.keys(data.lyrics||{}).length} 首`),
        '</div>'
      ].join(''));
    }
    else if(op==='cache-clear'){
      if(val==='offline'){dialog.close();go('downloads');return;}
      if(val==='lyrics'){
        syncPlayerFrame();const before=libraryStamp,id=playing.id,pruned=pruneLyrics();
        if(!pruned.removed){toast('没有可清理的歌词。');return;}
        panel('清理旧歌词？',`<div class="dialog-copy"><p>移除 ${pruned.removed} 首旧歌词及其译文（可能包括手动导入）。保留当前、喜欢和最近播放中的歌词。歌单和音频不受影响。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认清理','confirm','primary-btn destructive')}</div></div>`,null,()=>{
          syncPlayerFrame();reloadLibraryState();if(id!==playing.id||before!==libraryStamp){toast('曲库或播放状态已变化，请重新确认。');return;}
          if(store({...data,lyrics:pruned.lyrics,translations:pruned.translations})){dialog.close();render();toast(`已清理 ${pruned.removed} 首旧歌词。`);}
        });return;
      }
      if(val!=='audio'&&val!=='covers')return;
      const name=val==='audio'?'播放缓存':'封面缓存';
      panel('清理'+name+'？',`<div class="dialog-copy"><p>只清理听屿已写完的${name}，下载、原始音频和歌单会保留。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认清理','confirm','primary-btn')}</div></div>`,null,()=>{
        const result=useNative(n=>n.clearCache(val));dialog.close();render();if(result)toast(result);
      });
    }
    else if(op==='queue-batch'){queueBatch=!queueBatch;queuePicked.clear();queueFeedback='';queue();}
    else if(op==='queue-mark'){queuePicked.has(val)?queuePicked.delete(val):queuePicked.add(val);queueFeedback='';queue();}
    else if(op==='queue-clear')confirmClearQueue();
    else if(op==='queue-back')queue();
    else if(op==='queue-like'||op==='queue-add'){
      try{
        const ids=queueLibraryIds();if(!ids.length)return;
        if(op==='queue-add'){choosePlaylist(ids,true);return;}
        const liked=M.add(data.liked,ids),count=liked.length-data.liked.length;
        if(store({...data,liked}))finishQueueBatch(count?`已加入喜欢 ${count} 首。`:'所选歌曲已在喜欢中。');
      }catch(error){queueFeedback=error.message;queue();}
    }
    else if(op==='queue-dl'){
      const ids=queueSelection().filter(canCache).map(track=>track.id);
      if(ids.length&&offline(ids,true))finishQueueBatch(`已提交 ${ids.length} 首下载。`);
    }
    else if(op==='queue-remove')requestQueueRemoval(val,button);
    else if(op==='queue-unremove'&&queueRemoval&&!queueRemoval.sent){dropQueueRemoval('已撤销移出');queue();}
    else if(op==='queue-jump')jumpToQueueCurrent();
    else if(op==='queue-undo-order'){
      syncPlayerFrame();if(!queueRemoval&&canUndoQueueMove()){
        const {id,inverse}=queueMoveUndo;queueMoveUndo=null;useNative(n=>n.queueEdit('move',id,inverse));queue();
      }
    }
    else if(op==='queue-identify-info')panel('关于音质识别',`<div class="dialog-copy"><p>音质在播放时由现有流程识别，暂不支持批量识别。</p>${action('queue-back','返回队列',undefined,'secondary-btn')}</div>`);
    else if(op==='queue-song'){dialog.close();useNative(n=>n.queueEdit('select',val,''));}
    else if(op==='song-menu')songMenu(val);
    else if(op==='track-info'&&page==='downloads'){
      const track=savedDownloads().find(t=>t.id===val);
      if(track)panel('文件详情',`<div class="dialog-copy download-detail"><h3>${esc(track.title)}</h3><p>${esc(downloadTrackInfo(track))}</p><dl><dt>保存位置</dt><dd>${esc(track.downloadLocation||'未记录保存位置')}</dd></dl></div>`);
    }
    else if(op==='song-add')try{choosePlaylist(catalog.some(t=>t.id===val)?[val]:rememberNetwork('keepPublic',[val]));}catch(error){toast(error.message);}
    else if(op==='song-remove-from-list'&&page==='playlist'&&data.playlists.some(row=>row.id===listId&&row.tracks.includes(val)))confirmRemove([val]);
    else if(op==='download-clear-history')panel('清除下载记录？',`<div class="dialog-copy"><p>只清除已结束的任务记录。正在下载的任务和已保存的音频都保留。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','清除记录','clear','primary-btn')}</div></div>`,null,()=>{useNative(n=>n.clearDownloadHistory?.());dialog.close();render();});
    else if(op==='download-select'&&page==='downloads'){downloadSelecting=true;render('[data-op="download-select-all"]');}
    else if(op==='download-select-exit'&&page==='downloads'){resetDownloadSelection();render('[data-op="download-select"]');}
    else if(op==='download-mark'&&page==='downloads'&&downloadSelecting){
      if(!listedDownloads().some(track=>track.id===val))return;
      if(downloadSelection.has(val))downloadSelection.delete(val);else downloadSelection.add(val);
      render(`[data-op="download-mark"][data-value="${val}"]`);
    }
    else if(op==='download-select-all'&&page==='downloads'&&downloadSelecting){
      const done=listedDownloads();
      if(downloadSelection.size===done.length)downloadSelection.clear();else done.forEach(track=>downloadSelection.add(track.id));
      render('[data-op="download-select-all"]');
    }
    else if(page==='downloads'&&(op==='download-clear-records'||op==='download-delete-files'))confirmDownloadBatch(op==='download-delete-files');
    else if(op==='download-retry')offline([val]);
    else if(op==='song-cache'){dialog.close();offline([val]);}
    else if(op==='song-uncache')panel('移除下载？',`<div class="dialog-copy"><p>不会删除你的原始文件或歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','移除',val,'primary-btn destructive')}</div></div>`,null,id=>{dialog.close();offline([id],false);});
    else if(op==='add-current'){
      const t=current();
      if(t?.kind==='script')toast('JS 曲目仅在当前会话播放，暂不支持保存到歌单。');
      else if(t?.kind==='audius'&&!catalog.some(row=>row.id===t.id))try{choosePlaylist(rememberNetwork('keepPublic',[t.id]));}catch(error){toast(error.message);}
      else choosePlaylist(t?[t.id]:[]);
    }
    else if(op==='library-tab')setLibraryTab(val);
    else if(op==='set-quality'){
      choiceSheet('播放音质',[['auto','自动','从最高可用档位开始'],['flac','无损','从 FLAC 开始'],['high','高 320k','从 320k 开始'],['medium','中 192k','从 192k 开始'],['standard','标准 128k','从 128k 开始']],playQuality(),id=>{
        useNative(n=>n.setQuality(id));
        dialog.close();render();
        toast(`首选音质：${qualityLabel()}`);
      },'每首歌从首选档开始；这一档的所有可用音源都不满足才降档。');
    }
    else if(op==='platform-filter'){platformFilter=val;render();}
    else if(op==='platform-open'){
      const [platform,id]=String(val).split(':'), row=platformRows().find(entry=>entry.platform===platform&&entry.id===id);
      if(row)openPlatformList(platform,id,row.title);
    }
    else if(op==='platform-sync'){for(const p of accountPlatforms)if(val==='all'||val===p)syncPlatformLists(p,true);render();}
    else if(op==='search-more')searchMore();
    else if(op==='discover-list'){const row=discoverLists()[Number(val)];if(row)openBrowseRow(row,'discover');}
    else if(op==='discover-filter'&&(val==='all'||M.discoverSources.includes(val))){
      if(discoverFilter===val)return;
      discoverFilter=val;roamRequest=null;roamNote='';render();
      if(val!=='all')loadDiscover(val);
      if(val==='all'||val==='qishui')loadQishuiScenes();
    }
    else if(op==='discover-browse-retry')loadDiscover(val,true);
    else if(op==='discover-roam-config')discoverRoamPanel();
    else if(op==='discover-roam-start')startDiscoverRoam();
    else if(op==='search-tab'){
      if(searchTab===val)return;
      searchTab=val;runSearch();
      root.querySelector(`[data-op="search-tab"][data-value="${val}"]`)?.focus({preventScroll:true});
    }
    else if(op==='search-retry')retrySearch();
    else if(op==='browse-retry')loadBrowse(val,true);
    else if(op==='search-source')pickSearchSource();
    else if(op==='recommend-source')pickRecommendation(val,button);
    else if(op==='discover-source')pickRecommendation('discover',null);
    else if(op==='about'){
      panel('关于',`<div class="dialog-copy"><p class="utility-note">听屿 ${esc(native?.version?.()||'0.2.0')} · Android 内测版</p><p>音源协议：LX Music 自定义源，同时兼容 MusicFree 脚本。</p><p>曲库、歌单和歌词都只存在本机；在线播放把链接交给系统播放器，不经过第三方服务。</p><div class="utility-actions">${action('close-panel','关闭')}</div></div>`);
    }
    else if(op==='diagnostics'){
      reportPerf();
      const text=String(native?.logs?.()||'').trim();
      panel('诊断日志',`<div class="dialog-copy"><p class="utility-note">${text?`最近 ${text.split('\n').length} 行，已去掉查询串和凭据。`:'还没有记录，先去放一首歌。'} 曲库 ${(catalog||[]).length} 首 · 页面 ${esc(page)}</p><pre class="log-box">${esc(text||'（空）')}</pre><div class="utility-actions">${action('close-panel','关闭')}${action('diagnostics-copy','复制全部')}${action('diagnostics-clear','清空')}</div></div>`);
    }
    else if(op==='diagnostics-copy')useNative(n=>n.copyLogs());
    else if(op==='diagnostics-clear'){for(const m of Object.values(perfSamples)){m.samples.length=0;m.cursor=0;}useNative(n=>n.clearLogs());dialog.close();render();toast('日志已清空。');}
    else if(op==='source-update-url')sourceUpdateLink(val);
    else if(op==='source-update'){requestedSourceUpdate=val;dialog.close();useNative(n=>n.previewScriptUpdate(val));}
    else if(op==='source-domains')editSourceDomains(val);
    else if(op==='source-variables')sourceVariables.open(val);
    else if(op==='lyric-seek')seekFromLyric();
    else if(op==='playlist-edit-toggle'){editingPlaylists=!editingPlaylists;render();}
    else if(op==='playlist-edit-entry')editPlaylistMenu(val);
    else if(op==='playlist-rename')renamePlaylist(val);
    else if(op==='playlist-delete')deletePlaylist(val);
    else if(op==='search-entity')searchEntity(val);
    else if(op==='search-history') {if(suppressHistory===val){suppressHistory='';return;}root.querySelector('#global-query').value=val;submitSearch();}
    else if(op==='account-access')accountAccess(val);
    else if(op==='account-menu')accountMenu(val);
    else if(op==='account-cookie'&&accountPlatforms.includes(val)){
      if(dialog.open)dialog.close();useNative(n=>n.accountCookie(val));
    }
    else if(op==='account-qq-qr'&&(val==='qq'||val==='wechat')){
      if(dialog.open)dialog.close();useNative(n=>n.accountQqQr(val==='wechat'));
    }
    else if(op==='account-website'||op==='account-login'){
      if(dialog.open&&content.querySelector('[data-account-access]'))dialog.close();
      useNative(n=>n.accountLogin(val,op==='account-website'));
    }
    else if(op==='account-refresh'){if(dialog.open)dialog.close();useNative(n=>n.accountRefresh(val));}
    else if(op==='account-playlists')accountPlaylists(val);
    else if(op==='account-tracks'){const [platform,kind]=String(val).split(':');openAccountTracks(platform,kind,kind==='liked'?'汽水 · 我喜欢的':'汽水 · 最近播放');}
    else if(op==='qishui-modes')openQishuiModes();
    else if(op==='qishui-more')loadMoreQishui();
    else if(op==='discover-qishui-public'){discoverFilter='qishui';go('discover');loadDiscover('qishui',true);}
    else if(op==='discover-mode'){if(qishuiModes().some(row=>row.key===val)){qishuiModeKey=val;render();}}
    else if(op==='discover-mode-open'){qishuiModeKey=val;selectQishuiMode(val,false);}
    else if(op==='discover-mode-play'){qishuiModeKey=val;selectQishuiMode(val,true);}
    else if(op==='qishui-scene-retry')loadQishuiScenes(true);
    else if(op==='signer-setup')useNative(n=>n.askSigner&&n.askSigner());
    else if(op==='account-disconnect'&&accountPlatforms.includes(val))panel(`退出${providerNames[val]}？`,`<div class="dialog-copy"><p>仅移除听屿保存的本机会话，不删除平台数据或已导入歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认退出',val,'primary-btn destructive')}</div></div>`,null,id=>{dialog.close();useNative(n=>n.accountDisconnect(id));});
    else if(op==='search-history-clear'){if(store({...data,searchHistory:[]}))fillSearch();}
    else if(op==='artist'){query=val;searchTab='songs';render('#global-query');}
    else if(op==='public-play')playPublic(val);
    else if(op==='public-add'){
      try { choosePlaylist(catalog.some(t=>t.id===val)?[val]:rememberNetwork('keepPublic',[val])); } catch(error) { toast(error.message); }
    }
    else if(op==='daily-refresh'){dailyFeed={source:'',tracks:[]};loadDaily();}
    else if(op==='discover-refresh')loadDiscover(data.discoverSource,true);
    else if(op==='save-browse'){
      const list=getList(listId);
      confirmSongImport(list.title,list.tracks,list.skipped||0,rows=>{
        if(!platformScopeValid(list.accountScope))throw Error('平台账号已变更，请重新打开歌单。');
        const already=new Set(catalog.map(t=>t.id));
        const extra=rows.filter(t=>!already.has(t.id)), saved=rememberNetwork('keepPublic',extra.map(t=>t.id));
        const remap=new Map(extra.map((t,i)=>[t.id,saved[i]]));
        return rows.map(t=>remap.get(t.id)||t.id);
      });
    }
    else if(op==='open-platform-track')useNative(n=>n.openPlatformTrack(val));
    else if(op==='discover-play'){
      if(followsDiscovery()&&playing.id===val)playerCommand('toggle');
      else playDiscover(val);
    }
    else if(op==='discover-like') {
      try {
        const id = byId.has(val) ? val : rememberNetwork('keepPublic',[val])[0];
        toggleLiked(id);
      } catch(error) { toast(error.message); }
    }
    else if(op==='discover-step')stepDiscovery(Number(val));
    else if(op==='charts-refresh')loadDiscover('netease',true);
    else if(op==='chart-open'){const row=discoverFeed('netease').entities[Number(val)];if(row)openBrowseRow(row,'charts');}
    else if(op==='list-search')toggleFind();
    else if(op==='clear-query'){query='';if(document.querySelector('#list-query'))document.querySelector('#list-query').value='';fillPlaylist();document.querySelector('#list-query')?.focus();}
    else if(op==='sort')sortPanel();
    else if(op==='save-list'){if(store({...data,saved:!data.saved})){render();toast(data.saved?'已收藏歌单。':'已取消收藏。');}}
    else if(op==='select'){selecting=!selecting;selected.clear();render('[data-op="select"]');}
    else if(op==='mark'){if (!suppressMarkClick || !event.detail) mark(val.split(':')[1]);}
    else if(op==='all'){const shown=visible();selected=new Set(picked(shown).length===shown.length?[]:shown.map(t=>t.id));fillPlaylist();}
    else if(op==='add-to')choosePlaylist(picked());
    else if(op==='like-selected'){
      const liked=M.add(data.liked,picked()); const count=liked.length-data.liked.length;
      if(store({...data,liked}))toast(count?`加入喜欢 ${count} 首。`:'所选歌曲已经在喜欢列表。');
    }
    else if(op==='cache-selected')offline(picked());
    else if(op==='remove-selected')confirmRemove(picked());
    else if(op==='restore-local'&&store({...data,hiddenLocal:[]})){render();toast('已恢复隐藏的歌曲。');}
  });
  document.addEventListener('input',event=>{
    const target=event.target;
    if(target.id==='global-query'){query=target.value;fillSearch();}
    else if(target.id==='list-query'){query=target.value;fillPlaylist();}
    else if(target.id==='seek'){seeking=true;document.querySelector('#time-now').textContent=time(target.value);}
    else if(target.hasAttribute('data-cache-limit')&&!target.disabled){
      root.querySelector('[data-cache-limit-input]').value=target.value;
      root.querySelector('[data-cache-limit-value]').textContent=cacheLimitLabel(target.valueAsNumber);
    }
  });
  document.addEventListener('change',event=>{
    const target=event.target, roam=target.closest('[data-discover-roam]');
    if(roam){roam.querySelector('[type="submit"]').disabled=roam.querySelectorAll('input:checked').length<2;return;}
    if(target.matches('[data-cache-limit], [data-cache-limit-input]')){
      if(target.disabled)return;
      if(Number.isFinite(target.valueAsNumber)){
        const value=Math.min(Number(target.max),Math.max(0,Math.round(target.valueAsNumber)));
        if(useNative(n=>n.setCacheLimit(value))===false)toast('未能保存缓存上限，请重试。');
      }
      render();return;
    }
    if(target.id==='seek'){playerCommand('seek',Number(target.value));seeking=false;}
    if(target.id==='wifi'&&!store({...data,wifiOnly:target.checked}))target.checked=data.wifiOnly;
    if(target.id==='exclusive-playback'){useNative(n=>n.setExclusivePlayback(target.checked));return;}
    if(target.dataset.reportOption){useNative(n=>n.setReportOption(target.dataset.reportOption,target.checked));return;}
    if(sourceManager.toggle(target))return;
    if(target.id==='cross-source')useNative(n=>n.setCrossSource(target.checked));
    if(target.id==='fuzzy-match')useNative(n=>n.setFuzzyMatch(target.checked));
    if(target.dataset.scanId && mediaScan.phase==='ready') {
      if (target.checked) mediaScan.chosen.add(target.dataset.scanId); else mediaScan.chosen.delete(target.dataset.scanId);
      updateScanSelection();
    }
  });
  document.addEventListener('pointerdown', event => {
    document.documentElement.dataset.input = 'pointer'; suppressMarkClick = false;
    if (event.pointerType !== 'touch' && event.isPrimary && event.button === 0) armReorder(event.target,event.clientX,event.clientY,'pointer',event.pointerId);
  }, {capture:true, passive:true});
  document.addEventListener('pointermove', event => advanceReorder('pointer',event.pointerId,event.clientX,event.clientY), {passive:true});
  for (const type of ['pointerup','pointercancel']) document.addEventListener(type, event => {
    if (reorderPress?.source === 'pointer' && reorderPress.id === event.pointerId) endReorder(type === 'pointerup');
  });
  document.addEventListener('touchstart', event => {
    if (event.touches.length !== 1) { endReorder(); return; }
    const touch = event.changedTouches[0];
    armReorder(event.target,touch.clientX,touch.clientY,'touch',touch.identifier);
  }, {passive:true});
  document.addEventListener('touchmove', event => {
    for (const touch of event.changedTouches) if (advanceReorder('touch',touch.identifier,touch.clientX,touch.clientY) && event.cancelable) event.preventDefault();
  }, {passive:false});
  for (const type of ['touchend','touchcancel']) document.addEventListener(type, event => {
    if (reorderPress?.source === 'touch' && Array.from(event.changedTouches).some(touch => touch.identifier === reorderPress.id)) {
      if (endReorder(type === 'touchend') && event.cancelable) event.preventDefault();
    }
  }, {passive:false});
  document.addEventListener('scroll', () => { if (reorderPress && !reorderPress.lift) endReorder(); }, {capture:true, passive:true});
  document.addEventListener('contextmenu', event => { if (selecting && event.target.closest('#list-results .pl-song-main')) event.preventDefault(); });
  window.addEventListener('blur', () => endReorder());
  window.addEventListener('resize', () => endReorder());
  document.addEventListener('keydown', event => {
    if (event.isComposing) return;
    if (event.key === 'Tab' || event.key.startsWith('Arrow') || event.key === 'Enter' || event.key === ' ') document.documentElement.dataset.input = 'keyboard';
    if (event.key === 'Escape' && endReorder()) { event.preventDefault(); return; }
    if (event.key === 'Escape' && !dialog.open && page==='playlist' && searching) { event.preventDefault(); toggleFind(); }
    if (canReorder() && event.altKey && (event.key === 'ArrowUp' || event.key === 'ArrowDown')) {
      const row = event.target.closest('#list-results .pl-song');
      const next = event.key === 'ArrowUp' ? row?.previousElementSibling : row?.nextElementSibling;
      if (row) event.preventDefault();
      if (next) movePlaylistSong(row.dataset.song,next.dataset.song,true);
    }
  }, true);
  root.addEventListener('submit',event=>{
    const form=event.target;
    if(form.id==='search-form'){event.preventDefault();submitSearch();return;}
    if(form.id==='webdav-config-form'){event.preventDefault();saveDavForm(form);return;}
    if(form.id==='backup-scope-form'){event.preventDefault();saveBackupScope(new FormData(form));}
  });
  dialog.addEventListener('submit',event=>{event.preventDefault();try{onSubmit?.(new FormData(event.target));}catch(e){toast(e.message||'操作失败。');}});

  window.tingyuEvent = (name, value) => {
    try {
      if(name==='webdav-status')refreshBackupStatus(JSON.parse(value));
      else if(name==='webdav-saved'){
        davSaving=false;
        if(value==='1'&&page==='webdav'){
          davDirty=false;root.querySelectorAll('#webdav-config-form input[type="password"]').forEach(field=>field.value='');
          native?.webdavPrivacy?.(false);root.replaceChildren();render();
        }else refreshBackupStatus();
      }
      else if(name==='webdav-preview')webDavPreview(JSON.parse(value));
      else if(name==='webdav-restored'){reloadLibraryState();refreshSourceFlags();readCatalog();render();}
      else if(name==='library-state')reloadLibraryState();
      else if(name==='library'){readCatalog();render();}
      else if(name==='public-catalog-part') receivePublicPart(JSON.parse(value));
      else if(name==='public-catalog') receivePublic(JSON.parse(value));
      else if(name==='account-state'){
        const state=JSON.parse(value);
        // 登录/退出后推荐口径会变（个人化 vs 通用），缓存必须失效并立刻重拉，否则页面看起来毫无变化。
        const now=JSON.stringify(accountPlatforms.map(p=>[Boolean(state?.[p]?.connected),platformOwner(p,state)]));
        const flipped=accountSnapshot!==now;
        if(flipped){
          savedTabs.clear();if(activeTab)activeTab.html=null;
          dailyFeed={source:'',tracks:[]};discoverFeeds.clear();roamRequest=null;roamNote='';
          platformTried.clear();platformErrors.clear();
          for(const [request,scope] of platformSync)if(!platformScopeValid(scope,state))platformSync.delete(request);
          if(manualAccountRequest&&!platformScopeValid(manualAccountRequest,state)){
            manualAccountRequest=null;
            if(dialog.open&&content.querySelector('[data-account-lists]'))dialog.close();
          }
        }
        accountSnapshot=now;
        const live=platformState(),syncing=accountPlatforms.map(p=>syncPlatformLists(p,false,live)).some(Boolean);
        if(page==='playlist'&&!platformScopeValid(browsePages.get(listId)?.accountScope,state)){go('library',true);return;}
        if(page==='accounts')render();
        if(flipped&&page==='home')loadDaily();
        if(flipped&&page==='playlist'&&listId==='daily')loadDaily();
        if(flipped&&page==='discover'){redrawSoon();loadDiscoverPage();}
        if(page==='library'&&(flipped||syncing))render();
      }
      else if(name==='account-playlists')showAccountPlaylists(JSON.parse(value));
      else if(name==='account-error'||name==='account-notice')toast(value);
      else if(name==='source-batch'){const state=JSON.parse(value);if(state.done){refreshSourceFlags();if(sourcePage())render();}subscriptionProgress(state);}
      else if(name==='source-preview') scriptPreview(JSON.parse(value));
      else if(name==='source-update-preview')sourceUpdatePreview(JSON.parse(value));
      else if(name==='source-versions'){if(sourcePage())sourceManager.refresh(!value);}
      else if(name==='source-feed') {
        if(!dialog.open||!content.querySelector('[data-script-import]'))return;
        const bundle=JSON.parse(value);
        try{previewSourceFeed(bundle.text,bundle.url,bundle.domains||'');}
        catch(error){const form=content.querySelector('[data-script-import]');form.querySelector('[role="status"]').textContent=error instanceof SyntaxError?'链接返回的不是有效 JSON。':error.message;form.querySelector('[type="submit"]').disabled=false;}
      }
      else if(name==='source-changed') {
        const trial=qishuiFull;refreshSourceFlags();if(trial!==qishuiFull&&mainTabs.has(page))redrawSoon();
        if(content.querySelector('[data-script-preview],[data-script-update-link]'))dialog.close();
        if(page==='search'&&searchScope.startsWith('js-')&&!scriptSource()){searchScope='all';runSearch();}
        else if(sourcePage()||['search','playlist'].includes(page))render();
        if(sourcePage())sourceManager.refresh();
        toast(value);
      }
      else if(name==='source-error') {
        requestedSourceUpdate='';
        const form=content.querySelector('[data-script-import],[data-script-preview],[data-script-update-link],[data-subscription-progress]');
        if(dialog.open&&form){
          form.querySelector('[role="status"]').textContent=value;
          if(form.matches('[data-script-import],[data-script-update-link]'))form.querySelector('[type="submit"]').disabled=false;
        }
        if(page==='search'&&scriptSearch?.pending===searchOnline){
          scriptSearch=null;searchOnline.busy=false;searchOnline.stale=false;
          searchOnline.error=String(value||'这个音源没有返回结果，请重试。');
          cacheSearch(searchKey(),searchOnline);fillSearch();
        }
        toast(value);
      }
      else if(name==='source-test')sourceManager.result(name,JSON.parse(value));
      else if(name==='source-variables'||name==='source-variables-saved')sourceVariables.receive(name,JSON.parse(value));
      else if(name==='source-results') {
        const result=JSON.parse(value);
        if(sourceManager.result(name,result))return;
        if(scriptSearch?.request===result.request&&scriptSearch.pending===searchOnline){
          scriptSearch=null;searchOnline.busy=false;searchOnline.error=result.error||'';searchOnline.entities=Array.isArray(result.entities)?result.entities:[];searchOnline.stale=false;
          searchOnline.tracks=Array.isArray(result.tracks)?result.tracks:[];
          cacheSearch(searchKey(),searchOnline);if(page==='search')fillSearch();
        }
      }
      else if(name==='source-playing') {
        const item=JSON.parse(value);
        queueRows=[item,...queueRows.filter(t=>t.id!==item.id)].slice(0,60);combineTracks();
        if(page==='script'||page==='search')go('player');
      }
      else if(name==='scan-progress' && mediaScan.phase==='busy') {
        const percent = Math.min(100,Math.max(0,Number(value)||0));
        mediaScan.percent = percent;
        const bar = root.querySelector('#scan-progress'), text = root.querySelector('#scan-progress-copy');
        if (bar) bar.value = percent;
        if (text) text.textContent = `已扫描 ${percent}%`;
      }
      else if(name==='scan-complete') {
        const [count,total] = value.split(':').map(Number);
        const rows = [];
        try {
          if (!Number.isInteger(count) || count<0 || count>2000 || !Number.isInteger(total) || total<count) throw Error();
          for (let offset=0;offset<count;offset+=100) rows.push(...JSON.parse(native.scanPage(offset)));
          if (rows.length !== count) throw Error();
          Object.assign(mediaScan,{phase:'ready',rows,total,message:''});
        } catch { Object.assign(mediaScan,{phase:'error',message:'读取扫描结果失败，请重新扫描。'}); }
        if (page==='scan') render();
      }
      else if(name==='scan-error'||name==='scan-add-error') {
        Object.assign(mediaScan,{phase:name==='scan-error'?'error':'ready',message:value});
        if (page==='scan') render(); else toast(value);
      }
      else if(name==='scan-added') {
        Object.assign(mediaScan,{phase:'idle',rows:[],message:''}); mediaScan.chosen.clear(); readCatalog();
        if (page==='scan') go('playlist/local',true); else render();
        toast(value);
      }
      else if(name==='download-dir') { if (page==='settings') render(); toast(`下载目录已设为：${value}`); }
      else if(name==='lyrics-error') finishLyricError(value);
      else if(name==='lyrics-candidates') {
        const row=JSON.parse(value),automatic=lyricAutomatic;
        lyricRequest='';lyricAutomatic=false;lyricChoices=row;
        lyricResults.set(row.id,'找到可能的版本，请核对后选择。');
        if(lyricPreview?.id===row.id&&dialog.open&&content.querySelector('[data-reference-lyric]'))showLyricsChoices();
        else if(page==='player'&&current()?.id===row.id&&!dialog.open){render();if(!automatic)showLyricsChoices();}
      }
      else if(name==='lyrics'||name==='source-lyric'){
        const row=JSON.parse(value),automatic=lyricAutomatic||name==='source-lyric';
        if(name==='lyrics'){lyricRequest='';lyricAutomatic=false;}
        if(!/^[a-z0-9-]{1,48}$/.test(row.id)||typeof row.text!=='string'||!row.text.trim()) { finishLyricError('没有找到可显示的歌词。');return; }
        if(automatic&&data.lyrics[row.id])return;
        if(store({...data,lyrics:{...data.lyrics,[row.id]:row.text.slice(0,90000)},translations:{...data.translations,[row.id]:typeof row.translation==='string'?row.translation.slice(0,90000):''}})) {
          lyricResults.delete(row.id);if(lyricChoices?.id===row.id)lyricChoices=null;
          if(lyricPreview?.id===row.id&&dialog.open&&content.querySelector('[data-reference-lyric]'))paintReferenceLyric(lyricPreview,row.text);
          else if(page==='player'&&current()?.id===row.id&&!dialog.open){if(!automatic)playerTab='lyrics';render();}
          if(!automatic)toast(row.source?`已载入歌词 · ${row.source}`:'歌词已导入。');
        } else if(page==='player'&&!dialog.open)render();
      } else if(name==='player'){
        // A distinct notification still re-reads the authoritative frame; queued events can be older.
        if(value!==playerFrame)refreshPlayback();
      } else if(name==='collection'){
        importPlaylistFile(value);
      } else if(name==='sources'){
        if(sourcePage())previewSourceFeed(String(value||''));
      }
    } catch(error){toast(error instanceof SyntaxError?'文件不是有效的 JSON。':error.message);}
  };
  function poll() { refreshDownloads();refreshPlayback(); }
  function refreshPlayback() {
    const before=playing.id,order=queueKey,quality=playing.quality,status=playing.status,origin=playing.queueOrigin,art=playing.sourceCover;
    updatePlayer();
    if(dialog.open&&content.querySelector('[data-queue-view]')&&(before!==playing.id||queueKey!==order||quality!==playing.quality||status!==playing.status||origin!==playing.queueOrigin||art!==playing.sourceCover))queue();
    if(playing.id && before!==playing.id){
      if(followsDiscovery())discoverId=playing.id;
      if(page==='player' || page==='discover')render();
    }
    if(playing.status==='playing' && playing.id && data.recent[0]!==playing.id) {
      playedRows=parse(native?.playedTracks?.(),playedRows);combineTracks();
      store({...data,recent:[playing.id,...M.remove(data.recent,[playing.id])].slice(0,60)});
      if(!dialog.open&&(page==='home'||page==='playlist'&&listId==='recent'))render();
      const historyCount=root.querySelector('[data-library-recent]');if(historyCount)historyCount.textContent=recentTracks().length+' 首';
    }
    maybeAutoLyric();
    maybeExtendFeed();
  }
  render=measurePerf('render',render);fillPlaylist=measurePerf('fillPlaylist',fillPlaylist);syncPlayerFrame=measurePerf('syncPlayerFrame',syncPlayerFrame);
  readCatalog();refreshSourceFlags();
  if (!history.state?.depth) history.replaceState({depth:0},'');
  locationRoute();
  requestAnimationFrame(()=>requestAnimationFrame(()=>trace('perf:first-content-ready')));
  // 播放状态由原生推送（PlaybackService.onChanged）；保留低频兜底，避免推送没接上时界面卡住。
  if (native) {
    poll();
    native.restorePlatformAccounts?.();
    setInterval(poll, 1500);
  }
})();
