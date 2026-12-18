// Only aggregate counters enter this panel. No prompts, file paths or terminal output are retained here.
function usagePanel(controls){
 'use strict';
 const {el,make,send,close,state,toast}=controls;
 const panel=el('insights'),body=el('statsBody'),counter=el('counter');
 const tasks=[
  '请只回复 CODEX_OK，不调用工具。',
  '请只复述你上一条回复，不调用工具。',
  '请在当前工作目录实际执行一次 pwd，只返回结果，不读取文件。'
 ];
 const labels={minimal:'极低',low:'低',medium:'中',high:'高',xhigh:'极高',max:'最大',ultra:'超高',persistent:'持续',none:'无'};
 const statuses={completed:'已完成',failed:'失败',interrupted:'已停止',running:'进行中'};
 const level=v=>v?(labels[v]?labels[v]+' · '+v:v):'默认';
 const num=n=>n==null?'—':n.toLocaleString('zh-CN');
 const stamp=n=>new Date(n).toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit',second:'2-digit'});
 const sumKeys=['input','cached','output','reasoning','total'];
 const blank=()=>({input:0,cached:0,output:0,reasoning:0,total:0});
 let selected={},catalog=[],loading=false,modelsLoading=false,gotModels=false,limits=null,failed=false;
 let before=null,after=null,marking='',desktop={},tab='overview',current=null,turns=[],total=null,series=0;
 function btn(text,fn,cls='lite'){
  const b=make('button',cls,text);b.onclick=fn;return b
 }
 function row(parent,title,action){
  const r=make('div','statRow');r.append(make('b','',title));
  if(action)r.append(action);parent.append(r);return r
 }
 function card(){const n=make('div','statCard');body.append(n);return n}
 function hint(n,text){n.append(make('div','statHint',text))}
 function windowLabel(w){
  const mins=w.minutes;
  const time=mins?(mins%1440===0?mins/1440+' 天':mins%60===0?mins/60+' 小时':mins+' 分钟'):(w.kind==='primary'?'主要窗口':'次要窗口');
  return (w.bucket==='codex'?'Codex':w.bucket)+' · '+time
 }
 const key=w=>JSON.stringify([w.bucket,w.kind,w.minutes]);
 function delta(w){
  if(!after)return null;
  const end=after.windows.find(x=>key(x)===key(w));
  if(!end||!w.reset||end.reset!==w.reset||w.reset*1000<=after.time||end.used<w.used)return null;
  return end.used-w.used
 }
 function readLimits(mode=''){
  if(loading||!state().logged)return;
  marking=mode;loading=true;failed=false;send('limits');render()
 }
 function quota(){
  const n=card(),refresh=btn(loading?'查询中…':'刷新',()=>readLimits());
  refresh.disabled=loading;refresh.id='refreshLimits';
  row(n,'账号额度',refresh);
  if(limits){
   if(limits.allowed===false)hint(n,'服务端提示常规用量当前不可用。');
   for(const w of limits.windows){
    const remaining=Math.max(0,100-w.used);
    const r=row(n,windowLabel(w),make('strong','',remaining+'% 剩余'));
    r.classList.add('quotaLine');
    const track=make('div','quotaBar'),bar=make('div',remaining<15?'low':'');
    bar.style.width=Math.min(100,remaining)+'%';track.append(bar);n.append(track);
    hint(n,'已用 '+w.used+'%'+(w.reset?'   ·   '+stamp(1000*w.reset)+' 重置':'   ·   重置时间未提供'))
   }
   hint(n,'账号快照 '+stamp(limits.time)+'，所有设备共用。')
  }
  if(failed)hint(n,'本次未取得额度窗口。'+(limits?'保留上次快照，':'')+'请稍后重试。');
  else if(!limits)hint(n,loading?'正在向 Codex 查询…':'点刷新读取官方账号数据。不会发送聊天消息。');
 }
 function modelSettings(){
  const n=card();
  const button=btn('调整',()=>{tab='models';loadModels();render()});button.id='adjustModel';
  row(n,selected.pending?'下次发送设置':'模型与推理',button);
  n.append(make('div','modelValue',(selected.model||'Codex 默认')+'   ·   '+level(selected.effort)))
 }
 function loadModels(){
  if(!gotModels&&!modelsLoading){modelsLoading=true;send('models')}
 }
 function modelList(){
  const n=card();
  row(n,'模型与推理强度',btn('返回',()=>{tab='overview';render()}));
  if(!catalog.length){
   hint(n,modelsLoading?'读取 Codex 可用模型…':'未取得模型列表，仍可按原设置聊天。');
   if(!modelsLoading)n.append(btn('重试',()=>{gotModels=false;loadModels();render()}));
   return
  }
  function select(title,id){
   const label=make('label','pick',title),field=make('select');field.id=id;
   label.append(field);n.append(label);return field
  }
  const m=select('模型','selectModel'),e=select('推理强度','selectEffort');
  for(const v of catalog)m.add(new Option(v.name,v.name));
  const initial=catalog.find(v=>v.name===selected.model)||catalog.find(v=>v.default)||catalog[0];
  m.value=initial.name;
  function levels(){
   const v=catalog.find(v=>v.name===m.value);
   e.textContent='';
   for(const x of v.levels)e.add(new Option(level(x),x));
   e.value=(m.value===selected.model&&v.levels.includes(selected.effort))?selected.effort:
    v.levels.includes(v.level)?v.level:v.levels[0]
  }
  m.onchange=levels;levels();
  hint(n,'只显示 CLI 返回的选项。设置在当前会话下次发送时应用，可能影响用量。新会话沿用 Codex 默认值。');
  function apply(model,effort){
   if(state().busy)return toast('请先结束当前任务');
   send('chooseModel',{model,effort});tab='overview';render()
  }
  const save=btn('应用到当前会话',()=>apply(m.value,e.value),'primary wide');save.id='applyModel';
  save.disabled=state().busy;n.append(save);
  if(selected.pending)n.append(btn('取消待应用设置',()=>apply('',''),'lite wide'))
 }
 function stats(n,values){
  const grid=make('div','metrics');
  for(const [key,title] of [['input','输入'],['cached','其中缓存'],['output','输出'],['reasoning','其中推理']]){
   const block=make('div');block.append(make('small','',title),make('b','',num(values&&values[key])));grid.append(block)
  }
  n.append(grid)
 }
 const tools=t=>'终端执行 '+t.runs+' 次 · 成功 '+t.ok+' · 拒绝 '+t.denied+(t.exit!=null?' · 最近退出 '+t.exit:'');
 function history(){
  const n=card();row(n,'会话累计',make('strong','',num(total&&total.total)+' tokens'));stats(n,total);
  hint(n,'缓存已计入输入，推理已计入输出。Token 数无法直接换算为额度。');
  if(!turns.length){hint(n,'从本次打开会话后开始记录每轮用量。');return}
  const r=card();row(r,'最近发送',make('span','statHint',series+' 轮'));
  turns.forEach((t,i)=>{
   const d=make('details','turnStats'),s=make('summary');
   s.append(make('b','','第 '+t.index+' 轮 · '+(statuses[t.status]||'结束')),make('span','',t.updates?num(t.counts.total)+' tokens':'暂无统计'));
   d.append(s);d.open=i===0;
   hint(d,(t.model||'默认模型')+' · '+level(t.effort)+(t.reroute?' · 实际转至 '+t.reroute:''));
   stats(d,t.updates?t.counts:null);
   hint(d,'用量更新 '+t.updates+' 次'+(t.ms!=null?' · '+(t.ms/1000).toFixed(1)+' 秒':'')+'\n'+tools(t));
   r.append(d)
  });
  hint(r,'最多显示最近 20 轮。用量更新数不等于网络请求数，重试可能不可见。')
 }
 function compare(){
  const n=card();
  row(n,'同账号对照',make('span','statHint','按剩余百分比'));
  hint(n,'两端使用同一账号、模型、推理强度和相同项目。分别开新会话，依次测试，期间暂停其他设备的任务。');
  hint(n,'在新会话里先记手机起点，再逐条复制并手动发送下面的任务，完成后记终点。切换会话或重启会清空对照记录。');
  const line=make('div','checkpoint');
  const a=btn(marking==='start'?'读取中…':before?'重记起点':'记录起点',()=>readLimits('start'));
  const b=btn(marking==='end'?'读取中…':'记录终点',()=>readLimits('end'));
  a.id='startSample';b.id='endSample';a.disabled=loading||state().busy;b.disabled=a.disabled||!before;
  line.append(a,b);n.append(line);
  if(failed)hint(n,'未取得新快照，原记录保持不变。');
  if(before)hint(n,'起点 '+stamp(before.time)+(after?'\n终点 '+stamp(after.time):' · 等待终点'));
  if(before&&after){
   for(const w of before.windows){
    const c=card(),v=delta(w);
    row(c,windowLabel(w));
    if(v==null){hint(c,'窗口变化、缺少重置时间或用量回退，无法比较。');continue}
    hint(c,'手机剩余 '+(100-w.used)+'% → '+(100-w.used-v)+'% · 下降 '+v+' 个百分点');
    if(!desktop[key(w)])desktop[key(w)]=['',''];
    const fields=make('div','checkpoint'),result=make('div','statHint');
    function show(){
     const [l,r]=desktop[key(w)];
     const diff=Number(l)-Number(r);
     result.textContent=[l,r].every(x=>x!==''&&Number.isFinite(+x)&&+x>=0&&+x<=100)&&diff>=0?
      '电脑下降 '+Number(diff.toFixed(2))+' 个百分点 · 手机减电脑 '+Number((v-diff).toFixed(2))+' 个百分点':
      '请输入电脑同一窗口测试前后的剩余额度（0–100）。'
    }
    for(let i=0;i<2;i++){
     const input=make('input');input.type='number';input.min='0';input.max='100';input.inputMode='decimal';
     input.placeholder=i?'电脑结束 %':'电脑开始 %';input.setAttribute('aria-label',input.placeholder);
     input.value=desktop[key(w)][i];
     input.oninput=()=>{desktop[key(w)][i]=input.value;show()};fields.append(input)
    }
    show();c.append(fields,result)
   }
  }
  const t=card();row(t,'共用测试任务');
  tasks.forEach((text,i)=>{
   const b=btn('复制',()=>send('copy',{text}));const r=row(t,(i+1)+'. '+text,b);r.classList.add('taskRow')
  });
  hint(t,'电脑端用相同任务，记录官方用量页或 /status 中同一窗口的剩余百分比。真实发送会使用额度，跨重置请重测。百分比有取整和延迟，差值为 0 也不能证明消耗相同。')
 }
 function report(){
  const lines=['Codex Go 0.4.0-alpha.1 · CLI 0.178.0','本次打开后发送 '+series+' 轮，列出最近 '+turns.length+' 轮'];
  for(const t of [...turns].reverse()){
   lines.push('#'+t.index+' '+(t.model||'默认')+' / '+(t.effort||'默认')+(t.reroute?' → '+t.reroute:'')+' '+t.status+
    (t.ms!=null?' '+t.ms+' ms':'')+' · 用量更新 '+t.updates+' 次 · '+tools(t));
   if(t.updates)lines.push('输入 '+t.counts.input+' 其中缓存 '+t.counts.cached+' 输出 '+t.counts.output+' 其中推理 '+t.counts.reasoning)
  }
  if(total)lines.push('会话累计 '+total.total+' tokens');
  if(before&&after){
   lines.push('账号对照 '+stamp(before.time)+' → '+stamp(after.time));
   for(const w of before.windows){
    const v=delta(w),pc=desktop[key(w)];
    lines.push(windowLabel(w)+' 手机变化 '+(v==null?'不可比较':v+' 个百分点')+
     (pc&&pc.every(x=>x!==''&&+x>=0&&+x<=100)&&+pc[0]>=+pc[1]?'，电脑剩余 '+pc.join('% → ')+'%':''))
   }
  }
  lines.push('用量更新非网络请求计数，账号快照可能含其他任务及取整误差。');
  send('copy',{text:lines.join('\n')})
 }
 function render(){
  if(panel.hidden)return;
  const y=body.scrollTop;
  body.textContent='';
  el('overviewTab').classList.toggle('active',tab!=='compare');
  el('compareTab').classList.toggle('active',tab==='compare');
  if(tab==='models')modelList();
  else if(tab==='compare')compare();
  else {quota();modelSettings();history()}
  body.scrollTop=y
 }
 function receive(event,p){
  if(event==='state'){
   if(!panel.hidden&&tab==='compare'){
    el('startSample').disabled=loading||p.busy;
    el('endSample').disabled=loading||p.busy||!before;
   }
   if(el('applyModel'))el('applyModel').disabled=p.busy;
   return
  }
  if(event==='clear'){
   current=total=null;turns=[];series=0;selected={};counter.textContent='用量';
   before=after=null;marking='';desktop={};
   if(p.forget){
    panel.hidden=true;body.textContent='';desktop={};before=after=limits=null;
    catalog=[];loading=modelsLoading=gotModels=failed=false;marking=''
   }
  }
  if(event==='modelInfo')selected=p;
  if(event==='catalog'){modelsLoading=false;gotModels=true;catalog=p.rows}
  if(event==='limits'){
   loading=false;failed=p.failed||!p.windows.length;
   if(!failed){
    limits=p;
    if(marking==='start'){before=p;after=null;desktop={}}
    if(marking==='end'){after=p;desktop={}}
   }
   marking=''
  }
  if(event==='meter'){
   if(p.kind==='start'){
    current={...p,index:++series,counts:blank(),updates:0,runs:0,ok:0,denied:0,status:'running',seen:null};
    turns.unshift(current);turns.length=Math.min(20,turns.length)
   }
   if(p.kind==='usage'){
    total=p.total;
    if(current&&p.last&&current.seen!==total.total&&p.last.total>0){
     current.seen=total.total;current.updates++;
     for(const k of sumKeys)current.counts[k]+=p.last[k]
    }
   }
   if(current&&p.kind==='terminal'){
    if(p.status==='started')current.runs++;
    if(p.status==='denied')current.denied++;
    if(p.status==='exit'){current.exit=p.exit;if(p.exit===0)current.ok++}
   }
   if(current&&p.kind==='reroute')current.reroute=p.model;
   if(current&&p.kind==='finish'){current.status=p.status;current.ms=p.ms;current=null}
  }
  if(event==='meter'&&tab!=='overview')return;
  if(event==='limits'&&tab==='models')return;
  if(event==='catalog'&&tab!=='models')return;
  render()
 }
 function open(){
  if(!state().logged)return;
  close();el('input').blur();tab=before&&!after?'compare':'overview';panel.hidden=false;render();body.scrollTop=0
 }
 function back(){
  if(panel.hidden)return false;
  if(tab==='models'){tab='overview';render()}else panel.hidden=true;
  return true
 }
 el('statsClose').onclick=()=>panel.hidden=true;
 el('copySummary').onclick=report;
 el('overviewTab').onclick=()=>{tab='overview';render();body.scrollTop=0};
 el('compareTab').onclick=()=>{tab='compare';render();body.scrollTop=0};
 counter.onclick=open;
 return {open,back,receive}
}
