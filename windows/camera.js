let client=null,closed=false;
const status=t=>document.getElementById('status').textContent=t;
async function stopCamera(){closed=true;if(client){try{await client.leave()}catch{}client=null}}
window.addEventListener('pagehide',stopCamera);
window.startCamera=async s=>{
 try{
  if(!window.AgoraRTC)throw Error('Kamera-SDK konnte nicht geladen werden.');
  AgoraRTC.setLogLevel(4);AgoraRTC.disableLogUpload();
  const uid=Number(s.client_uid),publisher=Number(s.publisher_uid||0);
  if(!s.appid||!s.channel||!s.rtc_token||!Number.isInteger(uid)||uid<1||uid>4294967295)throw Error('Ungültige Kamera-Sitzung.');
  client=AgoraRTC.createClient({mode:'live',codec:'h264',role:'host'});
  await client.setClientRole('host');
  const mode=String(s.encryption_mode||'').toUpperCase();
  if(mode&&mode!=='NONE'){
   if(!['AES_128_GCM2','AES_256_GCM2'].includes(mode))throw Error('Nicht unterstützte Kamera-Verschlüsselung.');
   const salt=Uint8Array.from(atob(s.encryption_kdf_salt),x=>x.charCodeAt(0));
   if(salt.length!==32||!s.encryption_key)throw Error('Ungültige Verschlüsselungsdaten.');
   client.setEncryptionConfig(mode.toLowerCase().replaceAll('_','-'),s.encryption_key,salt);
  }
  client.on('user-published',async(user,type)=>{if(closed||type!=='video'||(publisher&&Number(user.uid)!==publisher))return;try{await client.subscribe(user,'video');user.videoTrack.play('video',{fit:'contain'});status('LIVE · Druckerkamera')}catch{status('Videospur nicht verfügbar.')}});
  client.on('user-unpublished',(user,type)=>{if(type==='video'&&(!publisher||Number(user.uid)===publisher))status('Kamera hat den Stream beendet.');});
  client.on('token-privilege-will-expire',()=>status('Kamerasitzung läuft ab. Bitte neu öffnen.'));
  client.on('crypt-error',()=>status('Verschlüsselung des Kamerastreams nicht kompatibel.'));
  await client.join(s.appid,s.channel,s.rtc_token,uid);status('Verbunden · warte auf Videobild …');
  setTimeout(()=>{if(!closed&&document.getElementById('status').textContent.startsWith('Verbunden'))status('Noch kein Videobild · Kamera ggf. neu öffnen.')},30000);
 }catch(e){status('Kamera konnte nicht gestartet werden.');await stopCamera();}
};