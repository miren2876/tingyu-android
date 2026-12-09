// Serve web/ on loopback and pass its origin to this Playwright fixture if the port differs.
async (page, origin='http://127.0.0.1:8932') => {
  const p=await page.context().newPage();
  const errors=[], assert=(ok,why)=>{if(!ok)throw Error(why);};
  try {
    p.on('pageerror',error=>errors.push(error.message));
    p.setDefaultTimeout(4000);
    await p.setViewportSize({width:390,height:844});
    await p.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort());
    await p.addInitScript(origin=>{
      if(location.origin!==origin)return;
      const id='a'.repeat(32), second='b'.repeat(32), key='tingyu:library:v1';
      window.sampleTracks=[{id,kind:'file',title:'验收歌曲',artist:'验收歌手',duration:228000,cover:'assets/ai-photo-scenery-01.jpg'},
        {id:second,kind:'file',title:'另一首',artist:'验收歌手',duration:180000,cover:'assets/ai-photo-scenery-02.jpg'}];
      if(!sessionStorage.getItem('seeded')){
        localStorage.setItem(key,JSON.stringify({playlists:[{id:'c'.repeat(32),title:'一个人的下班路',tracks:[id]},{id:'d'.repeat(32),title:'周末不设闹钟',tracks:[second]}],dailySource:'local',discoverSource:'audius',lyrics:{[id]:'[00:00]Original line'},translations:{[id]:'[00:00]译文'},showTranslation:false}));
        sessionStorage.setItem('seeded','1');
      }
      window.calls=[];window.commands=[];
      window.playerFrame={status:'paused',id,position:82000,duration:228000,queue:[id,second]};
      window.TingyuNative={catalog:()=>JSON.stringify(sampleTracks),player:()=>JSON.stringify(playerFrame),accountState:()=> '{}',theme(){},
        publicCatalog:(kind,value,request)=>calls.push({kind,value,request}),control:(...args)=>commands.push(args),play:(...args)=>{commands.push(['play',...args]);return true;},
        queueEdit:(op,a,b)=>{commands.push(['queueEdit',op,a,b]);if(op==='clear')playerFrame.queue=[playerFrame.id];}};
      window.deliver=(request,extra)=>tingyuEvent('public-catalog',JSON.stringify({request,...extra}));
    },origin);
    const go=hash=>p.goto(`${origin}/index.html#${hash}`);
    const pick=source=>p.locator(`#panel [role="radio"][data-value="${source}"]`).click();
    const close=()=>p.locator('#panel [data-op="close-panel"]').click();
    const prefs=()=>p.evaluate(()=>JSON.parse(localStorage.getItem('tingyu:library:v1')));
    const fits=()=>p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth);
    await go('library');
    const rows=p.locator('.owned-list .playlist-row');
    assert(await rows.count()===2,'Both stored playlists must share the same group');
    assert(Math.abs((await rows.first().boundingBox()).height-72)<0.1,'Owned row height is not compact');
    assert((await rows.first().locator('img').boundingBox()).width===48,'Owned cover is not 48 px');
    assert(await rows.nth(1).locator('p').textContent()==='1 首歌曲','Unexpected owned metadata');
    await p.locator('[data-op="playlist-edit-toggle"]').click();
    const more=p.locator('[data-op="playlist-edit-entry"]').nth(1);
    assert((await more.boundingBox()).width>=44&&!await rows.nth(1).locator(':scope > svg').isVisible(),'Edit mode must keep only the 44 px overflow control');
    await more.click();
    assert(await p.locator('#panel-title').textContent()==='周末不设闹钟','Edit opened a different playlist');
    await close();
    assert((await prefs()).playlists[1].tracks.length===1,'Menu/cancel altered playlist data');

    await go('playlist/daily');
    const source=p.locator('.daily-source-toggle'), playback=await p.evaluate(()=>JSON.stringify(playerFrame));
    assert(await source.getAttribute('aria-label')==='每日推荐来源：本机','Current source not in accessible label');
    await source.click();
    const panel=p.locator('#panel .sheet-panel'), box=await panel.boundingBox(), anchor=await source.boundingBox();
    assert(box.y>=anchor.y+anchor.height && Math.abs(box.x+box.width-anchor.x-anchor.width)<=1,'Source menu is not attached to top right');
    assert(await p.locator('#panel [role="radio"][aria-checked="true"]').getAttribute('data-value')==='local','Wrong selected source');
    await p.mouse.click(15,210);
    await p.waitForFunction(()=>!document.querySelector('#panel').open&&document.querySelector('.daily-source-toggle').getAttribute('aria-expanded')==='false');
    assert((await prefs()).dailySource==='local','Dismissing changed the source');
    await source.click();await pick('netease');
    const request=await p.evaluate(()=>calls.find(row=>row.kind==='recommend-daily'&&row.value==='netease'));
    assert(request?.request,'Choosing online must load actual daily source in place');
    await p.evaluate(request=>deliver(request,{title:'今日歌单',tracks:sampleTracks,note:'公开精选'}),request.request);
    assert(await p.locator('.playlist-heading h1').textContent()==='今日歌单','Online reply did not update daily page');
    const next=await prefs();
    assert(next.dailySource==='netease'&&next.discoverSource==='audius','Daily selection changed the wrong setting');
    assert(await p.evaluate(()=>JSON.stringify(playerFrame))===playback && await p.evaluate(()=>commands.length)===0,'Changing recommendation changed playback');
    await source.click();await pick('local');
    assert((await prefs()).dailySource==='local'&&!await panel.isVisible(),'Local choice did not restore on-page view');
    await go('settings');
    await p.locator('[data-op="recommend-source"][data-value="daily"]').click();
    assert(await p.locator('#panel:not(.daily-source-popup)[open]').count()===1,'Other recommendation entry no longer uses standard sheet');
    await close();

    await go('player');
    const translate=p.locator('[data-op="toggle-translation"]');
    const initialFrame=await p.evaluate(()=>JSON.stringify(playerFrame));
    await go('home');
    const resume=p.locator('[data-op="resume-current"]');
    assert((await resume.textContent()).includes('1:22'),'Resume point missing');
    await resume.click();
    assert(await p.evaluate(()=>location.hash)==='#player','Resume did not open the player');
    assert(await p.evaluate(()=>JSON.stringify(commands))==='[["toggle",0]]'&&await p.evaluate(()=>JSON.stringify(playerFrame))===initialFrame,'Resume restarted playback or changed queue');
    await p.locator('[data-op="queue"]').click();
    const clear=p.locator('[data-op="queue-clear"]');
    const confirm=p.locator('#panel [data-op="panel-action"][data-value="clear"]');
    await clear.click();
    assert((await p.locator('#panel-content').textContent()).includes('验收歌曲'),'Clear did not name the current track');
    await p.locator('#panel [data-op="panel-action"][data-value="cancel"]').click();
    assert(await p.locator('.q-row').count()===2&&await p.evaluate(()=>commands.length)===1,'Cancelling edited the queue');
    await clear.click();
    await p.evaluate(()=>playerFrame.id=playerFrame.queue[1]);
    await confirm.click();
    assert(await p.evaluate(()=>commands.length)===1,'Stale confirmation applied to a different song');
    await clear.click();
    await p.evaluate(()=>{document.querySelector('#panel [data-value="clear"]').click();document.querySelector('#panel [data-op="close-panel"]').click();});
    // Outlast the scheduled queue refresh to verify it cannot reopen a dismissed sheet.
    await p.evaluate(()=>new Promise(resolve=>setTimeout(resolve,240)));
    assert(await p.locator('#panel[open]').count()===0,'Dismissed queue reopened');
    assert(await p.evaluate(()=>playerFrame.queue.length===1&&playerFrame.queue[0]===playerFrame.id&&playerFrame.position===82000&&playerFrame.status==='paused'),'Clear did not keep the current position and track');
    await p.evaluate(()=>{playerFrame.id=sampleTracks[0].id;playerFrame.queue=sampleTracks.map(track=>track.id);tingyuEvent('player','{}');});
    assert(await translate.locator('use').getAttribute('href')==='icons.svg#ic-tingyu-translate-outline','Translation glyph differs from approved symbol');
    assert(await translate.isEnabled()&&await translate.getAttribute('aria-checked')==='false','Translation should be available and off');
    await translate.click();
    assert(await translate.getAttribute('aria-checked')==='true','Translation switch did not update');
    await p.evaluate(()=>{const key='tingyu:library:v1';const data=JSON.parse(localStorage.getItem(key));data.translations={};localStorage.setItem(key,JSON.stringify(data));});
    await p.reload();
    assert(await translate.isDisabled()&&/暂无译文/.test(await translate.getAttribute('aria-label')),'Missing translation should be identified and disabled');

    await go('search');
    const query=p.locator('#global-query'),results=p.locator('#global-results');
    const requests=()=>p.evaluate(()=>calls.filter(row=>['platform-search','search'].includes(row.kind)));
    const input=row=>row.kind==='platform-search'?JSON.parse(row.value):{source:'audius',page:1};
    const respond=(row,extra)=>p.evaluate(({id,extra})=>deliver(id,extra),{id:row.request,extra});
    const result=(id,title,kind='netease')=>({id:id.repeat(32),title,artist:'回归样例',kind});
    await query.fill('特定回归查询');await query.press('Enter');
    const first=await requests();
    assert(first.some(row=>input(row).source==='tx')&&first.some(row=>input(row).source==='wy'),'Expected official search providers are missing');
    for(const row of first)await respond(row,input(row).source==='tx'?{error:'模拟 QQ 失败'}:input(row).source==='wy'?{tracks:[result('e','已有结果')],nextPage:2}:{tracks:[]});
    const retry=p.locator('[data-op="search-retry"]');
    assert((await results.textContent()).includes('已有结果')&&(await retry.textContent()).includes('失败来源'),'Partial search results were discarded');
    await retry.click();
    const retryFirst=(await requests()).slice(first.length);
    assert(retryFirst.length===1&&input(retryFirst[0]).source==='tx'&&input(retryFirst[0]).page===1,'Retried healthy providers or wrong first page');
    assert((await results.textContent()).includes('已有结果'),'Retry hid successful results');
    await respond(retryFirst[0],{tracks:[result('f','QQ 恢复','qq')],nextPage:2});
    let mark=(await requests()).length;
    await p.locator('[data-op="search-more"]').click();
    const morePages=(await requests()).slice(mark);
    assert(morePages.length===2&&morePages.every(row=>input(row).page===2),'Expected both providers to fetch page 2');
    for(const row of morePages)await respond(row,input(row).source==='tx'?{error:'模拟第二页失败'}:{tracks:[result('1','成功的第二页')]});
    mark=(await requests()).length;
    await retry.click();
    const late=(await requests()).slice(mark);
    assert(late.length===1&&input(late[0]).source==='tx'&&input(late[0]).page===2,'Retried the wrong provider or page');
    assert((await results.textContent()).includes('成功的第二页'),'Failed-source retry hid the healthy second page');
    mark=(await requests()).length;
    await query.fill('下一次查询');await query.press('Enter');
    await respond(late[0],{tracks:[result('2','不该出现的旧数据','qq')]});
    for(const row of (await requests()).slice(mark))await respond(row,{tracks:[]});
    assert(!(await results.textContent()).includes('不该出现的旧数据'),'Old request polluted the new query');
    assert(await fits()&&!errors.length,errors.join('\n')||'Page overflow');
    return {viewport:'390×844',verified:['grouped user playlists and correct edit target','anchored daily source picker and playback isolation','normal settings sheet','translation availability','resume without rebuilding queue','confirm/cancel/stale queue clear','failed provider/page retry and stale response isolation']};
  } finally { await p.close(); }
}
