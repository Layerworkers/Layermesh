package de.farmmanager.app;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import org.json.*;
final class CloudReader {
 private final String appId,secret,token; private volatile Set<String> owned=Collections.emptySet(); private volatile Map<String,String> models=Collections.emptyMap(); private volatile Set<String> online=Collections.emptySet();
 static CloudReader fromBrowserToken(String token)throws Exception{WebClientConfig c=WebClientConfig.discover();return new CloudReader(c.appId,c.signingValue,token);}
 private static final String ROOT="https://cloud-universe.anycubic.com/p/p/workbench/api";
 private static final SecureRandom RNG=new SecureRandom();
 CloudReader(String a,String s,String t){appId=a;secret=s;token=t;}
 private String nonce(long millis){long ticks=millis*10000L+0x01b21dd213814000L+RNG.nextInt(10000);return new UUID(((ticks&0xffffffffL)<<32)|(((ticks>>>32)&0xffffL)<<16)|((ticks>>>48)&0xfffL)|0x1000L,(RNG.nextLong()&0x3fffffffffffffffL)|0x8000000000000000L).toString();}
 private String sign(String ts,String n)throws Exception{byte[] dig=MessageDigest.getInstance("MD5").digest((appId+ts+"1.0.0"+secret+n+appId).getBytes(StandardCharsets.UTF_8));StringBuilder h=new StringBuilder();for(byte b:dig)h.append(String.format(Locale.ROOT,"%02x",b&255));return h.toString();}
 private Object get(String path)throws Exception{return request(path,null);}
 private Object request(String path,JSONObject body)throws Exception{HttpsURLConnection c=(HttpsURLConnection)new URL(ROOT+path).openConnection();try{c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setRequestMethod(body==null?"GET":"POST");String ts=Long.toString(System.currentTimeMillis()),n=nonce(Long.parseLong(ts));String[][] headers={{"Xx-Device-Type","web"},{"Xx-Is-Cn","1"},{"Xx-Nonce",n},{"Xx-Timestamp",ts},{"Xx-Version","1.0.0"},{"Xx-Signature",sign(ts,n)},{"XX-Token",token},{"XX-LANGUAGE","US"},{"Content-Type","application/json"},{"Accept","application/json"},{"Origin","https://uc.makeronline.com"}};for(String[] h:headers)c.setRequestProperty(h[0],h[1]);if(body!=null){c.setDoOutput(true);byte[] payload=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(payload.length);try(OutputStream os=c.getOutputStream()){os.write(payload);}}if(c.getResponseCode()!=200)throw new IOException("HTTP error");ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[4096];int k;while((k=in.read(b))!=-1){if(out.size()+k>2000000)throw new IOException("Response too large");out.write(b,0,k);}}JSONObject envelope=new JSONObject(out.toString("UTF-8"));Object data=envelope.opt("data");if(data==null||data==JSONObject.NULL)throw new IOException("Missing data");return data;}finally{c.disconnect();}}
 JSONArray read(boolean verify)throws Exception{if(verify){Object me=get("/user/profile/userInfo");if(!(me instanceof JSONObject)||((JSONObject)me).isNull("id"))throw new IOException("Login not confirmed");}Object list=get("/work/printer/getPrinters");if(!(list instanceof JSONArray))throw new IOException("Unexpected list");JSONArray src=(JSONArray)list,result=new JSONArray();Set<String> ids=new HashSet<>(),onlineIds=new HashSet<>();Map<String,String> modelMap=new HashMap<>();for(int i=0;i<src.length();i++){JSONObject p=src.optJSONObject(i);if(p==null)continue;String id=p.optString("id","");if(!id.matches("[0-9]{1,20}"))continue;ids.add(id);JSONObject info=p;boolean detail=false;try{Object d=get("/v2/printer/info?id="+id);if(d instanceof JSONObject&&id.equals(((JSONObject)d).optString("id"))){info=(JSONObject)d;detail=true;}}catch(Exception ignored){}JSONObject safe=new JSONObject();safe.put("id",id);safe.put("name",p.optString("name","Drucker"));safe.put("model",p.optString("model","Unbekannt"));safe.put("online",info.optInt("device_status",-1));safe.put("busy",info.optInt("is_printing",-1));JSONObject param=info.optJSONObject("parameter");if(param!=null){copy(param,safe,"curr_nozzle_temp","nozzle");copy(param,safe,"curr_hotbed_temp","bed");}JSONObject v=info.optJSONObject("version");if(v!=null)safe.put("firmware",v.optString("firmware_version",""));safe.put("detail",detail);JSONArray slots=AceTelemetry.read(info);safe.put("aceSlots",slots);safe.put("ace",slots.length()>0||(info.optJSONArray("multi_color_box_version")!=null&&info.optJSONArray("multi_color_box_version").length()>0));modelMap.put(id,safe.optString("model",""));if(safe.optInt("online",-1)==1)onlineIds.add(id);result.put(safe);}owned=Collections.unmodifiableSet(ids);models=Collections.unmodifiableMap(modelMap);online=Collections.unmodifiableSet(onlineIds);return result;}
 void setLight(String id,boolean on)throws Exception{
  if(id==null||!id.matches("[0-9]{1,19}")||!owned.contains(id)||!online.contains(id))throw new IOException("Drucker nicht online oder nicht im eigenen Konto.");
  String model=models.get(id);
  int type=model!=null&&model.toUpperCase(Locale.ROOT).contains("S1")?2:1;
  JSONObject data=new JSONObject();data.put("type",type);data.put("status",on?1:0);data.put("brightness",on?100:0);
  JSONObject order=new JSONObject();order.put("order_id","1233");order.put("printer_id",Long.parseLong(id));order.put("data",data);
  Object response=request("/work/operation/sendOrder",order);
  if(!(response instanceof JSONObject)||((JSONObject)response).optString("msgid","").isEmpty())throw new IOException("Cloud hat den Lichtbefehl nicht quittiert.");
 }
 JSONObject openCamera(String id)throws Exception{
  if(id==null||!id.matches("[0-9]{1,19}")||!owned.contains(id))throw new IOException("Drucker nicht im angemeldeten Konto gefunden.");
  JSONObject order=new JSONObject();order.put("order_id","1001");order.put("printer_id",Long.parseLong(id));order.put("shengwang_rtc_support",true);
  Object response=request("/work/operation/sendOrder",order);
  if(!(response instanceof JSONObject))throw new IOException("Keine Kamera-Sitzung erhalten.");
  JSONObject data=(JSONObject)response,s=data.optJSONObject("shengwang");
  if(s==null)throw new IOException("Kein Agora-Stream. Kamera prüfen und andere Anycubic-Kameraansichten schließen. Andere Kameraprotokolle werden noch nicht unterstützt.");
  JSONObject device=data.optJSONObject("shengwang_device");if(device!=null&&device.has("uid"))s.put("publisher_uid",device.optLong("uid",0));else s.put("publisher_uid",s.optLong("uid",0));
  return s;
 }
 private static void copy(JSONObject f,JSONObject t,String k,String d)throws JSONException{double n=f.optDouble(k,Double.NaN);if(Double.isFinite(n))t.put(d,n);}
}