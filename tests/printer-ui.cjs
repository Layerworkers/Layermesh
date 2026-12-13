const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const h=fs.readFileSync('app/src/main/assets/index.html','utf8');
function section(a,b){const i=h.indexOf(a),j=h.indexOf(b,i+a.length);assert(i>=0&&j>i);return h.slice(i,j)}
const context=vm.createContext({console,state:{printers:[{name:'Kobra 4',type:'Offener Drucker',slots:['']},{name:'Kobra S1',type:'Combo · ACE Pro',slots:['','','','']},{name:'Local',type:'Kobra 4',slots:['FM-1']}],spools:[],hiddenCloudPrinters:[]},save(){},render(){},notify(){},activeCamera:'',modal(t,b,cb){cb()},E(v){return String(v)},cloudState:{connected:true,error:'',rows:[]}});
vm.runInContext(section('function normalizePrinterState(){','normalizePrinterState();\n// Do not write')+section('function importCloudPrinters(rows){','function launchCloudCamera(')+section('function removePrinter(i){','function updateCameraPlacement()'),context);
vm.runInContext("normalizePrinterState();",context);assert.equal(context.state.printers.length,3);
context.cloudState.rows=[{id:'123',name:'My Kobra',model:'Anycubic Kobra 4',ace:true,aceSlots:[{index:7}]}];
vm.runInContext('importCloudPrinters(cloudState.rows)',context);assert.equal(context.state.printers.length,4);assert.equal(context.state.printers[3].slots.length,8);
vm.runInContext('removePrinter(3); importCloudPrinters(cloudState.rows)',context);assert.equal(context.state.printers.length,3);assert.equal(context.state.hiddenCloudPrinters[0],'123');
vm.runInContext("restorePrinter('123')",context);assert.equal(context.state.printers.length,4);
assert(h.includes('inlineCameraHost'));assert(h.includes('positionCamera(activeCamera'));assert(h.includes('createFromAce(i,k)'));
console.log('Printer removal, preserve existing printers, hide/restore, ACE capacity passed');

assert(!h.includes('function printerLight('));
assert(h.includes('FarmAndroid.getLocalData()'));
assert(h.includes('FarmAndroid.saveLocalData(raw)'));
const nfcContext=vm.createContext({state:{spools:[{id:'FM-0001',tag:'AA:BB:01',name:'White'},{id:'FM-0002',tag:'CCDD02',name:'Black'}]}});
vm.runInContext(section('function normTag(v){','function handleNfc('),nfcContext);
assert.equal(vm.runInContext("matchTag('', 'aabb01').id",nfcContext),'FM-0001');
assert.equal(vm.runInContext("matchTag('fm-0002','').id",nfcContext),'FM-0002');
assert.equal(vm.runInContext("matchTag('', 'UNKNOWN')",nfcContext),undefined);
console.log('NFC tag normalization and persistent storage wiring passed');

assert(h.includes("['files','Druckdateien','folder']"));
assert(h.includes('FarmAndroid.prepareCloudPrint'));
assert(h.includes('Slicer-Profil, Düsendurchmesser, Material und freies Druckbett geprüft'));
assert(h.includes('FarmAndroid.setPrintNotifications'));
console.log('Print file UI and explicit confirmation wiring present');

assert(h.includes('id="printDetail"'));
assert(h.includes("filesState.detailError=String(msg)"));
assert(h.includes("scrollIntoView({block:'start'"));
console.log('Cloud file selection has a visible detail panel and persistent errors');

const weightContext=vm.createContext({});vm.runInContext(section('function weightNet(','function weighSpool('),weightContext);
assert.equal(vm.runInContext("weightNet('gross',740,200,1000)",weightContext),540);
assert.equal(vm.runInContext("weightNet('gross',100,200,1000)",weightContext),null);
assert.equal(vm.runInContext("weightNet('net',1200,0,1000)",weightContext),null);
const uidContext=vm.createContext({state:{spools:[{id:'FM-1',tag:'AA:01'},{id:'FM-2',tag:'AA:02'}]}});
vm.runInContext(section('function normTag(v){','function handleNfc('),uidContext);
assert.equal(vm.runInContext("matchTag('FM-1','AA:02').id",uidContext),'FM-2');
assert.equal(vm.runInContext("matchTag('FM-1','AA:03')",uidContext),undefined);

const candidateContext=vm.createContext({});vm.runInContext(section('function aceCandidateOrder(','function assignSlot('),candidateContext);
assert.equal(vm.runInContext("aceCandidateOrder({material:'PLA',brand:'Anycubic',color:'#242424',remainingPercent:70},[{id:'1',material:'PLA',brand:'Anycubic',color:'#242424',total:1000,remain:100},{id:'2',material:'PLA',brand:'Anycubic',color:'#242424',total:1000,remain:700}])[0].id",candidateContext),'2');

const recoveryContext=vm.createContext({});
vm.runInContext(section('function validateBackup(raw){','function applyBackup('),recoveryContext);
const backup={spools:Array.from({length:40},(_,i)=>({id:'FM-'+String(i+1).padStart(4,'0'),brand:'Anycubic',name:'Schwarz',material:'PLA',color:'#242424',total:1000,remain:750,price:15,tag:'UID'+i})),printers:[],jobs:[],next:1};
recoveryContext.raw=JSON.stringify(backup);
const restored=vm.runInContext('validateBackup(raw)',recoveryContext);
assert.equal(restored.spools.length,40);assert.equal(restored.next,41);assert.equal(restored.spools[39].tag,'UID39');
recoveryContext.raw=JSON.stringify({...backup,spools:[backup.spools[0],backup.spools[0]]});
assert.throws(()=>vm.runInContext('validateBackup(raw)',recoveryContext));
assert(h.includes('getPendingBackup'));assert(h.includes('Speicherprüfung fehlgeschlagen'));
console.log('40-spool backup validation, unique IDs and next-ID recovery passed');

assert(h.includes('Bluetooth-Direktdruck (Beta)'));assert(h.includes('FarmAndroid.thermalPrint'));assert(h.includes('getPendingBackup'));console.log('Bluetooth label UI and backup compatibility present');

const inventoryContext=vm.createContext({state:{spools:[{id:'FM-0001',name:'Existing'}],printers:[{name:'Kobra',type:'Kobra 4',slots:[],cloudId:'123'}],next:2},normalizePrinterState(){},save(){return true},render(){},$(){return null}});
vm.runInContext(section('function inventoryPrinterKey','function inventoryStatusSet'),inventoryContext);
assert.equal(vm.runInContext("inventoryRestoreMissing({spools:[{id:'FM-0001',name:'Old'},{id:'FM-0002',name:'Recovered'}],printers:[{name:'Kobra',type:'Kobra 4',cloudId:'123'},{name:'S1',type:'Kobra S1',cloudId:'456'}],next:3})",inventoryContext),true);
assert.equal(inventoryContext.state.spools.length,2);assert.equal(inventoryContext.state.spools[0].name,'Existing');assert.equal(inventoryContext.state.printers.length,2);assert.equal(inventoryContext.state.next,3);
console.log('Account recovery adds missing inventory without overwriting existing entries');

const progressContext=vm.createContext({printJobs:[{printer_id:'123',print_status:1,progress:62,remain_time:78,gcode_name:'cube.gcode'},{printer_id:'456',print_status:1,progress:12}],printJobsAt:Date.now(),jobsError:false,fmt:String,E:String,progress:p=>'<bar>'+p+'</bar>'});
vm.runInContext(section('function printerProgressData','function printerCard'),progressContext);
const evalProgress=(p,l)=>{progressContext.p=p;progressContext.l=l;return vm.runInContext('printerProgressData(p,l)',progressContext)};
assert.equal(evalProgress({cloudId:'123'},{online:1,busy:2}).percent,62);
assert.equal(evalProgress({cloudId:'123'},{online:1,busy:3,progress:0}).percent,0);
assert.equal(evalProgress({cloudId:'999'},{online:1,busy:2}).percent,null);
assert.equal(evalProgress({cloudId:'123'},{online:1,busy:1}),null);
assert.equal(evalProgress({cloudId:'123'},{online:2,busy:2}),null);
assert.equal(evalProgress({cloudId:'123'},{online:1,busy:2,progress:101}).percent,62);
progressContext.jobsError=true;assert.equal(evalProgress({cloudId:'123'},{online:1,busy:2}).percent,null);
progressContext.jobsError=false;progressContext.printJobsAt=Date.now()-120000;assert.equal(evalProgress({cloudId:'123'},{online:1,busy:2}).percent,null);
console.log('Print progress per printer, zero, offline, idle, invalid and stale job cases passed');

const controlContext=vm.createContext({printJobs:[{printer_id:'123',id:'987',print_status:1}],printJobsAt:Date.now(),jobsError:false});
vm.runInContext(section('function currentControlJob','function printerCard'),controlContext);
assert.equal(vm.runInContext("currentControlJob({cloudId:'123'},{online:1,busy:2}).id",controlContext),'987');
assert.equal(vm.runInContext("currentControlJob({cloudId:'456'},{online:1,busy:2})",controlContext),null);
assert.equal(vm.runInContext("currentControlJob({cloudId:'123'},{online:1,busy:1})",controlContext),null);
controlContext.printJobsAt=Date.now()-120000;assert.equal(vm.runInContext("currentControlJob({cloudId:'123'},{online:1,busy:2})",controlContext),null);
assert(h.includes("library:modelLibrary"));assert(h.includes("openLibraryFile"));assert(h.includes("libraryPreview"));
console.log('Active print job ownership, stale control state and model library wiring passed');

const aceCtx=vm.createContext({state:{spools:[],printers:[]},meshUser:{id:'test'}});
vm.runInContext(section('function aceCandidateOrder(','function assignSlotManual('),aceCtx);
aceCtx.r={tagRead:true,material:'PLA',brand:'Anycubic',color:'#242424',remainingPercent:70};
aceCtx.spools=[{id:'FM-1',brand:'Anycubic',material:'PLA',color:'#242424',total:1000,remain:100},{id:'FM-2',brand:'Anycubic',material:'PLA',color:'#242424',total:1000,remain:680},{id:'FM-3',brand:'Anycubic',material:'PETG',color:'#242424',total:1000,remain:700}];
assert.equal(vm.runInContext('aceAutoCandidate(r,spools,new Set()).id',aceCtx),'FM-2');
assert.equal(vm.runInContext('aceEstimate(r,spools[1])',aceCtx),700);
assert.equal(vm.runInContext('aceAutoCandidate({...r,remainingPercent:0},spools,new Set())',aceCtx),null);
assert.equal(vm.runInContext('aceAutoCandidate({...r,remainingPercent:undefined},spools,new Set())',aceCtx),null);
assert.equal(vm.runInContext("aceAutoCandidate(r,spools,new Set(['FM-2']))",aceCtx),null);
assert.equal(vm.runInContext("aceAutoCandidate(r,[...spools,{...spools[1],id:'FM-4',remain:681}],new Set())",aceCtx),null);
assert.equal(aceCtx.spools[1].remain,680);
assert(h.includes('if(aceScanTarget&&handleAceNfc(code,serial))return;'));
console.log('ACE estimate, generation fallback, ambiguous and duplicate candidates, NFC target routing passed');
