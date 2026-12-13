/* Source management views. The native store owns enabled states and playback order. */
window.createSourceManager = ({native,scripts,parse,esc,icon,attrs,action,glyphButton,titleBar,heading,dialog,content,panel,toast,useNative,
  names,sourceCodes,current,requestPublic,nextRequest,subscriptionCards}) => {
  const channels={wy:['网易云音乐','WY'],tx:['QQ 音乐','QQ'],qs:['汽水音乐','QS'],lx:['洛雪','LX'],mf:['MusicFree','MF']};
  const mode = g => g==='mf'?'musicfree':'lx';
  const isCustom = id => id==='lx'||id==='mf';
  const defaults={rows:Object.keys(channels).map(id=>({id,on:!isCustom(id),ready:isCustom(id)?0:1})),originalFirst:false};
  const sourceState=()=>parse(native?.playbackSources?.(),defaults)||defaults;
  const groups=(state=sourceState())=>(Array.isArray(state.rows)?state.rows:[]).filter(row=>row&&Object.hasOwn(channels,row.id));
  const chip = (text,glyph) => `<span class="source-chip" aria-hidden="true">${glyph?icon(glyph):esc(text)}</span>`;
  const copy = (title,meta) => `<span class="source-copy"><strong>${esc(title)}</strong>${meta?`<small>${esc(meta)}</small>`:''}</span>`;
  const sw = (kind,id,name,on,disabled=false) => `<label class="toggle-row"><input type="checkbox" role="switch" aria-label="启用 ${esc(name)}" data-source-switch="${kind}" data-source-id="${esc(id)}"${on?' checked':''}${disabled?' disabled':''}></label>`;
  const arrows = (op,id,name,i,n) => glyphButton(op,'chevron-up','上移 '+name,id+':-1','',i<=0?'disabled':'')+
    glyphButton(op,'chevron-down','下移 '+name,id+':1','',i<0||i>=n-1?'disabled':'');
  const section = (title,value,rows,empty) => `<section class="source-section"><div class="source-section-head"><h2>${title}</h2><span>${esc(value)}</span></div>${rows?`<ul class="source-list">${rows}</ul>`:`<p class="source-hint">${empty}</p>`}</section>`;
  const layout = (title,note,back,body) => titleBar(back==='settings'?'设置':'音乐源',back).replace('class="subheader"','class="utility-header source-header"')+
    `<main class="utility-main source-ui">${heading(title,note)}${body}</main>`;
  const groupOn = key => groups().some(g=>g.id===key&&g.on);
  const providers = p => Array.isArray(p.providers)?p.providers.filter(r=>Object.hasOwn(names,r.key)&&r.key!=='origin'):[];
  const scriptPlatforms = p => p.mode==='lx'?providers(p).map(r=>names[r.key]).join(' · '):p.platform||p.name;
  const scriptMeta = p => [p.version&&`v${String(p.version).replace(/^v/i,'')}`,p.author,p.local?'本地脚本':p.origin].filter(Boolean).join(' · ');
  let checkingId='', test=null;

  function overview(){
    const state=sourceState(), rows=groups(state), enabled=rows.filter(g=>g.on&&g.ready!==0), disabled=rows.filter(g=>!enabled.includes(g));
    const row=(g,i,active)=>{
      const [name,badge]=channels[g.id],custom=isCustom(g.id);
      const body=chip(badge)+copy(name,custom?`${g.ready} 个启用 · 管理 ›`:'官方');
      const item=custom?`<a class="source-item" href="#custom-sources/${g.id}">${body}</a>`:
        `<span class="source-item">${body}</span>`;
      return `<li class="source-row" data-source-row="${g.id}">${active?`<span class="source-index">${i+1}</span>`:''}${item}<div class="source-controls">${sw('source',g.id,name,active,g.ready===0)}${active?arrows('sm-move-source',g.id,name,i,enabled.length):''}</div></li>`;
    };
    return layout('音乐源','启用哪些来源、按什么顺序取流','settings',
      `<div id="source-review-list">${section('已启用',`${enabled.length} 个 · 越靠前越优先`,enabled.map((g,i)=>row(g,i,true)).join(''),'至少启用一个来源才能联网取流。')}${section('已关闭',`${disabled.length} 个`,disabled.map(g=>row(g,0,false)).join(''),'没有关闭的来源。')}</div>`+
      `<p class="source-hint">${state.originalFirst?'未调整顺序前，旧官方组内优先歌曲原平台；移动来源后，同一音质按列表顺序取流。':'同一音质按此顺序取流，全部失败才降档。'}酷狗、酷我、咪咕仍可搜索，通过支持它们的脚本取流。</p>`+
      `<section class="source-section"><div class="source-section-head"><h2>播放与换源</h2></div><div class="source-list"><label class="source-row"><span class="source-item">${chip('','adjustments')}${copy('允许跨平台换源','')}</span><span class="source-controls"><span class="toggle-row"><input id="cross-source" type="checkbox" role="switch" ${native?.crossSource?.()?'checked':''} aria-label="允许跨平台换源"></span></span></label><label class="source-row"><span class="source-item">${chip('','search')}${copy('模糊匹配（视频源）','')}</span><span class="source-controls"><span class="toggle-row"><input id="fuzzy-match" type="checkbox" role="switch" ${native?.fuzzyMatch?.()?'checked':''} aria-label="模糊匹配视频源"></span></span></label></div><p class="source-hint">关闭后，仅尝试歌曲原平台及匹配该平台的脚本。模糊匹配默认关闭：视频类源（如 B站）只按歌名相近匹配，可能匹配到翻唱或错误版本。</p></section>`);
  }
  function custom(value){
    const group=value==='mf'?'mf':'lx', rows=scripts().filter(p=>p.mode===mode(group));
    const on=rows.filter(p=>p.active).length;
    const add=`<div class="source-add"><button class="source-item" type="button" ${attrs('source-import')} aria-haspopup="dialog">${chip('', 'plus')}${copy('添加自定义音源',`在线地址或本地文件 · 已添加 ${rows.length} 个`)}${icon('chevron-right',true)}</button></div>`;
    const list=section('我的音源',`${on} / ${rows.length} 已启用`,rows.map(p=>`<li class="source-row" data-source-row="${esc(p.id)}"><button class="source-item" type="button" ${attrs('sm-detail',p.id)} aria-haspopup="dialog">${chip('', 'code')}${copy(p.name,[scriptMeta(p),scriptPlatforms(p)].filter(Boolean).join(' · '))}</button><div class="source-controls">${sw('script',p.id,p.name,p.active)}</div></li>`).join(''),'还没有脚本。可通过上方按钮添加。');
    const off=!groupOn(group)?`<p class="source-hint">${channels[group][0]}已在「音乐源」页关闭；脚本设置保留，暂不参与自动取流。</p>`:'';
    return layout('自定义音源',group==='lx'?'导入、启用和更新洛雪脚本':'导入、启用和更新 MusicFree 插件','sources',
      add+list+'<p class="source-hint">这里只调整本组脚本的顺序。点开脚本可测试、更新、排序或移除。</p>'+off+(group==='mf'?subscriptionCards():''));
  }
  const versions=p=>({available:`新版 ${p.updateVersion||''} 可用`,current:'已是最新版',older:'线上版本较旧',checking:'正在检查版本…',unknown:'未找到可比较的版本号',failed:'检查失败，可重试','no-url':'未设置更新链接',ready:'从已保存的地址检查'})[p.updateState]||'从已保存的地址检查';
  const sheetRow=(op,id,title,note,symbol,extra='')=>`<button class="source-sheet-row${op==='script-remove'?' source-danger':''}" type="button" ${attrs(op,id)} ${extra}>${chip('',symbol)}${copy(title,note)}${icon('chevron-right',true)}</button>`;
  function detail(id){
    const all=scripts(),p=all.find(item=>item.id===id);if(!p){if(dialog.open)dialog.close();return;}
    const enabled=all.filter(s=>s.mode===p.mode&&s.active), i=enabled.findIndex(s=>s.id===id), old=content.querySelector('[data-source-detail]');
    const focus=document.activeElement, label=old?.contains(focus)?focus.getAttribute('aria-label'):null;
    const qualities=[...new Set(providers(p).flatMap(r=>Array.isArray(r.qualitys)?r.qualitys:[]))].slice(0,12);
    const format=scriptPlatforms(p)+(p.mode==='lx'?(qualities.length?`｜${qualities.join(' · ')}`:''):'｜按可取流档位');
    const domainNote=(p.hosts?.length||0)+' 个域名'+(p.allowDomains?'':' · 先打开右侧开关');
    const domainsRow=`<div class="source-sheet-row">${chip('','adjustments')}<button class="source-domains-btn" type="button" ${attrs('source-domains',id)} aria-haspopup="dialog" ${p.allowDomains?'':'disabled'}>${copy('允许域名',domainNote)}</button><div class="source-controls"><span class="toggle-row"><input type="checkbox" role="switch" data-source-allow-domains data-source-id="${esc(id)}" ${p.allowDomains?'checked':''} aria-label="允许自定义域名"></span></div></div>`;
    const update=p.updateHost?sheetRow(p.updateState==='available'?'source-update':'sm-check',id,p.updateState==='available'?'更新脚本':'检查更新',versions(p),'upload',checkingId===id?'disabled':''):
      sheetRow('sm-replace',id,'替换脚本','从本地选择，保留开关和顺序','upload');
    panel(p.name,`<div class="source-sheet" data-source-detail="${esc(id)}"><p class="source-sheet-meta">${esc(scriptMeta(p)||'未声明版本')}</p><p class="source-sheet-note">${esc(p.description||'脚本保存在本机，设置不改变曲库和歌单。')}</p>
      <div class="source-list"><div class="source-sheet-row">${chip('','adjustments')}${copy(p.active?'已启用':'已关闭','关闭后保留脚本，不参与取流')}<div class="source-controls">${sw('script',id,p.name,p.active)}</div></div>
      <div class="source-sheet-row">${chip('','music')}${copy('支持平台与音质',format||'未声明可用平台')}</div>${p.homepage?sheetRow('sm-home',id,'脚本主页',p.homepage,'compass'):''}</div>
      <div class="source-list">${sheetRow('sm-test',id,'测试取流','只检查这个脚本和媒体响应','player-play')}${update}
      <div class="source-sheet-row">${chip('','chevron-up')}${copy('调整顺序',i<0?'启用后可调整':`第 ${i+1} 位 · 共 ${enabled.length} 个启用`)}<div class="source-controls">${arrows('sm-move-script',id,p.name,i,enabled.length)}</div></div>
      ${sheetRow('script-remove',id,'移除音源','只移除本机脚本，不影响歌单','trash')}</div>
      <div class="source-list">${domainsRow}${p.mode==='musicfree'&&p.userVariables?.length!==0?sheetRow('source-variables',id,'插件变量',p.userVariables?`${p.userVariables.length} 项 · 由脚本声明`:'查看这个脚本声明的变量','code','aria-haspopup="dialog"'):''}${sheetRow('source-update-url',id,p.updateHost?'修改更新链接':'设置更新链接',p.updateHost||'可填发布者的公开 HTTPS 直链','download')}${p.mode==='musicfree'&&p.active?sheetRow('sm-search',id,'在此插件搜索','只搜索该 MusicFree 插件','search'):''}</div></div>`);
    if(label){ const controls=[...content.querySelectorAll('[aria-label]:not(:disabled)')];
      (controls.find(x=>x.getAttribute('aria-label')===label)||controls.find(x=>x.dataset.op==='sm-move-script'))?.focus({preventScroll:true}); }
  }
  function refresh(versionsChanged=false){
    if(versionsChanged)checkingId='';
    const id=dialog.open&&content.querySelector('[data-source-detail]')?.dataset.sourceDetail;
    if(id)detail(id);
  }
  function toggle(input){
    if(input.dataset.sourceAllowDomains!==undefined){
      const id=input.dataset.sourceId;if(!id)return false;
      useNative(n=>n.setSourceAllowDomains(id,input.checked));return true;
    }
    const {sourceSwitch,sourceId}=input.dataset;if(!sourceSwitch)return false;
    const on=input.checked;input.checked=!on;
    if(sourceSwitch==='source'){useNative(n=>n.enablePlaybackSource(sourceId,on));return true;}
    const p=scripts().find(x=>x.id===sourceId);if(!p)return true;
    if(!on){useNative(n=>n.enableScript(sourceId,false));return true;}
    const fromDetail=Boolean(content.querySelector('[data-source-detail]')&&dialog.open);
    panel('启用 '+p.name,`<div class="dialog-copy"><p>匹配与播放需要向此脚本提供曲目资料；MusicFree 还可以接收搜索词。不会提供音乐平台登录信息。</p><div class="utility-actions">${action('panel-action','取消','back')}${action('panel-action','确认启用','enable','primary-btn')}</div></div>`,null,value=>{
      if(fromDetail)detail(sourceId);else dialog.close();
      if(value==='enable')useNative(n=>n.enableScript(sourceId,true));
    });
    return true;
  }
  function openTest(id){
    const p=scripts().find(x=>x.id===id);if(!p)return;
    test={id,request:0,phase:'',rows:[]};
    const mf=p.mode==='musicfree', supported=providers(p), now=current();
    const eligible=!mf&&now&&supported.some(r=>r.key===sourceCodes[now.kind]);
    const platforms=supported.filter(row=>row.key!=='qs').map(row=>row.key);
    const first=platforms[0];
    const rows=platforms.map(key=>`<button type="button" role="radio" aria-checked="${key===first}" class="choice-row${key===first?' selected':''}" ${attrs('sm-test-platform-pick',key)}><strong>${esc(names[key])}</strong>${icon('check',true)}</button>`).join('');
    const platform=mf?'':`<div class="form-field"><span id="source-test-platform-label">搜索平台</span><button type="button" class="source-platform-trigger" data-op="sm-test-platform" aria-labelledby="source-test-platform-label source-test-platform-name" aria-expanded="false" aria-controls="source-test-platform-options"><span id="source-test-platform-name">${esc(names[first])}</span>${icon('chevron-down',true)}</button><input type="hidden" name="platform" value="${esc(first)}"><div id="source-test-platform-options" class="choice-group surface source-platform-options" role="radiogroup" aria-labelledby="source-test-platform-label" hidden>${rows}</div></div>`;
    const form=mf||first?`<form data-source-test-form class="preferences-fields"><label class="form-field">测试歌曲<input name="q" type="search" maxlength="80" placeholder="歌名或歌手" enterkeyhint="search" required></label>${platform}<button class="primary-btn wide-btn" type="submit">搜索曲目</button></form>`:'';
    panel('测试取流',`<div class="source-sheet" data-test-source="${esc(id)}"><p class="source-sheet-meta">${esc(p.name)}</p><p class="source-sheet-note">只测试这一个脚本。会请求媒体片段，但不切歌或修改队列。</p>${eligible?sheetRow('sm-test-pick',now.id,'使用当前曲目',now.title,'music'):''}${form}${!eligible&&!form?'<p class="source-sheet-note">请先播放或选中该脚本支持的汽水曲目，再回来测试。</p>':''}<div data-source-test-rows class="source-list"></div><p class="feedback" role="status"></p><button type="button" class="secondary-btn wide-btn" ${attrs('sm-detail',id)}>返回脚本详情</button></div>`,fields=>{
      const q=String(fields.get('q')||'').trim();if(!q||test?.phase)return;
      setPlatformList(false);updateTest('search','正在搜索…',[]);
      if(mf){test.request=nextRequest();useNative(n=>n.searchTestScript(id,q,test.request));}
      else { const owner=test;requestPublic('platform-search',JSON.stringify({source:String(fields.get('platform')),type:'songs',query:q,page:1}),result=>{if(owner===test&&onTest())found(result);}); }
    });
  }
  const onTest=()=>test&&dialog.open&&content.querySelector('[data-test-source]')?.dataset.testSource===test.id;
  function updateTest(phase,message,rows){
    if(!onTest())return;
    test.phase=phase;test.rows=rows;
    content.querySelector('[role="status"]').textContent=message;
    content.querySelectorAll('[data-op="sm-test-pick"], [data-op="sm-test-platform"], [type="submit"]').forEach(btn=>btn.disabled=Boolean(phase));
    content.querySelector('[data-source-test-rows]').innerHTML=rows.map(row=>sheetRow('sm-test-pick',row.id,row.title,row.artist||'未知歌手','music',phase?'disabled':'')).join('');
  }
  function found(result){
    const rows=(result.tracks||[]).filter(t=>t?.id).slice(0,6);
    updateTest('',result.error|| (rows.length?'选一首曲目测试。':'没有找到曲目，请换个关键词。'),rows);
  }
  function result(name,data){
    if(!onTest()||test.request!==data.request)return false;
    if(name==='source-results'&&test.phase==='search'){found(data);return true;}
    if(name==='source-test'&&test.phase==='probe'){updateTest('',`${data.ok?'成功':'未通过'}：${data.message||'没有媒体回应。'}`,test.rows);return true;}
    return false;
  }
  function setPlatformList(open){
    const rows=content.querySelector('#source-test-platform-options'),button=content.querySelector('[data-op="sm-test-platform"]');
    if(!rows||!button)return;
    rows.hidden=!open;button.setAttribute('aria-expanded',String(open));
    if(open)rows.querySelector('[aria-checked="true"]')?.focus();
  }
  function press(op,value){
    if(op==='sm-detail')detail(value);
    else if(op==='sm-move-source'||op==='sm-move-script'){
      const [id,d]=String(value).split(':');useNative(n=>op==='sm-move-source'?n.movePlaybackSource(id,Number(d)):n.moveScript(id,Number(d)));
    }else if(op==='sm-test')openTest(value);
    else if(op==='sm-test-platform'&&onTest()&&!test.phase){
      const rows=content.querySelector('#source-test-platform-options');if(rows)setPlatformList(rows.hidden);
    }else if(op==='sm-test-platform-pick'&&onTest()&&!test.phase){
      const rows=[...content.querySelectorAll('#source-test-platform-options [role="radio"]')];
      if(!rows.some(row=>row.dataset.value===value))return;
      content.querySelector('input[name="platform"]').value=value;
      content.querySelector('#source-test-platform-name').textContent=names[value];
      rows.forEach(row=>{const picked=row.dataset.value===value;row.classList.toggle('selected',picked);row.setAttribute('aria-checked',String(picked));});
      setPlatformList(false);content.querySelector('[data-op="sm-test-platform"]')?.focus();
    }else if(op==='sm-test-pick'&&onTest()&&!test.phase){
      test.request=nextRequest();updateTest('probe','正在检查脚本和媒体…',test.rows);useNative(n=>n.testSource(test.id,value,test.request));
    }else if(op==='sm-replace'){dialog.close();useNative(n=>n.pick('sources',value));}
    else if(op==='sm-home')useNative(n=>n.openScriptHomepage(value));
    else if(op==='sm-check'){checkingId=value;detail(value);useNative(n=>n.checkScriptUpdates(true));}
  }
  return {overview,custom,detail,toggle,press,result,refresh,groupOn};
};
