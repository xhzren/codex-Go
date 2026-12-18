function workspacePanel(controls){
 'use strict';
 const {el,make,send,icon,toast,close,option,state}=controls;
 let project={id:'default',label:'默认项目',cwd:'/root/project',rows:[]};
 let path='',mode='',busy=false,doc=null,original='',pendingExit=false;
 const desk=el('desk'),entries=el('entries'),tools=el('tools'),editor=el('editor'),foot=el('deskFoot');
 const dirty=()=>doc&&editor.value!==original;
 const parent=()=>path.split('/').slice(0,-1).join('/');
 const size=n=>n==null?'—':n<1024?n+' B':n<1048576?(n/1024).toFixed(1)+' KiB':
     n<1073741824?(n/1048576).toFixed(1)+' MiB':(n/1073741824).toFixed(2)+' GiB';
 function action(op,extra={}){
  if(busy||state().busy)return toast('请等待当前操作结束');
  send('workspace',{project:project.id,path,op,...extra})
 }
 function update(){
  const label=project.label;
  el('currentProject').textContent=el('projectLabel').textContent=label;
  if(state().logged)el('intro').textContent=label+'   ·   本机 Ubuntu 工作区';
  if(!state().busy&&state().logged)el('connection').textContent='本机已连接 · '+label
 }
 function settings(){
  const info=make('div','capacity','正在计算存储用量…');
  info.id='capacity';el('options').append(info);
  send('workspace',{op:'storage'});
  option('项目与文件','folder',()=>open('projects'),state().busy||!project.installed)
 }
 function button(label,ic,fn,cls=''){
  const b=make('button',cls);
  b.innerHTML=icon(ic);b.setAttribute('aria-label',label);
  if(!cls.includes('icon'))b.append(document.createTextNode(label));
  b.onclick=fn;return b
 }
 function row(title,detail,ic,select,aux,selected=false){
  const r=make('div','entry'+(selected?' chosen':''));
  const b=button(title,ic,select,'entryMain iconOnly');
  const text=make('span');text.append(make('b','',title),make('small','',detail));
  b.append(text);r.append(b);
  if(!select)b.disabled=true;
  if(aux)r.append(aux);
  entries.append(r)
 }
 function view(next){
  mode=next;
  const edit=next==='editor',projects=next==='projects';
  el('tabs').hidden=tools.hidden=entries.hidden=edit;
  el('save').hidden=editor.hidden=!edit;
  el('discard').hidden=true;
  el('projectTab').classList.toggle('active',projects);
  el('fileTab').classList.toggle('active',!projects);
  el('deskTitle').textContent=edit?doc.file:projects?'项目管理':project.label;
  el('pathbar').textContent=project.cwd+(path?'/'+path:'');
  entries.textContent=tools.textContent=foot.textContent='';
  if(!edit){doc=null;editor.value=original=''}
 }
 function projects(){
  path='';view('projects');
  tools.append(button('新建项目','plus',()=>action('createProject'),'primary'));
  for(const t of project.rows){
   const selected=t.id===project.id;
   row(t.label,t.cwd,selected?'check':'folder',()=>{
    if(selected)open('files');else action('select',{id:t.id})
   },button('重命名项目','new',()=>action('renameProject',{id:t.id}),'icon'),selected)
  }
  foot.textContent='点击项目切换会话，点右侧图标修改名称'
 }
 function browse(dir='',offset=0){action('list',{path:dir,offset})}
 function listing(p){
  if(!p.offset){
   path=p.path;view('files');
   tools.append(button('文件','plus',()=>action('file')),button('文件夹','folder',()=>action('dir')),
    button('导入','import',()=>action('import')),button('导出','export',()=>action('export')));
   if(path)row('上一级',parent()||project.label,'back',()=>browse(parent()));
   if(!p.count)entries.append(make('div','empty','这里还没有文件。新建文件或从手机导入。'))
  }
  const more=el('loadFiles');if(more)more.remove();
  for(const e of p.rows){
   const dir=e.kind==='dir',skip=e.kind==='skip';
   row(e.name,skip?'链接或特殊项 · 已跳过':dir?'文件夹':size(e.size),dir?'folder':'doc',
    skip?null:()=>dir?browse(path?path+'/'+e.name:e.name):action('read',{name:e.name}),
    skip?null:button('删除 '+e.name,'trash',()=>action('remove',{name:e.name,kind:e.kind}),'icon deleteEntry'))
  }
  const next=p.offset+p.rows.length;
  if(next<p.count){
   const more=button('加载更多','down',()=>browse(path,next),'option');more.id='loadFiles';entries.append(more)
  }
  foot.textContent=p.count+' 项   ·   导出包含整个项目，含隐藏文件'
 }
 function open(target){
  if(!project.installed)return toast('请先启动容器完成安装');
  if(state().busy||busy)return toast('请先完成或停止当前任务');
  close();el('input').blur();desk.hidden=false;
  if(target==='projects')projects();
  else {path='';view('files');entries.append(make('div','empty','正在读取…'));browse()}
 }
 function leave(exit){
  if(busy)return;
  if(dirty()){
   pendingExit=exit;el('discard').hidden=false;return
  }
  if(!exit&&mode==='editor'){el('discard').hidden=true;return browse(path)}
  if(!exit&&mode==='files'&&path)return browse(parent());
  desk.hidden=true;view('');path=''
 }
 function editState(){
  el('save').disabled=busy||!dirty();
  editor.readOnly=busy;
  if(doc)foot.textContent=(dirty()?'未保存':'已保存')+'   ·   UTF-8   ·   '+editor.value.split('\n').length+' 行'
 }
 function receive(event,p){
  if(event==='projects'){
   const changed=p.id!==project.id;project=p;update();
   if(changed){desk.hidden=true;view('');path='';close()}
   else if(mode==='projects')projects();
   return
  }
  if(event==='storage'){
   const info=el('capacity');
   if(info)info.textContent=(state().online?'容器运行中':state().busy?'正在启动':'容器已停止')+
    '   ·   设备可用 '+size(p.free)+'\n当前项目 '+size(p.project)+'   ·   容器总计 '+size(p.ubuntu);
   return
  }
  if(event==='fileBusy'){
   busy=p.value;desk.classList.toggle('working',busy);editState();return
  }
  if(p.message)toast(p.message);
  if(desk.hidden)return;
  if(p.file){
   doc=p;path=p.path;view('editor');
   editor.value=p.text;original=editor.value;editor.scrollTop=0;editor.scrollLeft=0;editState()
  }else if(p.rows)listing(p)
 }
 el('save').onclick=()=>action('save',{name:doc.file,text:editor.value,revision:doc.revision});
 editor.oninput=editState;
 el('keep').onclick=()=>el('discard').hidden=true;
 el('drop').onclick=()=>{editor.value=original;leave(pendingExit)};
 el('deskBack').onclick=()=>leave(false);
 el('deskClose').onclick=()=>leave(true);
 el('switcher').onclick=()=>open('projects');
 el('browse').onclick=el('location').onclick=()=>open('files');
 el('projectTab').onclick=projects;
 el('fileTab').onclick=()=>browse();
 return {update,settings,receive,back(){
  if(desk.hidden)return false;
  if(!el('discard').hidden)el('discard').hidden=true;else leave(false);
  return true
 }}
}
