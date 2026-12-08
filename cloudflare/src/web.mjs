// Same-origin browser session. The underlying mobile API remains unchanged.
const cookieName='__Secure-layermesh_web';
const headers={'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','Strict-Transport-Security':'max-age=31536000','Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; manifest-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'",'X-Frame-Options':'DENY'};
function response(body,type='text/html; charset=utf-8',extra={}){return new Response(body,{headers:{...headers,'Content-Type':type,...extra}})}
function error(status,message){return new Response(JSON.stringify({error:message}),{status,headers:{...headers,'Content-Type':'application/json; charset=utf-8'}})}
function sessionCookie(value,age){return cookieName+'='+value+'; Path=/app; Max-Age='+age+'; Secure; HttpOnly; SameSite=Strict'}
export function webPage(){return response('<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"><meta name="theme-color" content="#176c59"><meta name="apple-mobile-web-app-capable" content="yes"><link rel="manifest" href="/app/manifest.webmanifest"><link rel="apple-touch-icon" href="/app/icon.svg"><title>Layer Mesh</title><style>'+css+'</style><script src="/app/client.js" defer></script></head><body><aside><div class="brand"><span class="logo">LM</span><div>Layer Mesh<small>PRINT & MATERIAL</small></div></div><nav id="nav" hidden></nav></aside><main><header><span>Workspace / <b id="crumb">Anmeldung</b></span><button id="theme" type="button" aria-label="Farbschema wechseln">◐</button></header><div id="notice" role="status" hidden></div><section id="content"><p>Layer Mesh wird geladen …</p></section></main></body></html>')}
export function webManifest(){return response(JSON.stringify({name:'Layer Mesh',short_name:'Layer Mesh',id:'/app',start_url:'/app',scope:'/app',display:'standalone',background_color:'#f3f5f6',theme_color:'#176c59',icons:[{src:'/app/icon.svg',sizes:'any',type:'image/svg+xml',purpose:'any'}]}),'application/manifest+json')}
export function webIcon(){return response('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 192 192"><rect width="192" height="192" rx="40" fill="#176c59"/><path d="M43 54h33v63h44v26H43zm80 0h26v89h-26z" fill="#fff"/><circle cx="136" cy="40" r="8" fill="#96e2c6"/></svg>','image/svg+xml')}
const routes=[
 [/^me$/,'GET'],[/^farms$/,'GET POST'],[/^farms\/[A-Za-z0-9_-]{1,96}\/members$/,'GET'],[/^farms\/[A-Za-z0-9_-]{1,96}\/invites$/,'POST'],
 [/^farms\/[A-Za-z0-9_-]{1,96}\/records\/(?:spools|printers|jobs|projects|maintenance)$/,'GET'],
 [/^farms\/[A-Za-z0-9_-]{1,96}\/records\/spools\/[A-Za-z0-9_-]{1,96}$/,'PUT DELETE'],
 [/^farms\/[A-Za-z0-9_-]{1,96}\/import-inventory$/,'POST'],[/^my\/inventory$/,'GET'],[/^my\/live-scan$/,'GET POST'],[/^my\/print-relay$/,'GET POST'],[/^logout$/,'POST']
];
export async function webApi(req,env,handle){
 const url=new URL(req.url),path=url.pathname.slice('/app/api/'.length),method=req.method;
 if(req.headers.get('X-Layer-Mesh-Web')!=='1'||(method!=='GET'&&req.headers.get('Origin')!==url.origin)||(req.headers.get('Sec-Fetch-Site')==='cross-site'))return error(403,'Nur Anfragen aus Layer Mesh erlaubt.');
 const login=method==='POST'&&['password-login','register'].includes(path);
 if(!login&&!routes.some(([re,methods])=>re.test(path)&&methods.split(' ').includes(method)))return error(404,'Web-Funktion nicht verfügbar.');
 const token=(req.headers.get('Cookie')||'').split(';').map(s=>s.trim()).find(s=>s.startsWith(cookieName+'='))?.slice(cookieName.length+1)||'';
 if(!login&&!/^fms_[a-f0-9]{64}$/.test(token))return error(401,'Bitte anmelden.');
 const h=new Headers();if(!login)h.set('Authorization','Bearer '+token);
 const ip=req.headers.get('CF-Connecting-IP');if(ip)h.set('CF-Connecting-IP',ip);
 let body=null;
 if(method!=='GET'&&path!=='logout'){
  if(!(req.headers.get('Content-Type')||'').startsWith('application/json'))return error(415,'JSON erwartet.');
  h.set('Content-Type','application/json');body=req.body;
 }
 const inner=new Request(url.origin+'/v1/'+path+url.search,{method,headers:h,...(body?{body,duplex:'half'}:{})});
 let result;
 try{result=await handle(inner,env)}catch(e){if(!Number.isInteger(e.status))throw e;result=error(e.status,e.message)}
 if(login&&result.ok){
  const data=await result.json();if(!/^fms_[a-f0-9]{64}$/.test(data.session))return error(502,'Anmeldung nicht bestätigt.');
  const value=data.session;delete data.session;
  return new Response(JSON.stringify(data),{status:result.status,headers:{...headers,'Content-Type':'application/json; charset=utf-8','Set-Cookie':sessionCookie(value,2592000)}});
 }
 if(path==='logout'||result.status===401){let out=new Headers(result.headers);out.set('Set-Cookie',sessionCookie('',0));return new Response(result.body,{status:result.status,headers:out})}
 return result;
}
const css='*{box-sizing:border-box} :root{font:15px system-ui,-apple-system,sans-serif;color:#22313a;background:#f3f5f6;--card:#fff;--line:#dce4e6;--muted:#75828a;--accent:#176c59;--soft:#e1f1eb} body.dark{color:#e6edef;background:#101b22;--card:#1c2a32;--line:#35434c;--muted:#a9bac5;--accent:#319a7c;--soft:#23463e}body{margin:0;min-height:100vh;display:grid;grid-template-columns:230px minmax(0,1fr)}aside{background:#203039;color:white;padding:22px 14px;min-height:100vh}.brand{display:flex;align-items:center;gap:12px;font-weight:800;font-size:19px;padding:8px}.logo{background:#248c70;border-radius:12px;padding:10px;font-size:15px}small{display:block;color:#a6bbc5;font-size:10px;letter-spacing:1.5px;margin-top:3px}nav{margin-top:30px}nav button{display:block;width:100%;text-align:left;background:transparent;color:#d9e3e7;border:0;margin:4px 0}nav button.active{background:#365b52;color:white}main{min-width:0}header{background:var(--card);border-bottom:1px solid var(--line);padding:16px 24px;display:flex;align-items:center;justify-content:space-between;color:var(--muted)}#content{padding:26px;max-width:1450px;margin:auto}h1{font-size:30px;margin:0 0 8px}h2{font-size:20px;margin:0 0 12px}h3{margin:0 0 7px}p{line-height:1.5;color:var(--muted)}.card{padding:20px;border:1px solid var(--line);background:var(--card);border-radius:14px;min-width:0;overflow-wrap:anywhere}.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(240px,100%),1fr));gap:14px;margin:16px 0}.stack{display:grid;gap:14px}.row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}.muted{color:var(--muted);font-size:13px}.metric{font-size:30px;font-weight:750;margin:12px 0}.tag{display:inline-block;background:var(--soft);border-radius:7px;padding:5px 9px;font-size:12px;color:inherit}.swatch{width:44px;height:44px;border-radius:50%;border:5px solid var(--line);flex-shrink:0}button,input,select{font:inherit;border:1px solid var(--line);border-radius:8px;padding:11px 13px;background:var(--card);color:inherit;max-width:100%}button{cursor:pointer;font-weight:650}button.primary{background:var(--accent);color:white;border-color:var(--accent)}button:disabled{opacity:.5;cursor:default}input,select{width:100%;min-width:0}label{display:grid;gap:5px;font-size:13px;font-weight:600}form{display:grid;gap:14px}.login{max-width:460px;margin:30px auto}#notice{margin:16px 26px 0;padding:13px;border:1px solid var(--line);background:var(--card);border-radius:8px;overflow-wrap:anywhere}#notice.bad{border-color:#b44b4b}.progress{height:8px;background:var(--line);border-radius:9px;overflow:hidden}.progress span{display:block;height:100%;background:var(--accent)}.grow{flex:1;min-width:0}.field{max-width:420px}a{color:var(--accent)}@media(max-width:700px){body{display:block}aside{min-height:0;padding:10px 12px}.brand{padding:2px 6px;font-size:17px}.logo{padding:7px}nav{margin-top:10px;display:flex;overflow:auto;gap:5px;padding-bottom:4px}nav[hidden]{display:none}nav button{width:auto;white-space:nowrap;margin:0;font-size:13px;padding:9px}header{padding:10px 16px}#content{padding:18px 14px}#notice{margin:12px 14px 0}h1{font-size:26px}.card{padding:16px}.grid{grid-template-columns:repeat(auto-fit,minmax(min(155px,100%),1fr));gap:10px}.login{margin:15px auto}input,select{font-size:16px}}';
export function webScript(){return response('('+client.toString()+')();','application/javascript; charset=utf-8')}
function client(){
 'use strict';
 const $=id=>document.getElementById(id);
 const el=(tag,txt,cls)=>{let e=document.createElement(tag);if(txt!==undefined)e.textContent=String(txt);if(cls)e.className=cls;return e};
 const add=(parent,...children)=>{parent.append(...children);return parent};
 const card=(...children)=>add(el('div',undefined,'card stack'),...children);
 const grid=(...children)=>add(el('div',undefined,'grid'),...children);
 const row=(...children)=>add(el('div',undefined,'row'),...children);
 const muted=t=>el('div',t,'muted');
 const btn=(t,fn,primary=false)=>{const b=el('button',t,primary?'primary':'');b.type='button';b.onclick=()=>run(fn);return b};
 const heading=(t,d)=>add(el('div'),el('h1',t),el('p',d));
 const field=(title,type='text',value='')=>{let i=el('input');i.type=type;i.value=value;return {i,label:add(el('label',title),i)}};
 const fmt=n=>Number.isFinite(Number(n))?Number(n).toLocaleString('de-DE',{maximumFractionDigits:2}):'—';
 let user=null,farms=[],farm='',page='dashboard',scope='shared',personal=null,records={},version=0,scanTimer=null,scanSeen='',device='web_'+crypto.randomUUID().replaceAll('-','');
 let lastScan=null;
 function note(t,bad=false){$('notice').hidden=false;$('notice').textContent=t;$('notice').className=bad?'bad':''}
 async function run(fn){try{await fn()}catch(e){note(e.message||'Aktion fehlgeschlagen.',true)}}
 async function api(path,method='GET',data){
  const r=await fetch('/app/api/'+path,{method,credentials:'same-origin',cache:'no-store',headers:{'X-Layer-Mesh-Web':'1',...(data?{'Content-Type':'application/json'}:{})},...(data?{body:JSON.stringify(data)}:{})});
  const j=await r.json();if(!r.ok){if(r.status===401&&user){user=null;personal=null;records={};farms=[];farm='';lastScan=null;scanSeen='';version++;login();}throw Error(j.error||'Server nicht erreichbar.')}return j;
 }
 async function verifier(name,password){
  const enc=new TextEncoder(),key=await crypto.subtle.importKey('raw',enc.encode(password),'PBKDF2',false,['deriveBits']);
  const bits=await crypto.subtle.deriveBits({name:'PBKDF2',hash:'SHA-256',salt:enc.encode('layer-mesh:password:v1:'+name),iterations:600000},key,256);
  return [...new Uint8Array(bits)].map(x=>x.toString(16).padStart(2,'0')).join('');
 }
 function login(register=false){
  $('nav').hidden=true;$('crumb').textContent=register?'Registrierung':'Anmeldung';
  const u=field('Benutzername'),p=field('Passwort','password'),name=field('Anzeigename'),invite=field('Farm-Einladung (optional)');
  u.i.autocomplete='username';p.i.autocomplete=register?'new-password':'current-password';u.i.required=p.i.required=true;
  const form=el('form');if(register)add(form,name.label);add(form,u.label,p.label);if(register)add(form,invite.label);
  const submit=el('button',register?'Konto erstellen':'Anmelden','primary');submit.type='submit';form.append(submit);
  form.onsubmit=e=>{e.preventDefault();run(async()=>{submit.disabled=true;try{
   const username=u.i.value.trim().toLowerCase(),password=p.i.value;
   if(!/^[a-z0-9._-]{3,32}$/.test(username)||password.length<12||password.length>128)throw Error('Benutzername oder Passwort prüfen (mind. 12 Zeichen).');
   const proof=await verifier(username,password);p.i.value='';
   const j=await api(register?'register':'password-login','POST',{username,verifier:proof,...(register?{name:name.i.value.trim(),invite:invite.i.value.trim()}: {})});
   user=j.user;scope='shared';farm='';page='dashboard';await loadFarms();await navigate('dashboard');note('Angemeldet als '+user.name);
  }finally{submit.disabled=false}})};
  const box=card(heading(register?'Konto erstellen':'Layer Mesh','Deine Druckfarm. Ein Netzwerk.'),form,btn(register?'Zur Anmeldung':'Neues Konto registrieren',()=>login(!register)));
  box.classList.add('login');$('content').replaceChildren(box);
 }
 const tabs=[['dashboard','Übersicht'],['printers','Drucker'],['spools','Filamentlager'],['scanner','Scanner'],['files','Modellbibliothek'],['account','Konto & Farm']];
 function nav(){let n=$('nav');n.hidden=false;n.replaceChildren(...tabs.map(([id,title])=>{let b=btn(title,()=>navigate(id));if(page===id)b.classList.add('active');return b}));$('crumb').textContent=tabs.find(x=>x[0]===page)?.[1]||'Übersicht'}
 async function loadFarms(){const j=await api('farms');farms=j.farms||[];if(!farms.some(x=>x.id===farm))farm=farms[0]?.id||''}
 async function list(kind,id){
  let all=[],next='';for(let i=0;i<20;i++){const j=await api('farms/'+encodeURIComponent(id)+'/records/'+kind+(next?'?after='+encodeURIComponent(next):''));all.push(...(j.records||[]).filter(x=>!x.deleted));next=j.next;if(!next)return all}throw Error('Zu viele Einträge. Bitte Farm aufteilen.');
 }
 function selector(){const sel=el('select');sel.setAttribute('aria-label','Datenbestand');const own=el('option','Mein persönlicher Handy-Bestand');own.value='personal';sel.append(own);
  for(const f of farms){let opt=el('option',f.name+' · gemeinsame Farm');opt.value=f.id;sel.append(opt)}sel.value=scope==='personal'?'personal':farm;sel.onchange=()=>run(async()=>{scope=sel.value==='personal'?'personal':'shared';if(scope==='shared')farm=sel.value;await navigate(page)});return sel;
 }
 function rows(kind){return scope==='personal'?(personal?.[kind]||[]):(records[kind]||[]).map(x=>({...x.data,id:x.id,revision:x.revision,updated_at:x.updated_at}))}
 function role(){return farms.find(x=>x.id===farm)?.role}
 async function loadInventory(kinds,ticket){
  const selectedScope=scope,selectedFarm=farm,owner=user?.id;
  if(selectedScope==='personal'){const j=await api('my/inventory');if(ticket===version&&user?.id===owner)personal=j.inventory;return}
  if(!selectedFarm)return;
  const result={};for(const k of kinds){result[k]=await list(k,selectedFarm);if(ticket!==version||user?.id!==owner)return}
  if(ticket===version&&user?.id===owner)records={...records,...result};
 }
 function progress(n){let a=el('div',undefined,'progress'),b=el('span');b.style.width=Math.max(0,Math.min(100,n))+'%';return add(a,b)}
 function spoolCard(s){let sw=el('div',undefined,'swatch');if(/^#[a-f0-9]{6}$/i.test(s.color||''))sw.style.background=s.color;
  let c=card(row(sw,add(el('div',undefined,'grow'),el('h3',s.name||'Filament'),muted([s.brand,s.material].filter(Boolean).join(' · ')))),el('strong',fmt(s.remain)+' g'),progress(s.total>0?s.remain/s.total*100:0),muted(s.location||'Kein Lagerort'));
  if(scope==='shared'&&['owner','member'].includes(role()))c.append(row(btn('Bearbeiten',()=>editSpool(s)),btn('Entfernen',async()=>{if(!confirm('Diese Rolle aus der gemeinsamen Farm entfernen?'))return;await api('farms/'+farm+'/records/spools/'+encodeURIComponent(s.id),'DELETE',{revision:s.revision});await navigate('spools')})));return c;
 }
 async function editSpool(s=null){
  const currentFarm=farm,owner=user.id,ticket=version;
  const dialog=el('dialog'),form=el('form');dialog.style.cssText='max-width:min(460px,94vw);width:100%;border:1px solid var(--line);border-radius:14px;padding:20px;background:var(--card);color:inherit';
  const fields={};for(const [key,title,type,fallback] of [['name','Name / Farbe','text',''],['brand','Hersteller','text',''],['material','Material','text','PLA'],['color','Farbe','color','#777777'],['total','Vollgewicht (g)','number',1000],['remain','Restgewicht (g)','number',1000],['location','Lagerort','text',''],['localCode','Rollen-ID / QR-Code','text','']]){
   const f=field(title,type,s?.[key]??fallback);fields[key]=f.i;if(type==='number'){f.i.min='0';f.i.step='1';f.i.required=true}if(key==='name')f.i.required=true;form.append(f.label)
  }
  const save=el('button','Speichern','primary');save.type='submit';form.append(row(save,btn('Abbrechen',()=>dialog.close())));
  dialog.append(el('h2',s?'Filament bearbeiten':'Filament hinzufügen'),form);document.body.append(dialog);dialog.onclose=()=>dialog.remove();
  form.onsubmit=e=>{e.preventDefault();run(async()=>{if(user?.id!==owner||farm!==currentFarm||ticket!==version){dialog.close();throw Error('Farm gewechselt.')}
   const data={};for(const k of ['price','tag','sku','tare','lastWeighed'])if(s?.[k]!==undefined)data[k]=s[k];for(const k of Object.keys(fields))data[k]=['total','remain'].includes(k)?Number(fields[k].value):fields[k].value.trim();
   if(!data.name||!Number.isFinite(data.total)||!Number.isFinite(data.remain)||data.total<=0||data.remain<0||data.remain>data.total)throw Error('Name und Gewichte prüfen.');
   save.disabled=true;try{await api('farms/'+currentFarm+'/records/spools/'+encodeURIComponent(s?.id||crypto.randomUUID()),'PUT',{revision:s?.revision||0,data});dialog.close();note('Filament gespeichert.');await navigate('spools')}finally{save.disabled=false}
  })};dialog.showModal();
 }
 function printerCard(p){
  let c=card(row(el('span','▣','tag'),add(el('div'),el('h3',p.name||'Drucker'),muted([p.brand,p.type].filter(Boolean).join(' · ')))),muted('Gespeicherter Drucker · keine Live-Verbindung im Browser'));
  if(p.updated_at)c.append(muted('Datensatz: '+new Date(p.updated_at).toLocaleString('de-DE')));
  if(Array.isArray(p.slots)&&p.slots.length)c.append(muted('Filamentplätze: '+p.slots.length));return c;
 }
 function metric(t,n,d){return card(muted(t),el('div',n,'metric'),muted(d))}
 function base(t,d){const box=el('div',undefined,'stack');add(box,heading(t,d),row(selector(),btn('Aktualisieren',()=>navigate(page))));return box}
 async function navigate(next){
  clearInterval(scanTimer);scanTimer=null;page=next;let ticket=++version;nav();$('content').replaceChildren(el('p','Daten werden geladen …'));
  try{
   if(next==='dashboard'||next==='printers'||next==='spools'||next==='scanner')await loadInventory(next==='dashboard'?['printers','spools']:next==='printers'?['printers']:['spools'],ticket);
   if(ticket!==version||!user)return;
   let b;
   if(next==='dashboard'){const s=rows('spools'),p=rows('printers');b=base('Dashboard','Deine Druckfarm und dein Filamentbestand.');add(b,grid(metric('Drucker',p.length,'Gespeicherte Geräte'),metric('Filamentrollen',s.length,'Im ausgewählten Bestand'),metric('Material',fmt(s.reduce((a,x)=>a+(Number(x.remain)||0),0)/1000)+' kg','Verfügbar')),el('h2','Meine Drucker'),grid(...p.map(printerCard)));if(!p.length)b.append(muted('Noch keine Drucker in diesem Bestand.'))}
   if(next==='printers'){b=base('Drucker','Gespeicherte Drucker der ausgewählten Farm.');b.append(grid(...rows('printers').map(printerCard)));if(!rows('printers').length)b.append(card(muted('Keine Drucker vorhanden.')))}
   if(next==='spools'){b=base('Filamentlager','Rollen, Material und Restgewicht.');const q=field('Filament suchen'),g=grid();let paint=()=>g.replaceChildren(...rows('spools').filter(x=>[x.name,x.brand,x.material,x.location].join(' ').toLowerCase().includes(q.i.value.toLowerCase())).map(spoolCard));q.i.oninput=paint;paint();if(scope==='shared'&&['owner','member'].includes(role()))b.append(btn('Rolle hinzufügen',()=>editSpool(),true));add(b,q.label,g);if(!rows('spools').length)b.append(muted('Noch keine Rollen vorhanden.'))}
   if(next==='scanner'){b=base('Scanner','Rollen-ID oder QR-Text eingeben. Live-Scans desselben Kontos werden angezeigt.');let result=card(el('h2','Scan-Ergebnis'),muted('Noch kein Scan.'));result.id='scan-result';const f=field('Rollen-ID / QR-Code');const form=add(el('form'),f.label);const s=el('button','Scannen','primary');s.type='submit';form.append(s);form.onsubmit=e=>{e.preventDefault();run(async()=>{let code=f.i.value.trim();if(!code)return;let matches=rows('spools').filter(x=>[x.id,x.tag,x.localCode].some(v=>v&&String(v).toLowerCase()===code.toLowerCase()));const spool=matches.length===1?matches[0]:null;let j=await api('my/live-scan','POST',{code,device,spool});lastScan=j.scan;paintScan();f.i.value=''})};add(b,result,card(form,muted('NFC und Kamera-QR-Scan sind im ersten Web-Stand nicht integriert.')));scanTimer=setInterval(()=>{if(!document.hidden&&page==='scanner')run(pollScan)},8000)}
   if(next==='files'){
    b=heading('Modellbibliothek','Druckfertige Cloud-Dateien deines Kontos. Öffentliche Modelle müssen vorher passend geslicet werden.');
    const [j,inv]=await Promise.all([api('my/print-relay'),api('my/inventory')]);if(ticket!==version)return;
    const printers=(inv.inventory?.printers||[]).filter(p=>/^[1-9][0-9]{0,18}$/.test(String(p.cloudId||'')));
    const select=el('select');select.append(el('option','Drucker auswählen'));select.firstChild.value='';for(const p of printers){const o=el('option',p.name);o.value=String(p.cloudId);select.append(o)}
    const q=field('Modell suchen'),g=grid();let files=j.files||[];
    const paint=()=>g.replaceChildren(...files.filter(f=>String(f.name).toLowerCase().includes(q.i.value.toLowerCase())).map(f=>card(el('div','▧','metric'),el('h3',f.name),muted('Geslicete Cloud-Datei'),btn('Druck vorbereiten',async()=>{
      const printer=select.value;if(!printer)throw Error('Zuerst einen Drucker wählen.');
      if(!confirm('Druckdatei an deine verbundene Android-App zur Prüfung senden?'))return;
      await api('my/print-relay','POST',{action:'request',kind:'prepare',file:String(f.id),printer});note('Anfrage gesendet. Druckstart muss auf dem verbundenen Handy bestätigt werden.');
    },true))));q.i.oninput=paint;paint();
    add(b,card(row(btn('Aktualisieren',()=>navigate('files')),btn('Dateiliste am Handy abrufen',async()=>{await api('my/print-relay','POST',{action:'request',kind:'refresh'});note('Anfrage gesendet. Android-App mit Anycubic-Verbindung öffnen.')})),select,q.label),g,muted('Druckvorbereitung nur für das eigene Konto. Android muss verbunden und geöffnet sein. Keine direkte Browser-Druckersteuerung.'));
    if(!files.length)b.append(card(muted('Noch keine Cloud-Dateien bereitgestellt.')));
   }
   if(next==='account'){b=heading('Konto & Farm','Mit eigenen Konten zusammenarbeiten.');add(b,card(el('h2',user.name),btn('Abmelden',async()=>{await api('logout','POST');user=null;records={};personal=null;farms=[];farm='';lastScan=null;scanSeen='';version++;login()})),el('h2','Meine Farmen'));for(const f of farms){let c=card(el('h3',f.name),muted('Rolle: '+f.role));if(f.role==='owner')c.append(btn('Freund einladen',async()=>{const j=await api('farms/'+f.id+'/invites','POST',{role:'member'});const field=el('input');field.readOnly=true;field.value=j.invite;const area=card(el('h3','Einladung (7 Tage gültig)'),field,btn('Kopieren',async()=>{await navigator.clipboard.writeText(j.invite);note('Einladung kopiert.')}),muted('Dein Freund trägt den Code beim Registrieren ein.'));c.append(area)}),btn('Handy-Bestand mit Farm teilen',async()=>{if(!confirm('Gesicherte Filamentrollen und Druckernamen in diese Farm kopieren? Mitglieder können die gemeinsamen Daten sehen und bearbeiten. Bestehende Einträge werden nicht überschrieben.'))return;const j=await api('farms/'+f.id+'/import-inventory','POST',{confirm:true,kinds:['spools','printers']});note(j.inserted+' Einträge übernommen, '+j.skipped+' bereits vorhanden.')}));b.append(c)}add(b,card(el('h2','Auf dem iPhone installieren'),el('p','In Safari öffnen → Teilen → Zum Home-Bildschirm. Keine App-Store-Installation notwendig.'),muted('Persönliche Anycubic-Zugangsdaten werden nicht mit Farmmitgliedern geteilt.')))}
   if(ticket!==version||!user)return;$('content').replaceChildren(b);if(next==='scanner'){paintScan();await pollScan()}
  }catch(e){if(ticket===version&&user)$('content').replaceChildren(card(el('h2','Daten konnten nicht geladen werden'),el('p',e.message),btn('Erneut versuchen',()=>navigate(next))))}
 }
 function paintScan(){const e=$('scan-result');if(!e||!lastScan)return;const s=lastScan.spool;e.replaceChildren(el('h2','Scan-Ergebnis'),el('strong',s?[s.brand,s.name,s.material].filter(Boolean).join(' '):lastScan.code),muted(s?fmt(s.remain)+' g verbleibend':'Keine eindeutige Rolle gefunden'),muted(new Date(lastScan.createdAt).toLocaleTimeString('de-DE')))}
 async function pollScan(){const owner=user?.id,ticket=version;const j=await api('my/live-scan');if(owner!==user?.id||ticket!==version)return;if(j.scan&&j.scan.id!==scanSeen){scanSeen=j.scan.id;lastScan=j.scan;paintScan()}}
 $('theme').onclick=()=>{document.body.classList.toggle('dark');try{localStorage.setItem('lm-web-theme',document.body.classList.contains('dark')?'dark':'light')}catch{}};
 try{if(localStorage.getItem('lm-web-theme')==='dark')document.body.classList.add('dark')}catch{}
 run(async()=>{try{user=await api('me');await loadFarms();await navigate('dashboard')}catch(e){login();if(e.message!=='Bitte anmelden.')note(e.message,true)}});
}
