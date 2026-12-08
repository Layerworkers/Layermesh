import qrSource from './jsqr.mjs';
import clientSource from './web-client.mjs';
// Same-origin browser session. The underlying mobile API remains unchanged.
const cookieName='__Secure-layermesh_web';
const headers={'Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','Strict-Transport-Security':'max-age=31536000','Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; manifest-src 'self'; media-src 'self' blob:; base-uri 'none'; frame-ancestors 'none'; form-action 'none'",'X-Frame-Options':'DENY'};
function response(body,type='text/html; charset=utf-8',extra={}){return new Response(body,{headers:{...headers,'Content-Type':type,...extra}})}
function error(status,message){return new Response(JSON.stringify({error:message}),{status,headers:{...headers,'Content-Type':'application/json; charset=utf-8'}})}
function sessionCookie(value,age){return cookieName+'='+value+'; Path=/app; Max-Age='+age+'; Secure; HttpOnly; SameSite=Strict'}
export function webPage(){return response('<!doctype html><html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"><meta name="theme-color" content="#176c59"><meta name="apple-mobile-web-app-capable" content="yes"><link rel="manifest" href="/app/manifest.webmanifest"><link rel="apple-touch-icon" href="/app/icon.svg"><title>Layer Mesh</title><style>'+css+'</style><script src="/app/qr.js?v=2" defer></script><script src="/app/client.js?v=2" defer></script></head><body><aside><div class="brand"><span class="logo">LM</span><div>Layer Mesh<small>PRINT & MATERIAL</small></div></div><nav id="nav" hidden></nav></aside><main><header><span>Workspace / <b id="crumb">Anmeldung</b></span><button id="theme" type="button" aria-label="Farbschema wechseln">◐</button></header><div id="notice" role="status" hidden></div><section id="content"><p>Layer Mesh wird geladen …</p><p>Falls die Anmeldung nicht erscheint: <a href="/app?v=2">Seite neu öffnen</a>. JavaScript muss aktiviert sein.</p><noscript>Bitte JavaScript im Browser aktivieren.</noscript></section></main></body></html>')}
export function webManifest(){return response(JSON.stringify({name:'Layer Mesh',short_name:'Layer Mesh',id:'/app',start_url:'/app',scope:'/app',display:'standalone',background_color:'#f3f5f6',theme_color:'#176c59',icons:[{src:'/app/icon.svg',sizes:'any',type:'image/svg+xml',purpose:'any'}]}),'application/manifest+json')}
export function webIcon(){return response('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 192 192"><rect width="192" height="192" rx="40" fill="#176c59"/><path d="M43 54h33v63h44v26H43zm80 0h26v89h-26z" fill="#fff"/><circle cx="136" cy="40" r="8" fill="#96e2c6"/></svg>','image/svg+xml')}
const routes=[
 [/^me$/,'GET'],[/^farms$/,'GET POST'],[/^farms\/[A-Za-z0-9_-]{1,96}\/members$/,'GET'],[/^farms\/[A-Za-z0-9_-]{1,96}\/invites$/,'POST'],
 [/^farms\/[A-Za-z0-9_-]{1,96}\/records\/(?:spools|printers|jobs|projects|maintenance)$/,'GET'],
 [/^farms\/[A-Za-z0-9_-]{1,96}\/records\/spools\/[A-Za-z0-9_-]{1,96}$/,'PUT DELETE'],
 [/^farms\/[A-Za-z0-9_-]{1,96}\/import-inventory$/,'POST'],[/^my\/inventory$/,'GET'],[/^my\/live-scan$/,'GET POST'],[/^my\/printer-live$/,'GET'],[/^my\/print-relay$/,'GET POST'],[/^logout$/,'POST']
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
export function webScript(){return response(clientSource,'application/javascript; charset=utf-8')}
export function webQrScript(){return response(qrSource,'application/javascript; charset=utf-8')}
