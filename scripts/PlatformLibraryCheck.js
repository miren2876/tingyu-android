// Run with the production web assets served on an isolated loopback origin.
async (page, origin = 'http://127.0.0.1:8932') => {
  if(!/^http:\/\/127\.0\.0\.1:\d+$/.test(origin))throw Error('Use an isolated loopback origin');
  const a='11111111-1111-3111-8111-111111111111',b='22222222-2222-3222-8222-222222222222';
  const context=await page.context().browser().newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true});
  const p=await context.newPage(),L=selector=>p.locator(selector),assert=(ok,why)=>{if(!ok)throw Error(why);};
  try{
    p.setDefaultTimeout(5000);
    await p.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort());
    await p.addInitScript(({origin,a})=>{
      if(location.origin!==origin)return;
      window.fixture={state:{netease:{stored:true,connected:false,accountKey:a}},sync:[],detail:[]};
      localStorage.setItem('tingyu:library:v1',JSON.stringify({platformPlaylistOwners:{netease:a},platformLists:{netease:[{id:'301',title:'原号歌单',count:1}]},playlists:[{id:'local-owned',title:'本地保留',tracks:[]}]}));
      localStorage.setItem('tingyu:cloudcache:v1',JSON.stringify({[`account:netease:${a}:playlist:301`]:{tracks:[{id:'same-account-cache',title:'原号缓存',artist:'验收',kind:'netease'}]}}));
      window.TingyuNative={catalog:()=> '[]',player:()=>'{"status":"idle","queue":[]}',theme(){},accountState:()=>JSON.stringify(fixture.state),accountPlaylists:(platform,request)=>fixture.sync.push({platform,request}),publicCatalog:(kind,value,request)=>fixture.detail.push({kind,value:JSON.parse(value),request}),stageCachedPlaylist(){}};
    },{origin,a});
    const connect=owner=>p.evaluate(owner=>{fixture.state={netease:{stored:!!owner,connected:!!owner,accountKey:owner}};tingyuEvent('account-state',JSON.stringify(fixture.state));},owner);
    const reply=(kind,result)=>p.evaluate(({kind,result})=>tingyuEvent(kind,JSON.stringify(result)),{kind,result});
    const row=L('[data-op="platform-open"][data-value="netease:301"]'),cloud=L('#cloud-playlists');
    const last=(key)=>p.evaluate(key=>fixture[key].at(-1),key);
    await p.goto(`${origin}/index.html#library`);
    assert(await cloud.count()===0,'Unverified cache must not reveal a platform section');
    await connect(a);assert(await row.count()===1&&await cloud.locator('[data-op="platform-filter"]').count()===1,'One verified account should show only its own chip and rows');
    await row.click();const pending=await last('detail');
    assert(pending.value.accountKey===a&&(await L('#list-results').textContent()).includes('原号缓存'),'Same owner did not get scoped cache and request');
    await connect(b);await p.waitForFunction(()=>location.hash==='#library');
    assert(await row.count()===0,'Second account inherited the first account index');
    await reply('public-catalog',{request:pending.request,tracks:[{id:'late-item',title:'迟到曲目',kind:'netease'}]});
    const cached=await p.evaluate(key=>JSON.parse(localStorage.getItem('tingyu:cloudcache:v1'))[key].tracks[0].id,`account:netease:${a}:playlist:301`);
    assert(cached==='same-account-cache','Late request rewrote another account cache');
    const result={...(await last('sync')),rows:[{id:'301',title:'错归属歌单',count:3}]};
    await reply('account-playlists',{...result,accountKey:a});
    assert(await row.count()===0&&(await cloud.textContent()).includes('未能确认'),'Reply from another owner was trusted');
    await cloud.locator('[data-op="platform-sync"]').click();
    await reply('account-playlists',{...(await last('sync')),accountKey:b,rows:[{id:'301',title:'新号歌单',count:3}]});
    assert((await row.textContent()).includes('新号歌单'),'Current owner reply did not display');
    await row.click();assert((await last('detail')).value.accountKey===b&&await L('#list-results .pl-song').count()===0,'New owner should not read old detail cache');
    await connect(null);await p.waitForFunction(()=>location.hash==='#library');
    assert(await cloud.count()===0&&await p.evaluate(()=>JSON.parse(localStorage.getItem('tingyu:library:v1')).playlists.some(list=>list.id==='local-owned')),'Disconnect must hide cloud without deleting local playlists');
    return {viewport:'390×844',verified:['connected chips','same-owner cache','late/wrong owner rejected','outward-private route closed','local playlists retained']};
  }finally{await context.close();}
}
