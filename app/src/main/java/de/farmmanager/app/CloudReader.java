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
 private Object request(String path,JSONObject body)throws Exception{HttpsURLConnection c=(HttpsURLConnection)new URL(ROOT+path).openConnection();try{c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setRequestMethod(body==null?"GET":"POST");String ts=Long.toString(System.currentTimeMillis()),n=nonce(Long.parseLong(ts));String[][] headers={{"Xx-Device-Type","web"},{"Xx-Is-Cn","1"},{"Xx-Nonce",n},{"Xx-Timestamp",ts},{"Xx-Version","1.0.0"},{"Xx-Signature",sign(ts,n)},{"XX-Token",token},{"XX-LANGUAGE","US"},{"Content-Type","application/json"},{"Accept","application/json"},{"Origin","https://uc.makeronline.com"}};for(String[] h:headers)c.setRequestProperty(h[0],h[1]);if(body!=null){c.setDoOutput(true);byte[] payload=body.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(payload.length);try(OutputStream os=c.getOutputStream()){os.write(payload);}}if(c.getResponseCode()!=200)throw new IOException("HTTP error");ByteArrayOutputStream out=new ByteArrayOutputStream();try(InputStream in=c.getInputStream()){byte[] b=new byte[4096];int k;while((k=in.read(b))!=-1){if(out.size()+k>2000000)throw new IOException("Response too large");out.write(b,0,k);}}JSONObject envelope=new JSONObject(out.toString("UTF-8"));Object data=envelope.opt("data");if(data==null||data==JSONObject.NULL){if(envelope.optInt("code",-1)==1&&(path.equals("/work/index/files")||path.startsWith("/work/project/getProjects?")))return new JSONArray();throw new IOException("Missing data");}return data;}finally{c.disconnect();}}
 JSONArray read(boolean verify)throws Exception{if(verify){Object me=get("/user/profile/userInfo");if(!(me instanceof JSONObject)||((JSONObject)me).isNull("id"))throw new IOException("Login not confirmed");}Object list=get("/work/printer/getPrinters");if(!(list instanceof JSONArray))throw new IOException("Unexpected list");JSONArray src=(JSONArray)list,result=new JSONArray();Set<String> ids=new HashSet<>(),onlineIds=new HashSet<>();Map<String,String> modelMap=new HashMap<>();for(int i=0;i<src.length();i++){JSONObject p=src.optJSONObject(i);if(p==null)continue;String id=p.optString("id","");if(!id.matches("[0-9]{1,20}"))continue;ids.add(id);JSONObject info=p;boolean detail=false;try{Object d=get("/v2/printer/info?id="+id);if(d instanceof JSONObject&&id.equals(((JSONObject)d).optString("id"))){info=(JSONObject)d;detail=true;}}catch(Exception ignored){}JSONObject safe=new JSONObject();safe.put("id",id);safe.put("name",p.optString("name","Drucker"));safe.put("model",p.optString("model","Unbekannt"));safe.put("online",info.optInt("device_status",-1));safe.put("busy",info.optInt("is_printing",-1));JSONObject param=info.optJSONObject("parameter");if(param!=null){copy(param,safe,"curr_nozzle_temp","nozzle");copy(param,safe,"curr_hotbed_temp","bed");}JSONObject v=info.optJSONObject("version");if(v!=null)safe.put("firmware",v.optString("firmware_version",""));copyProgress(info,safe);safe.put("detail",detail);JSONArray slots=AceTelemetry.read(info);safe.put("aceSlots",slots);safe.put("ace",slots.length()>0||(info.optJSONArray("multi_color_box_version")!=null&&info.optJSONArray("multi_color_box_version").length()>0));modelMap.put(id,safe.optString("model",""));if(safe.optInt("online",-1)==1)onlineIds.add(id);result.put(safe);}owned=Collections.unmodifiableSet(ids);models=Collections.unmodifiableMap(modelMap);online=Collections.unmodifiableSet(onlineIds);return result;}
 private final Map<String,JSONObject> printFiles=new HashMap<>();
 synchronized JSONArray listFiles(int page)throws Exception{
    if(page<1||page>100)throw new IOException("Ungültige Seite.");
    Object raw=request("/work/index/files",new JSONObject().put("page",page).put("limit",20).put("printable",1).put("machine_type",0));
    if(!(raw instanceof JSONArray))throw new IOException("Dateiliste nicht verfügbar.");
    if(page==1)printFiles.clear();JSONArray src=(JSONArray)raw,out=new JSONArray();
    for(int i=0;i<src.length();i++){JSONObject f=src.optJSONObject(i);if(f==null)continue;String id=f.optString("id","");if(!CloudPrint.id(id))continue;printFiles.put(id,f);out.put(CloudPrint.summary(f));}
    return out;
 }
 synchronized JSONObject fileDetails(String fileId)throws Exception{
    JSONObject f=printFiles.get(fileId);if(f==null)throw new IOException("Dateiliste zuerst aktualisieren.");
    String gid=f.optString("gcode_id","");if(!CloudPrint.id(gid))throw new IOException("Datei ist noch nicht verarbeitet.");
    Object raw=get("/work/gcode/infoFdm?id="+gid);if(!(raw instanceof JSONObject))throw new IOException("Dateidetails fehlen.");
    JSONObject d=(JSONObject)raw;if(!fileId.equals(d.optString("file_id",""))||!gid.equals(d.optString("gcode_id","")))throw new IOException("Datei-ID stimmt nicht überein.");
    String profile=CloudPrint.text(CloudPrint.object(d.opt("slice_param")),"printer_settings_id","");
    if(profile.isEmpty())profile=CloudPrint.text(CloudPrint.object(f.opt("slice_param")),"printer_settings_id","");
    return CloudPrint.summary(f).put("profile",profile).put("colors",CloudPrint.colors(d));
 }
 synchronized JSONObject preparePrint(String printer,String file,JSONArray chosen)throws Exception{
    if(!CloudPrint.id(printer)||!owned.contains(printer))throw new IOException("Drucker nicht im verbundenen Konto gefunden.");
    JSONObject f=fileDetails(file);Object raw=get("/v2/printer/info?id="+printer);
    if(!(raw instanceof JSONObject))throw new IOException("Druckerstatus fehlt.");
    JSONObject p=(JSONObject)raw;
    if(!printer.equals(p.optString("id"))||p.optInt("device_status",-1)!=1||p.optInt("is_printing",-1)!=1)throw new IOException("Drucker ist nicht online und bereit.");
    String model=p.optString("model",models.get(printer)),match=CloudPrint.compatibility(model,f.optString("profile"),f.getJSONArray("models"));
    if("mismatch".equals(match))throw new IOException("Datei wurde für ein anderes Druckermodell geslicet.");
    JSONArray slots=AceTelemetry.read(p);boolean ace=slots.length()>0||(p.optJSONArray("multi_color_box_version")!=null&&p.optJSONArray("multi_color_box_version").length()>0);
    JSONObject order=CloudPrint.order(printer,file,f.getJSONArray("colors"),slots,chosen,ace);
    return new JSONObject().put("order",order).put("file",f.getString("name")).put("printer",p.optString("name",model)).put("model",model).put("profile",f.optString("profile")).put("compatibility",match);
 }
 synchronized String submitPrint(JSONObject order)throws Exception{
    Object raw=request("/work/operation/sendOrder",order);
    if(!(raw instanceof JSONObject)||((JSONObject)raw).optString("msgid","").isEmpty())throw new IOException("Keine Auftragsquittung.");
    return ((JSONObject)raw).getString("msgid");
 }
 synchronized void controlPrint(String printer,String project,String action)throws Exception{
    if(!CloudPrint.id(printer)||!CloudPrint.id(project)||!owned.contains(printer))throw new IOException("Drucker oder Auftrag nicht im Konto.");
    Object raw=get("/v2/printer/info?id="+printer);
    if(!(raw instanceof JSONObject))throw new IOException("Druckerstatus fehlt.");
    JSONObject info=(JSONObject)raw;
    if(!printer.equals(info.optString("id"))||info.optInt("device_status")!=1)throw new IOException("Drucker nicht online.");
    JSONArray rows=jobs();JSONObject active=null;
    for(int i=0;i<rows.length();i++){JSONObject j=rows.optJSONObject(i);if(j!=null&&printer.equals(j.optString("printer_id"))&&j.optInt("print_status")==1){if(active!=null)throw new IOException("Auftrag nicht eindeutig.");active=j;}}
    if(active==null||!project.equals(active.optString("id")))throw new IOException("Auftrag geändert oder bereits beendet.");
    int busy=info.optInt("is_printing"),pause=active.optInt("pause",-1);
    int order;
    switch(action){
      case "pause":if(busy!=2||pause!=0)throw new IOException("Druck läuft nicht.");order=2;break;
      case "resume":if(busy!=3||pause<=0)throw new IOException("Druck ist nicht pausiert.");order=3;break;
      case "stop":if(busy!=2&&busy!=3)throw new IOException("Kein aktiver Druck.");order=4;break;
      default:throw new IOException("Unbekannte Aktion.");
    }
    JSONObject payload=new JSONObject().put("order_id",order).put("printer_id",Long.parseLong(printer)).put("project_id",Long.parseLong(project)).put("data",JSONObject.NULL).put("ams_info",JSONObject.NULL).put("settings",JSONObject.NULL);
    Object response=request("/work/operation/sendOrder",payload);
    if(!(response instanceof JSONObject)||((JSONObject)response).optString("msgid","").isEmpty())throw new IOException("Keine Auftragsquittung. Status am Drucker prüfen, nicht erneut senden.");
 }
 synchronized JSONArray settingChoices(String printer,String project,String kind)throws Exception{
    if(!CloudPrint.id(printer)||!owned.contains(printer))throw new IOException("Drucker nicht im Konto.");
    Object raw=get("/v2/printer/info?id="+printer);
    if(!(raw instanceof JSONObject))throw new IOException("Druckerstatus fehlt.");
    JSONObject info=(JSONObject)raw;
    if(!printer.equals(info.optString("id"))||info.optInt("device_status")!=1)throw new IOException("Drucker nicht online.");
    JSONArray out=new JSONArray();int busy=info.optInt("is_printing");
    if("light".equals(kind)){
      String model=info.optString("model",models.get(printer));
      if(model==null||!model.toLowerCase(java.util.Locale.ROOT).matches(".*\\bkobra\\s+s1(?:\\s+combo)?\\s*$"))throw new IOException("Lichttyp dieses Modells noch nicht bestätigt.");
      if(busy!=1&&busy!=2&&busy!=3)throw new IOException("Druckerstatus unbekannt.");
      out.put(new JSONObject().put("value",1).put("label","Licht einschalten")).put(new JSONObject().put("value",0).put("label","Licht ausschalten"));return out;
    }
    if(!CloudPrint.id(project)||busy!=2)throw new IOException("Ein laufender Druck ist erforderlich.");
    JSONArray rows=jobs();int count=0;boolean match=false;
    for(int i=0;i<rows.length();i++){JSONObject j=rows.optJSONObject(i);if(j!=null&&printer.equals(j.optString("printer_id"))&&j.optInt("print_status")==1){count++;match=project.equals(j.optString("id"));}}
    if(count!=1||!match)throw new IOException("Druckauftrag hat sich geändert.");
    Object detail=get("/v2/project/info?id="+project);
    if(!(detail instanceof JSONObject))throw new IOException("Druckeinstellungen nicht verfügbar.");
    JSONObject d=(JSONObject)detail;
    if(d.has("id")&&!project.equals(d.optString("id")))throw new IOException("Druckauftrag hat sich geändert.");
    if("fan".equals(kind)){
      int pct=d.optInt("fan_speed_pct",-1);if(pct<0||pct>100)throw new IOException("Bauteillüfter wird von diesem Drucker nicht gemeldet.");
      for(int n=0;n<=100;n+=10)out.put(new JSONObject().put("value",n).put("label",n+" %"+(n==pct?" (aktuell)":"")));
    }else if("speed".equals(kind)){
      JSONArray modes=d.optJSONArray("print_speed_model_des");
      if(modes!=null)for(int i=0;i<modes.length()&&i<12;i++){JSONObject m=modes.optJSONObject(i);if(m==null)continue;int n=m.optInt("print_speed_mode",-1);String name=CloudPrint.text(m,"title","");if(n>=0&&n<=100&&!name.isEmpty())out.put(new JSONObject().put("value",n).put("label",name));}
    }
    if(out.length()==0)throw new IOException("Diese Einstellung wird vom Drucker nicht gemeldet.");return out;
 }
 synchronized void applySetting(String printer,String project,String kind,int value)throws Exception{
    JSONArray options=settingChoices(printer,project,kind);boolean allowed=false;
    for(int i=0;i<options.length();i++)if(options.getJSONObject(i).getInt("value")==value)allowed=true;
    if(!allowed)throw new IOException("Einstellung nicht unterstützt.");
    JSONObject order=new JSONObject().put("printer_id",Long.parseLong(printer));
    if("fan".equals(kind))order.put("order_id","1221").put("data",new JSONObject().put("fan_speed_pct",value));
    else if("speed".equals(kind))order.put("order_id",6).put("project_id",Long.parseLong(project)).put("data",new JSONObject().put("settings",new JSONObject().put("print_speed_mode",value)));
    else if("light".equals(kind))order.put("order_id","1233").put("data",new JSONObject().put("type",2).put("status",value).put("brightness",value==1?100:0));
    else throw new IOException("Unbekannte Einstellung.");
    Object response=request("/work/operation/sendOrder",order);
    if(!(response instanceof JSONObject)||((JSONObject)response).optString("msgid","").isEmpty())throw new IOException("Keine Auftragsquittung. Status am Drucker prüfen.");
 }
 JSONArray jobs()throws Exception{
    Object raw=get("/work/project/getProjects?page=1&limit=100");
    if(!(raw instanceof JSONArray))throw new IOException("Druckaufträge nicht verfügbar.");return (JSONArray)raw;
 }
 JSONObject sessionRecord(String mode)throws JSONException{return new JSONObject().put("mode",mode).put("token",token).put("app",appId).put("secret",secret);}
 static CloudReader savedSession(SecureStore store)throws Exception{
    String value=store.get("anycubic");if(value==null)return null;JSONObject r=new JSONObject(value);
    if(r.has("app")&&r.has("secret"))return new CloudReader(r.getString("app"),r.getString("secret"),r.getString("token"));
    return fromBrowserToken(r.getString("token"));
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
 static void copyProgress(JSONObject info,JSONObject safe)throws JSONException{
  if(safe.optInt("online",-1)!=1||(safe.optInt("busy",-1)!=2&&safe.optInt("busy",-1)!=3))return;
  JSONObject project=info.optJSONObject("project");
  if(project==null)return;
  double progress=project.optDouble("progress",Double.NaN);
  if(Double.isFinite(progress)&&progress>=0&&progress<=100)safe.put("progress",progress);
  String filename=CloudPrint.text(project,"filename","");
  if(!filename.isEmpty())safe.put("jobName",filename);
  for(String[] pair:new String[][]{{"remain_time","remainingMinutes"},{"curr_layer","currentLayer"},{"total_layers","totalLayers"}}){
   double n=project.optDouble(pair[0],Double.NaN);if(Double.isFinite(n)&&n>=0)safe.put(pair[1],n);
  }
 }
 private static void copy(JSONObject f,JSONObject t,String k,String d)throws JSONException{double n=f.optDouble(k,Double.NaN);if(Double.isFinite(n))t.put(d,n);}
}