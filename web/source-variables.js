(() => {
  'use strict';
  window.createSourceVariableEditor=({native,scripts,esc,attrs,panel,dialog,content,toast,nextRequest,back})=>{
    let current=null;
    const sheet=()=>dialog.open&&content.querySelector('[data-source-variables]');
    const wrap=(html,form=false)=>`<${form?'form class="dialog-fields source-variable-form"':'div class="dialog-copy"'} data-source-variables>${html}</${form?'form':'div'}>`;
    function open(id){
      const plugin=scripts().find(p=>p.id===id&&p.mode==='musicfree');if(!plugin)return;
      const request=nextRequest();
      current={id,request,plugin};
      panel('插件变量',wrap('<p class="utility-note" role="status">正在读取脚本声明…</p>'));
      try{native.readSourceVariables(id,request);}
      catch{sheet().querySelector('[role=status]').textContent='此版本暂不能读取插件变量。';}
    }
    function receive(name,row){
      const element=sheet();
      if(!element||!current||row.id!==current.id||row.request!==current.request)return;
      if(name==='source-variables-saved'){
        if(!current.saving)return;
        if(row.error){
          current.saving=false;element.querySelector('[type=submit]').disabled=false;
          element.querySelector('[role=status]').textContent=row.error;
        }else{
          const {id}=current;current=null;
          back(id);toast('插件变量已保存。');
        }
        return;
      }
      if(row.error){
        panel('插件变量',wrap(`<p class="utility-note" role="status">${esc(row.error)}</p><div class="utility-actions"><button type="button" class="secondary-btn" ${attrs('source-variables',current.id)}>重新读取</button></div>`));
        return;
      }
      const fields=Array.isArray(row.fields)?row.fields:[];
      if(!fields.length){panel('插件变量',wrap('<p class="utility-note">这个脚本没有声明可设置的变量，不需要填写。</p>'));return;}
      const {id,request,plugin}=current;
      const header=`<p class="source-vars-plugin">${esc(plugin.name)} · MusicFree</p><p class="utility-note source-vars-note">可选。变量只交给当前脚本；脚本能自行使用这些值，请只为信任的音源填写。</p>`;
      const rows=fields.map((f,i)=>`<div class="source-var-field"><label for="source-var-${i}"><strong>${esc(f.name||f.key)}</strong>${f.hint||f.name?`<small>${esc(f.hint||f.key)}</small>`:''}</label><input id="source-var-${i}" name="var-${i}" type="password" autocomplete="off" autocapitalize="off" spellcheck="false" maxlength="8192" placeholder="${f.configured?'已设置 · 输入新值以替换':'选填 · 未设置'}">${f.configured?`<label class="source-var-clear"><input name="clear-${i}" type="checkbox">保存时清除此项</label>`:''}</div>`).join('');
      panel('插件变量',wrap(`${header}<div class="source-list">${rows}</div><p class="utility-note source-vars-note">留空保留现有值。同一插件更新后，仍声明的变量会保留。</p><p class="source-vars-status" role="status" aria-live="polite"></p><button class="primary-btn" type="submit">保存变量</button>`,true),form=>{
        if(current?.saving)return;
        const patch=Object.create(null);
        for(const [i,field] of fields.entries()){
          if(form.has(`clear-${i}`))patch[field.key]=null;
          else{const value=String(form.get(`var-${i}`)||'');if(value)patch[field.key]=value;}
        }
        const view=sheet();if(!view||!current)return;
        current.saving=true;view.querySelector('[type=submit]').disabled=true;
        view.querySelector('[role=status]').textContent='正在保存…';
        try{native.saveSourceVariables(id,row.revision,JSON.stringify(patch),request);}
        catch{receive('source-variables-saved',{id,request,error:'保存未完成，请重试。'});}
      });
    }
    dialog.addEventListener('close',()=>{
      if(dialog.open)return;
      const element=content.querySelector('[data-source-variables]');
      if(element){element.remove();current=null;}
    });
    return {open,receive};
  };
})();
