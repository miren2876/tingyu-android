async page => {
  const p=await page.context().newPage(),origin='http://127.0.0.1:54267',errors=[],outside=[];
  p.setDefaultTimeout(6000);
  const check=(x,msg)=>{if(!x)throw new Error(msg);};
  try {
    p.on('pageerror',e=>errors.push(e.message));
    await p.route('**/*',r=>{const u=new URL(r.request().url());if(u.origin===origin)return r.continue();outside.push(u.origin);return r.abort();});
    await p.addInitScript(()=>{
      window.calls=[];
      const rows=Array.from({length:30},(_,i)=>({id:`fixture-${i}`,title:`测试曲 ${i}`,artist:'样例歌手',kind:'netease',duration:120000,cover:''}));
      const saved={id:'fixture-download',title:'已下载样例',artist:'本机歌手',kind:'file',offline:true,downloadLocation:'音乐 / 标本.flac'};
      const library=[saved,...rows];
      localStorage.setItem('tingyu:library:v1',JSON.stringify({liked:[saved.id],playlists:[],discoverSource:'netease'}));
      const state={status:'paused',id:rows[0].id,queue:rows.map(t=>t.id),queueOrigin:'回归队列',duration:120000,position:25000,quality:'flac',sourceCover:'assets/ai-photo-scenery-01.jpg'};
      const dav={configured:true,mask:1,autoMask:1,auto:false};
      const emit=(name,value)=>window.tingyuEvent(name,JSON.stringify(value));
      const reply=(request,result)=>setTimeout(()=>emit('public-catalog',{request,skipped:0,title:'公开样例',tracks:[],entities:[],...result}),1);
      window.TingyuNative=new Proxy({
        catalog:()=>JSON.stringify(library),player:()=>JSON.stringify(state),queueTracks:()=>JSON.stringify(rows),accountState:()=>'{"netease":{"connected":false},"qq":{"connected":false},"qishui":{"connected":false}}',
        control:(op,n)=>calls.push(['control',op,n]),queueEdit:(...args)=>calls.push(['queueEdit',...args]),
        pick:(...args)=>calls.push(['pick',...args]),
        downloadTasks:()=>JSON.stringify([{id:'fixture-failed',title:'失败记录',state:'failed',note:'测试用'},{id:'fixture-progress',title:'进行中',state:'downloading',bytes:50,total:100,note:''}]),
        clearDownloadHistory:()=>calls.push(['history']),offline:(ids,save)=>calls.push(['files',JSON.parse(ids),save]),
        webdavStatus:()=>JSON.stringify(dav),webdavOptions:(mask,autoMask,auto)=>{calls.push(['dav',mask,autoMask,auto]);Object.assign(dav,{mask,autoMask,auto});emit('webdav-status',dav);},
        webdavOffer:json=>calls.push(['offer',JSON.parse(json)]),
        webdavPreview:()=>setTimeout(()=>emit('webdav-preview',{mask:15,token:'test-token'}),1),
        webdavRestore:(token,mask)=>calls.push(['restore',token,mask]),
        publicCatalog:(type,value,request)=>{
          calls.push(['catalog',type]);
          const chart={id:'3778678',title:'网易云热歌榜',kind:'playlist',platform:'netease',cover:'assets/ai-photo-scenery-02.jpg'};
          if(type==='recommend-discover')reply(request,{tracks:rows.slice(0,5),entities:[chart]});
          else if(type==='platform-search'){
            const input=JSON.parse(value);reply(request,{tracks:rows.slice(0,3),entities:[{...chart,title:'结果歌单'}]});
          }else if(type==='platform-playlist')reply(request,{tracks:rows});
          else reply(request,{});
        }
      },{get:(o,k)=>o[k]||(()=> '[]')});
    });
    const nav=async(path,size)=>{await p.goto(`${origin}/index.html?fixture=${size||1}#${path}`);};
    const report=[];
    for(const [width,height] of [[390,844],[375,667]]){
      await p.setViewportSize({width,height});await nav('home',width);
      await p.getByText('今天，大家都在听',{exact:true}).waitFor();
      await p.locator('[data-op="song"][data-value="chart-hot:fixture-0"]').waitFor();
      const mini=p.locator('.mini-player');
      await mini.getByRole('button',{name:'下一首',exact:true}).click();
      await mini.getByRole('button',{name:'上一首',exact:true}).click();
      check((await p.evaluate(()=>calls.filter(c=>c[0]==='control').map(c=>c[1]))).join()==='next,prev','mini transport order');
      check((await mini.locator('.mini-track img').getAttribute('src')).includes('ai-photo-scenery-01'),'resolved artwork fallback');
      await mini.getByRole('button',{name:'播放队列',exact:true}).click();
      const list=p.locator('.queue-scroller'),grip=p.locator('[data-op="queue-grip"]').first();
      await list.waitFor();const g=await grip.boundingBox(),l=await list.boundingBox();
      check(g.width>=42&&g.height>=42&&l.height<height,'queue grip usable and list constrained');
      await p.mouse.move(g.x+g.width/2,g.y+g.height/2);await p.mouse.down();await p.locator('.q-row.is-dragging').waitFor();
      await p.mouse.move(g.x+g.width/2,l.y+l.height-6,{steps:4});
      await p.waitForFunction(()=>document.querySelector('.queue-scroller')?.scrollTop>36);
      await p.mouse.up();
      check((await p.evaluate(()=>calls.some(c=>c[0]==='queueEdit'&&c[1]==='move'&&c[2]!==c[3]))),'drag sent distinct move');
      await p.getByRole('button',{name:'多选',exact:true}).click();
      const footer=await p.locator('.q-batch').boundingBox(),scroll=await list.boundingBox();
      check(footer.y>=scroll.y+scroll.height-1&&footer.y+footer.height<=height+1,'batch action bar separated from list');
      await nav('downloads',width);await p.getByRole('heading',{name:'下载',exact:true}).waitFor();
      await p.getByRole('button',{name:'清除记录',exact:true}).click();await p.locator('#panel').getByRole('button',{name:'清除记录',exact:true}).click();
      check(await p.evaluate(()=>calls.some(c=>c[0]==='history')&&!calls.some(c=>c[0]==='files')),'history does not delete files');
      await p.locator('[data-op="song-menu"][data-value="fixture-download"]').click();await p.getByRole('button',{name:'删除下载文件',exact:true}).click();
      await p.locator('#panel').getByRole('button',{name:'移除',exact:true}).click();
      check(await p.evaluate(()=>calls.some(c=>c[0]==='files'&&!c[2]&&c[1][0]==='fixture-download')),'file action scoped to selected download');
      await nav('search',width);await p.locator('#global-query').fill('测试曲');await p.locator('#global-query').press('Enter');await p.locator('[data-op="search-source"]').click();
      check(!(await p.locator('#panel').innerText()).includes('Audius')&&await p.getByRole('radio',{name:'本机',exact:true}).count()===0,'retired search choices');
      await nav('discover',width);await p.locator('.discover-list-card').getByText('网易云热歌榜').waitFor();
      const art=p.locator('[data-discover-swipe]');await art.waitFor();
      const pos=await art.boundingBox(),y=pos.y+Math.min(50,pos.height/2);
      await p.mouse.move(pos.x+pos.width*.75,y);await p.mouse.down();await p.mouse.move(pos.x+pos.width*.25,y,{steps:4});await p.mouse.up();
      await p.locator('.discover-song h3').getByText('测试曲 1',{exact:true}).waitFor();
      check((await p.locator('.discover-song p').textContent()).trim().startsWith('样例歌手')&&await p.locator('.discover-song .q-quality').count()===0,'artist shown without a leading quality badge');
      await nav('sync',width);await p.getByRole('button',{name:/选择音乐文件夹/}).click();
      check(await p.evaluate(()=>calls.some(c=>c[0]==='pick'&&c[1]==='audio-folder')),'folder picker requests Android bridge');
      await p.locator('[data-op="webdav-options"]').first().click();
      check(!(await p.locator('#panel input[name="manual"][value="4"]').isChecked()),'account backup off by default');
      await p.locator('#panel input[name="manual"][value="2"]').check();
      await p.locator('#panel input[name="automatic"][value="1"]').uncheck();await p.locator('#panel input[name="automatic"][value="8"]').check();
      await p.locator('#panel input[name="auto"]').check();await p.getByRole('button',{name:'保存范围',exact:true}).click();
      check(await p.evaluate(()=>calls.some(c=>c[0]==='dav'&&c[1]===3&&c[2]===8&&c[3])),'different manual and automatic scopes');
      await p.getByRole('button',{name:'预览并恢复',exact:true}).click();await p.getByRole('heading',{name:'恢复 WebDAV 备份',exact:true}).waitFor();
      check(!(await p.locator('#panel input[value="4"]').isChecked()),'restore accounts explicit opt-in');
      await p.getByRole('button',{name:'确认恢复',exact:true}).click();
      check(await p.evaluate(()=>calls.some(c=>c[0]==='restore'&&c[2]===1)),'explicit restore scope');
      await p.getByRole('button',{name:'从公开链接导入',exact:true}).click();
      const platform=p.locator('#panel .import-platform');check(await platform.evaluate(e=>parseFloat(getComputedStyle(e).paddingLeft)>=10),'platform inset');
      await p.locator('#panel textarea[name=url]').fill('https://music.163.com/playlist?id=3778678');
      await p.getByRole('button',{name:'读取歌单',exact:true}).click();
      const commit=p.locator('#panel .import-commit');await commit.waitFor();const bottom=await commit.boundingBox();
      check(bottom.y>=0&&bottom.y+bottom.height<=height+1,'selection actions at initial viewport');
      check(!await p.evaluate(()=>document.documentElement.scrollWidth>innerWidth+1),'no horizontal overflow');
      report.push(width+'×'+height);
    }
    check(!errors.length&&!outside.length,JSON.stringify({errors,outside}));
    return {viewports:report,checks:['mini-controls','resolved cover','queue edge-scroll','batch footer','download scope','search sources','NetEase list','swipe','folder intent','WebDAV scopes','import footer']};
  }finally{await p.close();}
}
