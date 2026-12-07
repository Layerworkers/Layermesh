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
