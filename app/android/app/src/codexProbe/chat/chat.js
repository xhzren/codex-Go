(() => {
'use strict';
const el=id=>document.getElementById(id);
const make=(tag,cls='',text='')=>{const n=document.createElement(tag);n.className=cls;n.textContent=text;return n};
const send=(action,data={})=>window.Native.post(JSON.stringify({action,...data}));
const paths={
shield:'M12 2 4 5v6c0 5 3.5 8.5 8 11 4.5-2.5 8-6 8-11V5zM8.5 11.5l2.5 2.5 4.5-5',
back:'M20 12H4m7-7-7 7 7 7',doc:'M5 3h9l5 5v13H5zM14 3v6h5M9 13h6M9 17h4',
import:'M12 3v12m-5-5 5 5 5-5M4 15v5h16v-5',export:'M12 16V3m-5 5 5-5 5 5M4 15v5h16v-5',
check:'M4 13l5 5L20 6',
menu:'M3 6h18M3 12h12M3 18h16',new:'M12 4H6a3 3 0 0 0-3 3v11a3 3 0 0 0 3 3h11a3 3 0 0 0 3-3v-6 M10 14l1-4 8-8 3 3-8 8z',
dots:'M5 11a1 1 0 1 1 0 2 1 1 0 1 1 0-2 M12 11a1 1 0 1 1 0 2 1 1 0 1 1 0-2 M19 11a1 1 0 1 1 0 2 1 1 0 1 1 0-2',
folder:'M2 7V5a1 1 0 0 1 1-1h6l3 3h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7M2 10h20',
terminal:'M4 6l6 6-6 6m9 0h7',code:'M7 6l-5 6 5 6m10-12 5 6-5 6M14 3l-4 18',
close:'M6 6l12 12M6 18 18 6',plus:'M5 12h14M12 5v14',up:'M12 20V4m-7 7 7-7 7 7',down:'M12 4v16m-7-7 7 7 7-7',
corner:'M6 18 18 6M6 6h12v12',stop:'M6 6h12v12H6z',search:'M17 10.5a6.5 6.5 0 1 0-13 0 6.5 6.5 0 1 0 13 0M15 15l6 6',
copy:'M9 9h11v12H9zM15 5V3H4v12h1',gear:'M4 7h3m4 0h9M4 17h9m4 0h3M11 7a2 2 0 1 1-4 0 2 2 0 1 1 4 0M17 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
user:'M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0M4 21a8 7 0 0 1 16 0',trash:'M4 6h16m-11 0V3h6v3m-9 0 1 15h10l1-15m-8 5v5m4-5v5',
power:'M12 2v9M6 5a9 9 0 1 0 12 0',restart:'M4 10a8 8 0 1 1 1 7M4 4v6h6'
};
function icon(name){return '<svg viewBox="0 0 24 24" fill="'+(name==='stop'?'currentColor':'none')+'" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="'+paths[name]+'"/></svg>'}
document.querySelectorAll('[data-icon]').forEach(n=>n.innerHTML=icon(n.dataset.icon));
const feed=el('feed'),box=el('messages'),input=el('input'),query=el('query');
let state={busy:true},session='',usage='',stream=null,pinned=true,scrollPending=false,searchTimer,toastTimer,request=0,older='',lastGroup='',pending=null;
const drafts=new Map();
let draftProject='default';
const draftKey=()=>session||'new:'+draftProject;
const md=window.markdownit({html:false,linkify:false,breaks:true});
md.disable(['link','image','autolink','reference']);
function copy(text){send('copy',{text})}
function copyButton(text,title=''){
 const b=make('button','copy'); b.setAttribute('aria-label','复制');
 b.innerHTML=icon('copy')+title;b.onclick=()=>copy(text);return b
}
function snippet(lang,code){
 const node=make('div','snippet'),line=make('div','line'),pre=make('pre'),c=make('code');
 line.append(make('span','',lang||'text'),copyButton(code,'复制'));
 const grammar=Object.prototype.hasOwnProperty.call(Prism.languages,lang)&&Prism.languages[lang];
 if(grammar&&code.length<24000){try{c.innerHTML=Prism.highlight(code,grammar,lang)}catch(_){c.textContent=code}}
 else c.textContent=code;
 pre.append(c);node.append(line,pre);return node
}
function markdown(n,text){
 const blocks=[];
 md.renderer.rules.fence=md.renderer.rules.code_block=(tokens,i)=>{
  const t=tokens[i];blocks.push(t);
  return '<div class="fence"></div>'
 };
 try{
  n.innerHTML=md.render(text);
  n.querySelectorAll('.fence').forEach((v,i)=>{
   const t=blocks[i];let l=t.info.trim().split(/\s+/)[0].toLowerCase().slice(0,30);
   if(l==='sh'||l==='shell')l='bash';
   v.replaceWith(snippet(l,t.content.replace(/\n$/,'')))
  })
 }catch(_){n.textContent=text}
}
function assistant(parent){
 const row=make('article'),by=make('div','by'),body=make('div','body liveText');
 by.innerHTML='<span>'+icon('terminal')+'</span>Codex';row.append(by,body);parent.append(row);
 return {by,body}
}
function finish(row,text){
 row.body.className='body';markdown(row.body,text);
 row.by.append(copyButton(text))
}
function command(parent,cmd,out,status){
 const d=make('details'),s=make('summary');
 s.innerHTML=icon('terminal');s.append(make('b','',cmd),make('small','',status));
 d.append(s,snippet('bash',cmd),snippet('输出',out||'暂无输出'));parent.append(d);return d
}
function item(parent,m){
 if(m.role==='user')parent.append(make('div','bubble',m.text));
 if(m.role==='assistant')finish(assistant(parent),m.text);
 if(m.role==='command')command(parent,m.command,m.text,m.status);
 if(m.role==='note')parent.append(make('div','info',m.text))
}
function bottom(force=false){
 el('home').hidden=box.childElementCount>0;
 if(force)pinned=true;
 if(!pinned||scrollPending)return;
 scrollPending=true;requestAnimationFrame(()=>{scrollPending=false;if(pinned)feed.scrollTop=feed.scrollHeight})
}
feed.onscroll=()=>{pinned=feed.scrollHeight-feed.scrollTop-feed.clientHeight<65;el('jump').hidden=pinned};
el('jump').onclick=()=>bottom(true);
window.addEventListener('resize',()=>bottom());
function fit(){
 input.style.height='auto';input.style.height=Math.max(24,input.scrollHeight)+'px';
 el('send').disabled=state.running?state.stopping:state.busy||!input.value.trim()
}
input.oninput=fit;
function submit(){
 if(state.running){send('stop');return}
 if(!state.logged||state.busy||!input.value.trim())return;
 send('send',{text:input.value});el('send').disabled=true
}
el('send').onclick=submit;
input.onkeydown=e=>{if(e.key==='Enter'&&e.ctrlKey&&!e.isComposing&&!state.running){e.preventDefault();submit()}};
document.querySelectorAll('[data-prompt]').forEach(b=>b.onclick=()=>{
 if(!state.logged){el('login').click();return}
 if(state.busy)return;
 input.value=b.dataset.prompt;fit();input.focus()
});
function setState(s){
 if(state.running&&!s.running&&pending){
  pending.querySelector('small').textContent='已结束';pending=null
 }
 state=s;
 el('approval').disabled=s.busy||!s.logged;
 if((s.busy||!s.logged)&&el('sheet').classList.contains('approvalSheet'))close();
 el('composer').hidden=!s.logged;el('loginBar').hidden=s.logged;
 el('login').textContent=s.action;el('login').disabled=s.busy;
 el('connection').textContent=s.running?'正在处理':s.logged?'本机已连接':s.online?'等待登录':s.busy?'启动中':'已停止';
 el('app').classList.toggle('live',s.logged);
 el('new').disabled=s.busy||!s.logged;el('fresh').disabled=el('new').disabled;
 el('explain').textContent=s.detail||s.status;
 el('intro').textContent=s.logged?'在本机 Ubuntu 工作区中与 Codex 协作':s.online?'使用 ChatGPT 账号登录，继续你的工作':'手机上的 Ubuntu 工作区';
 el('progress').hidden=!s.logged||!s.busy;
 el('activity').textContent=s.status;
 input.readOnly=!!s.busy&&!s.running;
 el('send').innerHTML=icon(s.running?'stop':'up');el('send').classList.toggle('stop',s.running);
 el('send').setAttribute('aria-label',s.running?'停止':'发送');fit();
 if(s.busy)bottom()
}
function toast(s){
 clearTimeout(toastTimer);el('toast').textContent=s;el('toast').hidden=false;
 toastTimer=setTimeout(()=>el('toast').hidden=true,1900)
}
function close(){
 el('sheet').classList.remove('approvalSheet');
 el('drawer').hidden=el('sheet').hidden=el('shade').hidden=true;clearTimeout(searchTimer);request++;
 query.blur()
}
function overlay(id){close();input.blur();el(id).hidden=false;el('shade').hidden=false}
function sheet(title){overlay('sheet');el('caption').textContent=title;el('options').textContent=''}
function option(label,ic,fn,disabled=false,danger=false){
 const b=make('button','option'+(danger?' danger':''));
 b.innerHTML=icon(ic);b.append(document.createTextNode(label));b.disabled=disabled;
 b.onclick=()=>{close();fn()};el('options').append(b)
}
let approvalMode='ask';
const modes=[
 ['ask','请求批准','兼容终端逐条询问，工作区外操作和联网由 Codex 请求批准。'],
 ['assist','帮我批准','由 Codex 自动审核。兼容终端仅对常用只读命令免确认。'],
 ['full','完全访问权限','允许直接执行命令、联网和修改应用可访问的文件。']
];
function updateApproval(mode){
 const choice=modes.find(v=>v[0]===mode)||modes[0];
 approvalMode=choice[0];
 const button=el('approval');
 button.dataset.mode=approvalMode;
 button.setAttribute('aria-label','审批模式：'+choice[1]);
 el('approvalLabel').textContent=choice[1]
}
function approvalPicker(){
 if(!state.logged||state.busy)return;
 sheet('如何批准 Codex 操作？');
 el('sheet').classList.add('approvalSheet');
 const area=el('options');
 for(const [key,name,description] of modes){
  const b=make('button','modeOption');
  b.dataset.mode=key;b.setAttribute('aria-pressed',String(approvalMode===key));
  const copy=make('span');copy.append(make('b','',name),make('small','',description));
  b.append(copy);
  if(approvalMode===key){const tick=make('i');tick.innerHTML=icon('check');b.append(tick)}
  b.onclick=()=>{close();if(approvalMode!==key&&!state.busy)send('approvalMode',{mode:key})};
  area.append(b)
 }
 const help=make('button','modeHelp','了解更多');
 const detail=make('div','info','仅当前会话有效。新建或切换会话、切换项目和重启后恢复「请求批准」。\n\n「帮我批准」对 Codex 支持的操作使用自动审核，可能使用额外额度。安卓兼容终端单独判断，只自动执行 pwd、ls -la、uname -m、whoami 等限定形式。写入、联网或无法判断的命令仍会询问。\n\n兼容终端不提供项目隔离。允许的命令可能访问其他项目和网络，输出会发送给模型。完全访问不会新增安卓系统权限。');
 detail.hidden=true;
 help.onclick=()=>{detail.hidden=!detail.hidden;help.textContent=detail.hidden?'了解更多':'收起说明';if(!detail.hidden)detail.scrollIntoView({block:'nearest'})};
 area.append(help,detail)
}
el('approval').onclick=approvalPicker;
function settings(){
 sheet('设置');
 el('options').append(make('div','info','Codex Go   ·   v0.4.0-alpha.2\nUbuntu 24.04.5   /   Codex CLI 0.178.0\n'+state.status+'\n'+(usage||state.detail||'')));
 workspace.settings();
 option('模型与用量','code',insights.open,!state.logged);
 option(state.action,'user',()=>send('account'),state.busy,state.logged);
 option('检查终端','terminal',()=>send('check'),!state.online||state.busy);
 option('运行诊断','gear',()=>send('diagnostics'));
 if(state.online){
  option('重启容器','restart',()=>send('restart'),state.busy);
  option('停止容器','power',()=>send('shutdown'),state.busy,true)
 }
}
function choose(t){
 sheet(t.title);
 option('打开会话','folder',()=>send('open',{id:t.id}),state.busy);
 option('重命名','new',()=>send('rename',{id:t.id}),state.busy);
 option('删除会话','trash',()=>send('delete',{id:t.id}),state.busy,true)
}
function list(cursor=''){
 if(!state.logged){el('threads').textContent='登录后查看本机会话';return}
 if(!cursor){el('threads').innerHTML='<div class="empty">正在读取会话…</div>';lastGroup=''}
 send('list',{query:query.value.trim(),cursor,request:++request})
}
function threads(p){
 if(p.request!==request)return;
 const t=el('threads');if(!p.append)t.textContent='';
 const now=new Date();now.setHours(0,0,0,0);
 p.rows.forEach(r=>{
  const d=new Date(r.time*1000),days=(now-d)/86400000;
  const group=days<=0?'今天':days<=1?'昨天':days<=7?'最近 7 天':'更早';
  if(lastGroup!==group){t.append(make('div','group',group));lastGroup=group}
  const row=make('div','thread'+(r.id===session?' selected':'')),b=make('button'),m=make('button','icon');
  b.append(make('b','',r.title));
  b.append(make('small','',d.toLocaleString('zh-CN',{month:'numeric',day:'numeric',hour:'2-digit',minute:'2-digit'})+(r.snippet?' · '+r.snippet:'')));
  b.onclick=()=>{if(state.busy)return toast('请先完成或停止当前任务');close();send('open',{id:r.id})};
  m.innerHTML=icon('dots');m.setAttribute('aria-label','会话操作');m.onclick=()=>choose(r);
  row.append(b,m);t.append(row)
 });
 if(p.next){
  const more=make('button','option','加载更多');more.onclick=()=>{more.remove();list(p.next)};t.append(more)
 }
 if(p.error||!t.childElementCount)t.append(make('div','empty',p.error||(query.value.trim()?'没有匹配的会话':'还没有会话')))
}
function drawer(){overlay('drawer');query.value='';list()}
query.oninput=()=>{request++;el('threads').textContent='';clearTimeout(searchTimer);searchTimer=setTimeout(()=>list(),300)};
el('menu').onclick=el('session').onclick=drawer;
el('more').onclick=el('settings').onclick=settings;
el('new').onclick=el('fresh').onclick=()=>{close();send('new')};
el('login').onclick=()=>send('account');
el('shade').onclick=el('closeDrawer').onclick=el('dismiss').onclick=close;
el('notice').querySelector('button').onclick=()=>el('notice').hidden=true;
el('earlier').onclick=()=>{el('earlier').disabled=true;send('older',{id:session,cursor:older})};
let x=0,y=0;
document.addEventListener('touchstart',e=>{x=e.touches[0].clientX;y=e.touches[0].clientY},{passive:true});
document.addEventListener('touchend',e=>{
 if(!el('desk').hidden||!el('insights').hidden)return;
 const dx=e.changedTouches[0].clientX-x;
 if(Math.abs(e.changedTouches[0].clientY-y)>55)return;
 if(!el('drawer').hidden&&dx< -65)close();
 else if(el('shade').hidden&&x<32&&dx>75)drawer()
},{passive:true});
const workspace=workspacePanel({el,make,send,icon,toast,close,option,state:()=>state});
const insights=usagePanel({el,make,send,close,state:()=>state,toast,icon});
window.backPanel=()=>{if(insights.back()||workspace.back())return true;if(el('shade').hidden)return false;close();return true};
window.receive=(event,p)=>{
 switch(event){
 case 'approvalMode':updateApproval(p.mode);break;
 case 'limits':case 'catalog':case 'meter':case 'modelInfo':insights.receive(event,p);break;
 case 'projects':draftProject=p.id;workspace.receive(event,p);break;
 case 'storage':case 'fileBusy':case 'files':workspace.receive(event,p);break;
 case 'state':setState(p);workspace.update();insights.receive(event,p);break;
 case 'toast':toast(p.text);break;
 case 'notice':el('noticeText').textContent=p.text;el('notice').hidden=false;break;
 case 'threads':threads(p);break;
 case 'clear':
  if(p.forget){drafts.clear();el('threads').textContent='';el('options').textContent='';query.value='';close()}else if(session||p.id||p.project)drafts.set(draftKey(),input.value);else drafts.delete(draftKey());
  if(p.project)draftProject=p.project;
  session=p.id||'';input.value=drafts.get(draftKey())||'';fit();usage='';insights.receive(event,p);
  el('title').textContent=p.title||'Codex Go';stream=null;pending=null;box.textContent='';
  el('earlier').hidden=true;el('noticeText').textContent='';el('notice').hidden=true;el('jump').hidden=true;bottom(true);break;
 case 'title':if(!session)drafts.delete(draftKey());session=p.id;el('title').textContent=p.title;break;
 case 'forget':drafts.delete(p.id);break;
 case 'history':{
  const h=feed.scrollHeight,at=feed.scrollTop;
  const fragment=document.createDocumentFragment();p.rows.forEach(m=>item(fragment,m));box.prepend(fragment);
  older=p.next;el('earlier').hidden=!older;el('earlier').disabled=false;el('home').hidden=!!box.childElementCount;
  if(p.older)feed.scrollTop=at+feed.scrollHeight-h;else bottom(true);
  break
 }
 case 'olderFailed':el('earlier').disabled=false;break;
 case 'user':input.value='';drafts.delete(session);fit();item(box,{role:'user',text:p.text});bottom(true);break;
 case 'delta':
  if(!stream)stream=assistant(box);stream.body.append(document.createTextNode(p.text));bottom();break;
 case 'complete':
  if(stream||p.text){const row=stream||assistant(box);finish(row,p.text||row.body.textContent);stream=null;bottom()}
  break;
 case 'command':
  if(pending)pending.remove();
  pending=command(box,p.command,p.output,p.status);if(!p.running)pending=null;bottom();break;
 case 'usage':usage=p.text;el('counter').textContent=p.short;break;
 }
};
send('ready')
})();
