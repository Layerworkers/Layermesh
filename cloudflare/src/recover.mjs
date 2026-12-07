const headers={'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-ancestors 'none'"};
const html='<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Layer Mesh · Kontowiederherstellung</title><style>body{font:16px system-ui;background:#101918;color:#e5efec;max-width:520px;margin:40px auto;padding:18px}form{display:grid;gap:12px}label{display:grid;gap:6px}input,button{box-sizing:border-box;width:100%;padding:12px;background:#1c302a;color:inherit;border:1px solid #56766b;border-radius:8px;font:inherit}button{background:#237a60}p{line-height:1.5}a{color:#7ee2bd}</style><script src="/recover.js" defer></script></head><body><h1>Layer Mesh</h1><h2>Bestehendes Konto wiederherstellen</h2><p>Nur für Konten mit einem bereits vorhandenen persönlichen Zugangsschlüssel. Die Zuordnung zum bestehenden Konto, seine Farmen und Administratorrechte bleiben unverändert. Kein neues Administratorkonto wird erstellt.</p><form id="form"><label>Ursprünglicher Zugangsschlüssel<input id="key" type="password" required autocomplete="off"></label><label>Benutzername<input id="username" required pattern="[A-Za-z0-9._-]{3,32}" autocomplete="username" autocapitalize="none"></label><label>Neues Passwort<input id="password" type="password" minlength="12" maxlength="128" required autocomplete="new-password"></label><label>Passwort wiederholen<input id="repeat" type="password" minlength="12" maxlength="128" required autocomplete="new-password"></label><button id="submit">Anmeldedaten speichern</button></form><p id="status" role="status"></p><p>Deine Zugangsdaten werden nicht im Browser gespeichert. Andere Sitzungen werden nach erfolgreicher Änderung abgemeldet.</p></body></html>';
const js = String.raw`
const $=id=>document.getElementById(id);
async function call(path,data,session=''){
 const r=await fetch('/v1/'+path,{method:'POST',headers:{'Content-Type':'application/json',...(session?{Authorization:'Bearer '+session}:{})},body:JSON.stringify(data),cache:'no-store',redirect:'error'});
 const j=await r.json();if(!r.ok)throw Error(j.error||'Anfrage fehlgeschlagen');return j;
}
async function proof(username,password){
 const enc=new TextEncoder(),key=await crypto.subtle.importKey('raw',enc.encode(password),'PBKDF2',false,['deriveBits']);
 const bytes=new Uint8Array(await crypto.subtle.deriveBits({name:'PBKDF2',salt:enc.encode('layer-mesh:password:v1:'+username),iterations:600000,hash:'SHA-256'},key,256));
 return Array.from(bytes,b=>b.toString(16).padStart(2,'0')).join('');
}
$('form').onsubmit=async e=>{
 e.preventDefault();if($('password').value!==$('repeat').value){$('status').textContent='Passwörter stimmen nicht überein.';return;}
 const loginKey=$('key').value.trim(),username=$('username').value.toLowerCase(),password=$('password').value;
 $('submit').disabled=true;$('key').value='';$('password').value='';$('repeat').value='';let session='';
 try{
 const a=await call('login',{loginKey});session=a.session;
 const b=await call('link-credentials',{username,verifier:await proof(username,password),loginKey},session);session=b.session;
 $('status').textContent='Anmeldedaten gespeichert. Du kannst dich jetzt in Android oder Windows mit Benutzername und Passwort anmelden.'+(b.user.admin?' Deine Administratorrechte bleiben erhalten.':'');
 }catch(err){$('status').textContent=err.message;}finally{if(session)try{await call('logout',{},session)}catch{}$('submit').disabled=false;}
};
`;
export const recoverPage=()=>new Response(html,{headers:{...headers,'Content-Type':'text/html; charset=utf-8'}});
export const recoverScript=()=>new Response(js,{headers:{...headers,'Content-Type':'text/javascript; charset=utf-8'}});
