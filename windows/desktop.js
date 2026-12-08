// Installed before the shared Android HTML runs. No credentials in localStorage.
(() => {
 if(window.top!==window)return;
 const send=(method,...args)=>chrome.webview.postMessage({method,args});
 let account='',active=false,qrBusy=false;
 const prefix=()=> 'desktop:'+account+':';
 const read=k=>{try{return account?localStorage.getItem(prefix()+k)||'':''}catch{return ''}};
 const write=(k,v)=>{try{if(!account)return false;localStorage.setItem(prefix()+k,v);return true}catch{return false}};
 const bridge={desktop:true,
 getLocalData:()=>read('state'),getPreviousData:()=>read('previous'),getRecovery:()=>read('recovery'),getPendingBackup:()=>'',clearPendingBackup:()=>{},
 getInventoryOwner:()=>account,setInventoryOwner:id=>id===account,
 saveLocalData(raw){let old=read('state');if(old&&old!==raw)write('previous',old);return write('state',raw)},
 preserveRecovery:raw=>write('recovery',raw),
 mesh:(id,action,payload)=>send('mesh',id,action,payload),
 ready:()=>send('ready'),
 printLabels:()=>window.print(),
 notificationsEnabled:()=>false,thermalSelected:()=>'', 
 scanQr:async()=>{
  if(qrBusy)return;try{
   stopCam();cam=await navigator.mediaDevices.getUserMedia({video:{width:{ideal:1280},height:{ideal:720}}});
   const v=document.querySelector('#video');if(!v){stopCam();return}
   v.srcObject=cam;v.style.display='block';document.querySelector('#camControl').innerHTML=button('Kamera stoppen',"stopCam();document.querySelector('#video').style.display='none';document.querySelector('#camControl').innerHTML=''",'xmark');
   const c=document.createElement('canvas'),ctx=c.getContext('2d',{willReadFrequently:true});
   camTimer=setInterval(()=>{if(qrBusy||!cam||!v.videoWidth)return;qrBusy=true;try{c.width=Math.min(800,v.videoWidth);c.height=Math.round(v.videoHeight*c.width/v.videoWidth);ctx.drawImage(v,0,0,c.width,c.height);send('decodeQr',c.toDataURL('image/jpeg',.75).split(',')[1]);}catch{qrBusy=false}},350);
  }catch(e){notify('Webcam nicht verfügbar: '+e.message);stopCam()}
 },
 readNfc:()=>notify('NFC am Handy scannen oder USB-Scanner im Eingabefeld verwenden.'),
 writeNfc:()=>notify('NFC-Tags bitte mit dem Handy beschreiben.'),
 positionCamera:(...args)=>send('positionCamera',...args),
 };
 for(const name of ['loginCloud','configureCloud','refreshCloud','disconnectCloud','openCloud','openOfficialApp','openCamera','cloudCamera','closeCloudCamera','listCloudFiles','cloudFileDetail','prepareCloudPrint','controlPrint','printerSetting','openModelCatalog','refreshPrintJobs','openUpdates','openBuilds','checkUpdates','openMeshAdmin','saveFile','savePng','configureLocal','pollLocal','removeLocal','chooseBackup'])bridge[name]=(...args)=>send(name,...args);
 window.FarmAndroid=bridge;
 window.desktopAccount=(id)=>{
  if(id===account)return;
  account=id||'';active=!!account;
  if(typeof state==='undefined')return;
  state=parseStoredState(read('state'))||structuredClone(initial);
  normalizePrinterState();selected.clear();theme();
  cloudDisconnected();liveScanReset();
  if(active)send('restoreVendor');
 };
 window.desktopQrResult=code=>{qrBusy=false;if(!code||!cam)return;stopCam();const v=document.querySelector('#video');if(v)v.style.display='none';const control=document.querySelector('#camControl');if(control)control.innerHTML='';findScan(code)};
 window.desktopBackup=raw=>applyBackup(raw,'Windows-Sicherung');
 document.addEventListener('DOMContentLoaded',()=>{
  document.querySelector('.sidefoot div:last-child').textContent='Desktop · 1.0.17';
  const style=document.createElement('style');style.textContent='.content{max-width:1700px}.side{scrollbar-width:thin} @media(min-width:1350px){.printergrid{grid-template-columns:repeat(3,minmax(0,1fr))}}';document.head.append(style);
 });
})();
