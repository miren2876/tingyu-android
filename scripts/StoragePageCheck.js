// On the loopback production-assets preview, pass a Playwright page and that origin.
async (page, origin) => {
  if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(origin)) throw Error('Use the local WebView-assets preview origin.');
  const p=await page.context().newPage(), get=selector=>p.locator(selector);
  const assert=(ok,message)=>{if(!ok)throw Error(message);};
  try {
    await p.setViewportSize({width:390,height:844});
    await p.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort());
    await p.addInitScript(origin=>{
      if(location.origin!==origin)return;
      window.qa={cache:{audio:7340032,covers:2097152,offline:1048576,limitMb:1536,audioCount:42},limits:[],blocked:[]};
      addEventListener('securitypolicyviolation',event=>qa.blocked.push(event.violatedDirective));
      window.TingyuNative={catalog:()=> '[]',player:()=>'{"status":"idle"}',accountState:()=> '{}',theme(){},
        cacheStats:()=>JSON.stringify(qa.cache),setCacheLimit:value=>{qa.limits.push(value);qa.cache.limitMb=value;}};
    },origin);
    const open=async()=>{
      await p.goto(`${origin}/index.html#settings`);
      await get('a[href="#storage"]').click();
      await get('.storage-total').waitFor();
    };
    await open();
    const total=get('.storage-total strong'),slider=get('[data-cache-limit]'),number=get('[data-cache-limit-input]'),label=get('[data-cache-limit-value]');
    const proportions=await p.evaluate(()=>{
      const width=document.querySelector('.storage-bar').getBoundingClientRect().width;
      return [...document.querySelectorAll('.storage-seg')].map(segment=>Math.round(segment.getBoundingClientRect().width*100/width));
    });
    assert(await total.textContent()==='10 MB'&&proportions.join(',')==='70,20,10','Totals or widths do not match native byte counts.');
    assert(await slider.inputValue()==='1536'&&await number.inputValue()==='1536','Non-round saved limit was rounded away.');
    await slider.evaluate(input=>{input.value='800';input.dispatchEvent(new Event('input',{bubbles:true}));});
    assert(await number.inputValue()==='800'&&await label.textContent()==='800 MB'&&await p.evaluate(()=>!qa.limits.length),'Preview writes early or loses the matching numeric value.');
    await slider.dispatchEvent('change');
    await number.evaluate(input=>{input.value='0';input.dispatchEvent(new Event('change',{bubbles:true}));});
    assert(await p.evaluate(()=>qa.limits.join(',')==='800,0')&&await label.textContent()==='不限制'&&await slider.inputValue()==='0','Settled limit or unlimited state was not persisted.');
    await number.evaluate(input=>{input.value='';input.dispatchEvent(new Event('change',{bubbles:true}));});
    assert(await p.evaluate(()=>qa.limits.length===2)&&await number.inputValue()==='0','Blank entry must not change the native preference.');
    await p.evaluate(()=>qa.cache={audio:0,covers:0,offline:0,limitMb:0});
    await open();
    assert(await total.textContent()==='0 B'&&!await get('.storage-seg').count(),'Real zero did not show an empty bar.');
    await p.evaluate(()=>qa.cache={});
    await open();
    assert(await total.textContent()==='—'&&await slider.isDisabled(),'Unavailable stats looked like zero or an available limit.');
    assert(await p.evaluate(()=>!qa.blocked.some(value=>value.startsWith('style'))&&!document.querySelector('.storage-card [style]')),'Storage page tried to bypass the WebView style policy.');
    return {viewport:'390×844',proportions};
  } finally { await p.close(); }
}
