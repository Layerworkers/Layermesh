import test from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import worker from '../src/index.mjs';

function environment(){
 const sql=new DatabaseSync(':memory:');sql.exec('PRAGMA foreign_keys=ON');
 function prepare(q,args=[]){return {bind(...values){return prepare(q,values)},async first(){return sql.prepare(q).get(...args)||null},async all(){return {results:sql.prepare(q).all(...args)}},async run(){return {meta:{changes:Number(sql.prepare(q).run(...args).changes)}}},q,args}}
 const DB={prepare,async batch(stmts){sql.exec('BEGIN');try{let r=stmts.map(s=>({meta:{changes:Number(sql.prepare(s.q).run(...s.args).changes)}}));sql.exec('COMMIT');return r}catch(e){sql.exec('ROLLBACK');throw e}}};
 return {DB,SETUP_SECRET:'test-secret-with-more-than-thirty-two-characters'};
}
async function request(env,path,method='GET',body,token=''){
 const r=await worker.fetch(new Request('https://test.example/v1/'+path,{method,headers:{...(body?{'Content-Type':'application/json'}:{}),...(token?{Authorization:'Bearer '+token}:{})},...(body?{body:JSON.stringify(body)}:{})}),env);
 return {status:r.status,...await r.json()};
}
test('setup, invite-only account, permissions, revision conflicts, support and tutorials',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 assert.equal((await r('health')).initialized,false);
 assert.equal((await r('setup','POST',{name:'Admin',farm:'Farm'},'incorrect')).status,403);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);assert.equal(a.status,201);assert.match(a.loginKey,/^fmkey_/);
 assert.equal((await r('setup','POST',{name:'Other',farm:'Other'},env.SETUP_SECRET)).status,409);
 assert.equal((await r('login','POST',{loginKey:a.loginKey})).status,200);
 const farm='farms/'+a.farm.id,record=farm+'/records/spools/spool1';
 assert.equal((await r(record)).status,401);
 let inv=await r(farm+'/invites','POST',{role:'member'},a.session);assert.equal(inv.status,201);
 let b=await r('join','POST',{invite:inv.invite,name:'Member'});assert.equal(b.status,201);
 assert.equal((await r('join','POST',{invite:inv.invite,name:'Again'})).status,400);
 const v=await r(record,'PUT',{revision:0,data:{name:'PLA',total:1000,remain:750,color:'#ff0000'}},b.session);assert.equal(v.status,201);
 assert.equal((await r(record,'PUT',{revision:0,data:{name:'Duplicate'}},a.session)).status,409);
 assert.equal((await r(record,'PUT',{revision:1,data:{token:'not allowed'}},b.session)).status,400);
 assert.equal((await r(record,'GET',undefined,a.session)).data.remain,750);
 assert.equal((await r(record,'DELETE',{revision:1},a.session)).status,200);
 assert.equal((await r(record,'GET',undefined,b.session)).deleted,true);
 let viewerInvite=await r(farm+'/invites','POST',{role:'viewer'},a.session);
 let viewer=await r('join','POST',{invite:viewerInvite.invite,name:'Viewer'});
 assert.equal((await r(record,'PUT',{revision:2,data:{name:'No'}},viewer.session)).status,403);
 assert.equal((await r(record,'GET',undefined,viewer.session)).status,200);
 let other=await r('farms','POST',{name:'Private'},b.session);
 assert.equal((await r('farms/'+other.id+'/members','GET',undefined,a.session)).status,404);
 let ticket=await r('tickets','POST',{title:'Question',message:'How do I connect?'},b.session);assert.equal(ticket.status,201);
 assert.equal((await r('tickets/'+ticket.id,'GET',undefined,viewer.session)).status,404);
 assert.equal((await r('tickets/'+ticket.id+'/messages','POST',{message:'Try the tutorial.'},a.session)).status,201);
 assert.equal((await r('tickets/'+ticket.id,'GET',undefined,b.session)).messages.length,2);
 assert.equal((await r('tutorials')).tutorials.length,3);
 assert.equal((await r('tutorials/new','PUT',{title:'New',steps:[{title:'Step',text:'Open printers',route:'printers'}],published:true},b.session)).status,403);
 assert.equal((await r('tutorials/new','PUT',{title:'New',steps:[{title:'Step',text:'Open printers',route:'printers'}],published:true},a.session)).status,200);
 assert.equal((await r('tutorials')).tutorials.length,4);
 assert.equal((await r('logout','POST',undefined,b.session)).status,200);
 assert.equal((await r('me','GET',undefined,b.session)).status,401);
});

test('only initial administrator, forged admin flag, private tickets, no setup replay, rotate credentials',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 delete env.SETUP_SECRET;
 assert.equal((await r('setup','POST',{name:'Attacker',farm:'Other'},'any')).status,409);
 let inv=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const b=await r('join','POST',{name:'Member',invite:inv.invite,admin:true},'');
 assert.equal(b.user.admin,false);
 assert.equal((await r('admin/dashboard','GET',undefined,b.session)).status,403);
 assert.equal((await r('admin/dashboard')).status,401);
 // Even a corrupted legacy admin flag is not an entitlement.
 await env.DB.prepare('UPDATE users SET admin=1 WHERE id=?').bind(b.user.id).run();
 assert.equal((await r('me','GET',undefined,b.session)).admin,false);
 assert.equal((await r('login','POST',{loginKey:b.loginKey})).user.admin,false);
 assert.equal((await r('admin/dashboard','GET',undefined,b.session)).status,403);
 assert.equal((await r('admin/dashboard','GET',undefined,a.session)).status,200);
 await r('my/tickets','POST',{title:'Private',message:'Question'},b.session);
 assert.equal((await r('my/tickets','GET',undefined,a.session)).tickets.length,0);
 assert.equal((await r('admin/dashboard','GET',undefined,a.session)).tickets.length,1);
 let rotated=await r('rotate-key','POST',{loginKey:a.loginKey},a.session);
 assert.equal(rotated.status,200);assert.equal((await r('me','GET',undefined,a.session)).status,401);
 assert.equal((await r('login','POST',{loginKey:a.loginKey})).status,401);
 assert.equal((await r('me','GET',undefined,rotated.session)).admin,true);
});

test('registration, password credentials and administrator preservation',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 let proof='a'.repeat(64),other='b'.repeat(64);
 const b=await r('register','POST',{name:'New',username:'New.User',verifier:proof,admin:true});
 assert.equal(b.status,201);assert.equal(b.user.admin,false);assert.equal((await r('farms','GET',undefined,b.session)).farms.length,1);
 assert.equal((await r('register','POST',{name:'Dup',username:'new.user',verifier:proof})).status,409);
 assert.equal((await r('password-login','POST',{username:'NEW.USER',verifier:proof})).status,200);
 assert.equal((await r('password-login','POST',{username:'new.user',verifier:other})).status,401);
 assert.equal((await r('admin/dashboard','GET',undefined,b.session)).status,403);
 assert.equal((await r('link-credentials','POST',{username:'admin',verifier:other,loginKey:'fmkey_'+'0'.repeat(64)},a.session)).status,401);
 const linked=await r('link-credentials','POST',{username:'admin',verifier:other,loginKey:a.loginKey},a.session);
 assert.equal(linked.status,200);assert.equal(linked.user.admin,true);
 assert.equal((await r('me','GET',undefined,a.session)).status,401);
 assert.equal((await r('password-login','POST',{username:'admin',verifier:other})).user.admin,true);
 assert.equal((await r('login','POST',{loginKey:a.loginKey})).user.admin,true);
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},linked.session);
 const c=await r('register','POST',{name:'Friend',username:'friend',verifier:other,invite:invite.invite});
 assert.equal(c.status,201);assert.equal((await r('farms','GET',undefined,c.session)).farms[0].id,a.farm.id);
 assert.equal((await r('register','POST',{name:'Again',username:'again',verifier:other,invite:invite.invite})).status,400);
});

test('Google removed, no recovery secret exposed in normal registration',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const b=await r('register','POST',{name:'User',username:'plain',verifier:'a'.repeat(64),admin:true});
 assert.equal(b.status,201);assert.equal(b.loginKey,undefined);assert.equal(b.user.admin,false);
 assert.notEqual((await r('google/start','POST',{},b.session)).status,200);
});

test('account recovery page and current auth capability',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 assert.equal((await r('health')).passwordLogin,true);
 let page=await worker.fetch(new Request('https://test.example/recover'),env);
 assert.equal(page.status,200);assert.match(await page.text(),/Bestehendes Konto wiederherstellen/);
 let script=await worker.fetch(new Request('https://test.example/recover.js'),env);
 assert.equal(script.status,200);assert.match(await script.text(),/600000/);
 const j=await r('link-credentials','POST',{username:'owner',verifier:'f'.repeat(64),loginKey:a.loginKey},a.session);
 assert.equal(j.user.admin,true);
 assert.equal((await r('password-login','POST',{username:'owner',verifier:'f'.repeat(64)})).user.id,a.user.id);
});

 test('live scans are account-private and visible to two sessions',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const second=await r('login','POST',{loginKey:a.loginKey});
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const b=await r('join','POST',{invite:invite.invite,name:'Other'});
 assert.equal((await r('my/live-scan')).status,401);
 assert.equal((await r('my/live-scan','GET',undefined,a.session)).scan,null);
 const sent=await r('my/live-scan','POST',{code:'FM-0001',device:'android_1',spool:{name:'PLA',remain:748,token:'secret'}},a.session);
 assert.equal(sent.status,201);assert.equal(sent.scan.spool.remain,748);assert.equal(sent.scan.spool.token,undefined);
 assert.equal((await r('my/live-scan','GET',undefined,second.session)).scan.id,sent.scan.id);
 assert.equal((await r('my/live-scan','GET',undefined,b.session)).scan,null);
 assert.equal((await r('my/live-scan','POST',{code:'',device:'windows_1'},second.session)).status,400);
 const reply=await r('my/live-scan','POST',{code:'OTHER',device:'windows_1'},second.session);
 assert.equal((await r('my/live-scan','GET',undefined,a.session)).scan.id,reply.scan.id);
 });

 test('account inventory survives a new session, rejects empty replacement and excludes credentials',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const b=await r('login','POST',{loginKey:a.loginKey});
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const other=await r('join','POST',{invite:invite.invite,name:'Other'});
 const data={spools:[{id:'FM-0001',name:'Black',color:'#121212',total:1000,remain:750}],printers:[{name:'Kobra',cloudId:'123',slots:['FM-0001'],token:'secret',address:'192.168.1.1'}],next:2};
 assert.equal((await r('my/inventory','GET',undefined,a.session)).revision,0);
 const saved=await r('my/inventory','PUT',{revision:0,data},a.session);assert.equal(saved.status,200);assert.equal(saved.inventory.printers[0].token,undefined);assert.equal(saved.inventory.printers[0].address,undefined);
 assert.equal((await r('my/inventory','GET',undefined,b.session)).inventory.spools[0].remain,750);
 assert.equal((await r('my/inventory','GET',undefined,other.session)).inventory,null);
 assert.equal((await r('my/inventory','PUT',{revision:0,data},b.session)).status,409);
 assert.equal((await r('my/inventory','PUT',{revision:1,data:{spools:[],printers:[],next:1}},b.session)).status,409);
 assert.equal((await r('my/inventory','GET',undefined,a.session)).inventory.printers.length,1);
 });

 test('print file handoff is private, requires a known file and can be claimed once',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const second=await r('login','POST',{loginKey:a.loginKey});
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const other=await r('join','POST',{invite:invite.invite,name:'Other'});
 assert.equal((await r('my/print-relay','POST',{action:'publish',files:[{id:'123',name:'cube.gcode'}]},a.session)).status,200);
 assert.equal((await r('my/print-relay','GET',undefined,second.session)).files.length,1);
 assert.equal((await r('my/print-relay','GET',undefined,other.session)).files.length,0);
 assert.equal((await r('my/print-relay','POST',{action:'request',kind:'prepare',file:'999',printer:'456'},second.session)).status,409);
 const sent=await r('my/print-relay','POST',{action:'request',kind:'prepare',file:'123',printer:'456'},second.session);
 assert.equal(sent.status,200);assert.equal(sent.request.kind,'prepare');
 const job=(await r('my/print-relay','GET',undefined,a.session)).request;
 assert.equal((await r('my/print-relay','POST',{action:'ack',id:job.id},other.session)).claimed,false);
 assert.equal((await r('my/print-relay','POST',{action:'ack',id:job.id},a.session)).claimed,true);
 assert.equal((await r('my/print-relay','POST',{action:'ack',id:job.id},a.session)).claimed,false);
 assert.equal((await r('my/print-relay','GET',undefined,a.session)).request,null);
 });

 test('encrypted vendor vault is account-private and rejects stale writes and plaintext',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const b=await r('login','POST',{loginKey:a.loginKey});
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const other=await r('join','POST',{invite:invite.invite,name:'Other'});
 const envelope='v1.AAAAAAAAAAAAAAAA.YWJjZGVmZ2hpamtsbW5vcA==';
 assert.equal((await r('my/vendor-vault','GET',undefined,a.session)).revision,0);
 assert.equal((await r('my/vendor-vault','PUT',{revision:0,envelope:'plaintext'},a.session)).status,400);
 assert.equal((await r('my/vendor-vault','PUT',{revision:0,envelope},a.session)).status,200);
 assert.equal((await r('my/vendor-vault','GET',undefined,b.session)).envelope,envelope);
 assert.equal((await r('my/vendor-vault','GET',undefined,other.session)).envelope,null);
 assert.equal((await r('my/vendor-vault','PUT',{revision:0,envelope},b.session)).status,409);
 assert.equal((await r('my/vendor-vault','PUT',{revision:1,envelope:null},b.session)).revision,2);
 assert.equal((await r('my/vendor-vault','GET',undefined,a.session)).envelope,null);
 assert.equal((await r('my/vendor-vault','PUT',{revision:1,envelope},a.session)).status,409);
 });

test('web workspace uses HttpOnly sessions, respects membership and blocks cross-origin requests',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const origin='https://test.example';
 const w=(p,method='GET',data,cookie='',originHeader=origin,webHeader=true)=>worker.fetch(new Request(origin+'/app/api/'+p,{method,headers:{...(webHeader?{'X-Layer-Mesh-Web':'1'}:{}),Origin:originHeader,...(cookie?{Cookie:cookie}:{}),...(data?{'Content-Type':'application/json'}:{})},...(data?{body:JSON.stringify(data)}:{})}),env);
 const page=await worker.fetch(new Request(origin+'/app'),env);assert.equal(page.status,200);assert.match(await page.text(),/Layer Mesh/);assert.match(page.headers.get('Content-Security-Policy'),/frame-ancestors 'none'/);
 const script=await worker.fetch(new Request(origin+'/app/client.js'),env);assert.equal(script.status,200);new Function(await script.text());
 const manifest=await worker.fetch(new Request(origin+'/app/manifest.webmanifest'),env);assert.equal((await manifest.json()).display,'standalone');
 assert.equal((await w('me')).status,401);
 const login=await w('register','POST',{name:'Web user',username:'web-user',verifier:'a'.repeat(64)});
 assert.equal(login.status,201);const data=await login.json();assert.equal(data.session,undefined);assert.equal(data.user.admin,false);
 const set=login.headers.get('Set-Cookie');assert.match(set,/HttpOnly/);assert.match(set,/Secure/);assert.match(set,/SameSite=Strict/);const cookie=set.split(';')[0];
 assert.equal((await w('me','GET',undefined,cookie)).status,200);
 assert.equal((await w('me','GET',undefined,cookie,origin,false)).status,403);
 assert.equal((await w('my/live-scan','POST',{code:'FM-1',device:'web1'},cookie,'https://evil.example')).status,403);
 assert.equal((await w('my/vendor-vault','GET',undefined,cookie)).status,404);
 assert.equal((await w('admin/users','GET',undefined,cookie)).status,404);
 assert.equal((await w('farms/'+a.farm.id+'/records/spools','GET',undefined,cookie)).status,404);
 const inv=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const join=await w('register','POST',{name:'Friend',username:'friend',verifier:'b'.repeat(64),invite:inv.invite});
 assert.equal(join.status,201);const friend=join.headers.get('Set-Cookie').split(';')[0];
 const record='farms/'+a.farm.id+'/records/spools/roll1';
 await r(record,'PUT',{revision:0,data:{name:'PLA',total:1000,remain:850}},a.session);
 const list=await w('farms/'+a.farm.id+'/records/spools','GET',undefined,friend);
 assert.equal((await list.json()).records[0].data.remain,850);
 assert.equal((await w(record,'PUT',{revision:1,data:{name:'PLA',total:1000,remain:800}},friend)).status,200);
 assert.equal((await r(record,'GET',undefined,a.session)).data.remain,800);
 const logout=await w('logout','POST',undefined,friend);assert.equal(logout.status,200);assert.match(logout.headers.get('Set-Cookie'),/Max-Age=0/);
 assert.equal((await w('me','GET',undefined,friend)).status,401);
 const again=await w('password-login','POST',{username:'friend',verifier:'b'.repeat(64)});assert.equal(again.status,200);
});

test('owner explicitly imports saved inventory to a farm without replacing edits or sharing secrets',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const farm='farms/'+a.farm.id,inv=await r(farm+'/invites','POST',{role:'member'},a.session);
 const friend=await r('join','POST',{name:'Friend',invite:inv.invite});
 const data={spools:[{id:'FM-0001',name:'PLA Black',color:'#121212',total:1000,remain:750,tag:'private-tag'}],printers:[{name:'Kobra',type:'Kobra S1',cloudId:'123',slots:['FM-0001'],token:'secret'}],next:2};
 assert.equal((await r('my/inventory','PUT',{revision:0,data},a.session)).status,200);
 assert.equal((await r(farm+'/import-inventory','POST',{confirm:true,kinds:['spools','printers']},friend.session)).status,403);
 assert.equal((await r(farm+'/import-inventory','POST',{confirm:false,kinds:['spools']},a.session)).status,400);
 const added=await r(farm+'/import-inventory','POST',{confirm:true,kinds:['spools','printers']},a.session);
 assert.equal(added.status,200);assert.equal(added.inserted,2);
 const spools=await r(farm+'/records/spools','GET',undefined,friend.session), printers=await r(farm+'/records/printers','GET',undefined,friend.session);
 assert.equal(spools.records[0].data.localCode,'FM-0001');assert.equal(spools.records[0].data.tag,undefined);
 assert.equal(printers.records[0].data.cloudId,undefined);assert.equal(printers.records[0].data.token,undefined);
 const roll=farm+'/records/spools/'+spools.records[0].id;
 assert.equal((await r(roll,'PUT',{revision:1,data:{...spools.records[0].data,remain:600}},friend.session)).status,200);
 assert.equal((await r(farm+'/import-inventory','POST',{confirm:true,kinds:['spools','printers']},a.session)).inserted,0);
 assert.equal((await r(roll,'GET',undefined,a.session)).data.remain,600);
 assert.equal((await r('my/inventory','GET',undefined,friend.session)).inventory,null);
 assert.equal((await r(roll,'DELETE',{revision:2},friend.session)).status,200);
 assert.equal((await r(farm+'/import-inventory','POST',{confirm:true,kinds:['spools']},a.session)).inserted,0);
 assert.equal((await r(roll,'GET',undefined,a.session)).deleted,true);
});

test('browser script starts with login even when the API never responds; QR decoder is local',async()=>{
 const env=environment(),origin='https://test.example';
 const script=await worker.fetch(new Request(origin+'/app/client.js?v=2'),env);
 assert.equal(script.status,200);
 const source=await script.text();assert.match(source,/login\(\);/);assert.match(source,/getUserMedia/);assert.match(source,/NDEFReader/);
 const vm=await import('node:vm');
 const element=()=>({children:[],append(...x){this.children.push(...x)},replaceChildren(...x){this.children=x},classList:{add(){},toggle(){},contains(){return false}},style:{},setAttribute(){},addEventListener(){}});
 const elements=Object.fromEntries(['nav','crumb','content','theme','notice'].map(k=>[k,element()]));
 const window={addEventListener(){}};
 vm.runInNewContext(source,{window,document:{getElementById:k=>elements[k],createElement:element,body:element()},crypto,AbortController,Uint8Array,localStorage:{getItem(){return null}},setTimeout:()=>1,clearTimeout(){},clearInterval(){},fetch:()=>new Promise(()=>{})});
 assert.ok(elements.content.children.length>0);
 assert.equal(elements.crumb.textContent,'Anmeldung');
 const qr=await worker.fetch(new Request(origin+'/app/qr.js?v=2'),env);assert.equal(qr.status,200);
 const qrContext={};vm.runInNewContext(await qr.text(),qrContext);assert.equal(typeof qrContext.jsQR,'function');
});

test('web printer telemetry is private and control requests require the current active job',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const friend=await r('join','POST',{name:'Friend',invite:invite.invite});
 const rows=[{id:'123',name:'Kobra',model:'Kobra S1',online:1,busy:2,project:'456',progress:43,nozzle:205,token:'private'}];
 assert.equal((await r('my/printer-live','POST',{rows},a.session)).status,200);
 const live=await r('my/printer-live','GET',undefined,a.session);assert.equal(live.rows[0].progress,43);assert.equal(live.rows[0].token,undefined);
 assert.equal((await r('my/printer-live','GET',undefined,friend.session)).rows.length,0);
 const control={action:'request',kind:'control',printer:'123',project:'456',command:'pause'};
 assert.equal((await r('my/print-relay','POST',control,friend.session)).status,409);
 assert.equal((await r('my/print-relay','POST',{...control,project:'789'},a.session)).status,409);
 assert.equal((await r('my/print-relay','POST',{...control,command:'resume'},a.session)).status,409);
 const job=await r('my/print-relay','POST',control,a.session);
 assert.equal(job.status,200);assert.equal(job.request.project,'456');
 assert.equal((await r('my/print-relay','POST',{action:'ack',id:job.request.id},a.session)).claimed,true);
 assert.equal((await r('my/print-relay','POST',{action:'ack',id:job.request.id},a.session)).claimed,false);
});

test('camera request is account scoped, requires a live printer and one-time approval, and only returns encrypted packets',async()=>{
 const env=environment(),r=(p,m,b,t)=>request(env,p,m,b,t);
 const a=await r('setup','POST',{name:'Admin',farm:'Farm'},env.SETUP_SECRET);
 const invite=await r('farms/'+a.farm.id+'/invites','POST',{role:'member'},a.session);
 const friend=await r('join','POST',{name:'Friend',invite:invite.invite});
 const keys=await crypto.subtle.generateKey({name:'RSA-OAEP',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},false,['encrypt','decrypt']);
 const key=Buffer.from(await crypto.subtle.exportKey('spki',keys.publicKey)).toString('base64');
 assert.equal(key.length,392);
 assert.equal((await r('my/camera-relay','POST',{printer:'123',key},a.session)).status,409);
 await r('my/printer-live','POST',{rows:[{id:'123',name:'Kobra',online:1,busy:1}]},a.session);
 const req=await r('my/camera-relay','POST',{printer:'123',key},a.session);assert.equal(req.status,201);
 assert.equal((await r('my/camera-relay','GET',undefined,friend.session)).camera,null);
 assert.equal((await r('my/camera-relay/claim','POST',{id:req.id},friend.session)).claimed,false);
 assert.equal((await r('my/camera-relay/claim','POST',{id:req.id},a.session)).claimed,true);
 assert.equal((await r('my/camera-relay/claim','POST',{id:req.id},a.session)).claimed,false);
 assert.equal((await r('my/camera-relay/reply','POST',{id:req.id,sealed:'plaintext'},a.session)).status,400);
 const aes=crypto.getRandomValues(new Uint8Array(32)),iv=crypto.getRandomValues(new Uint8Array(12));
 const wrapped=await crypto.subtle.encrypt({name:'RSA-OAEP'},keys.publicKey,aes);
 const secret=await crypto.subtle.importKey('raw',aes,'AES-GCM',false,['encrypt']);
 const data=await crypto.subtle.encrypt({name:'AES-GCM',iv},secret,new TextEncoder().encode('test-session'));
 const sealed=['v1',Buffer.from(wrapped).toString('base64'),Buffer.from(iv).toString('base64'),Buffer.from(data).toString('base64')].join('.');
 assert.equal((await r('my/camera-relay/reply','POST',{id:req.id,sealed},friend.session)).accepted,false);
 assert.equal((await r('my/camera-relay/reply','POST',{id:req.id,sealed},a.session)).accepted,true);
 assert.equal((await r('my/camera-relay','GET',undefined,a.session)).camera.sealed,sealed);
 assert.equal((await r('my/camera-relay/reply','POST',{id:req.id,sealed:null},a.session)).accepted,false);
 const page=await worker.fetch(new Request('https://test.example/app/camera'),env);assert.equal(page.status,200);assert.match(page.headers.get('Content-Security-Policy'),/frame-ancestors 'self'/);
 const js=await worker.fetch(new Request('https://test.example/app/camera.js'),env);assert.equal(js.status,200);new Function(await js.text());
});
