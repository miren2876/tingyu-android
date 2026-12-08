(() => {
  'use strict';
  const M = window.TingyuModel, native = window.TingyuNative;
  const root = document.querySelector('#screen'), chrome = document.querySelector('#chrome');
  const dialog = document.querySelector('#panel'), content = document.querySelector('#panel-content');
  const KEY = 'tingyu:library:v1';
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
  const pages = new Set(['home','discover','library','search','playlist','player','settings','sources','accounts','sync','scan','script','storage']);
  const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[c]);
  const icon = (name, small = false) => `<svg class="icon${small ? ' icon-sm' : ''}" aria-hidden="true"><use href="icons.svg#ic-tabler-${name}-outline"></use></svg>`;
  const attrs = (op, value) => `data-op="${op}"${value === undefined ? '' : ` data-value="${esc(value)}"`}`;
  const trace = (message) => { try { native?.trace?.(message); } catch {} };
  const action = (op, label, value, cls = 'secondary-btn', glyph = '', extra = '') => `<button type="button" class="${cls}" ${attrs(op,value)} ${extra}>${glyph ? icon(glyph,true) : ''}${esc(label)}</button>`;
  const glyphButton = (op, name, label, value, cls = '', extra = '') => `<button type="button" class="icon-btn ${cls}" ${attrs(op,value)} aria-label="${esc(label)}" ${extra}>${icon(name)}</button>`;
  const routeLink = (to, text, cls = '', glyph = '') => `<a href="#${esc(to)}" class="${cls}">${glyph ? icon(glyph,true) : ''}${esc(text)}</a>`;
  const remoteCover = value => /^https?:\/\/(?:[a-z0-9-]+\.)*(?:music\.126\.net|gtimg\.cn|douyinpic\.com|douyincdn\.com|byteimg\.com|pstatp\.com|audius\.co|kuwo\.cn|kugou\.com|musicapp\.migu\.cn|migu\.cn)\//i.test(value);
  const realCover = track => { const value = track?.cover || ''; return cssPaths.test(value) || /^cover\/[a-z0-9-]{1,48}\/[0-9a-f]{1,8}\.jpg$/.test(value) || remoteCover(value) ? value : ''; };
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
  const img = (track, cls = '', size = 200) => `<img class="${cls}" alt="" loading="lazy" decoding="async" src="${cover(track, size)}">`;
  // 平台曲目常常没有封面。此时给一个中性的图标底色块，而不是让每首歌都用同一张风景图。
  const thumb = (track, cls = '', size = 200) => realCover(track) ? img(track, cls, size) : `<span class="thumb-fallback${cls ? ` ${cls}` : ''}" aria-hidden="true">${icon('music', true)}</span>`;
  const kind = track => ({demo:'内置试听',file:'本地文件',url:'导入音源',audius:'Audius · 在线',script:'JS 音源',netease:'网易云 · 曲目资料',qq:'QQ 音乐 · 曲目资料',kuwo:'酷我 · 曲目资料',kugou:'酷狗 · 曲目资料',migu:'咪咕 · 曲目资料',qishui:'汽水 · 曲目资料'})[track?.kind]||'';
  const reference = track => ['netease','qq','kuwo','kugou','migu','qishui'].includes(track?.kind);
  // 汽水公开曲库免登录只给 30–60 秒试听；启用支持汽水的 LX 音源后整首可播，标签随之收起。
  const trialOnly = track => track?.kind === 'qishui' && !qishuiFull;
  const trialBadge = track => trialOnly(track) ? '<span class="trial-tag">试听</span>' : '';
  const hasTrial = tracks => (Array.isArray(tracks) ? tracks : []).some(trialOnly);
  const remoteTracks=new Map();
  const findTrack=id=>remoteTracks.get(id)||byId.get(id);
  const qualityLabel=()=>({auto:'自动',flac:'无损',high:'高 320k',medium:'中 192k',standard:'标准 128k'})[playQuality()]||'自动';
  const fmtBytes=v=>{const n=Number(v)||0;return n>=1048576?(n/1048576).toFixed(1)+' MB':n>=1024?Math.round(n/1024)+' KB':n+' B';};
  const priorityNames={origin:'歌曲原平台',kg:'酷狗',kw:'酷我',tx:'QQ 音乐',wy:'网易云',mg:'咪咕',qs:'汽水'};
  const priorityDefaults=['origin','kg','kw','tx','wy','mg','qs'];
  const sourcePriority=()=>[...new Set([...String(native?.sourcePriority?.()||'').split(',').filter(k=>priorityDefaults.includes(k)),'origin'])];
  const currentQuality=()=>{
    if(playing.id&&playing.status==='loading')return `${qualityLabel()} · 正在寻找`;
    const q=({flac:'无损','320k':'320k','192k':'192k','128k':'128k',low:'低于 128k',unknown:'音质未识别'})[playing.quality];
    if(q){const source=priorityNames[playing.audioSource]||(String(playing.audioSource||'').startsWith('mf:')?scripts().find(p=>'mf:'+p.id===playing.audioSource)?.name:'');return source?`${q} · ${source}`:q;}
    return playing.id&&['playing','paused'].includes(playing.status)?'原始音频':qualityLabel();
  };
  const canCache = track => track && ['file','url','netease','qq','qishui','audius'].includes(track.kind);
  function playQuality(){const v=String(native?.quality?.()||'auto');return ['auto','flac','high','medium','standard'].includes(v)?v:'auto';}
  const time = ms => { const n = Math.floor(Math.max(0, Number(ms) || 0) / 1000); return `${Math.floor(n / 60)}:${String(n % 60).padStart(2,'0')}`; };
  const parse = (raw, fallback) => { try { return JSON.parse(raw) ?? fallback; } catch { return fallback; } };
  const fromStorage = () => { try { return M.state(localStorage.getItem(KEY)); } catch { return M.state(''); } };
  let catalog = [], byId = new Map(), data = fromStorage(), playing = idle;
  let page = 'home', listId = '', query = '', sorting = 'order', searching = false, selecting = false, searchTab = 'songs';
  let selected = new Set(), libraryTab = 'created', playerTab = 'cover', discoverId = '', followDiscover = false;
  let onSubmit = null, panelAction = null, toastTimer, seeking = false, lastError = '';
  const mediaScan = {phase:'idle', percent:0, rows:[], total:0, chosen:new Set(), limit:80, message:''};
  let lyricRequest = '', lyricAutomatic = false;
  const lyricResults = new Map(), autoLookups = new Set();
  let lyricChoices = null;
  let searchScope='all', publicSeq=0;
  let searchOnline = {q:'',busy:false,tracks:[],entities:[],error:'',hint:'',failed:[],stale:false};
  const searchCache = new Map();
  let qishuiFull = false;
  let publicFeed={source:'',ready:false,busy:false,tracks:[],error:''}, dailyFeed={source:'',ready:false,busy:false,tracks:[],error:''};
  const publicRequests = new Map();
  let queueRows = [], queueKey = '';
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
  function writeState(next) { localStorage.setItem(KEY, JSON.stringify(next)); data = next; return true; }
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
    publicRequests.set(id,receive);
    try { native.publicCatalog(type,value,id); }
    catch { publicRequests.delete(id); receive({tracks:[],error:'公开曲库需要在 Android 安装包内使用。'}); }
  }
  function receivePublic(result) {
    const receive=publicRequests.get(result.request);
    if(!receive)return;
    publicRequests.delete(result.request);
    const tracks=Array.isArray(result.tracks)?result.tracks:[];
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
    const list = native ? parse(native.catalog(), []) : preview;
    catalog = Array.isArray(list) ? list.filter(t => t && typeof t.title === 'string' && /^[a-z0-9-]+$/.test(t.id)) : [];
    combineTracks();
  }
  function combineTracks() { byId = new Map([...queueRows,...catalog].map(t => [t.id,t])); }
  function play(tracks, id = tracks[0]?.id, open = false, radio = false) {
    const chosen=tracks.find(t=>t.id===id);
    const addon=enabledSource();
    if(chosen&&!playable(chosen,addon)){toast('该曲尚无播放音源。可在设置中启用支持汽水的 LX 音源。');return;}
    let ids=tracks.filter(t=>playable(t,addon)).map(t=>t.id);
    if (!ids.includes(id)) { toast('当前没有可播放歌曲。'); return; }
    if (ids.length > 400) ids=ids.slice(Math.max(0,ids.indexOf(id)-20),Math.max(0,ids.indexOf(id)-20)+400);
    const accepted=useNative(n=>n.play(JSON.stringify(ids),id,radio));
    if (open && accepted===true) go('player');
  }
  function playerCommand(op, value = 0) { useNative(n => n.control(op, value)); }
  function togglePlayback() { playing.id ? playerCommand('toggle') : play(catalog); }
  function offline(ids, save = true) {
    const eligible = ids.filter(id => canCache(byId.get(id)));
    if (eligible.length) useNative(n => n.offline(JSON.stringify(eligible), save, data.wifiOnly));
    else toast('内置试听已可离线播放。');
  }
  let playerFrame;
  function syncPlayerFrame(){
    if(!native)return true;
    const snapshot=native.player();if(playerFrame===snapshot)return false;
    playerFrame=snapshot;
    playing={...idle,...parse(snapshot,idle)};
    const signature=JSON.stringify(playing.queue||[]);
    if(signature!==queueKey){queueKey=signature;queueRows=parse(native.queueTracks?.(),queueRows);combineTracks();}
    return true;
  }
  function updatePlayer(force=false,synced=false){
    if(probeTrack&&playing.id===probeTrack.id){
      const settled=playing.status==='playing'||playing.status==='paused';
      const next=playing.error?('失败：'+playing.error):(settled?('成功 · '+(Date.now()-probeStart)+'ms'):'取链中…');
      if(probe.play!==next){probe.play=next;probe.busy=false;if(page==='sources')render();}
    }
    if(!synced&&!syncPlayerFrame()&&!force)return;
    const sleepLabel=root.querySelector('#sleep-state');
    if(sleepLabel&&sleepLabel.textContent!==sleepStatus())sleepLabel.textContent=sleepStatus();
    const radioButton=root.querySelector('[data-op="discover-play"]');
    if(radioButton&&playing.radio&&playing.id===radioButton.dataset.value){
      const label=active()?'暂停连播':'继续连播';
      radioButton.querySelector('span').textContent=label;
      radioButton.querySelector('use').setAttribute('href',`icons.svg#ic-tabler-player-${active()?'pause':'play'}-outline`);
    }
    const track = current(), playLabel = active() ? '暂停播放' : '开始播放';
    const qualityTag=root.querySelector('.quality-tag');
    if(qualityTag){const text=currentQuality();if(qualityTag.textContent!==text)qualityTag.textContent=text;}
    for (const button of document.querySelectorAll('[data-op="toggle"]')) {
      button.setAttribute('aria-label', playLabel);
      button.querySelector('use')?.setAttribute('href', `icons.svg#ic-tabler-player-${active() ? 'pause' : 'play'}-outline`);
    }
    if (track) {
      const art = chrome.querySelector('.mini-track img');
      if (art && art.getAttribute('src') !== cover(track)) art.src = cover(track);
      const title = chrome.querySelector('.mini-copy strong'), who = chrome.querySelector('.mini-meta');
      if (title && title.textContent !== track.title) title.textContent = track.title;
      const meta = playing.status === 'loading' ? stageText() : artist(track);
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
  function songRow(track, scope = 'all') {
    const checked = selected.has(track.id);
    const keyboard = selecting && scope === 'playlist' && usesListOrder() ? ' aria-keyshortcuts="Alt+ArrowUp Alt+ArrowDown"' : '';
    return `<li class="pl-song" data-song="${esc(track.id)}" data-selected="${selecting && checked}"><button class="pl-song-main" type="button" ${attrs(selecting ? 'mark' : 'song',`${scope}:${track.id}`)}${keyboard}>${thumb(track)}<span class="pl-song-text"><strong>${esc(track.title)}</strong><small>${esc(artist(track))}${track.offline && track.kind !== 'demo' ? ' · 已离线' : ''}${trialBadge(track)}</small></span></button>${selecting ? glyphButton('mark','check',`选择 ${track.title}`,`${scope}:${track.id}`,'pl-check',`aria-pressed="${checked}"`) : glyphButton('song-menu','dots',`${track.title}的操作`,track.id,'muted')}</li>`;
  }
  const songRows = (tracks,scope) => tracks.map(track => songRow(track,scope)).join('');
  const songList = (tracks,scope) => `<ul class="pl-song-list" aria-label="歌曲列表">${songRows(tracks,scope)}</ul>`;
  function album(to,art,title,note) { return `<a href="#${esc(to)}" class="album"><div class="album-cover">${img({cover:art})}</div><h3>${esc(title)}</h3><p>${esc(note)}</p></a>`; }
  function listRow(id,title,tracks,subtitle = '') {
    return `<a href="#playlist/${esc(id)}" class="playlist-row">${img(tracks[0])}<div class="grow"><h3>${esc(title)}</h3><p>${tracks.length} 首${subtitle ? ` · ${esc(subtitle)}` : ''}</p></div>${icon('chevron-right',true)}</a>`;
  }
  function mini() {
    const track = current();
    return `<div class="mini-player"><a href="#player" class="mini-track" aria-label="打开完整播放器">${img(track)}<span class="mini-copy"><strong>${esc(track?.title || '还没有歌曲')}</strong><span class="mini-meta">${esc(track ? artist(track) : '听屿')}</span></span></a>${glyphButton('toggle',active()?'player-pause':'player-play',active()?'暂停播放':'开始播放')}${glyphButton('queue','menu','播放队列')}<span class="mini-progress" aria-hidden="true"></span></div>`;
  }
  function nav() {
    const selectedPage = page === 'playlist' && !['featured','daily'].includes(listId) ? 'library' : ['search','playlist'].includes(page) ? 'home' : page;
    return `<nav class="tabbar" aria-label="主导航">${[['home','home','听音乐'],['discover','compass','发现'],['library','music','我的']].map(([id,glyph,label])=>`<a href="#${id}" class="tab-${id}" ${selectedPage === id ? 'aria-current="page"' : ''}>${icon(glyph)}<span>${label}</span></a>`).join('')}</nav>`;
  }
  const dailyTracks=()=>M.daily(catalog.filter(t=>!reference(t)),data.liked,data.recent,new Date().toDateString());
  function home() {
    const daily = dailyTracks(), recent = M.tracksById(catalog,data.recent).slice(0,4), latest = catalog.filter(t=>['file','url'].includes(t.kind)).reverse().slice(0,4);
    const headline=data.dailySource!=='local'||catalog.some(t=>t.kind!=='demo')?'今日为你':'把日子，<br>调成慢半拍。';
    return `<main class="main"><header class="masthead"><div><p class="eyebrow">听屿 · 让喜欢的声音留下来</p><h1>听音乐</h1></div><a href="#library" class="avatar" aria-label="打开我的音乐">屿</a></header>
      <a class="search-link" href="#search">${icon('search',true)}<span class="search-placeholder">搜索歌曲、歌手、歌单</span><span class="search-tip">找首歌</span></a>
      <a href="#playlist/daily" class="hero">${img({cover:daily[0]?.cover||['assets/ai-photo-scenery-01.jpg','assets/ai-photo-scenery-02.jpg','assets/ai-photo-scenery-03.jpg'][new Date().getDate()%3]})}<div class="hero-content"><span class="hero-tag">${data.dailySource!=='local'?esc(dailyFeed.note||(sourceNames[data.dailySource]+' · 公开精选')):headline==='今日为你'?'根据你的曲库与最近播放':'听屿精选 · 原创试听'}</span><h2>${headline}</h2><div class="hero-bottom"><span>${data.dailySource==='local'?daily.length+' 首 · 每日更新顺序':'查看公开精选'}</span><span class="hero-play">${icon('player-play')}</span></div></div></a>
      <nav class="shortcut-grid" aria-label="音乐快捷入口">${routeLink('playlist/daily','每日推荐','shortcut','headphones')}${routeLink('discover','在线发现','shortcut','compass')}${routeLink('sync','导入音乐','shortcut','plus')}</nav>
      ${recent.length?`<section>${headingRow('继续听',routeLink('playlist/recent','最近播放','text-link'))}${songList(recent,'recent')}</section>`:''}
      <section>${headingRow('合你心意的歌单',routeLink('library','更多','text-link'))}<div class="album-grid">${album('playlist/featured',getList('featured').tracks[0]?.cover||'assets/ai-photo-scenery-01.jpg','慢半拍','原创试听')}${album('playlist/likes',M.tracksById(catalog,data.liked)[0]?.cover||'assets/ai-photo-scenery-02.jpg','心动收藏',`${M.tracksById(catalog,data.liked).length} 首`)}${album('playlist/local',getList('local').tracks[0]?.cover||'assets/ai-photo-scenery-03.jpg','本地与下载','离线音乐')}</div></section>
      <section>${headingRow(latest.length?'最近导入':'今天，听点不一样',routeLink('discover','随心听','text-link'))}${songList(latest.length?latest:daily.slice(0,4),'all')}</section></main>`;
  }
  const discoverTracks=()=>data.discoverSource==='local'?dailyTracks():publicFeed.tracks;
  function loadDaily(){
    const source=data.dailySource;
    if(source==='local'||(dailyFeed.source===source&&(dailyFeed.busy||dailyFeed.ready)))return;
    const state={source,busy:true,ready:false,tracks:[],title:'',cover:'',error:''};dailyFeed=state;
    if(page==='playlist'&&listId==='daily')render();
    requestPublic('recommend-daily',source,result=>{
      if(dailyFeed!==state)return;
      dailyFeed={...state,...result,busy:false,ready:!result.error};
      if(page==='home'||(page==='playlist'&&listId==='daily'))render();
    });
  }
  function loadDiscover(){
    const source=data.discoverSource;
    if(source==='local'||(publicFeed.source===source&&publicFeed.busy))return;
    const state={source,busy:true,ready:false,tracks:[],title:'',error:''};publicFeed=state;
    if(page==='discover')render();
    requestPublic('recommend-discover',source,result=>{
      if(publicFeed!==state)return;
      publicFeed={...state,...result,busy:false,ready:!result.error};
      if(page==='discover')render();
    });
  }
  function discover(){
    const source=data.discoverSource, online=source!=='local', feed=discoverTracks(), track=feed.find(t=>t.id===discoverId)||feed[0];
    const liked=data.liked.includes(track?.id),position=track?feed.indexOf(track)+1:0;
    let card;
    if(online&&publicFeed.busy)card=empty('正在读取推荐',`正在加载 ${sourceNames[source]} 的公开精选。`);
    else if(!track)card=online?empty(publicFeed.error?'暂时不能加载':'没有公开曲目',publicFeed.error||'稍后再刷新看看。'):empty('音乐库还是空的','先导入一首喜欢的歌。',routeLink('sync','导入音频','primary-btn'));
    else card=`<div class="discovery-card">${img(track)}<div class="discovery-caption"><span class="small">${esc(kind(track))}${trialBadge(track)} · ${position} / ${feed.length}</span><h2>${esc(track.title)}</h2><p>${esc(artist(track))}</p></div></div><div class="discover-actions">${glyphButton('discover-step','chevron-left','上一首推荐',-1,'soft-btn',feed.length<2?'disabled':'')}<button type="button" class="primary-btn" ${attrs('discover-play',track.id)}>${icon('player-play',true)}<span>开始连播</span></button>${glyphButton('discover-step','chevron-right','下一首推荐',1,'soft-btn',feed.length<2?'disabled':'')}</div><div class="discover-actions">${action('discover-like',liked?'取消喜欢':'喜欢',track.id,'secondary-btn','heart')}${action(online?'public-add':'song-add','加入歌单',track.id,'secondary-btn','plus')}${track.kind==='qishui'?action('open-platform-track','打开原平台',track.id,'text-link'):''}</div>`;
    const picks=online&&Array.isArray(publicFeed.entities)?publicFeed.entities:[];
    const lists=picks.length?'<section class="utility-section"><h2>平台精选歌单</h2><div class="surface">'+picks.map((row,i)=>'<button type="button" class="group-row entity-row" '+attrs('discover-list',i)+'>'+thumb(row,'entity-thumb')+'<span class="grow">'+esc(row.title)+'</span>'+icon('chevron-right',true)+'</button>').join('')+'</div></section>':'';
    const qishuiSigned=String(native?.accountState?.()||'').includes('"qishui"')&&(parse(native?.accountState?.(),{}).qishui?.connected===true);
    const modes=native?`<section class="utility-section"><h2>汽水播放模式</h2><div class="surface"><button type="button" class="group-row" ${attrs('qishui-modes','')}><span class="grow">默认模式与其他场景</span>${icon('chevron-right',true)}</button>${qishuiSigned?`<button type="button" class="group-row" ${attrs('qishui-personalised','')}><span class="grow">按我的口味推荐</span>${icon('chevron-right',true)}</button><button type="button" class="group-row" ${attrs('signer-setup','')}><span class="grow">设置汽水签名器</span>${icon('chevron-right',true)}</button>`:''}</div><p class="utility-note">默认模式走汽水车载推荐流，整首、无限、不需要登录。账号口味流（luna 网关）要求客户端级签名：在「设置汽水签名器」里填一个签名服务地址，取流时会用它的签名头。</p></section>`:'';
    return `<main class="discovery-main"><header class="discovery-heading"><div><h1>随心听</h1><p>${esc(sourceNames[source])}${online?' · 公开精选':' · 根据已加入的曲目推荐'}</p></div><a href="#search" class="icon-btn soft-btn" aria-label="搜索音乐">${icon('search')}</a></header><div class="discover-toolbar">${routeLink('settings','设置推荐来源','text-link','settings')}${online?action('discover-refresh',publicFeed.busy?'刷新中…':'刷新榜单',undefined,'text-link','',publicFeed.busy?'disabled':''):''}</div>${card}${modes}${lists}</main>`;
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
        dialog.close();if(!data.playlists.length)editingPlaylists=false;render();toast('歌单已删除，歌曲仍在曲库。');
      }
    });
  }
  function libraryList() {
    if(libraryTab==='created')return data.playlists.map(row=>{const list=listRow(row.id,row.title,M.tracksById(catalog,row.tracks),'自建歌单');return editingPlaylists?`<div class="playlist-editor-row">${list}${glyphButton('playlist-edit-entry','dots',`编辑 ${row.title}`,row.id)}</div>`:list;}).join('') || empty('创建你的第一张歌单','把喜欢的歌，整理成自己的顺序。',action('new-list','新建歌单'));
    return data.saved ? listRow('featured','把日子，调成慢半拍。',getList('featured').tracks,'听屿精选') : empty('还没有收藏歌单','收藏一张歌单，它就会出现在这里。',routeLink('home','去听音乐','secondary-btn'));
  }
  function setLibraryTab(tab){
    if(tab===libraryTab||!['created','saved'].includes(tab))return;
    libraryTab=tab;editingPlaylists=false;render(`[data-op=library-tab][data-value=${tab}]`);
  }
  function library() {
    const downloads = getList('local').tracks.length;
    return `<main class="main"><header class="masthead"><h1>我的音乐</h1><a href="#settings" class="icon-btn soft-btn" aria-label="打开设置">${icon('settings')}</a></header>
      <a href="#accounts" class="profile" aria-label="打开平台账号"><span class="profile-avatar">屿</span><div class="grow"><h2>本地音乐库</h2><p>平台账号与歌单备份</p></div><span class="icon-btn">${icon('chevron-right')}</span></a>
      <div class="library-grid"><a href="#playlist/likes" class="library-tile">${icon('heart')}<h3>我喜欢的音乐</h3><p>${M.tracksById(catalog,data.liked).length} 首</p></a><a href="#playlist/local" class="library-tile">${icon('download')}<h3>本地与下载</h3><p>${downloads} 首</p></a></div>
      <div class="surface">${group('sync','导入和备份歌单','从 JSON 文件恢复歌单与喜欢','plus')}</div>
      <section>${headingRow('我的歌单',`<div class="library-edit-actions">${libraryTab==='created'&&data.playlists.length?action('playlist-edit-toggle',editingPlaylists?'完成':'编辑歌单',undefined,'text-link') : ''}${!editingPlaylists?glyphButton('new-list','plus','新建歌单'):''}</div>`)}<div class="chips" role="group" aria-label="歌单筛选">${action('library-tab','我创建的','created',`chip ${libraryTab==='created'?'selected':''}`,'',`aria-pressed="${libraryTab==='created'}"`)}${action('library-tab','我收藏的','saved',`chip ${libraryTab==='saved'?'selected':''}`,'',`aria-pressed="${libraryTab==='saved'}"`)}</div>
      <div id="library-lists" class="source-card" aria-live="polite">${libraryList()}</div></section>
      ${platformSection()}</main>`;
  }
  function getList(id) {
    if(browsePages.has(id))return browsePages.get(id);
    const fileTracks=catalog.filter(t=>t.kind==='file'||t.kind==='url');
    if (id==='featured') return {id,title:'把日子，调成慢半拍。',label:'精选歌单',source:'听屿编辑部',art:'assets/ai-photo-scenery-03.jpg',tracks:catalog.filter(t=>t.kind==='demo'),desc:'海风、落日，和刚刚好的旋律。'};
    if(id==='daily'){const online=data.dailySource!=='local';return {id,title:online&&dailyFeed.title?dailyFeed.title:'今日为你',label:'每日推荐',source:sourceNames[data.dailySource],art:online?(dailyFeed.tracks[0]?.cover||dailyFeed.cover||''):'assets/ai-photo-scenery-03.jpg',tracks:online?dailyFeed.tracks:dailyTracks(),busy:online&&dailyFeed.busy,error:online?dailyFeed.error:'',desc:online?(dailyFeed.note||'平台公开精选'):'根据已加入的歌曲、喜欢和最近播放在本机生成。'};}
    if (id==='likes') return {id,title:'我喜欢的音乐',label:'我的音乐',source:'本地音乐库',glyph:'heart',tracks:M.tracksById(catalog,data.liked),removable:true};
    if (id==='local') return {id,title:'本地与下载',label:'我的音乐',source:'设备音频、已导入曲目与离线副本',glyph:'download',tracks:fileTracks.filter(t=>!data.hiddenLocal.includes(t.id)),removable:true};
    if (id==='downloads') return {id,title:'离线副本',label:'本地与下载',source:'本应用保存的文件',glyph:'download',tracks:catalog.filter(t=>t.kind!=='demo' && t.offline),removable:true};
    if (id==='recent') return {id,title:'最近播放',label:'我的音乐',source:'本地播放记录',glyph:'headphones',tracks:M.tracksById(catalog,data.recent)};
    const owned = data.playlists.find(p=>p.id===id);
    return owned ? {...owned,label:'我的歌单',source:'本地歌单',tracks:M.tracksById(catalog,owned.tracks),removable:true} : {id,title:'歌单不可用',label:'歌单',source:'本地音乐库',tracks:[]};
  }
  const inListOrder = list => M.ordered(list.tracks, data.manual[list.id]);
  const playlistQueue = () => M.filter(inListOrder(getList(listId)), '', sorting);
  const visible = () => M.filter(playlistQueue(), query);
  const picked = () => visible().filter(t=>selected.has(t.id)).map(t=>t.id);
  function playlist() {
    const list = getList(listId);
    const pullSlot=list.request?`<div class="pull-slot${list.refreshing?' is-loading':''}" role="status" ${list.refreshing?'':'aria-hidden="true"'}><span class="pull-ring" aria-hidden="true"></span><span class="pull-label">${list.refreshing?'正在刷新…':''}</span></div>`:'';
    const searchbar = searching ? `<label class="searchbox playlist-find">${icon('search',true)}<input id="list-query" type="search" maxlength="100" placeholder="搜索歌名、歌手" aria-label="在歌单中搜索" value="${esc(query)}"></label>` : `<span class="playlist-top-title">${esc(list.label)}</span>`;
    const searchToggle = searching ? action('list-search','取消',undefined,'icon-btn','','aria-label="取消搜索" aria-expanded="true"') : glyphButton('list-search','search','搜索歌单内歌曲',undefined,'','aria-expanded="false"');
    const back=list.back||(['featured','daily'].includes(list.id)?'home':list.id==='downloads'?'playlist/local':'library');
    const local = list.id==='local';
    const extra=list.id==='featured'?action('save-list',data.saved?'已收藏':'收藏歌单',undefined,'secondary-btn','plus')
      :list.request?.kind==='qishui-feed'?action('qishui-more',list.busyMore?'正在取下一批…':'再听一批',undefined,'secondary-btn','plus',list.busyMore?'disabled':'')
      :list.browse&&list.tracks.length?action('save-browse','导入这个列表',undefined,'secondary-btn','plus'):'';
    const playAll = action('play-list','播放全部',undefined,local?'secondary-btn':'primary-btn','player-play',list.tracks.length?'':'disabled');
    const scan = local ? routeLink('scan','扫描本机音乐','primary-btn','search') : '';
    const localTools = local ? `<div class="chips source-card local-tools">${routeLink('playlist/downloads','查看离线副本','chip','download')}${routeLink('playlist/recent','最近播放','chip','headphones')}${action('pick','手动导入','audio','chip','plus')}${data.hiddenLocal.length?action('restore-local','恢复隐藏歌曲',undefined,'chip'):''}</div>` : '';
    return `<div class="playlist-page${selecting?' is-selecting':''}">${pullSlot}<header class="subheader"><a href="#${back}" ${attrs('back',back)} class="icon-btn" aria-label="返回">${icon('chevron-left')}</a>${searchbar}${searchToggle}</header><main>
      <section class="playlist-heading"><div class="playlist-summary">${list.glyph||(list.avatar&&!list.art&&!list.tracks[0]?.cover)?`<span class="playlist-art pl-art-icon ${list.avatar?'entity-avatar':''}">${icon(list.glyph||'user')}</span>`:img({cover:list.tracks[0]?.cover||list.art},`cover playlist-art${list.avatar?' entity-avatar':''}`,500)}<div class="grow"><p>${esc(list.source)}</p><h1>${esc(list.title)}</h1><p>${list.tracks.length} 首歌曲</p></div></div>
      ${list.desc ? `<p class="playlist-description">${esc(list.desc)}</p>` : ''}${hasTrial(list.tracks)&&!qishuiFull?`<p class="playlist-description">带「试听」标记的曲目来自汽水公开曲库，免登录只能听约 30–60 秒。启用支持汽水的 LX 音源后可整首播放。</p>`:''}<div class="playlist-actions${local?' playlist-local-actions':''}">${scan}${playAll}${extra}</div>${localTools}</section>
      <section class="tracklist" aria-label="歌单曲目"><div class="tracklist-head"><div><h2>歌曲</h2><p id="result-count" aria-live="polite"></p></div><div id="list-tools" class="playlist-tools"></div></div><p id="playlist-reorder-hint" class="playlist-reorder-hint" hidden></p><div id="list-results"></div></section></main></div>`;
  }
  function fillPlaylist() {
    endReorder();
    const list = getList(listId), shown = visible(), chosen = picked();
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
    const listNote=list.refreshError?`刷新失败，已保留原有曲目。${list.refreshError}`:list.browse&&list.skipped?`还有 ${list.skipped} 首未显示。${list.tracks.length>=1000?'单个歌单最多显示 1000 首。':'可下拉重试。'}`:'';
    const failed = empty('加载失败',list.error,list.request?`<div class="utility-actions">${action('browse-retry','重新读取',listId,'secondary-btn')}${routeLink(list.back||'library',list.back==='search'?'返回搜索':'返回我的音乐','secondary-btn')}</div>`:listId==='daily'?action('daily-refresh','重新读取'):routeLink('search','返回搜索','secondary-btn'));
    const browseEmpty = list.browse ? empty(list.avatar?'这个歌手暂时没有可显示的歌曲':'这个歌单里没有可显示的曲目',list.skipped?`平台返回了 ${list.skipped} 首，但都未能读取。可换个来源或稍后重试。`:'平台没有返回可显示的曲目。',list.request?action('browse-retry','重新读取',listId,'secondary-btn'):'') : '';
    document.querySelector('#list-results').innerHTML = (listNote?`<p class="search-note" role="status">${esc(listNote)}</p>`:'')+(list.busy&&!list.tracks.length
      ? '<p class="search-note" role="status">正在读取详情…</p>'
      : list.error ? failed
      : shown.length ? songList(shown,'playlist')
      : query.trim() ? empty('没有找到歌曲','换个歌名或歌手试试。',action('clear-query','清除搜索'))
      : browseEmpty || empty('歌单还是空的',listId==='likes'?'点亮歌曲旁的爱心，就会出现在这里。':listId==='downloads'?'从歌曲菜单选择「离线保存」。':'从本地导入音频，或将歌曲加到歌单。',listId==='local'?action('pick','导入音频','audio'):routeLink('search','去找歌曲','secondary-btn')));
    if (!selecting) return;
    const disabled = chosen.length ? '' : 'disabled';
    chrome.innerHTML = `<div class="playlist-batch" aria-label="批量操作">${action('add-to','加入歌单',undefined,'','plus',disabled)}${listId==='likes'?'':action('like-selected','加入喜欢',undefined,'','heart',disabled)}${list.removable?action('remove-selected',listId==='likes'?'取消喜欢':listId==='downloads'?'移除副本':'移出歌单',undefined,'is-destructive','trash',disabled):action('cache-selected','离线保存',undefined,'','download',disabled)}</div>`;
  }
  const sourceChips = (op, active, options) => options.map(([id,label])=>action(op,label,id,`chip ${active===id?'selected':''}`,'',`aria-pressed="${active===id}"`)).join('');
  const sourceNames={all:'全部来源',local:'本机',netease:'网易云',qq:'QQ 音乐',kuwo:'酷我',kugou:'酷狗',migu:'咪咕',qishui:'汽水音乐',audius:'Audius'};
  const sourceCodes={netease:'wy',qq:'tx',kuwo:'kw',kugou:'kg',migu:'mg',qishui:'qs'};
  const querySources=['all',...Object.keys(sourceCodes),'audius','local'];
  const recommendSources=['local','netease','qq','kuwo','kugou','qishui','audius'];
  const builtInSongSearch=['netease','qq','kuwo','kugou','migu'];
  const builtInEntitySearch={artists:['netease','qq','kuwo','kugou','migu'],lists:['netease','qq','kuwo','kugou','migu']};
  let searchSubmitted='', searchReturn=null, browseSeq=0;
  const browsePages=new Map();
  function choiceSheet(title,rows,current,choose,help=''){
    panel(title,`${help?`<p class="sheet-note">${esc(help)}</p>`:''}<div class="choice-group" role="radiogroup" aria-label="${esc(title)}">${rows.map(([key,label,note])=>`<button type="button" class="choice-row${key===current?' selected':''}" ${attrs('panel-action',key)} role="radio" aria-checked="${key===current}"><span class="grow"><strong>${esc(label)}</strong>${note?`<small>${esc(note)}</small>`:''}</span>${key===current?icon('check',true):''}</button>`).join('')}</div>`,null,key=>{if(rows.some(row=>row[0]===key))choose(key);});
  }
  function preferenceRow(label,value,id){return `<button class="control-row destination-row" type="button" ${attrs('recommend-source',id)} aria-haspopup="dialog"><span>${esc(label)}</span><span class="muted">${esc(sourceNames[value])}</span>${icon('chevron-right',true)}</button>`;}
  function accountConnected(platform){return Boolean(parse(native?.accountState?.(),{})?.[platform]?.connected);}
  function recommendNote(id){
    if(id==='local')return '根据本机曲库与播放记录';
    if(id==='netease')return accountConnected('netease')?'按你的网易云账号推荐':'未登录网易云 · 通用推荐（登录后更贴合你）';
    if(['qq','kuwo','kugou','qishui'].includes(id))return '平台公开精选，不是账号个性化推荐';
    return '本周热门（Audius 无账号体系）';
  }
  function pickRecommendation(which){
    const daily=which==='daily',field=daily?'dailySource':'discoverSource';
    choiceSheet(daily?'每日推荐来源':'在线发现来源',recommendSources.map(id=>[id,sourceNames[id],recommendNote(id)]),data[field],id=>{
      if(!store({...data,[field]:id}))return;
      if(daily)dailyFeed={source:'',tracks:[]};else{publicFeed={source:'',tracks:[]};discoverId='';}
      dialog.close();render();
    });
  }
  function searchSourceName(){return sourceNames[searchScope]||scripts().find(x=>x.id===searchScope)?.name||'全部来源';}
  const scriptSource=()=>scripts().find(p=>p.id===searchScope&&p.mode==='musicfree'&&p.active)||null;
  function pickSearchSource(){
    const ability=id=>id==='all'?'同时查本机和支持当前分类的公开曲库':id==='qishui'?'暂未接通全站搜索，查已加入的内容':builtInEntitySearch.lists.includes(id)?'公开单曲、歌手和歌单':builtInEntitySearch.artists.includes(id)?'公开单曲和歌手':'公开单曲';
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
    return `<ul class="pl-song-list" aria-label="匹配歌曲">${tracks.map(t=>`<li class="pl-song"><button type="button" class="pl-song-main" ${attrs(t.kind==='script'?'script-play':'public-play',t.id)}>${thumb(t)}<span class="pl-song-text"><strong>${esc(t.title)}</strong><small>${esc(artist(t))} · ${esc(sourceNames[t.kind]||kind(t)||'本机')}${trialBadge(t)}</small></span></button>${['netease','qishui'].includes(t.kind)?glyphButton('platform-lyric','music',`查看 ${t.title} 的歌词`,t.id):''}${t.kind==='script'?'<span class="small muted transient-tag">仅播放</span>':glyphButton('song-menu','dots',`更多：${t.title}`,t.id)}</li>`).join('')}</ul>`;
  }
  const norm=s=>String(s||'').normalize('NFKC').trim().toLowerCase();
  function localSearch(q,tab,scope){
    const imported=scope==='all'?catalog:scope==='local'?catalog.filter(t=>!reference(t)&&t.kind!=='audius'):catalog.filter(t=>t.kind===scope);
    const pool=scope==='qishui'?Array.from(new Map([...imported,...(data.discoverSource==='qishui'?publicFeed.tracks:[]),...(data.dailySource==='qishui'?dailyFeed.tracks:[])].map(t=>[t.id,t])).values()):imported;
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
    if(plugin&&searchTab!=='songs')return `${plugin.name} 只提供单曲搜索，不返回歌手或歌单。切回「单曲」，或把来源换成「全部来源」。`;
    if(searchScope==='qishui')return sourceNames[searchScope]+'暂未接通全站搜索，仅查已加入或已加载的曲目。';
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
    if(result.error)body+=`<div class="search-state is-error" role="status"><h3>${result.busy?'查询没有全部完成':'这一次没有查到'}</h3><p>${esc(result.error)}</p><div class="utility-actions">${action('search-retry','重试',undefined,'secondary-btn')}</div></div>`;
    if(count)body+=list+(hasTrial(rows)&&!result.hint?`<p class="small muted search-caption">带「试听」标记的是汽水公开曲目，免登录只能听约 30–60 秒。${routeLink('sources','启用 LX 音源','text-link')}后可整首播放。</p>`:'');
    else if(result.busy)body+='<p class="search-note" role="status">正在查询来源…</p>';
    else if(!result.hint&&!result.error)body+=empty('没有找到结果','换个歌名或歌手试试，也可以把来源换成「全部来源」。',`<div class="utility-actions">${action('search-retry','重新查询',undefined,'secondary-btn')}${action('search-source','换个来源',undefined,'secondary-btn')}</div>`);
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
    qishuiFull=scripts().some(p=>p.mode==='lx'&&p.active&&(p.providers||[]).some(x=>x.key==='qs'));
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
    if(searchTab==='songs'&&plugin){
      const pending={q:searchSubmitted,tracks:[],entities:[],busy:true,error:'',hint:'',failed:[],stale:false};
      searchOnline=pending;scriptSearch={request:++publicSeq,pending};if(page==='search')render();
      useNative(n=>n.searchScript(plugin.id,searchSubmitted,scriptSearch.request));return;
    }
    const local=localSearch(searchSubmitted,searchTab,searchScope);
    const pool=searchTab==='songs'?builtInSongSearch:builtInEntitySearch[searchTab]||[];
    const providers=pool.filter(id=>searchScope==='all'||searchScope===id);
    if(['all','audius'].includes(searchScope))providers.push('audius');
    const pending={...local,q:searchSubmitted,tab:searchTab,busy:false,error:'',hint:'',failed:[],stale:false,nextPages:{}};
    searchOnline=pending;
    fetchSearchPages(pending,providers.map(provider=>[provider,1]),key);
    if(page==='search')render();
  }
  function fetchSearchPages(pending,pages,key){
    if(!pages.length){cacheSearch(key,pending);return;}
    pending.busy=true;pending.error='';const errors=[],failed=[];let remaining=pages.length;
    for(const [provider,number] of pages){
      const kind=provider==='audius'?(pending.tab==='artists'?'artist-search':pending.tab==='lists'?'list-search':'search'):'platform-search';
      const request=kind==='platform-search'?JSON.stringify({source:sourceCodes[provider],type:pending.tab,query:pending.q,page:number}):pending.q;
      requestPublic(kind,request,result=>{
        if(searchOnline!==pending)return;
        if(result.error){errors.push(sourceNames[provider]+'：'+result.error);failed.push(provider);}
        else{
          const before=pending.tracks.length+pending.entities.length;
          const typed=new Map(pending.tracks.map(t=>[t.id,t]));for(const t of result.tracks||[])if(t?.id)typed.set(t.id,t);
          pending.tracks=[...typed.values()];
          for(const row of result.entities||[])if(row?.id&&!pending.entities.some(e=>e.id===row.id&&e.platform===row.platform))pending.entities.push(row);
          const more=Number(result.nextPage);
          pending.nextPages[provider]=(more>number&&more<=30&&(number===1||pending.tracks.length+pending.entities.length>before))?more:0;
        }
        if(--remaining===0){pending.busy=false;pending.error=errors.join('；');pending.failed=failed;cacheSearch(key,pending);}
        if(page==='search')fillSearch();
      });
    }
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
    const id=`browse-${++browseSeq}`, avatar=row.kind==='artist';
    const view={id,title:row.title,label:avatar?'歌手':'歌单详情',source:sourceNames[row.platform]||'已加入曲目',art:row.cover||'',avatar,browse:true,back,tracks:row.local||[],error:'',skipped:0};
    const kind=row.kind==='artist'?(row.platform==='netease'?'wy-artist-tracks':row.platform==='audius'?'artist-tracks':'platform-artist'):row.platform==='audius'?'playlist-id':'platform-detail';
    if(!row.local)view.request={kind,value:kind==='platform-detail'?JSON.stringify({platform:row.platform,id:row.id,browse:true}):kind==='platform-artist'?JSON.stringify({platform:row.platform,id:row.id,name:row.title}):row.id};
    browsePages.set(id,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${id}`);
    loadBrowse(id);
  }
  function loadBrowse(id,refresh=false){
    const view=browsePages.get(id);if(!view?.request)return;
    const visible=()=>page==='playlist'&&listId===id;
    if(refresh){
      view.refreshing=true;
      if(visible())showPull(root.querySelector('.pull-slot'),0,true);
    }
    if(view.busy)return;
    view.busy=true;view.error='';view.refreshError='';
    if(visible()&&!refresh&&!view.tracks.length)render();
    requestPublic(view.request.kind,view.request.value,result=>{
      if(browsePages.get(id)!==view)return;
      const refreshed=view.refreshing;
      view.busy=view.refreshing=false;
      if(result.error){
        if(!view.tracks.length)view.error=result.error;
        else if(refreshed)view.refreshError=result.error;
      }else{
        view.tracks=result.tracks;view.skipped=result.skipped||0;view.desc=result.note||view.desc;
        if(result.cover)view.art=result.cover;
        if(view.cacheKey){
          cloudCache.delete(view.cacheKey);
          cloudCache.set(view.cacheKey,{tracks:view.tracks,cover:view.art,skipped:view.skipped});
          saveCloudCache();
        }
      }
      if(refreshed)trace(`歌单刷新 ${result.error?'失败':`完成 ${view.tracks.length} 首`}`);
      if(visible())render();
    });
  }
  function translationControl(value){
    const on=Boolean(value&&data.showTranslation);
    // 网易云那种「译」字小按钮：和设计稿 player-info-actions 里的 icon-btn 同一套外观。
    return `<button type="button" class="icon-btn lyric-lang" ${attrs('toggle-translation')} role="switch" aria-label="歌词翻译" aria-checked="${on}" ${value?'':'disabled aria-describedby="translation-hint"'}><span class="lang-mark" aria-hidden="true">译</span></button>`;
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
  function player() {
    const track = current(), duration = playing.duration || track?.duration || 0;
    const lyric = track ? data.lyrics[track.id] || '' : '';
    const translation=track?data.translations[track.id]||'':'';
    const lines=M.lyricLines(lyric,translation);
    const lyricBody=lines.length?lines.map(line=>`<p class="lyric" data-time="${line.time}">${esc(line.text)}${data.showTranslation&&line.translation?`<small>${esc(line.translation)}</small>`:''}</p>`).join(''):lyric?`<p class="plain-lyrics">${esc(lyric)}${translation&&data.showTranslation?`\n\n${esc(translation)}`:''}</p>`:empty('暂无歌词','可匹配同名 LRC 或主动查找在线歌词。');
    const status=lyricRequest===track?.id?'正在查找这个版本的歌词…':lyricResults.get(track?.id)||'';
    const translationHint = '';
    const art=playerTab==='cover'?img(track,'player-cover'):`<div class="lyric-stage"><section class="player-lyrics" aria-label="歌曲歌词" ${lines.length?'data-timed tabindex="0"':''}>${lyricBody}</section><div id="lyric-cue" class="lyric-cue" hidden><time>0:00</time><span></span>${glyphButton('lyric-seek','player-play','跳到这句歌词')}</div>${status?`<p class="lyric-status" role="status">${esc(status)}</p>`:''}${translationHint}</div>`;
    return `${titleBar('正在播放','home',glyphButton('player-more','dots','播放设置'))}<main class="player-main"><div class="player-display-row"><nav class="player-tabs" role="tablist" aria-label="显示方式">${[['cover','歌曲'],['lyrics','歌词']].map(([id,label])=>action('player-tab',label,id,'','',`role="tab" aria-selected="${id===playerTab}"`)).join('')}</nav></div>${art}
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
  function settings() {
    return utility('设置','让每一次聆听，都更合心意。','library',`<section class="utility-section"><h2>连接与音源</h2><div class="surface">${group('accounts','平台账号与歌单备份','网易云音乐 · QQ 音乐 · 汽水音乐','user')}${group('sources','音源','导入链接或本地清单','music')}</div></section>
      <section class="utility-section"><h2>推荐来源</h2><div class="surface preferences-fields">${preferenceRow('每日推荐来源',data.dailySource,'daily')}${preferenceRow('在线发现来源',data.discoverSource,'discover')}</div></section>
      <section class="utility-section"><h2>播放与下载</h2><div class="surface preferences-fields"><button type="button" class="control-row destination-row" data-op="set-quality" aria-haspopup="dialog"><span>在线播放音质</span><span class="quality-value">${esc(qualityLabel())}${icon('chevron-right',true)}</span></button><div class="control-row"><span>离线音质</span><span class="muted">保存平台给出的原始流，不转码</span></div><label class="toggle-row">仅在 Wi-Fi 下下载<input id="wifi" type="checkbox" ${data.wifiOnly?'checked':''} aria-label="仅在 Wi-Fi 下下载"></label><label class="toggle-row">允许跨平台换源<input id="cross-source" type="checkbox" ${native?.crossSource?.()?'checked':''} aria-label="允许跨平台换源"></label><p class="utility-note">开启后先按「音源与插件」中的顺序找当前档位；这一档都不满足才降档。只匹配歌名、歌手和版本相符的曲目。</p><button type="button" class="control-row destination-row" data-op="download-menu" aria-haspopup="dialog"><span>下载保存目录</span><span class="muted">${esc(downloadFolder())}</span>${icon('chevron-right',true)}</button><button type="button" class="control-row destination-row" data-op="sleep" aria-haspopup="dialog"><span>睡眠定时</span><span id="sleep-state" class="muted">${esc(sleepStatus())}</span>${icon('chevron-right',true)}</button><button type="button" class="control-row destination-row" data-op="diagnostics" aria-haspopup="dialog"><span>诊断日志</span><span class="muted">音源问题的定位记录</span>${icon('chevron-right',true)}</button><button type="button" class="control-row destination-row" data-op="about" aria-haspopup="dialog"><span>关于</span><span class="muted">版本与音源协议</span>${icon('chevron-right',true)}</button><button type="button" class="control-row destination-row" data-op="open-storage"><span>清理缓存</span><span class="muted">${esc(fmtBytes((Number(parse(native?.cacheStats?.(),{}).audio)||0)+(Number(parse(native?.cacheStats?.(),{}).covers)||0)+(Number(parse(native?.cacheStats?.(),{}).offline)||0)))}</span>${icon('chevron-right',true)}</button></div></section><p class="utility-note">听屿 ${esc(native?.version?.()||'0.2.0')} · Android 内测版</p>`);
  }
  function storagePage() {
    const stats=parse(native?.cacheStats?.(),{});
    const audio=Number(stats.audio)||0, covers=Number(stats.covers)||0, offline=Number(stats.offline)||0;
    const limitMb=Number(stats.limitMb)||0, limitBytes=limitMb*1024*1024;
    const lyricsCount=Object.keys(data.lyrics||{}).length;
    const total=audio+covers+offline;
    const share=v=>total>0?Math.max(v>0?1:0,Math.round(v*100/total)):0;
    const usedByLimit=limitBytes?Math.min(100,Math.round(audio*100/limitBytes)):0;
    const limitText=limitMb>0?`${limitMb} MB`:'不限制';
    const dot=(cls,label,v,extra)=>`<span><i class="dot ${cls}"></i>${esc(label)} ${esc(fmtBytes(v))}${extra?` · ${extra}`:''}</span>`;
    const row=(key,label,detail)=>`<div class="control-row cache-row"><div class="grow"><h3>${esc(label)}</h3><p>${detail}</p></div><button type="button" class="secondary-btn" ${attrs('cache-clear',key)}>清理</button></div>`;
    return utility('清理缓存','总占用看全部，上限只管播放缓存。','settings',
      `<section class="utility-section"><h2>总占用</h2><div class="surface storage-card">
        <div class="storage-total"><strong>${esc(fmtBytes(total))}</strong><span>播放 + 封面 + 离线 合计</span></div>
        <div class="storage-bar" role="img" aria-label="全部缓存占用分布">${total>0?`${audio>0?`<span class="storage-seg audio" style="width:${share(audio)}%"></span>`:''}${covers>0?`<span class="storage-seg covers" style="width:${share(covers)}%"></span>`:''}${offline>0?`<span class="storage-seg offline" style="width:${share(offline)}%"></span>`:''}`:''}</div>
        <div class="storage-legend">${dot('audio','播放缓存',audio)}${dot('covers','封面缓存',covers)}${dot('offline','离线文件',offline)}${dot('lyrics','歌词',0,`${lyricsCount} 首，不计体积`)}</div>
        <p class="utility-note" style="margin:0">播放缓存指播过的曲目自动留存的音频副本，只有它受下面的上限约束；封面、离线文件与歌词不计入上限，但计入这里的总占用。</p>
      </div></section>
      <section class="utility-section"><h2>缓存明细</h2><div class="surface preferences-fields">
        ${row('audio','播放缓存',`${esc(fmtBytes(audio))} · ${Number(stats.audioCount)||0} 首 · 受上限约束${limitBytes?`（已用 ${usedByLimit}%）`:''}`)}
        <div class="cache-limit">
          <div class="cache-limit-head"><span>播放缓存上限</span><strong data-cache-limit-value>${esc(limitText)}</strong></div>
          <input class="cache-slider" type="range" min="0" max="4096" step="50" value="${limitMb}" data-cache-limit aria-label="播放缓存上限">
          <div class="cache-limit-foot"><span>0 表示不限制</span><label class="cache-limit-input"><input type="number" min="0" max="4096" step="50" value="${limitMb}" data-cache-limit-input aria-label="自定义上限 MB"> MB</label></div>
          <p class="utility-note" style="margin:0">只统计播放缓存的字节；超出时按最久未播放的先删，封面与离线文件不受影响。</p>
        </div>
        ${row('covers','封面缓存',`${esc(fmtBytes(covers))} · 不计入上限`)}
        ${row('offline','离线文件',`${esc(fmtBytes(offline))} · 手动保存，不计入上限`)}
        ${row('lyrics','歌词',`${lyricsCount} 首 · 不计入上限`)}
      </div><p class="utility-note">离线文件是你主动保存的，删掉后需要重新下载；播放缓存删掉只影响下次是否需要联网取流。</p></section>`);
  }
  const scripts=()=>parse(native?.scripts?.(),[]);
  let scriptView={request:0,q:'',busy:false,tracks:[],error:''}, scriptSearch=null;
  const enabledSource=()=>scripts().find(p=>p.mode==='lx'&&p.active);
  const usesScript=(track,source=enabledSource())=>reference(track)&&!!source?.providers?.some(p=>p.key===(sourceCodes[track.kind]));
  const playable=track=>!!track;
  let probe={busy:false,q:'向云端',load:'等待测试',search:'等待测试',play:'等待测试',note:'',results:[]};
  let probeSeq=0, probeStart=0, probeTrack=null, probeToken=0;
  const probeRow=(label,value)=>`<div class="probe-line"><span>${label}</span><b>${esc(value)}</b></div>`;
  function sourcePriorityPanel(order=sourcePriority(),focus=''){
    const items=order.map((key,i)=>`<div class="control-row"><span>${i+1}. ${esc(priorityNames[key])}</span><span>${glyphButton('panel-action','chevron-up',`${priorityNames[key]}上移`,`${key}:up`,'',i===0?'disabled':'')}${glyphButton('panel-action','chevron-down',`${priorityNames[key]}下移`,`${key}:down`,'',i===order.length-1?'disabled':'')}</span></div>`).join('');
    const canOrder=order.length>1;
    const hint=canOrder?'只显示当前启用音源声明支持的平台，并保留歌曲原平台。开启跨平台换源后，同一音质按此顺序尝试。':'当前没有可排序的其他平台。启用播放音源后，支持的平台会自动加入。';
    const actions=canOrder?action('panel-action','恢复默认','default','secondary-btn')+action('panel-action','保存','save','primary-btn'):action('close-panel','完成',undefined,'primary-btn');
    panel('音源优先顺序',`<div class="dialog-copy"><p class="utility-note">${hint}</p><div class="preferences-fields">${items}</div><div class="utility-actions">${actions}</div></div>`,null,value=>{
      if(value==='save'){
        const saved=useNative(n=>n.setSourcePriority(order.join(',')));
        if(saved===false){sourcePriorityPanel();toast('音源支持范围已变化，请重新排序。');return;}
        if(saved!==true)return;
        dialog.close();render();toast('已保存音源顺序，下次取流生效。');return;
      }
      if(value==='default'){sourcePriorityPanel(priorityDefaults.filter(key=>order.includes(key)),'default');return;}
      const [key,direction]=value.split(':'),from=order.indexOf(key),to=from+(direction==='up'?-1:1);
      if(from<0||to<0||to>=order.length)return;
      [order[from],order[to]]=[order[to],order[from]];
      sourcePriorityPanel(order,(to===0||to===order.length-1)?`${key}:${to===0?'down':'up'}`:value);
    });
    if(focus)content.querySelector(`[data-op="panel-action"][data-value="${focus}"]`)?.focus();
  }
  const sourceProviderRows=p=>p.mode==='musicfree'? [{key:'',name:p.platform||p.name}] : (Array.isArray(p.providers)?p.providers.filter(row=>row&&typeof row.key==='string').slice(0,16):[]);
  function sourcePlatforms(p){
    const rows=sourceProviderRows(p);
    if(!rows.length)return '<p class="utility-note">未声明可播放平台</p>';
    const labels=rows.map(row=>{const name=priorityNames[row.key]||row.name||row.key;const q=Array.isArray(row.qualitys)?[...new Set(row.qualitys.filter(x=>typeof x==='string'))].slice(0,8):[];return '<li><strong>'+esc(name)+'</strong>'+(row.key?' <span class="muted">'+esc(row.key)+'</span>':'')+(q.length?' <span class="muted">· '+esc(q.join(' / '))+'</span>':'')+'</li>';});
    return '<p class="utility-note">'+(p.mode==='musicfree'?'搜索平台':'支持平台')+'</p><ul class="source-platform-list" aria-label="'+(p.mode==='musicfree'?'搜索平台':'支持平台')+'">'+labels.join('')+'</ul>';
  }
  function sourceVersionNote(p){
    const text={available:'发现新版 '+(p.updateVersion||''),current:'当前已是最新',older:'更新地址版本较旧',checking:'正在检查更新…',unknown:'没有可比较的版本号',failed:'检查失败，可手动重试','no-url':'未设置更新链接',ready:'等待检查更新'}[p.updateState]||'未设置更新链接';
    return '<p class="utility-note" role="status">'+esc(text)+'</p>';
  }
  const sourceToggle=p=>['lx','musicfree'].includes(p.mode)?'<label class="toggle-row"><input type="checkbox" '+attrs('source-enable',p.id)+(p.active?' checked':'')+' aria-label="启用 '+esc(p.name)+'"></label>':'';
  const sourceUpdateActions=p=>(p.updateState==='available'?action('source-update','更新',p.id,'secondary-btn','download'):'')+action('source-update-url',p.updateHost?'更新链接':'设置更新链接',p.id,'text-link');
  function sources(){
    const plugins=scripts().sort((a,b)=>a.mode==='musicfree'&&b.mode==='musicfree'?(a.playOrder<0?999:a.playOrder)-(b.playOrder<0?999:b.playOrder):0),lx=plugins.find(p=>p.mode==='lx'&&p.active);
    const mf=plugins.filter(p=>p.mode==='musicfree'&&p.active);
    const badge=p=>p.mode==='lx'?'LX':p.mode==='musicfree'?'MF':'清单';
    const meta=p=>[p.origin||p.hosts?.[0]||'本地文件',p.version?'v '+p.version:'未声明版本'].join(' · ');
    const card=p=>`<article class="utility-card" data-plugin-card="${esc(p.id)}"><div class="card-top"><span class="format-badge">${badge(p)}</span><div class="grow"><h2>${routeLink('script/'+p.id,p.name,'text-link')}</h2><p>${esc(meta(p))}</p></div>${sourceToggle(p)}</div>${sourcePlatforms(p)}${sourceVersionNote(p)}<div class="utility-actions">${p.mode==='musicfree'&&p.active?`<span class="utility-note">MF 顺序 ${mf.findIndex(x=>x.id===p.id)+1}</span>${action('mf-up','上移',p.id,'secondary-btn','',mf[0]?.id===p.id?'disabled':'')}${action('mf-down','下移',p.id,'secondary-btn','',mf.at(-1)?.id===p.id?'disabled':'')}`:''}${sourceUpdateActions(p)}${action('script-remove','移除',p.id,'secondary-btn')}</div></article>`;
    const playbackSources=`<section class="utility-section"><h2>播放音源</h2><div class="surface preferences-fields"><label class="toggle-row">汽水官方播放优先<input id="qishui-official-first" type="checkbox" ${native?.qishuiOfficialFirst?.()!==false?'checked':''} aria-label="汽水官方播放优先"></label><p class="utility-note">需已配置签名器。关闭后优先使用已启用音源；任一路失败会尝试另一路，试听仍明确提示。</p><label class="toggle-row">允许跨平台换源<input id="cross-source" type="checkbox" ${native?.crossSource?.()?'checked':''} aria-label="允许跨平台换源"></label><button type="button" class="control-row destination-row" ${attrs('source-priority')} aria-haspopup="dialog"><span>音源优先顺序</span><span class="quality-value">${esc(priorityNames[sourcePriority()[0]])}${icon('chevron-right',true)}</span></button></div><p class="utility-note">同一音质按顺序尝试，全部无法播放才降档。</p></section>`;
    const body=`${playbackSources}${subscriptionCards()}<div class="demo-note">${icon('music')}<span>${lx?`${esc(lx.name)} 正在取播放链接：点歌或播列表即可，不需要填写曲目信息。`:'导入 LX 或 MusicFree 脚本后，点歌时自动取播放链接。'}</span></div><button type="button" class="primary-btn wide-btn" ${attrs('source-import')}>${icon('plus',true)}导入插件</button>${plugins.length?`<section class="utility-section plugin-populated">${headingRow('已导入 · LX / MusicFree',action('source-check-updates','检查更新',undefined,'text-link','',plugins.some(p=>p.updateState==='checking')?'disabled':''))}<div>${plugins.map(card).join('')}</div></section>`:`<section class="plugin-empty empty-message"><h2>先带来一个音源</h2><p>导入你信任的 LX 或 MusicFree 插件。<br>脚本只拿到曲目 ID、歌名和歌手。</p><button type="button" class="secondary-btn" ${attrs('source-import')}>选择插件文件</button></section>`}<section class="utility-section"><h2>音源检查</h2><div class="utility-card"><h3>搜索与取链测试</h3><p class="utility-note">当前：${esc(lx?lx.name:(plugins[0]?.name||'未导入'))}</p><label class="form-field">搜索关键词<input type="search" id="probe-keyword" value="${esc(probe.q)}" maxlength="80" aria-label="测试歌曲关键词"></label><button type="button" class="secondary-btn wide-btn" ${attrs('source-probe')}>${probe.busy?'测试中…':'开始测试'}</button><div id="probe-results" class="probe-results" aria-live="polite">${probeRow('插件加载',probe.load)}${probeRow('歌曲搜索',probe.search)}${probeRow('播放取链',probe.play)}${(probe.results||[]).length?'<div class="chips probe-picks" role="group" aria-label="选择要测试的曲目">'+(probe.results||[]).map((track,index)=>action('probe-pick',track.title,index,'chip '+(probe.picked===index?'selected':''),'','aria-pressed="'+(probe.picked===index)+'"')).join('')+'</div>':''}${probe.picked!==undefined?`<div class="utility-actions">${action('probe-play',probe.loading?'准备中…':'试听选中','','secondary-btn')}${action('probe-stop','停止试听','','secondary-btn')}</div>`:''}</div><p class="feedback" role="status">${esc(probe.note||'不会向音乐平台发送请求。')}</p></div></section>`;
    return utility('音源与插件','喜欢的音乐，用顺手的方式听。','settings',body);
  }
  function scriptPage(){
    const plugin=scripts().find(p=>p.id===listId);
    if(!plugin)return utility('音源','音源不存在或已移除。','sources',routeLink('sources','返回音源','secondary-btn'));
    const managed=`<div class="surface"><button type="button" class="control-row destination-row" ${attrs('source-domains',plugin.id)}><span>允许域名</span><span class="muted">${plugin.hosts?.length||0} 个</span>${icon('chevron-right',true)}</button></div>${action('script-remove','移除该音源',plugin.id,'text-link')}`;
    if(plugin.mode==='lx'){
      return utility(plugin.name,'LX 播放音源','sources',`<section class="utility-card"><div class="card-top"><h2 class="grow">${plugin.active?'已启用':'未启用'}</h2>${sourceToggle(plugin)}</div>${sourcePlatforms(plugin)}${sourceVersionNote(plugin)}<div class="utility-actions">${sourceUpdateActions(plugin)}${routeLink('search','去搜索歌曲','secondary-btn','search')}</div><p class="small muted">LX 在播放时取链接，不提供歌曲搜索目录。</p></section><section class="utility-section"><h2>网络权限</h2>${managed}</section>`);
    }
    const state=scriptView;
    const body=state.busy?'正在搜索音源…':state.error?`<div class="search-state is-error" role="status"><h3>这个音源没有返回结果</h3><p>${esc(state.error)}</p><div class="utility-actions">${action('script-retry','重试',undefined,'secondary-btn')}</div></div>`:state.tracks.length?publicRows(state.tracks):state.q?empty('没有找到歌曲','换个关键词，或在搜索页把来源换成「全部来源」。'):`<p class="utility-note">输入关键词只在本页搜索这个 MusicFree 音源。也可以在搜索页把来源设为「${esc(plugin.name)}」，结果直接点播。</p>`;
    return utility(plugin.name,'MusicFree 单曲搜索，也可在搜索页选为来源。','sources',`<form id="script-search-form" class="search-head"><label class="searchbox"><input name="q" type="search" maxlength="100" aria-label="音源搜索关键词" placeholder="歌曲、歌手" value="${esc(state.q)}" required enterkeyhint="search"></label><button type="submit" class="search-submit" ${state.busy?'disabled':''}>搜索</button></form><div role="status">${body}</div><section class="utility-card">${sourcePlatforms(plugin)}${sourceVersionNote(plugin)}<div class="utility-actions">${sourceUpdateActions(plugin)}</div></section><section class="utility-section"><h2>网络权限</h2>${managed}</section>`);
  }
  function sourceEnable(id){
    if(!id){useNative(n=>n.activateSource(''));return;}
    const p=scripts().find(item=>item.id===id);if(!p)return;
    if(p.mode==='musicfree'){
      if(p.active){useNative(n=>n.enableMusicFree(id,false));return;}
      panel('启用 MusicFree 插件',`<div class="dialog-copy"><p>允许「${esc(p.name)}」接收搜索词，或歌单歌曲的歌名、歌手及长度来匹配取流。不共享平台登录信息，也不影响其他 MF 和当前 LX。跨平台插件需开启跨平台换源。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认启用',id,'primary-btn')}</div></div>`,null,key=>{dialog.close();useNative(n=>n.enableMusicFree(key,true));});return;
    }
    // 已经启用的再点一次就是停用：以前这里只有「启用确认」一条路，开关永远关不掉。
    if(p.mode==='lx'&&p.active){useNative(n=>n.activateSource(''));toast('已停用音源，切回原平台播放。');return;}
    panel('启用播放音源',`<div class="dialog-copy"><p>兼容歌曲播放时会把曲目 ID、歌名和歌手交给「${esc(p.name)}」。脚本只可访问你允许的域名，拿不到平台登录信息。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认启用',id,'primary-btn')}</div></div>`,null,key=>{dialog.close();useNative(n=>n.activateSource(key));});
  }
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
    if(info.id!==requestedSourceUpdate||!['sources','script'].includes(page)||dialog.open)return;requestedSourceUpdate='';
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
    panel('导入音源',`<div class="quality-options">${action('script-import','在线链接',undefined,'quality-option','download')}${action('source-local-file','本地脚本 / 清单',undefined,'quality-option','music')}</div>`);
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
    if(!dialog.open||!content.querySelector('[data-script-import]'))return;
    const mode={musicfree:'MusicFree',lx:'洛雪／LX',json:'静态清单'}[info.mode];
    panel('确认导入音源',`<div class="dialog-copy" data-script-preview><p>${esc(mode)} · ${esc(info.origin)}</p><p class="note-block">允许域名：${esc((info.hosts||[]).join('、'))}。${info.mode==='json'?'仅解析清单，不执行脚本。':'确认后在隔离环境校验脚本，搜索词或曲目信息仅交给该脚本。请只导入信任的来源。'}</p><p class="small muted">SHA-256：${esc(String(info.sha256).slice(0,16))}…</p><p role="status" class="utility-note"></p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认导入',undefined,'primary-btn')}</div></div>`,null,()=>{
      const view=content.querySelector('[data-script-preview]');view.querySelector('[role="status"]').textContent='正在隔离校验…';
      view.querySelector('[data-op="panel-action"]').disabled=true;useNative(n=>n.installScript(info.token));
    });
  }
  const providerNames={netease:'网易云音乐',qq:'QQ 音乐',kuwo:'酷我音乐',kugou:'酷狗音乐',qishui:'汽水音乐',audius:'Audius'};
  const accountPlatforms=['netease','qq','qishui'];
  const accountSteps={
    netease:[
      '扫码：点「扫码或网页登录」，用另一台已登录网易云 App 的设备「扫一扫」本机弹出的二维码，并在那台设备上确认。',
      '网页登录：同一个弹窗里可以切到网页登录，在本机内嵌网页用 163 账号登录（登录表单在 iframe 里，需允许第三方 Cookie）。',
      '粘贴会话：已在浏览器登录网易云时，复制登录后的会话，贴到「粘贴已有会话」，本机直接向平台核验。'
    ],
    qq:['使用手机扫码授权；请在另一台设备的 QQ 音乐 App 中扫码并确认。','手机版会话和旧网页会话分开保存。平台核验本人资料后才显示已连接。'],
    qishui:['点「扫码登录」，用另一台设备上的汽水音乐扫码本机弹出的二维码，并在那台设备上确认。','拿到的是汽水账号会话，与车载客户端不是同一个入口，界面按会话来源如实标注。']
  };
  function accounts(){
    const state=parse(native?.accountState?.(),{});
    const rows=accountPlatforms.map(id=>{
      const row=state[id]||{},stored=Boolean(row.stored),verified=Boolean(row.connected);
      const qq=id==='qq', car=id==='qishui', mobile=qq&&row.audience==='mobile';
      const legacy=(qq&&!mobile)||car, oldName=qq?'旧网页会话':'已保存会话';
      const caption=legacy?(stored?oldName+(verified?' · '+(row.nickname||'已核验'):' · 待核验'):car?'尚未登录汽水账号':'未保存手机客户端会话')
        :verified?`${mobile?'手机扫码已核验':'已验证'} · ${row.nickname||'平台已返回本人资料'}`:stored?'已保存会话 · 待验证':'未保存会话';
      const read=verified?action('account-playlists',legacy?'读取旧会话歌单':'读取我的歌单',id,'primary-btn','music'):'';
      const start=qq&&(!mobile||!verified)?action('account-website','手机扫码授权',id,'primary-btn','user')
        :car&&!verified?action('account-login','扫码登录',id,'primary-btn','user')
        :id==='netease'&&!verified?action('account-website','扫码或网页登录',id,'primary-btn','user'):'';
      const primary=start+read;
      const badgeState=mobile&&verified?'手机端已连接':qq&&legacy&&stored?'旧网页会话':verified?'已连接':stored?'待验证':'未连接';
      const paste=id==='netease'&&!verified?action('account-login','粘贴已有会话',id,'secondary-btn','user'):'';
      const webLogin=car&&!verified?action('account-website','网页登录',id,'secondary-btn','user'):'';
      const refresh=stored&&!verified?action('account-refresh','重新验证',id,'secondary-btn'):'';
      const disconnect=stored?action('account-disconnect','断开关联',id,'text-link'):'';
      const mine=car&&verified?action('account-tracks','我喜欢的','qishui:liked','secondary-btn')+action('account-tracks','最近播放','qishui:recent','secondary-btn'):'';
      const feed=car?action('qishui-modes','默认模式','','secondary-btn'):'';
      const synced=(data.platformLists?.[id]||[]).length;
      const badge={netease:'云',qq:'QQ',qishui:'汽'}[id];
      return `<article class="utility-card"><div class="card-top"><span class="format-badge${id==='qishui'?' neutral':''}">${badge}</span><div class="grow"><h2>${esc(providerNames[id])}</h2><p>${esc(caption)}</p></div><span class="status-pill${verified?' good':''}">${esc(badgeState)}</span></div><div class="connection-summary"><span>最近同步：${synced?`已同步 ${synced} 个歌单`:'尚未同步'}</span></div><div class="utility-actions">${primary}${webLogin}${feed}${mine}${paste}${refresh}${disconnect}</div>${verified?'':`<ol class="account-steps">${accountSteps[id].map(step=>`<li>${esc(step)}</li>`).join('')}</ol>`}</article>`;
    }).join('');
    return utility('平台账号','「已保存会话」和「已验证」是两件事：后者要平台返回本人资料。','library',`${rows}<div class="surface">${group('sync','导入歌单','公开歌单、歌手页都不需要登录','plus')}</div>`);
  }
  let accountListRequest=0, manualAccountRequest=0, platformSync=new Map(), platformTried=new Set(), accountSnapshot='';
  function accountPlaylists(platform){
    const request=manualAccountRequest=++accountListRequest;
    panel(`${providerNames[platform]} · 我的歌单`,'<div class="dialog-copy" data-account-lists><p role="status">正在读取已授权的歌单…</p></div>');
    useNative(n=>n.accountPlaylists(platform,request));
  }
  // 登录后自动同步一次，平台歌单直接出现在「我的」，不需要先点按钮再选。
  function syncPlatformLists(platform,force=false){
    if(!native?.accountPlaylists)return;
    if(!force&&((data.platformLists?.[platform]||[]).length||platformTried.has(platform)))return;
    platformTried.add(platform);
    const request=++accountListRequest;
    platformSync.set(request,platform);
    useNative(n=>n.accountPlaylists(platform,request));
  }
  function platformRows(){
    const out=[];
    for(const platform of accountPlatforms)for(const row of data.platformLists?.[platform]||[])out.push({...row,platform});
    return out;
  }
  let platformFilter='all', platformSyncedAt=0;
  function platformSection(){
    const rows=platformRows();
    if(!rows.length)return `<section>${headingRow('平台歌单')}<p class="utility-note">还没有平台歌单：在「平台账号」连接后会自动同步到这里。</p></section>`;
    const shown=platformFilter==='all'?rows:rows.filter(row=>row.platform===platformFilter);
    const chip=(id,label)=>action('platform-filter',label,id,`chip ${platformFilter===id?'selected':''}`,'',`aria-pressed="${platformFilter===id}"`);
    return `<section>${headingRow('平台歌单')}<div class="chips" role="group" aria-label="平台筛选">${chip('all','全部')}${chip('netease','网易云')}${chip('qq','QQ 音乐')}${chip('qishui','汽水')}</div><div class="cloud-rows">${shown.length?shown.map(row=>`<button type="button" class="playlist-row" ${attrs('platform-open',`${row.platform}:${row.id}`)}>${thumb({cover:row.cover},'',200)}<div class="grow"><h3>${esc(row.title)}</h3><p>${esc(providerNames[row.platform])}${row.count?` · ${row.count} 首`:''}</p></div>${icon('chevron-right',true)}</button>`).join(''):empty('这个平台还没有歌单','在账号页确认已连接，或点刷新重新读取。')}</div></section>`;
  }
  const CLOUD_CACHE_KEY='tingyu:cloudcache:v1';
  const cloudCache=new Map(Object.entries(parse(localStorage.getItem(CLOUD_CACHE_KEY),{})));
  const saveCloudCache=()=>{try{const entries=[...cloudCache.entries()].slice(-40);localStorage.setItem(CLOUD_CACHE_KEY,JSON.stringify(Object.fromEntries(entries)));}catch(error){}};
  function openQishuiModes(){
    let scenes=[];
    try{scenes=JSON.parse(native?.qishuiScenes?.()||'[]');}catch{scenes=[];}
    const rows=[{id:'',title:'默认模式',group:'汽水默认推荐'}].concat(scenes.map(row=>({id:String(row.id),title:row.title,group:row.group||''})));
    panel('汽水 · 播放模式',`<div class="dialog-copy">${rows.map(row=>`<button type="button" class="playlist-row" ${attrs('qishui-mode',`${row.id}|${row.title}`)}><div class="grow"><h3>${esc(row.title)}</h3><p>${esc(row.group||'汽水场景')}</p></div>${icon('chevron-right',true)}</button>`).join('')}</div>`);
  }
  function loadMoreQishui(target){
    const view=target||browsePages.get(listId);
    if(!view||view.request?.kind!=='qishui-feed'||view.busyMore)return;
    let scene='',source='car';
    try{const parsed=JSON.parse(view.request.value);scene=parsed.scene||'';source=parsed.source||'car';}catch{scene='';}
    view.busyMore=true;render();
    requestPublic('qishui-feed',JSON.stringify({scene,source}),result=>{
      view.busyMore=false;
      const fresh=(result?.tracks||[]).filter(track=>!view.tracks.some(old=>old.id===track.id));
      if(fresh.length){view.tracks=view.tracks.concat(fresh);try{native?.appendQueue?.(JSON.stringify(fresh.map(track=>track.id)));}catch{}}
      render();
      toast(result?.error||(fresh.length?'又加了 '+fresh.length+' 首':'这一批没有新歌，稍后再试'));
    });
  }
  function maybeExtendFeed(){
    if(!playing.id)return;
    // Look the feed up by the track that is actually playing: the user may have opened the player
    // page or a manual pick from the list, and the current route no longer points at the feed.
    let view=null;
    for(const candidate of browsePages.values()){
      if(candidate.request?.kind==='qishui-feed'&&candidate.tracks.some(track=>track.id===playing.id)){view=candidate;break;}
    }
    if(!view||view.busyMore)return;
    const at=view.tracks.findIndex(track=>track.id===playing.id);
    if(at<0||at<view.tracks.length-2)return;
    loadMoreQishui(view);
  }
  function openQishuiFeed(scene,name,source){
    const mode=source==='personal'?'personal':source==='pc'?'pc':'car', key=`qishui-feed-${mode}-${scene||'default'}`;
    const view={id:key,cacheKey:`qishui:${scene||'default'}`,title:name||'汽水 · 默认模式',label:'汽水推荐',source:providerNames.qishui,art:'',browse:true,back:'library',tracks:[],skipped:0,error:'',
      request:{kind:'qishui-feed',value:JSON.stringify({scene:scene||'',source:mode})}};
    browsePages.set(key,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${key}`);
    loadBrowse(key);
  }
  function openAccountTracks(platform,kind,title){
    const key=`account-${kind}-${platform}`, cached=cloudCache.get(`${platform}:${kind}`);
    const tracks=Array.isArray(cached?.tracks)?cached.tracks:[];
    const view={id:key,cacheKey:`${platform}:${kind}`,title:title||'账号内容',label:'已登录内容',source:providerNames[platform],art:cached?.cover||'',browse:true,back:'library',tracks,skipped:0,error:'',
      request:{kind:'platform-account-tracks',value:JSON.stringify({platform,kind})}};
    if(tracks.length)useNative(n=>n.stageCachedPlaylist(JSON.stringify(tracks)));
    browsePages.set(key,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${key}`);
    loadBrowse(key);
  }
  function openPlatformList(platform,id,title){
    if(!platform||!id)return;
    const key=`cloud-${++browseSeq}`, cacheKey=`${platform}:${id}`, cached=cloudCache.get(cacheKey);
    const tracks=Array.isArray(cached?.tracks)?cached.tracks:[];
    const view={id:key,cacheKey,title:title||'平台歌单',label:'平台歌单',source:providerNames[platform],art:cached?.cover||'',browse:true,back:'library',tracks,skipped:cached?.skipped||0,error:'',
      request:{kind:'platform-detail',value:JSON.stringify({platform,id,mine:true,browse:true})}};
    // 冷启动先恢复本地可播放的条目，平台返回后再替换完整列表与候选曲目。
    if(tracks.length)useNative(n=>n.stageCachedPlaylist(JSON.stringify(tracks)));
    browsePages.set(key,view);while(browsePages.size>20)browsePages.delete(browsePages.keys().next().value);
    go(`playlist/${key}`);
    loadBrowse(key);
  }
  function showAccountPlaylists(result){
    const rows=result.rows||[];
    if(platformSync.has(result.request)){
      const platform=platformSync.get(result.request);platformSync.delete(result.request);
      if(!result.error){
        const next={...data,platformLists:{...(data.platformLists||{}),[platform]:rows.map(row=>({id:row.id,title:row.title,count:row.count||0,cover:row.cover||''}))}};
        if(store(next)&&page==='library')render();
      }
      return;
    }
    if(!dialog.open||!content.querySelector('[data-account-lists]')||result.request!==manualAccountRequest)return;
    if(result.error){content.querySelector('[role="status"]').textContent=result.error;return;}
    if(rows.length)store({...data,platformLists:{...(data.platformLists||{}),[result.platform]:rows.map(row=>({id:row.id,title:row.title,count:row.count||0,cover:row.cover||''}))}});
    panel(`${providerNames[result.platform]} · 我的歌单`,rows.length?`<div class="quality-options">${rows.map((row,i)=>`<button type="button" class="quality-option lyric-pick" ${attrs('panel-action',i)}><span>${esc(row.title)}<small>${row.count?`${row.count} 首`:'查看并导入'}</small></span>${icon('chevron-right',true)}</button>`).join('')}</div>`:empty('没有可读取的个人歌单','也可以从公开分享链接导入。'),null,i=>{const row=rows[Number(i)];if(row)readPlatformPlaylist(result.platform,row.id,row.title,true);});
  }
  function readPlatformPlaylist(platform,id,title,mine){
    panel('预览歌单','<div class="dialog-copy" data-playlist-loading><p role="status">正在读取曲目…</p></div>');
    const mark=content.querySelector('[data-playlist-loading]');
    requestPublic(platform==='audius'?'playlist-id':'platform-detail',platform==='audius'?id:JSON.stringify({platform,id,mine}),result=>{
      if(!dialog.open||!mark.isConnected)return;
      if(result.error||!result.tracks.length){mark.textContent=result.error||'没有可导入的曲目。';return;}
      confirmSongImport(title||result.title,result.tracks,result.skipped,()=>rememberNetwork('keepPublic',result.tracks.map(t=>t.id)));
    });
  }
  function sync() {
    return utility('导入与备份','先预览歌单，再决定是否加入听屿。','library',`<section class="utility-section"><h2>导入本机音乐</h2><div class="surface">${group('scan','扫描本机音乐','查找系统已识别的音乐，勾选后加入','search')}<button type="button" class="group-row" ${attrs('pick','audio')}><span class="row-icon">${icon('plus')}</span><div class="grow"><h3>选择音频文件</h3><p>也可从系统文件选择器一次选多首</p></div>${icon('chevron-right',true)}</button></div></section><section class="utility-section"><h2>导入歌单</h2><div class="utility-card"><p class="note-block">支持网易云、QQ 音乐、汽水、Audius 公开歌单，或导入听屿备份与 M3U 文件。不会覆盖已有歌单。</p><div class="utility-actions">${action('pick','选择歌单文件','collection','primary-btn','plus')}${action('playlist-link','从公开链接导入')}</div></div></section><section class="utility-section"><h2>备份到文件</h2><div class="utility-card"><p class="note-block">导出喜欢与自建歌单的歌名、歌手及顺序。不包含音频、私有音源地址或文件权限。</p><div class="utility-actions">${action('export','导出听屿备份',undefined,'secondary-btn','download')}</div></div></section>`);
  }

  function render(focus = '') {
    endReorder();resetLyricGesture();syncPlayerFrame();refreshSourceFlags();
    const dark = page==='player' || page==='discover';
    document.body.className = `${native?'native-app ':''}${dark?'night ':''}${page==='playlist'&&selecting?'is-selecting':''}`.trim();
    native?.theme(dark);
    const views = {home,discover,library,playlist,search:searchPage,player,settings,sources,accounts,sync,scan:scanPage,script:scriptPage,storage:storagePage};
    root.innerHTML = `${native?'':'<div class="web-status" aria-hidden="true"><span>9:41</span><span>▴ 5G</span></div>'}${views[page]()}`;
    chrome.innerHTML = ['home','discover','library','search','playlist'].includes(page) && !selecting ? mini()+nav() : '';
    if (page==='playlist') fillPlaylist();
    if (page==='search') fillSearch();
    if (page==='scan') updateScanSelection();
    updatePlayer(true,true);
    if (focus) document.querySelector(focus)?.focus({preventScroll:true});
  }
  function locationRoute() {
    const [next,arg] = (location.hash.slice(1) || new URLSearchParams(location.search).get('view') || 'home').split('/');
    const returning=page==='playlist'&&browsePages.has(listId)&&next==='search';
    if(next!=='library')editingPlaylists=false;
    page = pages.has(next)?next:'home'; listId = arg || 'featured';requestedSourceUpdate='';
    query=''; sorting='order'; searching=false; selecting=false; selected.clear(); searchTab='songs'; playerTab='cover'; seeking=false;
    if(page==='search'){
      if(returning&&searchReturn){query=searchSubmitted=searchReturn.q;searchScope=searchReturn.scope;searchTab=searchReturn.tab;searchOnline=searchReturn.result;searchReturn=null;}
      else {searchSubmitted='';searchScope=arg==='online'?'audius':querySources.includes(arg)?arg:'all';}
    }
    if (page==='script') scriptView={request:scriptView.request+1,q:'',busy:false,tracks:[],error:''};
    if(dialog.open) dialog.close(); window.scrollTo(0,0);
    render(page==='search'?'#global-query':'');
    if(page==='sources'||page==='script')native?.checkScriptUpdates?.(false);
    if(page==='discover'&&data.discoverSource!=='local'&&(publicFeed.source!==data.discoverSource||!publicFeed.ready))loadDiscover();
    if(page==='playlist'&&listId==='daily')loadDaily();
    if(page==='home'&&data.dailySource!=='local')loadDaily();
    if(page==='library'){
      const state=parse(native?.accountState?.(),{});
      const stale=Date.now()-platformSyncedAt>300000;
      if(stale){platformSyncedAt=Date.now();platformTried=new Set();}
      for(const platform of accountPlatforms)if(state?.[platform]?.connected)syncPlatformLists(platform,stale);
    }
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
    if(page==='storage') { go('settings',true); return true; }
    if(page==='playlist' && searching) { toggleFind(); return true; }
    if(selecting) { selecting=false; selected.clear(); render('[data-op="select"]'); return true; }
    if(history.state?.depth>0) { history.back(); return true; }
    if(page!=='home') { go(fallback,true); return true; }
    return false;
  }
  window.tingyuBack = () => back(page==='playlist' && listId!=='featured'?'library':'home');
  // 队列拖动：按住三道杠上下移动，松手才提交给原生。
  document.addEventListener('pointerdown', e => {
    const grip=e.target.closest?.('[data-op="queue-grip"]');
    if(!grip)return;
    const row=grip.closest('.q-row'); if(!row)return;
    e.preventDefault();
    queueDrag={from:Number(grip.dataset.value||0),to:Number(grip.dataset.value||0),rows:[...document.querySelectorAll('.q-list .q-row')]};
    row.classList.add('is-dragging');
  });
  document.addEventListener('pointermove', e => {
    if(!queueDrag)return;
    const rows=queueDrag.rows;
    const hit=rows.findIndex(r=>{const b=r.getBoundingClientRect();return e.clientY>=b.top&&e.clientY<=b.bottom;});
    if(hit>=0&&hit!==queueDrag.to){queueDrag.to=hit;rows.forEach((r,i)=>r.classList.toggle('is-over',i===hit&&i!==queueDrag.from));}
  });
  document.addEventListener('pointerup', () => {
    if(!queueDrag)return;
    const {from,to}=queueDrag;queueDrag=null;
    document.querySelectorAll('.q-row').forEach(r=>r.classList.remove('is-dragging','is-over'));
    if(to!==from){useNative(n=>n.queueEdit('move',from,to));refreshQueueSheet();}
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
    slot.querySelector('.pull-ring').style.transform=distance>4&&!loading?`rotate(${Math.round(distance*3)}deg)`:'';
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

  function panel(title, html, submit = null, press = null) {
    document.querySelector('#panel-title').textContent=title;
    content.innerHTML=html; onSubmit=submit; panelAction=press;
    if(!dialog.open) dialog.showModal();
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
    press.row.classList.remove('song-drag-source');
    press.drop?.removeAttribute('data-drop');
    press.lift.remove();
    suppressMarkClick = true;
    if (commit && press.list === listId && press.drop?.isConnected) movePlaylistSong(press.row.dataset.song, press.drop.dataset.song);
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
      press.center = rect.left + rect.width / 2; press.grab = y - rect.top;
      row.classList.add('song-drag-source'); document.body.append(lift);
    }, 380);
  }
  function paintReorder(press) {
    press.frame = 0;
    if (reorderPress !== press || !canReorder() || !press.row.isConnected) { endReorder(); return; }
    const bottom = chrome.querySelector('.playlist-batch')?.getBoundingClientRect().top ?? innerHeight;
    const y = Math.max(1, Math.min(bottom - 1, press.y));
    press.lift.style.transform = `translateY(${y - press.grab}px)`;
    const hit = document.elementFromPoint(press.center,y)?.closest('#list-results .pl-song');
    const drop = hit !== press.row && hit?.parentElement === press.row.parentElement ? hit : null;
    if (drop !== press.drop) {
      press.drop?.removeAttribute('data-drop'); press.drop = drop;
      if (drop) drop.dataset.drop = press.row.compareDocumentPosition(drop) & Node.DOCUMENT_POSITION_FOLLOWING ? 'after' : 'before';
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
  function newList(initial = []) {
    panel('新建歌单',`<form class="dialog-fields">${formField('title','歌单名称','required maxlength="32" placeholder="例如：周末不设闹钟"')}${formSubmit('创建歌单')}</form>`,fields=>{
      const title=String(fields.get('title')||'').trim();
      if(!title) return toast('请输入歌单名称。');
      if(data.playlists.length>=150) return toast('最多保存 150 个歌单。');
      const id=crypto.randomUUID().replaceAll('-','');
      if(store({...data,playlists:[...data.playlists,{id,title,tracks:initial}]})) { dialog.close(); render(); toast('已创建歌单。'); }
    });
  }
  function choosePlaylist(ids) {
    if(!ids.length) return toast('还没有选择歌曲。');
    const options=data.playlists.filter(p=>p.id!==listId).map(p=>action('panel-action',p.title,p.id,'quality-option batch-target','music',ids.every(id=>p.tracks.includes(id))?'disabled':'')).join('');
    panel('加入歌单',`<p class="sheet-note">已选 ${ids.length} 首，已有歌曲不会重复添加。</p><div class="quality-options">${options}${action('panel-action','新建歌单','new','quality-option','plus')}</div>`,null,target=>{
      if(target==='new') { newList(ids); return; }
      const playlist=data.playlists.find(p=>p.id===target);
      if(!playlist)return;
      const tracks=M.add(playlist.tracks,ids), count=tracks.length-playlist.tracks.length;
      if(store({...data,playlists:data.playlists.map(p=>p.id===target?{...p,tracks}:p)})) {dialog.close();render();toast(`已添加 ${count} 首。`);}
    });
  }
  function confirmRemove(ids) {
    const list=getList(listId);
    if(!list.removable||!ids.length) return;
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
  function songMenu(id) {
    const track=findTrack(id);if(!track)return;
    panel(track.title,`<div class="quality-options">${action('like',data.liked.includes(id)?'取消喜欢':'加入喜欢',id,'quality-option','heart')}${action('song-add','加入歌单',id,'quality-option','plus')}${reference(track)?(!['netease','qishui'].includes(track.kind)?'':action('platform-lyric','查看平台歌词',id,'quality-option','music'))+action('open-platform-track','打开原平台',id,'quality-option','chevron-right'):''}${!canCache(track)?'':action(track.offline?'song-uncache':'song-cache',track.offline?'移除离线副本':'离线保存',id,'quality-option','download')}${action('track-info',kind(track)+' · '+(track.duration?time(track.duration):'时长待加载')+(trialOnly(track)?' · 免登录仅能试听':'')+(usesScript(track)?' · 已交给音源':''),id,'quality-option','music','disabled')}</div>`);
  }
  function refreshQueueSheet() {
    setTimeout(() => { render(); if (page === 'player' || true) queue(); }, 160);
  }
  function queue() {
    const tracks = names();
    const listName = (() => {
      if (page !== 'playlist') return '当前列表';
      const local = getList(listId);
      if (local && local.name) return local.name;
      const browse = browsePages.get(listId);
      if (browse && browse.title) return browse.title;
      return playing.radio ? '私人漫游' : '当前列表';
    })();
    if (!tracks.length) { panel('', empty('播放队列为空', '从歌单或音乐库选择一首歌开始。')); return; }
    const head = `<div class="q-head"><span class="q-count">当前播放<b>${tracks.length}</b></span><span class="q-tools">
      <button type="button" class="icon-btn${queueBatch ? ' is-on' : ''}" ${attrs('queue-batch')} aria-label="${queueBatch ? '退出批量选择' : '批量选择'}">${icon('check')}</button>
      <button type="button" class="icon-btn" ${attrs('queue-clear')} aria-label="清空播放队列">${icon('trash')}</button>
      </span></div><p class="q-from">来自：${esc(listName)}</p>`;
    const rows = tracks.map((track, i) => {
      const picked = queuePicked.has(track.id);
      const tick = queueBatch ? `<button type="button" class="q-tick${picked ? ' is-on' : ''}" ${attrs('queue-mark', track.id)} aria-pressed="${picked}" aria-label="${picked ? '取消选择' : '选择'}${esc(track.title)}">${picked ? icon('check', true) : ''}</button>` : '';
      const tail = queueBatch ? '' : `<button type="button" class="q-x" ${attrs('queue-remove', i)} aria-label="移出队列"${track.id === playing.id ? ' disabled' : ''}><svg class="icon icon-sm" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg></button><span class="q-grip" ${attrs('queue-grip', i)} aria-label="拖动排序"><svg class="icon" aria-hidden="true"><path d="M4 7h16M4 12h16M4 17h16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg></span>`;
      return `<li class="pl-song q-row" data-qi="${i}">${tick}<button type="button" class="pl-song-main" ${attrs('queue-song', track.id)}>${thumb(track)}<span class="pl-song-text"><strong>${esc(track.title)}</strong><small>${esc(artist(track))}${track.id === playing.id ? ' · 正在播放' : ''}${trialBadge(track)}</small></span></button>${tail}</li>`;
    }).join('');
    const bar = queueBatch ? `<div class="playlist-batch q-batch">${action('queue-like', '喜欢', undefined, '', 'heart', queuePicked.size ? '' : 'disabled')}${action('queue-add', '加入歌单', undefined, '', 'plus', queuePicked.size ? '' : 'disabled')}${action('queue-dl', '下载', undefined, '', 'download', queuePicked.size ? '' : 'disabled')}</div>` : '';
    const tip = queueBatch ? `<p class="q-tip">已选 ${queuePicked.size} 首</p>` : '<p class="q-tip">长按右侧三条杠拖动排序</p>';
    panel('', `${head}<div class="dialog-copy"><ul class="pl-song-list q-list">${rows}</ul></div>${bar}${tip}`);
  }
  function confirmSongImport(title,rows,skipped,resolve,note=''){
    let target='';
    const show=()=>{
      const existing=data.playlists.find(row=>row.id===target);
      panel('确认导入歌单',`<div class="dialog-copy"><h3>${esc(title)}</h3><p>读取到 ${rows.length} 首${skipped?`，跳过 ${skipped} 首不可用或超限曲目`:''}。现有歌曲不会被覆盖。</p>${note?`<p class="utility-note">${esc(note)}</p>`:''}<button type="button" class="control-row destination-row import-target" ${attrs('panel-action','pick-target')} aria-haspopup="dialog"><span>导入到</span><span class="muted">${esc(existing?.title||'新建歌单')}</span>${icon('chevron-right',true)}</button><ol class="import-preview">${rows.slice(0,6).map(t=>`<li>${esc(t.title)} · ${esc(artist(t))}</li>`).join('')}</ol>${rows.length>6?'<p class="small muted">仅预览前 6 首</p>':''}<div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认导入','confirm','primary-btn')}</div></div>`,null,key=>{
        if(key==='pick-target'){
          const choices=[['','新建歌单',`使用「${title}」`],...data.playlists.map(row=>[row.id,row.title,`${row.tracks.length} 首 · 不重复添加`])];
          choiceSheet('导入到哪个歌单',choices,target,id=>{target=id;show();});return;
        }
        if(key!=='confirm')return;
        if(target&&!data.playlists.some(row=>row.id===target))throw Error('所选歌单已不存在，请重新选择。');
        if(!target&&data.playlists.length>=150)throw Error('歌单已达上限，可追加到已有歌单。');
        const ids=M.add([],resolve());if(!ids.length)throw Error('没有可加入的曲目。');
        const id=target||crypto.randomUUID().replaceAll('-','');
        let added=ids.length;
        const playlists=target?data.playlists.map(row=>{if(row.id!==id)return row;const tracks=M.add(row.tracks,ids);added=tracks.length-row.tracks.length;return {...row,tracks};}):[...data.playlists,{id,title,tracks:ids}];
        if(store({...data,playlists})){libraryTab='created';editingPlaylists=false;dialog.close();go(`playlist/${id}`);toast(`导入完成 · 新增 ${added} 首`);}
      });
    };
    show();
  }
  function restoreBackup(text){
    const restored=M.importLists(text,catalog);
    panel('选择要导入的歌单',`<form class="dialog-fields"><p class="utility-note">只导入勾选的内容，原歌单不变。${restored.missed?`有 ${restored.missed} 条曲目未能在本机匹配。`:''}</p><div class="choice-group">${restored.playlists.map((row,i)=>`<label class="choice-row"><span class="grow"><strong>${esc(row.title)}</strong><small>${row.tracks.length} 首</small></span><input type="checkbox" name="playlist" value="${i}" checked></label>`).join('')}${restored.liked.length?`<label class="choice-row"><span>合并喜欢的歌曲 · ${restored.liked.length} 首</span><input type="checkbox" name="liked" checked></label>`:''}</div>${formSubmit('导入选中')}</form>`,fields=>{
      const playlists=fields.getAll('playlist').map(x=>restored.playlists[Number(x)]).filter(Boolean);
      const liked=fields.has('liked')?M.add(data.liked,restored.liked):data.liked;
      if(!playlists.length&&!fields.has('liked'))throw Error('请先勾选要导入的内容。');
      if(data.playlists.length+playlists.length>150)throw Error('歌单将超过 150 个上限，请少选几个。');
      if(store({...data,playlists:[...data.playlists,...playlists.map(row=>({...row,id:crypto.randomUUID().replaceAll('-','')}))],liked})){
        libraryTab='created';editingPlaylists=false;dialog.close();go('library');toast('已导入所选内容。');
      }
    });
  }
  function importPlaylistFile(text) {
    if (/^\s*\{/.test(text)) { restoreBackup(text); return; }
    const draft = M.importM3u(text,catalog);
    confirmSongImport(draft.title,draft.entries,draft.skipped,()=>{
      const urls = draft.entries.filter(t=>t.url);
      const saved = rememberNetwork('saveSources',urls);
      let index = 0;
      return draft.entries.map(t=>t.id||saved[index++]);
    });
  }
  function playlistLinkForm(){
    panel('从平台导入歌单',`<form class="dialog-fields"><label>平台<select name="platform"><option value="auto">自动识别</option><option value="netease">网易云音乐</option><option value="qq">QQ 音乐</option><option value="kuwo">酷我音乐</option><option value="kugou">酷狗音乐</option><option value="qishui">汽水音乐</option><option value="audius">Audius</option></select></label><label>歌单链接或 ID<textarea name="url" required maxlength="850" rows="3" placeholder="粘贴歌单链接、含链接的分享文本，或歌单 ID"></textarea></label><p class="utility-note" role="status">公开歌单不用登录。先核对曲数，再确认加入。</p>${formSubmit('读取歌单')}</form>`,fields=>{
      const status=content.querySelector('[role="status"]'), submit=content.querySelector('[type="submit"]');
      submit.disabled=true;status.textContent='正在读取歌单…';
      requestPublic('platform-playlist',JSON.stringify({text:String(fields.get('url')).trim(),platform:String(fields.get('platform'))}),result=>{
        if(!dialog.open||!status.isConnected)return;
        submit.disabled=false;
        if(result.error||!result.tracks.length){status.textContent=result.error||'歌单没有可导入的曲目。';return;}
        confirmSongImport(result.title,result.tracks,result.skipped,()=>rememberNetwork('keepPublic',result.tracks.map(t=>t.id)),result.note);
      });
    });
  }
  function sleepStatus() {
    if(playing.sleep>0)return `剩 ${Math.ceil(playing.sleep/60000)} 分钟`;
    if(playing.sleepPending>0)return `下次播放 · ${playing.sleepPending} 分钟`;
    return '未设置';
  }
  function sleepPanel() {
    panel('睡眠定时',`<p class="sheet-note">${sleepStatus()}。${playing.status==='playing'?'现在开始计时，到点暂停。':'开始播放后再计时，到点暂停。'}</p><div class="quality-options">${[15,30,45,60,90,0].map(n=>action('panel-action',n?`${n} 分钟`:'关闭定时',n,'quality-option')).join('')}</div>`,null,value=>{
      playerCommand('sleep',Number(value));dialog.close();
      toast(Number(value)?(playing.status==='playing'?`将在 ${value} 分钟后暂停。`:`下次播放后计时 ${value} 分钟。`):'睡眠定时已关闭。');
    });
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
    const addon=enabledSource(),hasChoices=lyricChoices?.id===track?.id&&lyricChoices?.rows?.length;
    panel('播放设置',`<p class="sheet-note">${esc(kind(track)||'暂无来源')}${usesScript(track,addon)?` · 指定音源：${esc(addon.name)}`:''}</p><div class="quality-options">${action(hasChoices?'lyric-choices':'lyric-options',hasChoices?'选择歌词版本':'匹配歌词',undefined,'quality-option','search',!track||lyricRequest?'disabled':'')}${action('lyrics','导入本地 LRC',undefined,'quality-option','music',track?'':'disabled')}${action('sleep','睡眠定时',undefined,'quality-option','headphones')}${canCache(track)?action('song-cache','保存离线副本',track?.id,'quality-option','download'):''}${routeLink('sources','播放音源管理','quality-option','settings')}</div>`);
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
    else if(op==='source-local-file'){dialog.close();useNative(n=>n.pick('sources',''));return;
      const input=document.createElement('input');
      input.type='file';input.accept='.js,.json,text/javascript,application/json,application/octet-stream';
      input.addEventListener('change',()=>{
        const file=input.files&&input.files[0];
        if(!file)return;
        const reader=new FileReader();
        reader.onload=()=>{
          const text=String(reader.result||'');
          if(!text.trim()){toast('这个文件是空的。');return;}
          if(/^[\s\uFEFF]*[[{]/.test(text)){previewSourceFeed(text,file.name);return;}
          panel('导入脚本',`<div class="dialog-copy"><p>${esc(file.name)} · ${Math.max(1,Math.round(text.length/1024))}KB</p><p class="note-block">确认后在隔离环境校验脚本；搜索词和曲目信息只交给这个脚本，不会上传。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认导入',undefined,'primary-btn')}</div></div>`,null,()=>{
            dialog.close();useNative(n=>n.installScriptText(text,file.name));
          });
        };
        reader.onerror=()=>toast('读取文件失败。');
        reader.readAsText(file);
      });
      input.click();
    }
    else if(op==='script-import')scriptImportForm();
    else if(op==='subscription-update'){subscriptionProgress();useNative(n=>n.updateSubscription(val));}
    else if(op==='subscription-remove')panel('取消订阅？','<p>只移除订阅地址，已导入的插件和启用状态不会删除。</p><div class="utility-actions">'+action('close-panel','返回')+action('panel-action','取消订阅',val,'primary-btn')+'</div>',null,id=>{dialog.close();useNative(n=>n.removeSubscription(id));});
    else if(op==='script-play'){toast('正在获取播放地址…');useNative(n=>n.playScript(val));}
    else if(op==='script-retry'){
      const form=root.querySelector('#script-search-form');
      const q=String(form?new FormData(form).get('q'):scriptView.q||'').trim();
      if(scriptView.busy||!q)return;
      scriptView={request:scriptView.request+1,q,busy:true,tracks:[],error:''};render();
      useNative(n=>n.searchScript(listId,q,scriptView.request));
    }
    else if(op==='script-remove')panel('移除该音源？',`<div class="dialog-copy"><p>只移除这个 JS 脚本，不动其他音乐和歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','移除音源',val,'primary-btn destructive')}</div></div>`,null,id=>{dialog.close();useNative(n=>n.removeScript(id));});
    else if(op==='playlist-link')playlistLinkForm();
    else if(op==='queue')queue();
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
    else if(op==='player-tab'){playerTab=val;render();}
    else if(op==='like')toggleLiked(val);
    else if(op==='play-list'){
      const addon=enabledSource(),rows=playlistQueue().filter(t=>playable(t,addon));
      if(!rows.length&&playlistQueue().length)toast('当前列表没有可确认的可播源。');else play(rows,undefined,true);
    }
    else if(op==='song'){
      const [scope,id]=val.split(':');
      // 平台歌单的曲目不在本地歌单里，先按 id 找到它真正所属的列表，避免拿错队列播成别的歌。
      const browse=browsePages.get(listId)?.tracks||[];
      const pools=[browse,playlistQueue(),scope==='search'?M.filter(catalog,query):[],scope==='sources'?catalog.filter(t=>t.kind==='url'):[],getList('recent').tracks,catalog];
      const songs=pools.find(list=>Array.isArray(list)&&list.some(t=>t.id===id))||catalog;
      play(songs,id,true);
    }
    else if(op==='open-storage'){go('storage');}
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
        row('offline','离线文件',fmtBytes(stats.offline)),
        row('lyrics','歌词',`${Object.keys(data.lyrics||{}).length} 首`),
        '</div>'
      ].join(''));
    }
    else if(op==='cache-clear'){
      if(val==='lyrics'){const pruned=pruneLyrics();toast(pruned?`已清理 ${pruned} 首歌词`:'没有可清理的歌词');}
      else{useNative(n=>n.clearCache(val));toast('已清理');}
      if(dialog&&dialog.open)dialog.close();
      render();
    }
    else if(op==='queue-batch'){queueBatch=!queueBatch;queuePicked.clear();queue();}
    else if(op==='queue-mark'){queuePicked.has(val)?queuePicked.delete(val):queuePicked.add(val);queue();}
    else if(op==='queue-clear'){useNative(n=>n.queueEdit('clear',0,0));refreshQueueSheet();}
    else if(op==='queue-like'){[...queuePicked].forEach(id=>{if(!data.liked.includes(id))toggleLiked(id);});toast('已加入喜欢');queuePicked.clear();queue();}
    else if(op==='queue-add'){choosePlaylist([...queuePicked]);}
    else if(op==='queue-dl'){offline([...queuePicked],true);toast('已加入下载');queuePicked.clear();queue();}
    else if(op==='queue-up'){useNative(n=>n.queueEdit('move',Number(val),Number(val)-1));refreshQueueSheet();}
    else if(op==='queue-down'){useNative(n=>n.queueEdit('move',Number(val),Number(val)+1));refreshQueueSheet();}
    else if(op==='queue-remove'){useNative(n=>n.queueEdit('remove',Number(val),-1));refreshQueueSheet();}
    else if(op==='queue-song'){dialog.close();play(names(),val);}
    else if(op==='song-menu')songMenu(val);
    else if(op==='song-add')try{choosePlaylist(catalog.some(t=>t.id===val)?[val]:rememberNetwork('keepPublic',[val]));}catch(error){toast(error.message);}
    else if(op==='song-cache'){dialog.close();offline([val]);}
    else if(op==='song-uncache')panel('移除离线副本？',`<div class="dialog-copy"><p>不会删除你的原始文件或歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','移除',val,'primary-btn destructive')}</div></div>`,null,id=>{dialog.close();offline([id],false);});
    else if(op==='add-current'){
      const t=current();
      if(t?.kind==='script')toast('JS 曲目仅在当前会话播放，暂不支持保存到歌单。');
      else if(t?.kind==='audius'&&!catalog.some(row=>row.id===t.id))try{choosePlaylist(rememberNetwork('keepPublic',[t.id]));}catch(error){toast(error.message);}
      else choosePlaylist(t?[t.id]:[]);
    }
    else if(op==='library-tab')setLibraryTab(val);
    else if(op==='source-priority')sourcePriorityPanel();
    else if(op==='set-quality'){
      choiceSheet('播放音质',[['auto','自动','从最高可用档位开始'],['flac','无损','从 FLAC 开始'],['high','高 320k','从 320k 开始'],['medium','中 192k','从 192k 开始'],['standard','标准 128k','从 128k 开始']],playQuality(),id=>{
        useNative(n=>n.setQuality(id));
        dialog.close();render();
        toast(`首选音质：${qualityLabel()}`);
      },'每首歌从首选档开始；这一档的所有可用音源都不满足才降档。');
    }
    else if(op==='platform-filter'){platformFilter=val;render();}
    else if(op==='platform-open'){const [platform,id]=String(val).split(':');openPlatformList(platform,id,(platformRows().find(r=>r.platform===platform&&r.id===id)||{}).title);}
    else if(op==='platform-sync'){platformTried=new Set();for(const p of accountPlatforms)if(accountConnected(p))syncPlatformLists(p,true);toast('正在刷新平台歌单…');}
    else if(op==='search-more')searchMore();
    else if(op==='discover-list'){const row=publicFeed.entities?.[Number(val)];if(row)openBrowseRow(row,'discover');}
    else if(op==='search-tab'){
      if(searchTab===val)return;
      searchTab=val;runSearch();
      root.querySelector(`[data-op="search-tab"][data-value="${val}"]`)?.focus({preventScroll:true});
    }
    else if(op==='search-retry')runSearch();
    else if(op==='browse-retry')loadBrowse(val,true);
    else if(op==='search-source')pickSearchSource();
    else if(op==='recommend-source')pickRecommendation(val);
    else if(op==='source-probe'){
      const input=document.querySelector('#probe-keyword');
      const q=(input?.value||'').trim();
      const list=scripts(),mf=list.find(p=>p.mode==='musicfree'),lx=list.find(p=>p.mode==='lx'&&p.active);
      probeSeq++;probeTrack=null;probeStart=Date.now();
      probe={busy:true,q,results:[],load:list.length?`已加载 ${list.length} 个`:'未导入',search:'…',play:'等待搜索',note:''};
      render();
      if(!q){probe.busy=false;probe.search='需要关键词';probe.play='跳过';render();return;}
      // 先搜平台：音源要放的就是平台的歌；只搜脚本测不到真问题。
      probe.search='搜索中…';probe.busy=true;render();
      requestPublic('wy-songs',q,result=>{
        if(result.error){
          probe.search='平台搜索失败：'+result.error;probe.play='无法选择曲目';probe.busy=false;
          if(page==='sources')render();return;
        }
        probe.results=(result.tracks||[]).slice(0,8).filter(t=>t&&t.id);
        probe.search=probe.results.length?(probe.results.length+' 首 · 平台'):'平台没有返回结果';
        probe.play=probe.results.length?'选择一首，再用音源试听':'没有可测的曲目';
        probe.busy=false;
        if(page==='sources')render();
      });
      return;
      if(!mf){
        probe.busy=false;
        probe.search=lx?('LX 不提供搜索 · 已启用 '+lx.name):'没有可搜索的脚本';
        probe.play=lx?'点歌时自动取链':'未启用音源';
        probe.note='LX 只负责播放取链，不做目录搜索；要测搜索请导入 MusicFree 脚本。';
        render();return;
      }
      if(false){
        probe.busy=false;probe.search='没有可搜索的脚本';
        probe.play=lx?`LX 在点歌时取链 · 已启用 ${lx.name}`:'未启用音源';
        probe.note='MusicFree 脚本提供搜索；LX 只提供播放链接。';
        render();return;
      }
      probe.search='搜索中…';
      useNative(n=>n.searchScript(mf.id,q,probeSeq));
      render();
    }
    else if(op==='probe-play'){
      const track=(probe.results||[])[probe.picked];
      if(!track)return;
      probe.loading=true;probe.play='正在用音源播放：'+track.title;render();
      // 直接让原生按这首歌播放：平台没版权时会自动走已启用的音源。
      useNative(n=>n.play(JSON.stringify([track.id]),track.id,false));
      setTimeout(()=>{probe.loading=false;if(page==='sources')render();},1500);
    }
    else if(op==='probe-stop'){
      useNative(n=>n.control('pause'));
      toast('已停止试听。');
    }
    else if(op==='probe-pick'){
      const track=(probe.results||[])[Number(val)];
      if(!track)return;
      probe.picked=Number(val);probe.play='取链中…';probeStart=Date.now();render();
      const token=++probeToken;
      useNative(n=>n.probeScript(track.id));
      setTimeout(()=>{
        if(probeToken!==token)return;
        if(probe.play!=='取链中…')return;
        probe.play='音源 20 秒内没有响应（脚本执行失败或没有回调）';
        probe.busy=false;
        if(page==='sources')render();
      },20000);
    }
    else if(op==='about'){
      panel('关于',`<div class="dialog-copy"><p class="utility-note">听屿 ${esc(native?.version?.()||'0.2.0')} · Android 内测版</p><p>音源协议：LX Music 自定义源，同时兼容 MusicFree 脚本。</p><p>曲库、歌单和歌词都只存在本机；在线播放把链接交给系统播放器，不经过第三方服务。</p><div class="utility-actions">${action('close-panel','关闭')}</div></div>`);
    }
    else if(op==='diagnostics'){
      const text=String(native?.logs?.()||'').trim();
      panel('诊断日志',`<div class="dialog-copy"><p class="utility-note">${text?`最近 ${text.split('\n').length} 行，已去掉查询串和凭据。`:'还没有记录，先去放一首歌。'} 曲库 ${(catalog||[]).length} 首 · 页面 ${esc(page)}</p><pre class="log-box">${esc(text||'（空）')}</pre><div class="utility-actions">${action('close-panel','关闭')}${action('diagnostics-copy','复制全部')}${action('diagnostics-clear','清空')}</div></div>`);
    }
    else if(op==='diagnostics-copy')useNative(n=>n.copyLogs());
    else if(op==='diagnostics-clear'){useNative(n=>n.clearLogs());dialog.close();render();toast('日志已清空。');}
    else if(op==='mf-up'||op==='mf-down')useNative(n=>n.moveMusicFree(val,op==='mf-up'?-1:1));
    else if(op==='source-enable')sourceEnable(val);
    else if(op==='source-check-updates')useNative(n=>n.checkScriptUpdates(true));
    else if(op==='source-update-url')sourceUpdateLink(val);
    else if(op==='source-update'){requestedSourceUpdate=val;useNative(n=>n.previewScriptUpdate(val));}
    else if(op==='source-domains')editSourceDomains(val);
    else if(op==='lyric-seek')seekFromLyric();
    else if(op==='playlist-edit-toggle'){editingPlaylists=!editingPlaylists;render();}
    else if(op==='playlist-edit-entry')editPlaylistMenu(val);
    else if(op==='playlist-rename')renamePlaylist(val);
    else if(op==='playlist-delete')deletePlaylist(val);
    else if(op==='search-entity')searchEntity(val);
    else if(op==='search-history') {if(suppressHistory===val){suppressHistory='';return;}root.querySelector('#global-query').value=val;submitSearch();}
    else if(op==='account-website'||op==='account-login')useNative(n=>n.accountLogin(val,op==='account-website'));
    else if(op==='account-refresh')useNative(n=>n.accountRefresh(val));
    else if(op==='account-playlists')accountPlaylists(val);
    else if(op==='account-tracks'){const [platform,kind]=String(val).split(':');openAccountTracks(platform,kind,kind==='liked'?'汽水 · 我喜欢的':'汽水 · 最近播放');}
    else if(op==='qishui-modes')openQishuiModes();
    else if(op==='qishui-more')loadMoreQishui();
    else if(op==='qishui-mode'){const [scene,name]=String(val).split('|');openQishuiFeed(scene,name);}
    else if(op==='qishui-personalised')openQishuiFeed('','汽水 · 按我的口味','personal');
    else if(op==='signer-setup')useNative(n=>n.askSigner&&n.askSigner());
    else if(op==='account-disconnect')panel('断开账号关联？',`<div class="dialog-copy"><p>仅移除听屿保存的本机会话，不删除平台数据或已导入歌单。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','断开关联',val,'primary-btn destructive')}</div></div>`,null,id=>{dialog.close();useNative(n=>n.accountDisconnect(id));});
    else if(op==='search-history-clear'){if(store({...data,searchHistory:[]}))fillSearch();}
    else if(op==='artist'){query=val;searchTab='songs';render('#global-query');}
    else if(op==='public-play')playPublic(val);
    else if(op==='public-add'){
      try { choosePlaylist(catalog.some(t=>t.id===val)?[val]:rememberNetwork('keepPublic',[val])); } catch(error) { toast(error.message); }
    }
    else if(op==='daily-refresh'){dailyFeed={source:'',tracks:[]};loadDaily();}
    else if(op==='discover-refresh')loadDiscover();
    else if(op==='save-browse'){
      const list=getList(listId), rows=list.tracks.slice(0,500);
      confirmSongImport(list.title,rows,(list.skipped||0)+list.tracks.length-rows.length,()=>{
        const already=new Set(catalog.map(t=>t.id));
        const extra=rows.filter(t=>!already.has(t.id)), saved=rememberNetwork('keepPublic',extra.map(t=>t.id));
        const remap=new Map(extra.map((t,i)=>[t.id,saved[i]]));
        return rows.map(t=>remap.get(t.id)||t.id);
      });
    }
    else if(op==='open-platform-track')useNative(n=>n.openPlatformTrack(val));
    else if(op==='discover-play'){
      if(playing.radio&&playing.id===val&&playing.status!=='error')playerCommand('toggle');
      else { followDiscover=true; discoverId=val; play(discoverTracks(),val,false,true); }
    }
    else if(op==='discover-like') {
      try {
        const id = byId.has(val) ? val : rememberNetwork('keepPublic',[val])[0];
        toggleLiked(id);
      } catch(error) { toast(error.message); }
    }
    else if(op==='discover-step'){
      const feed=discoverTracks(), index=Math.max(0,feed.findIndex(t=>t.id===discoverId));
      if(feed.length<2)return;
      const next=feed[(index+Number(val)+feed.length)%feed.length];discoverId=next.id;
      if(playing.radio&&playing.id===feed[index].id&&active()) {
        if(playing.queue?.includes(next.id))playerCommand(Number(val)<0?'prev':'next');
        else play(feed,next.id,false,true);
      }
      render();
    }
    else if(op==='list-search')toggleFind();
    else if(op==='clear-query'){query='';if(document.querySelector('#list-query'))document.querySelector('#list-query').value='';fillPlaylist();document.querySelector('#list-query')?.focus();}
    else if(op==='sort')sortPanel();
    else if(op==='save-list'){if(store({...data,saved:!data.saved})){render();toast(data.saved?'已收藏歌单。':'已取消收藏。');}}
    else if(op==='select'){selecting=!selecting;selected.clear();render('[data-op="select"]');}
    else if(op==='mark'){if (!suppressMarkClick || !event.detail) mark(val.split(':')[1]);}
    else if(op==='all'){const shown=visible();selected=new Set(picked().length===shown.length?[]:shown.map(t=>t.id));fillPlaylist();}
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
  });
  document.addEventListener('change',event=>{
    const target=event.target;
    if(target.id==='seek'){playerCommand('seek',Number(target.value));seeking=false;}
    if(target.id==='wifi'&&!store({...data,wifiOnly:target.checked}))target.checked=data.wifiOnly;
    if(target.id==='qishui-official-first')useNative(n=>n.setQishuiOfficialFirst(target.checked));
    if(target.id==='cross-source')useNative(n=>n.setCrossSource(target.checked));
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
    if(form.id==='script-search-form'){
      event.preventDefault(); if(scriptView.busy)return;
      const q=String(new FormData(form).get('q')).trim();if(!q)return;
      scriptView={request:scriptView.request+1,q,busy:true,tracks:[],error:''};render();
      useNative(n=>n.searchScript(listId,q,scriptView.request));
    }
  });
  dialog.addEventListener('submit',event=>{event.preventDefault();try{onSubmit?.(new FormData(event.target));}catch(e){toast(e.message||'操作失败。');}});

  window.tingyuEvent = (name, value) => {
    try {
      if(name==='library'){readCatalog();render();}
      else if(name==='public-catalog') receivePublic(JSON.parse(value));
      else if(name==='account-state'){
        const state=JSON.parse(value);
        // 登录/退出后推荐口径会变（个人化 vs 通用），缓存必须失效并立刻重拉，否则页面看起来毫无变化。
        const now=JSON.stringify(accountPlatforms.map(p=>[Boolean(state?.[p]?.connected),state?.[p]?.accountKey||'']));
        const qq=state.qq;
        const nextOwner=qq?.connected?String(qq.accountKey||''):qq?.stored?data.qqPlaylistOwner:'';
        if(nextOwner!==data.qqPlaylistOwner){
          // Only discard old cloud previews, never the imported library or audio cache.
          for(const key of cloudCache.keys())if(key.startsWith('qq:'))cloudCache.delete(key);
          saveCloudCache();platformTried.delete('qq');
          for(const [req,provider] of platformSync)if(provider==='qq')platformSync.delete(req);
          store({...data,qqPlaylistOwner:nextOwner,platformLists:{...data.platformLists,qq:[]}});
        }
        const flipped=accountSnapshot!==now;
        if(flipped){dailyFeed={source:'',tracks:[]};publicFeed={source:'',tracks:[]};}
        accountSnapshot=now;
        for(const p of accountPlatforms)if(state?.[p]?.connected)syncPlatformLists(p);
        if(page==='accounts'&&!dialog.open)render();
        if(flipped&&page==='home')loadDaily();
        if(flipped&&page==='playlist'&&listId==='daily')loadDaily();
        if(flipped&&page==='discover')loadDiscover();
        if(flipped&&page==='library')render();
      }
      else if(name==='account-playlists')showAccountPlaylists(JSON.parse(value));
      else if(name==='account-error'||name==='account-notice')toast(value);
      else if(name==='source-batch'){const state=JSON.parse(value);if(state.done){refreshSourceFlags();if(page==='sources')render();}subscriptionProgress(state);}
      else if(name==='source-preview') scriptPreview(JSON.parse(value));
      else if(name==='source-update-preview')sourceUpdatePreview(JSON.parse(value));
      else if(name==='source-versions'){if((page==='sources'||page==='script')&&!dialog.open)render();}
      else if(name==='source-feed') {
        if(!dialog.open||!content.querySelector('[data-script-import]'))return;
        const bundle=JSON.parse(value);
        try{previewSourceFeed(bundle.text,bundle.url,bundle.domains||'');}
        catch(error){const form=content.querySelector('[data-script-import]');form.querySelector('[role="status"]').textContent=error instanceof SyntaxError?'链接返回的不是有效 JSON。':error.message;form.querySelector('[type="submit"]').disabled=false;}
      }
      else if(name==='source-changed') {
        refreshSourceFlags();
        if(content.querySelector('[data-script-preview],[data-script-update-link]'))dialog.close();
        if(page==='script'&&!scripts().some(p=>p.id===listId))go('sources');
        else if(['sources','script','search','playlist'].includes(page))render();
        toast(value);
      }
      else if(name==='source-error') {
        requestedSourceUpdate='';
        const form=content.querySelector('[data-script-import],[data-script-preview],[data-script-update-link],[data-subscription-progress]');
        if(dialog.open&&form){
          form.querySelector('[role="status"]').textContent=value;
          if(form.matches('[data-script-import],[data-script-update-link]'))form.querySelector('[type="submit"]').disabled=false;
        }
        if(page==='script'&&scriptView.busy){scriptView.busy=false;scriptView.error=value;render();}
        if(page==='search'&&scriptSearch?.pending===searchOnline){
          scriptSearch=null;searchOnline.busy=false;searchOnline.stale=false;
          searchOnline.error=String(value||'这个音源没有返回结果，请重试。');
          cacheSearch(searchKey(),searchOnline);fillSearch();
        }
        toast(value);
      }
      else if(name==='source-probe'){
        const result=JSON.parse(value);
        probe.play=result.ok?('可取链 · '+(result.error||'')+' · '+(result.ms||0)+'ms'):('取链失败：'+(result.error||'未知原因'));
        probe.busy=false;
        if(page==='sources')render();
      }
      else if(name==='source-results') {
        const result=JSON.parse(value);
        if(probeSeq&&result.request===probeSeq){
          probe.search=result.error?('失败：'+result.error):((result.tracks||[]).length+' 条 · '+(Date.now()-probeStart)+'ms');
          const first=(result.tracks||[])[0];
          probe.results=(result.tracks||[]).slice(0,6);
          probe.play=probe.results.length?'选择要测试的曲目':'没有可播结果';
          probe.busy=false;
          render();
          return;
        }
        if(page==='script'&&scriptView.request===result.request){scriptView.busy=false;scriptView.tracks=result.tracks;render();}
        if(scriptSearch?.request===result.request&&scriptSearch.pending===searchOnline){
          scriptSearch=null;searchOnline.busy=false;searchOnline.error='';searchOnline.entities=[];searchOnline.stale=false;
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
        poll();
        if(probe.loading&&playing.id&&playing.status!=='idle'){
          probe.loading=false;
          if(page==='sources')render();
        }
      } else if(name==='collection'){
        importPlaylistFile(value);
      } else if(name==='sources'){
        const text=String(value||'');
        if(!text.trim()){toast('这个文件是空的。');return;}
        if(/^[\s\uFEFF]*[[{]/.test(text)){previewSourceFeed(text);return;}
        panel('导入脚本',`<div class="dialog-copy"><p>${Math.max(1,Math.round(text.length/1024))}KB · 本地文件</p><p class="note-block">确认后在隔离环境校验脚本；搜索词和曲目信息只交给这个脚本，不会上传。</p><div class="utility-actions">${action('close-panel','取消')}${action('panel-action','确认导入',undefined,'primary-btn')}</div></div>`,null,()=>{
          dialog.close();useNative(n=>n.installScriptText(text,'本地脚本'));
        });
      }
    } catch(error){toast(error instanceof SyntaxError?'文件不是有效的 JSON。':error.message);}
  };
  function poll() {
    const before=playing.id;
    updatePlayer();
    if(playing.id && before!==playing.id){
      if(playing.radio)discoverId=playing.id;
      if(page==='player' || page==='discover')render();
    }
    if(playing.status==='playing' && playing.id && data.recent[0]!==playing.id && byId.get(playing.id)?.kind!=='script') {
      if(byId.get(playing.id)?.kind==='audius'&&!catalog.some(t=>t.id===playing.id))try{rememberNetwork('keepPublic',[playing.id]);}catch{}
      store({...data,recent:[playing.id,...M.remove(data.recent,[playing.id])].slice(0,60)});
    }
    maybeAutoLyric();
    maybeExtendFeed();
  }
  readCatalog();
  if (!history.state?.depth) history.replaceState({depth:0},'');
  locationRoute();
  // 播放状态由原生推送（PlaybackService.onChanged）；保留低频兜底，避免推送没接上时界面卡住。
  if (native) {
    poll();
    native.restorePlatformAccounts?.();
    setInterval(poll, 1500);
  }
})();
