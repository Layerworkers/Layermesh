using System.Globalization;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
namespace LayerMesh;
sealed class Vendor:IDisposable {
 const string Origin="https://cloud-universe.anycubic.com";
 readonly string app,secret,token;
 readonly HttpClient http=new(new HttpClientHandler{AllowAutoRedirect=false}){BaseAddress=new Uri(Origin+"/p/p/workbench/api/"),Timeout=TimeSpan.FromSeconds(20),MaxResponseContentBufferSize=2_000_000};
 readonly Dictionary<string,JsonObject> files=new();readonly HashSet<string> owned=new();
 public Vendor(string a,string s,string t){app=a;secret=s;token=t;}
 static bool Id(string s)=>Regex.IsMatch(s,@"^[1-9][0-9]{0,18}$")&&long.TryParse(s,out _);
 static string Txt(JsonNode? n,string k,string fallback=""){var s=J.G(n,k);return s==""?fallback:s[..Math.Min(s.Length,250)];}
 static JsonObject Object(JsonNode? n){if(n is JsonObject o)return o;try{return J.O(JsonNode.Parse(J.S(n)));}catch{return new();}}
 static JsonArray ArrayValue(JsonNode? n){if(n is JsonArray a)return a;try{return J.A(JsonNode.Parse(J.S(n)));}catch{return new();}}
 static string Fingerprint(string s){uint h=0x811c9dc5;foreach(char ch in s)h=unchecked((h^ch)*0x01000193);return h.ToString("x8");}
 public static async Task<(string,string)> Discover(){
  using var h=new HttpClient(new HttpClientHandler{AllowAutoRedirect=false}){BaseAddress=new Uri(Origin),Timeout=TimeSpan.FromSeconds(25),MaxResponseContentBufferSize=20_000_000};h.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 Chrome/131.0");
  var page=await h.GetStringAsync("/file");string a="",b="";
  foreach(var p in Regex.Matches(page,@"<script[^>]+src\s*=\s*['""]([^'""]+)['""]",RegexOptions.IgnoreCase).Cast<Match>().Select(m=>m.Groups[1].Value).Select(v=>v.StartsWith(Origin)?v[Origin.Length..]:v.StartsWith("js/")?"/"+v:v).Where(v=>Regex.IsMatch(v,@"^/js/[A-Za-z0-9_.-]+\.js(?:\?[A-Za-z0-9_.=&%-]+)?$")).Distinct().Take(12)){
   var js=await h.GetStringAsync(p);
   foreach(Match m in Regex.Matches(js,@"['""]([A-Za-z0-9]{32})['""]")){var v=m.Groups[1].Value;var fp=Fingerprint(v);if(fp=="5c9a393b")a=v;if(fp=="7f0e0de3")b=v;}
   if(a!=""&&b!="")return(a,b);
   var x=Regex.Matches(js,@"(?:\bappid|\bapp_id)\s*['""]?\s*:\s*['""]([A-Za-z0-9]{32})['""]",RegexOptions.IgnoreCase);var y=Regex.Matches(js,@"(?:\bappsecret|\bapp_secret)\s*['""]?\s*:\s*['""]([A-Za-z0-9]{32})['""]",RegexOptions.IgnoreCase);
   if(x.Count==1&&y.Count==1)return(x[0].Groups[1].Value,y[0].Groups[1].Value);
  }throw new Exception("Anycubic-Webkonfiguration nicht gefunden.");
 }
 async Task<JsonNode> Request(string path,JsonObject? data=null){
  using var req=new HttpRequestMessage(data==null?HttpMethod.Get:HttpMethod.Post,path.TrimStart('/'));string ts=DateTimeOffset.UtcNow.ToUnixTimeMilliseconds().ToString(CultureInfo.InvariantCulture);
  long ticks=DateTime.UtcNow.Ticks-new DateTime(1582,10,15).Ticks;string n=$"{ticks&0xffffffff:x8}-{(ticks>>32)&0xffff:x4}-{((ticks>>48)&0xfff)|0x1000:x4}-{(RandomNumberGenerator.GetInt32(0,0x4000)|0x8000):x4}-{Convert.ToHexString(RandomNumberGenerator.GetBytes(6)).ToLowerInvariant()}";
  string sign=Convert.ToHexString(MD5.HashData(Encoding.UTF8.GetBytes(app+ts+"1.0.0"+secret+n+app))).ToLowerInvariant();
  foreach(var (k,v) in new[]{("Xx-Device-Type","web"),("Xx-Is-Cn","1"),("Xx-Nonce",n),("Xx-Timestamp",ts),("Xx-Version","1.0.0"),("Xx-Signature",sign),("XX-Token",token),("XX-LANGUAGE","US"),("Origin","https://uc.makeronline.com")})req.Headers.TryAddWithoutValidation(k,v);
  if(data!=null)req.Content=new StringContent(data.ToJsonString(),Encoding.UTF8,"application/json");
  using var res=await http.SendAsync(req);if(!res.IsSuccessStatusCode)throw new Exception("Anycubic HTTP "+(int)res.StatusCode);
  var j=J.O(JsonNode.Parse(await res.Content.ReadAsStringAsync()));if(j["data"] is JsonNode value)return value.DeepClone();
  if(J.N(j,"code")==1&&(path=="/work/index/files"||path.StartsWith("/work/project/getProjects?")))return new JsonArray();
  throw new Exception("Anycubic-Daten fehlen. Verbindung prüfen.");
 }
 static void Num(JsonObject o,JsonNode? source,string from,string to){double n=J.D(source,from);if(double.IsFinite(n))o[to]=n;}
 static JsonArray Slots(JsonObject info){
  var raw=info["multi_color_box"];var boxes=(raw is JsonObject ob?new[]{ob}:J.A(raw).OfType<JsonObject>()).OrderBy(x=>J.N(x,"id",0)).Take(16).ToArray();var result=new JsonArray();int box=0;
  foreach(var b in boxes){foreach(var s in J.A(b["slots"]).OfType<JsonObject>().Take(16)){
   int i=J.N(s,"index"),edit=J.N(s,"edit_status");if(i<0||i>3)continue;
   var item=new JsonObject{["index"]=box*4+i,["box"]=box+1,["slot"]=i+1,["boxId"]=J.N(b,"id",box),["empty"]=edit==2,["tagRead"]=edit==0,["manual"]=edit==1,["loaded"]=J.N(s,"status")==5};
   if(edit!=2){string mat=Txt(s,"type",Txt(s,"material_type",Txt(s,"material"))),brand=Txt(s,"brand",Txt(s,"manufacturer",Txt(s,"vendor")));if(brand==""&&mat.StartsWith("Anycubic ",StringComparison.OrdinalIgnoreCase)){brand="Anycubic";mat=mat[9..].Trim();}
    item["material"]=mat;item["brand"]=brand;item["sku"]=Txt(s,"sku");item["name"]=Txt(s,"name",Txt(s,"color_name"));
    var rgb=J.A(s["color"]);if(rgb.Count<3)rgb=J.A(J.A(s["color_group"]).FirstOrDefault());
    if(rgb.Count>=3&&rgb.Take(3).All(v=>int.TryParse(J.S(v),out int n)&&n>=0&&n<=255))item["color"]="#"+string.Concat(rgb.Take(3).Select(v=>int.Parse(J.S(v)).ToString("x2")));
    double pct=J.D(s,"consumables_percent");if(pct>0&&pct<=100)item["remainingPercent"]=pct;
   }result.Add(item);
  }box++;}return result;
 }
 static bool Ace(JsonObject p,JsonArray slots)=>slots.Count>0||J.A(p["multi_color_box_version"]).Count>0;
 public async Task<JsonArray> Read(bool verify){
  if(verify&&J.G(await Request("/user/profile/userInfo"),"id")=="")throw new Exception("Anmeldung nicht bestätigt.");
  var raw=await Request("/work/printer/getPrinters");if(raw is not JsonArray list)throw new Exception("Druckerliste ungültig.");
  var result=new JsonArray();var ids=new HashSet<string>();
  foreach(var p in list.OfType<JsonObject>()){string id=J.G(p,"id");if(!Id(id))continue;ids.Add(id);var info=p;bool detail=false;try{var d=J.O(await Request("/v2/printer/info?id="+id));if(J.G(d,"id")==id){info=d;detail=true;}}catch{}
   var slots=Slots(info);var r=new JsonObject{["id"]=id,["name"]=Txt(p,"name","Drucker"),["model"]=Txt(p,"model","Unbekannt"),["online"]=J.N(info,"device_status"),["busy"]=J.N(info,"is_printing"),["detail"]=detail,["aceSlots"]=slots,["ace"]=Ace(info,slots),["firmware"]=J.G(info["version"],"firmware_version")};Num(r,info["parameter"],"curr_nozzle_temp","nozzle");Num(r,info["parameter"],"curr_hotbed_temp","bed");if(J.N(r,"online")==1&&(J.N(r,"busy")==2||J.N(r,"busy")==3)&&info["project"] is JsonObject project){
    double pct=J.D(project,"progress");if(double.IsFinite(pct)&&pct>=0&&pct<=100)r["progress"]=pct;
    r["jobName"]=Txt(project,"filename");foreach(var (from,to) in new[]{("remain_time","remainingMinutes"),("curr_layer","currentLayer"),("total_layers","totalLayers")}){double n=J.D(project,from);if(double.IsFinite(n)&&n>=0)r[to]=n;}
   }result.Add(r);}
  owned.Clear();foreach(var id in ids)owned.Add(id);return result;
 }
 static JsonArray Names(JsonObject f){var raw=f["printer_names"];var a=ArrayValue(raw);var o=new JsonArray();foreach(var v in a.Take(50)){var s=v is JsonObject?Txt(v,"name"):J.S(v);if(s!="")o.Add(s[..Math.Min(s.Length,200)]);}if(o.Count==0&&J.S(raw) is string q&&q!=""&&!q.StartsWith("[")&&!q.StartsWith("{")&&q!="null")o.Add(q[..Math.Min(q.Length,200)]);return o;}
 public static bool ThumbnailAllowed(string raw)=>raw.Length<=4096&&Uri.TryCreate(raw,UriKind.Absolute,out var u)&&u.Scheme=="https"&&u.Port==443&&u.UserInfo==""&&u.Fragment==""&&u.AbsolutePath.Length>1&&new[]{"cloud-slice-prod.s3.us-east-2.amazonaws.com","workbentch.s3.us-east-2.amazonaws.com","workbench.s3.us-east-2.amazonaws.com"}.Contains(u.Host);
 static JsonObject Summary(JsonObject f){var o=new JsonObject{["id"]=J.G(f,"id"),["gcodeId"]=J.G(f,"gcode_id"),["name"]=Txt(f,"old_filename",Txt(f,"filename","Druckdatei")),["models"]=Names(f),["material"]=Txt(f,"material_name")};foreach(var k in new[]{"estimate","size","supplies_usage","size_x","size_y","size_z","layer_height"})Num(o,f,k,k);var thumbnail=J.G(f,"thumbnail");if(ThumbnailAllowed(thumbnail))o["thumbnail"]=thumbnail;return o;}
 public async Task<JsonArray> Files(int page){if(page<1||page>100)throw new Exception("Ungültige Seite.");var raw=await Request("/work/index/files",new(){["page"]=page,["limit"]=20,["printable"]=1,["machine_type"]=0});if(raw is not JsonArray list)throw new Exception("Dateiliste ungültig.");if(page==1)files.Clear();var o=new JsonArray();foreach(var f in list.OfType<JsonObject>()){var id=J.G(f,"id");if(!Id(id))continue;files[id]=f;o.Add(Summary(f));}return o;}
 static bool RGB(JsonArray a)=>a.Count>=3&&a.Take(3).All(x=>int.TryParse(J.S(x),out int v)&&v>=0&&v<=255);
 public async Task<JsonObject> Details(string id){
  if(!Id(id)||!files.TryGetValue(id,out var f))throw new Exception("Dateiliste zuerst aktualisieren.");
  string gid=J.G(f,"gcode_id");if(!Id(gid))throw new Exception("Datei noch nicht verarbeitet.");
  var d=J.O(await Request("/work/gcode/infoFdm?id="+gid));if(J.G(d,"file_id")!=id||J.G(d,"gcode_id")!=gid)throw new Exception("Datei-ID stimmt nicht überein.");
  var slice=Object(d["slice_param"]);var result=Summary(f);result["profile"]=Txt(slice,"printer_settings_id",Txt(Object(f["slice_param"]),"printer_settings_id"));
  var colors=new JsonArray();var seen=new HashSet<int>();var paint=ArrayValue(slice["paint_infos"]);if(paint.Count>64)throw new Exception("Zu viele Filamentfarben.");
  foreach(var c in paint.OfType<JsonObject>()){int idx=J.N(c,"paint_index");string mat=Txt(c,"material_type");if(idx<0||idx>255||!seen.Add(idx)||mat=="")throw new Exception("Filamentdaten ungültig.");var row=new JsonObject{["index"]=idx,["material"]=mat};Num(row,c,"filament_used","grams");var rgb=ArrayValue(c["paint_color"]);if(!RGB(rgb))rgb=ArrayValue(c["color"]);if(RGB(rgb))row["color"]=new JsonArray(rgb.Take(3).Select(x=>x?.DeepClone()).ToArray());colors.Add(row);}
  result["colors"]=colors;return result;
 }
 static string Norm(string s)=>Regex.Replace(s.ToLowerInvariant(),"[^a-z0-9]+"," ").Trim().Replace("anycubic ","");
 static string Model(string s)=>Regex.Replace(Regex.Match(Norm(s),@"(?:^| )(kobra (?:[234](?: max| plus| pro| neo| combo| v2)?|s1(?: combo)?|neo|go|max|plus))(?: |$)").Groups[1].Value," combo$","");
 static string Mat(string s)=>Regex.Replace(s.Trim().ToUpperInvariant(),@"^ANYCUBIC\s+","");
 public async Task<JsonObject> Prepare(string printer,string file,JsonArray chosen){
  if(!Id(printer)||!owned.Contains(printer))throw new Exception("Drucker nicht im verbundenen Konto.");var f=await Details(file);var p=J.O(await Request("/v2/printer/info?id="+printer));
  if(J.G(p,"id")!=printer||J.N(p,"device_status")!=1||J.N(p,"is_printing")!=1)throw new Exception("Drucker nicht online und bereit.");
  string model=J.G(p,"model"),profile=J.G(f,"profile"),m=Model(model),pm=Model(profile);var names=J.A(f["models"]).Select(J.S).ToArray();
  if(m!=""&&pm!=""&&m!=pm||m!=""&&names.Any(x=>Model(x)!=""&&Model(x)!=m)&&!names.Any(x=>Model(x)==m||Norm(x)==Norm(model)))throw new Exception("Falsches Slicer-Druckermodell.");
  var slots=Slots(p);var colors=J.A(f["colors"]);if(colors.Count==0)throw new Exception("Slicer-Filamentdaten fehlen.");
  JsonObject? ams=null;if(Ace(p,slots)){if(chosen.Count!=colors.Count)throw new Exception("Für jede Farbe einen ACE-Platz wählen.");var mapping=new JsonArray();var used=new HashSet<int>();
   for(int i=0;i<colors.Count;i++){var c=J.O(colors[i]);if(!int.TryParse(J.S(chosen[i]),out int index)||!used.Add(index))throw new Exception("ACE-Platz ungültig.");var s=slots.OfType<JsonObject>().FirstOrDefault(x=>J.N(x,"index")==index);
    if(s==null||J.B(s,"empty")||!J.B(s,"loaded")||Mat(J.G(s,"material"))!=Mat(J.G(c,"material")))throw new Exception("ACE-Material oder Platz passt nicht.");
    double grams=J.D(c,"grams");var hex=J.G(s,"color");if(!double.IsFinite(grams)||grams<0||!Regex.IsMatch(hex,@"^#[0-9a-fA-F]{6}$"))throw new Exception("ACE-Farbe oder Verbrauch fehlt.");
    var rgb=new JsonArray(Enumerable.Range(0,3).Select(k=>(JsonNode?)JsonValue.Create(int.Parse(hex.Substring(1+k*2,2),NumberStyles.HexNumber))).ToArray());
    mapping.Add(new JsonObject{["ams_index"]=index,["paint_index"]=J.N(c,"index"),["material_type"]=J.G(c,"material"),["filament_used"]=grams,["ams_color"]=rgb,["paint_color"]=c["color"]?.DeepClone()??rgb.DeepClone()});
   }ams=new(){["use_ams"]=true,["ams_box_mapping"]=mapping};
  }else if(chosen.Count!=0||colors.Count!=1)throw new Exception("Mehrfarbige Datei benötigt ACE.");
  var data=new JsonObject{["filetype"]=0,["file_key"]="",["file_name"]="",["task_settings"]=new JsonObject{["ai_detect"]=0,["camera_timelapse"]=0},["file_id"]=long.Parse(file),["hollow_param"]=null,["is_delete_file"]=0,["matrix"]="",["project_type"]=1,["punching_param"]=null,["slice_param"]=null,["slice_size"]=null,["template_id"]=0};
  var order=new JsonObject{["order_id"]=1,["printer_id"]=long.Parse(printer),["project_id"]=0,["data"]=data,["ams_info"]=ams,["settings"]=null};
  return new(){["order"]=order,["file"]=J.G(f,"name"),["printer"]=Txt(p,"name",model),["profile"]=profile,["model"]=model};
 }
 public async Task Submit(JsonObject order){var j=await Request("/work/operation/sendOrder",order);if(J.G(j,"msgid")=="")throw new Exception("Keine Auftragsquittung; Druckerstatus prüfen, nicht erneut senden.");}
 public async Task<JsonObject> Camera(string id){
  if(!Id(id)||!owned.Contains(id))throw new Exception("Drucker nicht im verbundenen Konto.");
  var raw=J.O(await Request("/work/operation/sendOrder",new(){["order_id"]="1001",["printer_id"]=long.Parse(id),["shengwang_rtc_support"]=true}));
  var s=raw["shengwang"] as JsonObject??throw new Exception("Kein unterstützter Agora-Kamerastream.");
  var result=(JsonObject)s.DeepClone();result["publisher_uid"]=raw["shengwang_device"]?["uid"]?.DeepClone()??s["uid"]?.DeepClone()??JsonValue.Create(0);
  return result;
 }
 public async Task ControlPrint(string printer,string project,string action){
  if(!Id(printer)||!Id(project)||!owned.Contains(printer))throw new Exception("Drucker oder Auftrag nicht im Konto.");
  var info=J.O(await Request("/v2/printer/info?id="+printer));if(J.G(info,"id")!=printer||J.N(info,"device_status")!=1)throw new Exception("Drucker nicht online.");
  var jobs=(await Jobs()).OfType<JsonObject>().Where(j=>J.G(j,"printer_id")==printer&&J.N(j,"print_status")==1).ToList();
  if(jobs.Count!=1||J.G(jobs[0],"id")!=project)throw new Exception("Auftrag geändert oder bereits beendet.");
  int busy=J.N(info,"is_printing"),pause=J.N(jobs[0],"pause");
  int order=action switch{"pause" when busy==2&&pause==0=>2,"resume" when busy==3&&pause>0=>3,"stop" when busy==2||busy==3=>4,_=>throw new Exception("Aktion passt nicht zum Druckstatus.")};
  var response=await Request("/work/operation/sendOrder",new(){["order_id"]=order,["printer_id"]=long.Parse(printer),["project_id"]=long.Parse(project),["data"]=null,["ams_info"]=null,["settings"]=null});
  if(J.G(response,"msgid")=="")throw new Exception("Keine Auftragsquittung. Status am Drucker prüfen, nicht erneut senden.");
 }
 public async Task<JsonArray> SettingChoices(string printer,string project,string kind){
  if(!Id(printer)||!owned.Contains(printer))throw new Exception("Drucker nicht im Konto.");
  var info=J.O(await Request("/v2/printer/info?id="+printer));if(J.G(info,"id")!=printer||J.N(info,"device_status")!=1)throw new Exception("Drucker nicht online.");
  int busy=J.N(info,"is_printing");var result=new JsonArray();
  if(kind=="light"){
   if(!Regex.IsMatch(J.G(info,"model"),@"\bkobra\s+s1(?:\s+combo)?\s*$",RegexOptions.IgnoreCase)||busy<1||busy>3)throw new Exception("Lichttyp dieses Modells noch nicht bestätigt.");
   result.Add(new JsonObject{["value"]=1,["label"]="Licht einschalten"});result.Add(new JsonObject{["value"]=0,["label"]="Licht ausschalten"});return result;
  }
  if(!Id(project)||busy!=2)throw new Exception("Ein laufender Druck ist erforderlich.");
  var jobs=(await Jobs()).OfType<JsonObject>().Where(j=>J.G(j,"printer_id")==printer&&J.N(j,"print_status")==1).ToList();
  if(jobs.Count!=1||J.G(jobs[0],"id")!=project)throw new Exception("Druckauftrag hat sich geändert.");
  var detail=J.O(await Request("/v2/project/info?id="+project));if(detail.ContainsKey("id")&&J.G(detail,"id")!=project)throw new Exception("Druckauftrag hat sich geändert.");
  if(kind=="fan"){
   int current=J.N(detail,"fan_speed_pct");if(current<0||current>100)throw new Exception("Bauteillüfter wird von diesem Drucker nicht gemeldet.");
   for(int i=0;i<=100;i+=10)result.Add(new JsonObject{["value"]=i,["label"]=i+" %"+(i==current?" (aktuell)":"")});
  }else if(kind=="speed"){
   foreach(var m in J.A(detail["print_speed_model_des"]).OfType<JsonObject>().Take(12)){int mode=J.N(m,"print_speed_mode");var name=Txt(m,"title");if(mode>=0&&mode<=100&&name!="")result.Add(new JsonObject{["value"]=mode,["label"]=name});}
  }
  if(result.Count==0)throw new Exception("Diese Einstellung wird vom Drucker nicht gemeldet.");return result;
 }
 public async Task ApplySetting(string printer,string project,string kind,int value){
  var options=await SettingChoices(printer,project,kind);if(!options.Any(x=>J.N(x,"value")==value))throw new Exception("Einstellung nicht unterstützt.");
  var order=new JsonObject{["printer_id"]=long.Parse(printer)};
  if(kind=="fan"){order["order_id"]="1221";order["data"]=new JsonObject{["fan_speed_pct"]=value};}
  else if(kind=="speed"){order["order_id"]=6;order["project_id"]=long.Parse(project);order["data"]=new JsonObject{["settings"]=new JsonObject{["print_speed_mode"]=value}};}
  else if(kind=="light"){order["order_id"]="1233";order["data"]=new JsonObject{["type"]=2,["status"]=value,["brightness"]=value==1?100:0};}
  else throw new Exception("Unbekannte Einstellung.");
  var response=await Request("/work/operation/sendOrder",order);if(J.G(response,"msgid")=="")throw new Exception("Keine Auftragsquittung. Status am Drucker prüfen.");
 }
 public async Task<JsonArray> Jobs()=>J.A(await Request("/work/project/getProjects?page=1&limit=100"));
 public void Dispose()=>http.Dispose();
}
