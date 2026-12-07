import {schema,seedTutorials} from './schema.mjs';
import {setupPage,setupScript} from './setup.mjs';
import {adminPage,adminScript} from './admin.mjs';

const MAX_BODY=32768, SESSION_MS=30*86400000, INVITE_MS=7*86400000;
const encoder=new TextEncoder();
const json=(data,status=200)=>new Response(JSON.stringify(data),{status,headers:{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','Strict-Transport-Security':'max-age=31536000'}});
class ApiError extends Error{constructor(status,message){super(message);this.status=status;}}
const fail=(s,m)=>{throw new ApiError(s,m);};
const now=()=>Date.now();
const random=(prefix)=>prefix+Array.from(crypto.getRandomValues(new Uint8Array(32)),x=>x.toString(16).padStart(2,'0')).join('');
const hash=async v=>Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',encoder.encode(v))),x=>x.toString(16).padStart(2,'0')).join('');
async function equal(a,b){const x=await hash(a),y=await hash(b);let diff=0;for(let i=0;i<x.length;i++)diff|=x.charCodeAt(i)^y.charCodeAt(i);return diff===0;}
const stmt=(db,q,...args)=>db.prepare(q).bind(...args);
const one=(db,q,...args)=>stmt(db,q,...args).first();
const many=async(db,q,...args)=>(await stmt(db,q,...args).all()).results;
const exec=(db,q,...args)=>stmt(db,q,...args).run();
const changed=r=>Number(r.meta?.changes||0);
function text(v,n,label){if(typeof v!=='string'||!v.trim()||v.length>n)fail(400,label+' ungültig.');return v.trim();}
function identifier(v){if(typeof v!=='string'||!/^[A-Za-z0-9_-]{1,96}$/.test(v))fail(400,'Ungültige ID.');return v;}
function bearer(req){let a=req.headers.get('Authorization')||'';return a.startsWith('Bearer ')?a.slice(7):'';}
function key(v,prefix){if(typeof v!=='string'||!new RegExp('^'+prefix+'[a-f0-9]{64}$').test(v))fail(401,'Zugangsdaten ungültig.');return v;}
async function body(req){
 if(!(req.headers.get('Content-Type')||'').toLowerCase().startsWith('application/json'))fail(415,'JSON erwartet.');
 if(Number(req.headers.get('Content-Length')||0)>MAX_BODY)fail(413,'Anfrage zu groß.');
 const reader=req.body?.getReader();if(!reader)fail(400,'JSON fehlt.');
 let parts=[],size=0;try{for(;;){let {done,value}=await reader.read();if(done)break;size+=value.length;if(size>MAX_BODY){await reader.cancel();fail(413,'Anfrage zu groß.');}parts.push(value);}}finally{reader.releaseLock();}
 let raw=new Uint8Array(size),offset=0;for(const p of parts){raw.set(p,offset);offset+=p.length;}
 try{const v=JSON.parse(new TextDecoder().decode(raw));if(!v||typeof v!=='object'||Array.isArray(v))throw Error();return v;}catch{fail(400,'Ungültiges JSON.');}
}
async function auth(req,db){
 let token=key(bearer(req),'fms_');
 let u=await one(db,'SELECT u.id,u.name,CASE WHEN u.id=(SELECT user_id FROM setup WHERE id=1) THEN 1 ELSE 0 END AS admin FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.hash=? AND s.expires_at>?',await hash(token),now());
 if(!u)fail(401,'Sitzung abgelaufen. Bitte erneut anmelden.');return u;
}
async function issue(db,user){
 const session=random('fms_'),t=now();
 // Expire only access sessions; no inventory or account data is deleted.
 await exec(db,'DELETE FROM sessions WHERE user_id=? AND expires_at<=?',user.id,t);
 await exec(db,'INSERT INTO sessions(hash,user_id,expires_at) VALUES(?,?,?)',await hash(session),user.id,t+SESSION_MS);
 return {session,expiresAt:t+SESSION_MS,user:{id:user.id,name:user.name,admin:!!user.admin}};
}
async function member(db,farm,user,allowed){
 let r=await one(db,'SELECT role FROM members WHERE farm_id=? AND user_id=?',identifier(farm),user.id);
 if(!r)fail(404,'Farm nicht gefunden.');if(allowed&&!allowed.includes(r.role))fail(403,'Keine Berechtigung.');return r.role;
}
async function initialize(db){
 await db.batch(schema.map(sql=>db.prepare(sql)));
 await db.batch(seedTutorials.map(t=>stmt(db,'INSERT OR IGNORE INTO tutorials(id,title,steps,published,updated_at) VALUES(?,?,?,1,?)',t.id,t.title,JSON.stringify(t.steps),now())));
}
async function setup(req,env){
 if(await one(env.DB,'SELECT id FROM setup WHERE id=1').catch(()=>null))fail(409,'Einrichtung dauerhaft abgeschlossen.');
 const secret=env.SETUP_SECRET||'', supplied=bearer(req);
 if(secret.length<32||supplied.length>256||!await equal(secret,supplied))fail(403,'Einrichtung nicht freigegeben.');
 const v=await body(req),name=text(v.name,64,'Name'),farmName=text(v.farm,80,'Farmname'),db=env.DB;
 await initialize(db);
 if(await one(db,'SELECT id FROM setup WHERE id=1'))fail(409,'Bereits eingerichtet.');
 const uid=crypto.randomUUID(),fid=crypto.randomUUID(),loginKey=random('fmkey_'),t=now();
 try{await db.batch([
  stmt(db,'INSERT INTO users(id,name,key_hash,admin,created_at) VALUES(?,?,?,1,?)',uid,name,await hash(loginKey),t),
  stmt(db,'INSERT INTO setup(id,user_id) VALUES(1,?)',uid),
  stmt(db,'INSERT INTO farms(id,name,created_at) VALUES(?,?,?)',fid,farmName,t),
  stmt(db,"INSERT INTO members(farm_id,user_id,role) VALUES(?,?,'owner')",fid,uid)
 ]);}catch(e){if(await one(db,'SELECT id FROM setup WHERE id=1'))fail(409,'Bereits eingerichtet.');throw e;}
 return json({loginKey,farm:{id:fid,name:farmName},...await issue(db,{id:uid,name,admin:1})},201);
}

const credentialsDDL = "CREATE TABLE IF NOT EXISTS credentials (username TEXT PRIMARY KEY, user_id TEXT NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE, salt TEXT NOT NULL, verifier_hash TEXT NOT NULL)";
function username(v){if(typeof v!=='string'||!/^[a-zA-Z0-9._-]{3,32}$/.test(v))fail(400,'Benutzername: 3–32 Buchstaben, Zahlen, Punkte, _ oder -');return v.toLowerCase();}
function verifier(v){if(typeof v!=='string'||!/^[a-f0-9]{64}$/.test(v))fail(400,'Anmeldedaten ungültig.');return v;}
async function storeVerifier(v,salt){return hash('layermesh:verifier:v1:'+salt+':'+v);}
async function registerAccount(req,db){
 const v=await body(req),name=text(v.name,64,'Name'),login=username(v.username),proof=verifier(v.verifier),t=now();
 await db.prepare(credentialsDDL).run();
 if(await one(db,'SELECT username FROM credentials WHERE username=?',login))fail(409,'Benutzername nicht verfügbar.');
 const uid=crypto.randomUUID(),recovery=random('fmkey_'),salt=random('salt_'),fid=crypto.randomUUID();
 let writes=[stmt(db,'INSERT INTO users(id,name,key_hash,admin,created_at) VALUES(?,?,?,0,?)',uid,name,await hash(recovery),t),stmt(db,'INSERT INTO credentials(username,user_id,salt,verifier_hash) VALUES(?,?,?,?)',login,uid,salt,await storeVerifier(proof,salt))];
 if(v.invite){
   const inv=await hash(key(v.invite,'fmi_'));let i=await one(db,'SELECT farm_id,role FROM invites WHERE hash=? AND used_by IS NULL AND expires_at>?',inv,t);
   if(!i)fail(400,'Einladung ungültig oder abgelaufen.');
   writes.push(stmt(db,'INSERT INTO members(farm_id,user_id,role) VALUES((SELECT farm_id FROM invites WHERE hash=? AND used_by IS NULL AND expires_at>?),?,?)',inv,t,uid,i.role),stmt(db,'UPDATE invites SET used_by=? WHERE hash=? AND used_by IS NULL AND expires_at>?',uid,inv,t));
 }else{
   writes.push(stmt(db,'INSERT INTO farms(id,name,created_at) VALUES(?,?,?)',fid,'Meine Farm',t),stmt(db,"INSERT INTO members(farm_id,user_id,role) VALUES(?,?,'owner')",fid,uid));
 }
 try{await db.batch(writes);}catch(e){if(await one(db,'SELECT username FROM credentials WHERE username=?',login))fail(409,'Benutzername nicht verfügbar.');throw e;}
 return json({...await issue(db,{id:uid,name,admin:0})},201);
}

const googleRedirect='https://layermesh-cloud.mio-raphael.workers.dev/v1/google/callback';
const googleEnabled=env=>!!(env.GOOGLE_CLIENT_ID&&env.GOOGLE_CLIENT_SECRET);
async function googleTables(db){
 await db.batch([
 db.prepare("CREATE TABLE IF NOT EXISTS google_identity (subject TEXT PRIMARY KEY, user_id TEXT NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE)"),
 db.prepare("CREATE TABLE IF NOT EXISTS google_flow (state_hash TEXT PRIMARY KEY, poll_hash TEXT NOT NULL UNIQUE, verifier TEXT NOT NULL, expires_at INTEGER NOT NULL, user_id TEXT REFERENCES users(id), phase TEXT NOT NULL DEFAULT 'pending')")
 ]);
}
function googlePage(message){return new Response('<!doctype html><html lang="de"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Layer Mesh</title><body><h1>Layer Mesh</h1><p>'+message+'</p></body></html>',{headers:{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store','Referrer-Policy':'no-referrer','Content-Security-Policy':"default-src 'none'; frame-ancestors 'none'",'X-Content-Type-Options':'nosniff'}})}
function b64url(bytes){return btoa(String.fromCharCode(...bytes)).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'');}
async function googleStart(db,env){
 if(!googleEnabled(env))fail(503,'Google-Anmeldung ist noch nicht eingerichtet.');
 await googleTables(db);
 await exec(db,'DELETE FROM google_flow WHERE expires_at<=?',now());
 let state=random('gs_'),poll=random('gp_'),verifier=random('gv_');
 let challenge=b64url(new Uint8Array(await crypto.subtle.digest('SHA-256',encoder.encode(verifier))));
 await exec(db,'INSERT INTO google_flow(state_hash,poll_hash,verifier,expires_at) VALUES(?,?,?,?)',await hash(state),await hash(poll),verifier,now()+600000);
 const url=new URL('https://accounts.google.com/o/oauth2/v2/auth');
 url.search=new URLSearchParams({client_id:env.GOOGLE_CLIENT_ID,redirect_uri:googleRedirect,response_type:'code',scope:'openid profile',state,code_challenge:challenge,code_challenge_method:'S256',prompt:'select_account'}).toString();
 return json({url:url.href,poll});
}
async function googleCallback(url,db,env){
 if(!googleEnabled(env))return googlePage('Google-Anmeldung ist nicht eingerichtet.');
 let state=url.searchParams.get('state')||'',code=url.searchParams.get('code')||'';
 if(!/^gs_[a-f0-9]{64}$/.test(state)||!code||code.length>2048)return googlePage('Anmeldung abgebrochen oder ungültig. Kehre zur App zurück.');
 let h=await hash(state),flow=await one(db,"SELECT verifier FROM google_flow WHERE state_hash=? AND expires_at>? AND phase='pending'",h,now());
 if(!flow||!changed(await exec(db,"UPDATE google_flow SET phase='processing' WHERE state_hash=? AND phase='pending' AND expires_at>?",h,now())))return googlePage('Anmeldung abgelaufen. Kehre zur App zurück.');
 try{
 const res=await fetch('https://oauth2.googleapis.com/token',{method:'POST',redirect:'error',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams({code,client_id:env.GOOGLE_CLIENT_ID,client_secret:env.GOOGLE_CLIENT_SECRET,redirect_uri:googleRedirect,grant_type:'authorization_code',code_verifier:flow.verifier})});
 if(!res.ok)throw Error('Google token exchange failed');
 const tok=await res.json();if(typeof tok.access_token!=='string')throw Error('Missing token');
 const infoRes=await fetch('https://openidconnect.googleapis.com/v1/userinfo',{redirect:'error',headers:{Authorization:'Bearer '+tok.access_token}});
 if(!infoRes.ok)throw Error('Google userinfo failed');
 const info=await infoRes.json();if(typeof info.sub!=='string'||!info.sub||info.sub.length>255)throw Error('Invalid subject');
 let existing=await one(db,'SELECT user_id FROM google_identity WHERE subject=?',info.sub),uid=existing?.user_id;
 if(!uid){
  uid=crypto.randomUUID();let fid=crypto.randomUUID(),name=typeof info.name==='string'&&info.name.trim()?info.name.trim().slice(0,64):'Google-Nutzer';
  try{await db.batch([
    stmt(db,'INSERT INTO users(id,name,key_hash,admin,created_at) VALUES(?,?,?,0,?)',uid,name,await hash(random('fmkey_')),now()),
    stmt(db,'INSERT INTO google_identity(subject,user_id) VALUES(?,?)',info.sub,uid),
    stmt(db,'INSERT INTO farms(id,name,created_at) VALUES(?,?,?)',fid,'Meine Farm',now()),
    stmt(db,"INSERT INTO members(farm_id,user_id,role) VALUES(?,?,'owner')",fid,uid)
  ]);}catch(e){let again=await one(db,'SELECT user_id FROM google_identity WHERE subject=?',info.sub);if(!again)throw e;uid=again.user_id;}
 }
 await exec(db,"UPDATE google_flow SET user_id=?,phase='complete',verifier='' WHERE state_hash=? AND phase='processing'",uid,h);
 return googlePage('Anmeldung abgeschlossen. Du kannst jetzt zur Layer Mesh App zurückkehren.');
 }catch{await exec(db,"UPDATE google_flow SET phase='failed',verifier='' WHERE state_hash=?",h);return googlePage('Anmeldung fehlgeschlagen. Bitte erneut in der App versuchen.');}
}
async function googlePoll(req,db,env){
 if(!googleEnabled(env))fail(503,'Google-Anmeldung ist nicht eingerichtet.');
 const v=await body(req),poll=key(v.poll,'gp_'),h=await hash(poll);
 let f=await one(db,'SELECT phase,user_id FROM google_flow WHERE poll_hash=? AND expires_at>?',h,now());
 if(!f||f.phase==='failed')fail(400,'Google-Anmeldung abgelaufen oder fehlgeschlagen.');
 if(f.phase!=='complete')return json({pending:true});
 if(!changed(await exec(db,"DELETE FROM google_flow WHERE poll_hash=? AND phase='complete' AND expires_at>?",h,now())))fail(409,'Anmeldung bereits verwendet.');
 // Google identities never obtain the original administrator identity by name or email.
 const u=await one(db,'SELECT id,name,CASE WHEN id=(SELECT user_id FROM setup WHERE id=1) THEN 1 ELSE 0 END AS admin FROM users WHERE id=?',f.user_id);
 if(!u)fail(401,'Konto nicht verfügbar.');return json(await issue(db,u));
}

async function passwordLogin(req,db){
 const v=await body(req),login=username(v.username),proof=verifier(v.verifier);
 const u=await one(db,'SELECT u.id,u.name,c.salt,c.verifier_hash,CASE WHEN u.id=(SELECT user_id FROM setup WHERE id=1) THEN 1 ELSE 0 END AS admin FROM credentials c JOIN users u ON u.id=c.user_id WHERE c.username=?',login).catch(()=>null);
 const digest=await storeVerifier(proof,u?.salt||'dummy');
 if(!await equal(digest,u?.verifier_hash||'0'.repeat(64))||!u)fail(401,'Anmeldedaten ungültig.');
 return json(await issue(db,u));
}
async function linkCredentials(req,db,user){
 const v=await body(req),login=username(v.username),proof=verifier(v.verifier),recovery=await hash(key(v.loginKey,'fmkey_'));
 if(!await one(db,'SELECT id FROM users WHERE id=? AND key_hash=?',user.id,recovery))fail(401,'Wiederherstellungsschlüssel erforderlich.');
 await db.prepare(credentialsDDL).run();
 const other=await one(db,'SELECT user_id FROM credentials WHERE username=?',login);
 if(other&&other.user_id!==user.id)fail(409,'Benutzername nicht verfügbar.');
 const salt=random('salt_'),digest=await storeVerifier(proof,salt);
 try{await db.batch([stmt(db,'DELETE FROM credentials WHERE user_id=?',user.id),stmt(db,'INSERT INTO credentials(username,user_id,salt,verifier_hash) VALUES(?,?,?,?)',login,user.id,salt,digest),stmt(db,'DELETE FROM sessions WHERE user_id=?',user.id)]);}catch(e){if(await one(db,'SELECT username FROM credentials WHERE username=?',login))fail(409,'Benutzername nicht verfügbar.');throw e;}
 return json(await issue(db,user));
}

async function login(req,db){
 const v=await body(req),secret=key(v.loginKey,'fmkey_');
 const user=await one(db,'SELECT id,name,CASE WHEN id=(SELECT user_id FROM setup WHERE id=1) THEN 1 ELSE 0 END AS admin FROM users WHERE key_hash=?',await hash(secret));
 if(!user)fail(401,'Zugangsdaten ungültig.');return json(await issue(db,user));
}
async function join(req,db){
 let v=await body(req),inviteHash=await hash(key(v.invite,'fmi_')),name=text(v.name,64,'Name'),t=now();
 let invite=await one(db,'SELECT farm_id,role FROM invites WHERE hash=? AND used_by IS NULL AND expires_at>?',inviteHash,t);
 if(!invite)fail(400,'Einladung ungültig oder abgelaufen.');
 let uid=crypto.randomUUID(),loginKey=random('fmkey_');
 try{await db.batch([
  stmt(db,'INSERT INTO users(id,name,key_hash,admin,created_at) VALUES(?,?,?,0,?)',uid,name,await hash(loginKey),t),
  stmt(db,'INSERT INTO members(farm_id,user_id,role) VALUES((SELECT farm_id FROM invites WHERE hash=? AND used_by IS NULL AND expires_at>?),?,?)',inviteHash,t,uid,invite.role),
  stmt(db,'UPDATE invites SET used_by=? WHERE hash=? AND used_by IS NULL AND expires_at>?',uid,inviteHash,t)
 ]);}catch(e){if(!await one(db,'SELECT hash FROM invites WHERE hash=? AND used_by IS NULL AND expires_at>?',inviteHash,t))fail(409,'Einladung wurde bereits verwendet.');throw e;}
 return json({loginKey,farmId:invite.farm_id,...await issue(db,{id:uid,name,admin:0})},201);
}
const fields={
 spools:['brand','name','material','color','total','remain','price','location','tag','sku'],
 printers:['brand','name','type','protocol','ace','slots','provider','status','nozzle','bed','progress'],
 jobs:['name','date','printer','grams','hours','price','spool','spoolId','status','material','cost','note','project','kwh'],
 projects:['name','desc','status'],
 maintenance:['name','printer','date','note','status','task','due'],
 settings:['electric','power','dark'],
 connections:['provider','label','state']
};
const kinds=Object.keys(fields);
function clean(kind,value){
 if(!Object.hasOwn(fields,kind)||!value||typeof value!=='object'||Array.isArray(value))fail(400,'Datensatz ungültig.');
 let out={};
 for(const k of Object.keys(value)){
  if(!fields[kind].includes(k))fail(400,'Nicht unterstütztes Feld: '+k);
  let v=value[k];
  if(typeof v==='string'&&v.length<=2000||typeof v==='number'&&Number.isFinite(v)||typeof v==='boolean'||v===null){out[k]=v;continue;}
  if(kind==='printers'&&k==='slots'&&Array.isArray(v)&&v.length<=64&&v.every(x=>typeof x==='string'&&x.length<=96)){out[k]=v;continue;}
  fail(400,'Ungültiger Feldwert: '+k);
 }
 if(kind==='spools'&&('total'in out||'remain'in out)){
   if(typeof out.total!=='number'||typeof out.remain!=='number'||out.total<=0||out.remain<0||out.remain>out.total)fail(400,'Gewicht prüfen.');
 }
 if(kind==='spools'&&out.color&&!/^#[0-9a-f]{6}$/i.test(out.color))fail(400,'Farbe prüfen.');
 const data=JSON.stringify(out);if(encoder.encode(data).length>16000)fail(413,'Datensatz zu groß.');return data;
}
function decodeRecord(row){return {...row,data:JSON.parse(row.data),deleted:!!row.deleted};}
async function recordRoute(req,db,user,url,parts){
 const farm=parts[2],kind=parts[4],id=parts[5],method=req.method;
 if(!kinds.includes(kind))fail(404,'Datentyp unbekannt.');
 await member(db,farm,user,method==='GET'?null:['owner','member']);
 if(method==='GET'&&!id){
  const after=url.searchParams.get('after')||'';
  if(after)identifier(after);
  const rows=await many(db,'SELECT id,data,revision,deleted,updated_at,updated_by FROM records WHERE farm_id=? AND kind=? AND id>? ORDER BY id LIMIT 101',farm,kind,after);
  return json({records:rows.slice(0,100).map(decodeRecord),next:rows.length>100?rows[99].id:null});
 }
 if(!id)fail(404,'ID fehlt.');identifier(id);
 if(method==='GET'){let row=await one(db,'SELECT id,data,revision,deleted,updated_at,updated_by FROM records WHERE farm_id=? AND kind=? AND id=?',farm,kind,id);if(!row)fail(404,'Datensatz fehlt.');return json(decodeRecord(row));}
 if(method!=='PUT'&&method!=='DELETE')fail(405,'Methode nicht erlaubt.');
 const b=await body(req),rev=b.revision;
 if(!Number.isSafeInteger(rev)||rev<0)fail(400,'Revision fehlt.');
 let data=method==='DELETE'?'{}':clean(kind,b.data),deleted=method==='DELETE'?1:0,t=now(),result;
 if(rev===0){if(deleted)fail(400,'Zum Löschen ist eine aktuelle Revision nötig.');
   result=await exec(db,'INSERT OR IGNORE INTO records(farm_id,kind,id,data,revision,deleted,updated_at,updated_by) VALUES(?,?,?,?,1,0,?,?)',farm,kind,id,data,t,user.id);
 }else{
   result=await exec(db,'UPDATE records SET data=?,revision=revision+1,deleted=?,updated_at=?,updated_by=? WHERE farm_id=? AND kind=? AND id=? AND revision=?',data,deleted,t,user.id,farm,kind,id,rev);
 }
 if(!changed(result))fail(409,'Datensatz wurde inzwischen geändert. Neu laden.');
 return json({id,revision:rev+1,deleted:!!deleted,updated_at:t},rev===0?201:200);
}
async function farmRoute(req,db,user,url,p){
 let method=req.method;
 if(p.length===2){
  if(method==='GET')return json({farms:await many(db,'SELECT f.id,f.name,m.role FROM members m JOIN farms f ON f.id=m.farm_id WHERE m.user_id=? ORDER BY f.name',user.id)});
  if(method==='POST'){
    let v=await body(req),name=text(v.name,80,'Farmname'),id=crypto.randomUUID();
    await db.batch([stmt(db,'INSERT INTO farms(id,name,created_at) VALUES(?,?,?)',id,name,now()),stmt(db,"INSERT INTO members(farm_id,user_id,role) VALUES(?,?,'owner')",id,user.id)]);
    return json({id,name,role:'owner'},201);
  }
 }
 if(p[3]==='records')return recordRoute(req,db,user,url,p);
 let farm=p[2];if(!farm)fail(404,'Farm fehlt.');
 if(p[3]==='members'&&method==='GET'){
  await member(db,farm,user);
  return json({members:await many(db,'SELECT u.id,u.name,m.role FROM members m JOIN users u ON u.id=m.user_id WHERE m.farm_id=? ORDER BY u.name LIMIT 100',farm)});
 }
 if(p[3]==='members'&&p[4]&&method==='DELETE'){
  await member(db,farm,user,['owner']);identifier(p[4]);
  let result=await exec(db,"DELETE FROM members WHERE farm_id=? AND user_id=? AND role<>'owner'",farm,p[4]);
  if(!changed(result))fail(404,'Mitglied fehlt oder ist Eigentümer.');return json({ok:true});
 }
 if(p[3]==='invites'&&method==='POST'){
  await member(db,farm,user,['owner']);let v=await body(req),role=v.role||'member';
  if(!['member','viewer'].includes(role))fail(400,'Ungültige Rolle.');
  const invite=random('fmi_'),expiresAt=now()+INVITE_MS;
  await exec(db,'INSERT INTO invites(hash,farm_id,role,expires_at) VALUES(?,?,?,?)',await hash(invite),farm,role,expiresAt);return json({invite,expiresAt},201);
 }
 fail(404,'Unbekannte Farmaktion.');
}
async function ticketRoute(req,db,user,p){
 let method=req.method;
 if(p.length===2&&method==='GET'){
  let rows=user.admin?await many(db,'SELECT id,user_id,title,status,created_at,updated_at FROM tickets ORDER BY updated_at DESC LIMIT 100'):await many(db,'SELECT id,title,status,created_at,updated_at FROM tickets WHERE user_id=? ORDER BY updated_at DESC LIMIT 100',user.id);
  return json({tickets:rows});
 }
 if(p.length===2&&method==='POST'){
  let v=await body(req),title=text(v.title,160,'Titel'),message=supportText(v.message),id=crypto.randomUUID(),t=now();
  await db.batch([stmt(db,'INSERT INTO tickets(id,user_id,title,created_at,updated_at) VALUES(?,?,?,?,?)',id,user.id,title,t,t),
   stmt(db,'INSERT INTO messages(id,ticket_id,author,body,created_at) VALUES(?,?,?,?,?)',crypto.randomUUID(),id,user.id,message,t)]);return json({id},201);
 }
 let id=identifier(p[2]),ticket=await one(db,'SELECT * FROM tickets WHERE id=?',id);
 if(!ticket||(!user.admin&&ticket.user_id!==user.id))fail(404,'Anfrage fehlt.');
 if(method==='GET'&&p.length===3)return json({ticket,messages:await many(db,'SELECT m.id,u.name AS author,m.body,m.created_at FROM messages m JOIN users u ON u.id=m.author WHERE m.ticket_id=? ORDER BY m.created_at,m.id LIMIT 200',id)});
 if(method==='POST'&&p[3]==='messages'){
  let v=await body(req),message=supportText(v.message),t=now();if(ticket.status==='closed')fail(409,'Anfrage geschlossen.');
  await db.batch([stmt(db,'INSERT INTO messages(id,ticket_id,author,body,created_at) VALUES(?,?,?,?,?)',crypto.randomUUID(),id,user.id,message,t),stmt(db,'UPDATE tickets SET updated_at=? WHERE id=?',t,id)]);return json({ok:true},201);
 }
 if(method==='PATCH'&&p.length===3){
  if(!user.admin)fail(403,'Nur Support-Administrator.');let v=await body(req);if(!['open','closed'].includes(v.status))fail(400,'Ungültiger Status.');
  await exec(db,'UPDATE tickets SET status=?,updated_at=? WHERE id=?',v.status,now(),id);return json({ok:true});
 }
 fail(404,'Unbekannte Supportaktion.');
}
function supportText(v){
 const t=text(v,4000,'Nachricht');if(/(?:fmkey_|fms_|fmi_)[a-f0-9]{32,}|Bearer\s+[A-Za-z0-9._-]{20,}|eyJ[A-Za-z0-9_-]{20,}\./i.test(t))fail(400,'Bitte keine Zugangsdaten senden.');return t;
}
async function tutorials(req,db,user,p){
 if(req.method==='GET'){
   const rows=await many(db,'SELECT id,title,steps,updated_at FROM tutorials WHERE published=1 ORDER BY id LIMIT 100');
   return json({tutorials:rows.map(x=>({...x,steps:JSON.parse(x.steps)}))});
 }
 if(!user?.admin)fail(403,'Nur Administrator.');
 if(req.method!=='PUT'||!p[2])fail(405,'Methode nicht erlaubt.');
 const id=identifier(p[2]),v=await body(req),title=text(v.title,120,'Titel');
 if(!Array.isArray(v.steps)||v.steps.length<1||v.steps.length>30)fail(400,'Schritte prüfen.');
 const routes=['dashboard','printers','cloud','ace','spools','stock','scanner','labels','files','history','calculator','projects','stats','maintenance','settings','tutorial'];
 const steps=v.steps.map(s=>{
   if(!s||typeof s!=='object'||!routes.includes(s.route))fail(400,'Tutorial-Ziel ungültig.');
   return {title:text(s.title,100,'Schritt'),text:text(s.text,1000,'Anleitung'),route:s.route};
 });
 const stepsJson=JSON.stringify(steps);if(encoder.encode(stepsJson).length>16000)fail(413,'Tutorial zu groß.');
 await exec(db,'INSERT INTO tutorials(id,title,steps,published,updated_at) VALUES(?,?,?,?,?) ON CONFLICT(id) DO UPDATE SET title=excluded.title,steps=excluded.steps,published=excluded.published,updated_at=excluded.updated_at',id,title,stepsJson,v.published===true?1:0,now());return json({ok:true});
}
async function handle(req,env){
 const url=new URL(req.url),p=url.pathname.split('/').filter(Boolean),method=req.method,db=env.DB;
 if(method==='GET'&&url.pathname==='/')return setupPage();
 if(method==='GET'&&url.pathname==='/setup.js')return setupScript();
 if(method==='GET'&&url.pathname==='/admin')return adminPage();
 if(method==='GET'&&url.pathname==='/admin.js')return adminScript();
 if(!db)fail(503,'D1-Datenbank nicht verbunden.');
 if(method==='GET'&&url.pathname==='/v1/health'){
   let initialized=false;try{initialized=!!await one(db,'SELECT id FROM setup WHERE id=1');}catch{}
   return json({service:'layermesh-cloud',api:1,initialized});
 }
 if(method==='POST'&&url.pathname==='/v1/setup')return setup(req,env);
 // Do not run costly DDL on normal public requests.
 if(!await one(db,'SELECT id FROM setup WHERE id=1').catch(()=>null))fail(503,'Dienst noch nicht eingerichtet.');
 if(method==='POST'&&['/v1/login','/v1/join','/v1/register','/v1/password-login','/v1/link-credentials','/v1/google/start','/v1/google/poll'].includes(url.pathname)&&env.AUTH_LIMIT&&!(await env.AUTH_LIMIT.limit({key:req.headers.get('CF-Connecting-IP')||'unknown'})).success)fail(429,'Zu viele Anmeldeversuche. Bitte später erneut versuchen.');
 if(method==='GET'&&url.pathname==='/v1/auth-options')return json({google:googleEnabled(env)});
 if(method==='POST'&&url.pathname==='/v1/google/start')return googleStart(db,env);
 if(method==='GET'&&url.pathname==='/v1/google/callback')return googleCallback(url,db,env);
 if(method==='POST'&&url.pathname==='/v1/google/poll')return googlePoll(req,db,env);
 if(method==='POST'&&url.pathname==='/v1/register')return registerAccount(req,db);
 if(method==='POST'&&url.pathname==='/v1/password-login')return passwordLogin(req,db);
 if(method==='POST'&&url.pathname==='/v1/login')return login(req,db);
 if(method==='POST'&&url.pathname==='/v1/join')return join(req,db);
 if(method==='GET'&&url.pathname==='/v1/tutorials')return tutorials(req,db,null,p);
 if(p[0]!=='v1')fail(404,'Nicht gefunden.');
 const user=await auth(req,db);
 if(env.USER_LIMIT&&!(await env.USER_LIMIT.limit({key:user.id})).success)fail(429,'Zu viele Anfragen. Bitte später erneut versuchen.');
 if(method==='POST'&&url.pathname==='/v1/link-credentials')return linkCredentials(req,db,user);
 if(method==='GET'&&url.pathname==='/v1/me')return json({id:user.id,name:user.name,admin:!!user.admin});
 if(method==='POST'&&url.pathname==='/v1/logout'){await exec(db,'DELETE FROM sessions WHERE hash=?',await hash(bearer(req)));return json({ok:true});}
 if(method==='POST'&&url.pathname==='/v1/rotate-key'){
   const v=await body(req),old=await hash(key(v.loginKey,'fmkey_'));
   if(!await one(db,'SELECT id FROM users WHERE id=? AND key_hash=?',user.id,old))fail(401,'Aktueller Zugangsschlüssel erforderlich.');
   const next=random('fmkey_');const results=await db.batch([stmt(db,'DELETE FROM sessions WHERE user_id=? AND EXISTS(SELECT 1 FROM users WHERE id=? AND key_hash=?)',user.id,user.id,old),stmt(db,'UPDATE users SET key_hash=? WHERE id=? AND key_hash=?',await hash(next),user.id,old)]);
   if(!changed(results[1]))fail(409,'Schlüssel wurde inzwischen geändert.');
   return json({loginKey:next,...await issue(db,user)});
 }
 if(p[1]==='farms')return farmRoute(req,db,user,url,p);
 if(p[1]==='my'&&p[2]==='tickets')return ticketRoute(req,db,{...user,admin:0},[p[0],...p.slice(2)]);
 if(p[1]==='admin'){
   if(!user.admin)fail(403,'Nur der ursprüngliche Administrator hat Zugriff.');
   if(method==='GET'&&p[2]==='dashboard'&&p.length===3){
     let counts={};for(const table of ['users','farms','tickets','tutorials'])counts[table]=(await one(db,'SELECT COUNT(*) AS n FROM '+table)).n;
     return json({counts,tickets:await many(db,'SELECT id,title,status,updated_at FROM tickets ORDER BY updated_at DESC LIMIT 100'),tutorials:(await many(db,'SELECT id,title,steps,published,updated_at FROM tutorials ORDER BY id LIMIT 100')).map(r=>({...r,steps:JSON.parse(r.steps)}))});
   }
   if(method==='GET'&&p[2]==='users'&&p.length===3)return json({users:await many(db,"SELECT u.id,u.name,u.created_at,CASE WHEN u.id=(SELECT user_id FROM setup WHERE id=1) THEN 1 ELSE 0 END AS admin FROM users u ORDER BY u.created_at DESC LIMIT 100")});
   if(method==='POST'&&p[2]==='tickets'&&p[4]==='close'&&p.length===5){let id=identifier(p[3]);if(!changed(await exec(db,"UPDATE tickets SET status='closed',updated_at=? WHERE id=?",now(),id)))fail(404,'Anfrage fehlt.');return json({ok:true});}
   if(p[2]==='tickets')return ticketRoute(req,db,user,[p[0],...p.slice(2)]);
   if(p[2]==='tutorials')return tutorials(req,db,user,[p[0],...p.slice(2)]);
   fail(404,'Unbekannte Adminaktion.');
 }
 if(p[1]==='tickets')return ticketRoute(req,db,user,p);
 if(p[1]==='tutorials')return tutorials(req,db,user,p);
 fail(404,'Nicht gefunden.');
}
export default {async fetch(req,env){
 try{return await handle(req,env);}catch(e){if(e instanceof ApiError)return json({error:e.message},e.status);return json({error:'Serverfehler.'},500);}
}};
