(() => {
  function bindQueueSwipe(root) {
    let openRow=null,press=null,swipeClick=null;
    const action=row=>row?.querySelector('.q-swipe-remove');
    function paint(row,open) {
      row.classList.toggle('is-swipe-open',open);
      row.classList.remove('is-swiping');
      row.style.removeProperty('--q-swipe-x');
      const button=action(row);
      button.tabIndex=open?0:-1;
      button.setAttribute('aria-hidden',String(!open));
    }
    function reveal(row) {
      if(openRow&&openRow!==row)paint(openRow,false);
      if(row)paint(row,true);
      openRow=row;
    }
    function finish(commit) {
      const p=press;
      press=null;
      if(!p?.active)return;
      if(commit)swipeClick=p.face;
      if(!p.width)return;
      const opened=p.wasOpen?p.dx<32:p.dx<=-32;
      const show=commit?opened:p.wasOpen;
      paint(p.row,show);
      openRow=show?p.row:null;
    }
    root.addEventListener('pointerdown',event=>{
      if(event.button!==0||event.isPrimary===false)return;
      finish(false);swipeClick=null;
      if(action(openRow)?.contains(event.target))return;
      const face=event.target.closest('.q-row-face'),row=face?.closest('.q-row');
      if(openRow!==row||event.target.closest('.q-grip'))reveal(null);
      const button=action(row);
      if(!face||event.target.closest('.q-grip'))return;
      const width=button&&!button.disabled?button.offsetWidth:0;
      press={id:event.pointerId,face,row,x:event.clientX,y:event.clientY,dx:0,width,wasOpen:row===openRow,active:false};
    });
    root.addEventListener('pointermove',event=>{
      const p=press;
      if(!p||p.id!==event.pointerId||!p.row.isConnected)return;
      const dx=event.clientX-p.x,dy=event.clientY-p.y;
      if(!p.active){
        if(Math.max(Math.abs(dx),Math.abs(dy))<10)return;
        if(Math.abs(dx)<Math.abs(dy)*1.25){swipeClick=p.face;press=null;return;}
        p.active=true;
        p.face.setPointerCapture(event.pointerId);
        if(p.width)p.row.classList.add('is-swiping');
      }
      p.dx=dx;
      const offset=Math.min(0,Math.max(-p.width,(p.wasOpen?-p.width:0)+dx));
      if(p.width)p.row.style.setProperty('--q-swipe-x',`${offset}px`);
      if(event.cancelable)event.preventDefault();
    });
    root.addEventListener('pointerup',event=>{if(press?.id===event.pointerId)finish(true);});
    for(const name of ['pointercancel','lostpointercapture'])root.addEventListener(name,event=>{
      // Touch may transfer implicit capture from the text to the row face.
      if(press?.id===event.pointerId&&(name!=='lostpointercapture'||event.target===press.face))finish(false);
    });
    root.addEventListener('click',event=>{
      const button=event.target.closest('.q-swipe-remove');
      if(button&&button===action(openRow)&&!button.disabled)return;
      const swiped=swipeClick?.contains(event.target);
      swipeClick=null;
      const covered=openRow?.querySelector('.q-row-face').contains(event.target);
      if(!button&&!swiped&&!covered)return;
      if(covered&&!swiped)reveal(null);
      event.preventDefault();
      event.stopImmediatePropagation();
    },true);
    root.addEventListener('keydown',event=>{
      const row=event.target.closest('.q-row'),button=action(row);
      if(!button||button.disabled)return;
      if(event.key==='ArrowLeft'&&event.target.closest('.pl-song-main')){
        event.preventDefault();reveal(row);button.focus({preventScroll:true});
      }else if(row===openRow&&['ArrowRight','Escape'].includes(event.key)){
        event.preventDefault();reveal(null);row.querySelector('.pl-song-main').focus({preventScroll:true});
      }
    });
    return ()=>{finish(false);reveal(null);swipeClick=null;};
  }
  window.bindQueueSwipe=bindQueueSwipe;
})();
