// Playwright page fixture. Serve web/ at http://127.0.0.1:8932 before running.
async (page, origin = 'http://127.0.0.1:8932') => {
  const owner='11111111-1111-3111-8111-111111111111';
  const scopedCache=`account:netease:${owner}:playlist:301`;
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.setViewportSize({width:390,height:844});
  await page.addInitScript(({origin,owner,scopedCache}) => {
    const key = 'tingyu:library:v1', cache = 'tingyu:cloudcache:v1';
    window.songs = (len,start=1) => Array.from({length:len},(_,index)=>({
      id:(start+index).toString(16).padStart(32,'0'),kind:'netease',title:`曲目 ${start+index}`,artist:'验收',duration:30000
    }));
    if(location.origin!==origin)return;
    if(!sessionStorage.getItem('tingyu:playlist-check:seeded')){
      localStorage.setItem(key,JSON.stringify({platformPlaylistOwners:{netease:owner},platformLists:{netease:[{id:'301',title:'歌单 A',count:509},{id:'302',title:'歌单 B',count:67}]}}));
      localStorage.setItem(cache,JSON.stringify({[scopedCache]:{tracks:songs(20),skipped:489}}));
      sessionStorage.setItem('tingyu:playlist-check:seeded','1');
    }
    window.calls=[]; window.cached=[];window.starts=[];
    window.deliver=(request,tracks,extra={})=>tingyuEvent('public-catalog',JSON.stringify({request,tracks,...extra}));
    window.TingyuNative={catalog:()=> '[]',player:()=> '{"status":"idle","queue":[]}',accountState:()=>JSON.stringify({netease:{stored:true,connected:true,accountKey:owner}}),theme:()=>{},
      stageCachedPlaylist:text=>cached.push(JSON.parse(text).map(t=>t.id)),
      publicCatalog:(kind,value,request)=>calls.push({kind, value, request}),
      play:(text,id)=>{starts.push({ids:JSON.parse(text),id});return cached.some(list=>list.includes(id));}};
  },{origin,owner,scopedCache});
  const assert=(ok,why)=>{if(!ok)throw Error(why);};
  const open=id=>page.locator(`[data-op="platform-open"][data-value="netease:${id}"]`).click({timeout:3000});
  const bringTop=()=>page.evaluate(()=>window.scrollTo(0,0));
  const requestAt=i=>page.evaluate(i=>calls[i],i);
  const response=(request,n,extra={})=>page.evaluate(({request,n,extra})=>deliver(request,songs(n),extra),{request,n,extra});
  const count=()=>page.locator('#list-results .pl-song').count();
  const drag=(end,dy=120)=>page.evaluate(({end,dy})=>{
    const target=document.querySelector('.playlist-heading');
    const dispatch=(type,y)=>{
      const point=new Touch({identifier:9,target,clientX:190,clientY:y});
      target.dispatchEvent(new TouchEvent(type,{bubbles:true,cancelable:true,changedTouches:[point],touches:/end|cancel/.test(type)?[]:[point]}));
    };
    const header=document.querySelector('.playlist-page .subheader');
    const before=header.getBoundingClientRect().top;
    dispatch('touchstart',140);dispatch('touchmove',140+dy);
    const slot=document.querySelector('.pull-slot');
    const state={before,after:header.getBoundingClientRect().top,text:slot?.querySelector('.pull-label').textContent,position:slot&&getComputedStyle(slot).position};
    dispatch(end,140+dy);
    return state;
  },{end,dy});
  await page.goto(`${origin}/index.html#library`);
  await open('301');
  assert(await count()===20,'Cold-start cache was not displayed before the network response');
  assert((await page.evaluate(()=>cached[0]?.length))===20,'Cached rows were not offered to native before refresh');
  let next=await requestAt(0);
  assert(next.kind==='platform-detail'&&JSON.parse(next.value).browse&&JSON.parse(next.value).accountKey===owner,'Opening a cloud list must request browse detail');
  await response(next.request,20,{skipped:489});
  assert(await page.locator('#list-results [role=status]').textContent().then(t=>t.includes('489')),'Incomplete result not shown as partial');
  await bringTop();
  const pull=await drag('touchend');
  assert(pull.text==='松开刷新'&&pull.after-pull.before>50&&pull.position!=='fixed','Pull content must move in the page flow');
  next=await requestAt(1);
  assert(next?.request&&JSON.parse(next.value).id==='301','Pull must make exactly one new request for the current playlist');
  assert(await count()===20,'Pending refresh erased the list');
  assert(await page.locator('.pull-slot.is-loading').count()===1,'Refresh state must wait on the response');
  await response(next.request,509);
  assert(await count()===509,'Refresh did not replace the partial list with all 509 rows');
  assert(await page.evaluate(key=>JSON.parse(localStorage.getItem('tingyu:cloudcache:v1'))[key].tracks.length,scopedCache)===509,'New list not persisted');
  await bringTop();
  await drag('touchcancel');
  await drag('touchend',20);
  assert(await page.evaluate(()=>calls.length)===2,'Cancelled/short gesture started a refresh');
  await drag('touchend'); next=await requestAt(2);
  await response(next.request,0,{error:'网络不可用'});
  assert(await count()===509&&(await page.locator('#list-results [role=status]').textContent()).includes('已保留'),'Refresh failure lost previously visible songs');
  await page.goBack();
  await open('301');
  const a=await requestAt(3);
  await page.goBack(); await open('302');
  const b=await requestAt(4);
  await response(a.request,509);
  assert(await page.locator('.playlist-heading h1').textContent()==='歌单 B','Response for A switched or overwrote B');
  await response(b.request,67);
  assert(await count()===67,'Response for B was not applied');
  await page.reload(); await page.goto(`${origin}/index.html#library`); await open('301');
  assert(await count()===509,'Reload did not restore refreshed list');
  const button=page.locator('#list-results [data-op="song"]').first();
  await button.click();
  assert((await page.evaluate(()=>starts[0]?.id))===(await page.evaluate(()=>songs(1)[0].id)),'Cached song ID was not sent intact before the network response');
  assert(await page.evaluate(()=>location.hash)==='#player','Cached item accepted by the bridge did not open the player');
  assert(errors.length===0,errors.join('\n'));
  return {viewport:'390×844', verified:['20 → 509 rows on refresh', 'in-flow indicator', 'cancel/short drag', 'failed refresh keeps 509 rows', 'different lists and request IDs', 'cold cache/selected track bridge']};
}
