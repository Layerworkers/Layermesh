using System.Diagnostics;
using System.Net;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace LayerMesh;
static class Program {
 [STAThread] static void Main(){ApplicationConfiguration.Initialize();Application.Run(new MeshWindow());}
}
static class J {
 public static string S(JsonNode? n)=>n is JsonValue v&&v.TryGetValue<string>(out var s)?s:n?.ToJsonString()??"";
 public static string G(JsonNode? n,string k)=>S(n?[k]);
 public static int N(JsonNode? n,string k,int fallback=-1)=>int.TryParse(G(n,k),out var x)?x:fallback;
 public static double D(JsonNode? n,string k)=>double.TryParse(G(n,k),System.Globalization.NumberStyles.Float,System.Globalization.CultureInfo.InvariantCulture,out var d)?d:double.NaN;
 public static bool B(JsonNode? n,string k)=>G(n,k)=="true";
 public static JsonArray A(JsonNode? n)=>n as JsonArray??new JsonArray();
 public static JsonObject O(JsonNode? n)=>n as JsonObject??new JsonObject();
 public static string Id(JsonNode? n,string key){var s=G(n,key);if(!Regex.IsMatch(s,@"^[A-Za-z0-9_-]{1,96}$"))throw new Exception("Ungültige ID.");return s;}
 public static string Str(string s)=>JsonSerializer.Serialize(s);
}
sealed class Store {
 public readonly string Root=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"LayerMesh","Desktop");
 public Store(){Directory.CreateDirectory(Root);}
 public string Get(string name){try{return Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(Path.Combine(Root,name+".bin")),null,DataProtectionScope.CurrentUser));}catch{return "";}}
 public void Put(string name,string value){var p=Path.Combine(Root,name+".bin");if(value==""){File.Delete(p);return;}var tmp=p+".tmp";File.WriteAllBytes(tmp,ProtectedData.Protect(Encoding.UTF8.GetBytes(value),null,DataProtectionScope.CurrentUser));File.Move(tmp,p,true);}
}
static class VendorVault {
 static byte[] Aad(string id)=>Encoding.UTF8.GetBytes("layer-mesh:anycubic:v1:"+id);
 public static string Derive(string id,string password)=>Convert.ToBase64String(Rfc2898DeriveBytes.Pbkdf2(password,Aad(id),600000,HashAlgorithmName.SHA256,32));
 public static string Encrypt(string id,string key,string raw){
  var iv=RandomNumberGenerator.GetBytes(12);var plain=Encoding.UTF8.GetBytes(raw);var cipher=new byte[plain.Length];var tag=new byte[16];
  using var aes=new AesGcm(Convert.FromBase64String(key),16);aes.Encrypt(iv,plain,cipher,tag,Aad(id));
  return "v1."+Convert.ToBase64String(iv)+"."+Convert.ToBase64String(cipher.Concat(tag).ToArray());
 }
 public static string Decrypt(string id,string key,string envelope){
  var p=envelope.Split('.');if(p.Length!=3||p[0]!="v1")throw new Exception("Sitzungsformat ungültig.");
  var iv=Convert.FromBase64String(p[1]);var data=Convert.FromBase64String(p[2]);if(iv.Length!=12||data.Length<16)throw new Exception("Sitzungsdaten ungültig.");
  var plain=new byte[data.Length-16];using var aes=new AesGcm(Convert.FromBase64String(key),16);
  aes.Decrypt(iv,data.AsSpan(0,plain.Length),data.AsSpan(plain.Length),plain,Aad(id));return Encoding.UTF8.GetString(plain);
 }
}
sealed class MeshApi:IDisposable {
 readonly Store store;readonly HttpClient http=new(new HttpClientHandler{AllowAutoRedirect=false}){BaseAddress=new Uri("https://layermesh-cloud.mio-raphael.workers.dev/v1/"),Timeout=TimeSpan.FromSeconds(20),MaxResponseContentBufferSize=2*1024*1024};
 string session;
 public MeshApi(Store s){store=s;session=s.Get("session");}
 async Task<JsonObject> Call(string path,string method="GET",JsonObject? data=null,bool anonymous=false){
  using var req=new HttpRequestMessage(new HttpMethod(method),path);if(!anonymous&&session!="")req.Headers.Authorization=new AuthenticationHeaderValue("Bearer",session);
  if(data!=null)req.Content=new StringContent(data.ToJsonString(),Encoding.UTF8,"application/json");
  using var response=await http.SendAsync(req);var j=JsonNode.Parse(await response.Content.ReadAsStringAsync()) as JsonObject??throw new Exception("Ungültige Serverantwort.");
  if(!response.IsSuccessStatusCode){if(response.StatusCode==HttpStatusCode.Unauthorized&&!anonymous){session="";store.Put("session","");}throw new Exception(J.G(j,"error"));}
  return j;
 }
 public async Task<JsonObject> Dispatch(string action,JsonObject d){
  string Farm()=> "farms/"+J.Id(d,"farm");
  string Rec()=>Farm()+"/records/"+J.Id(d,"kind");
  string Ticket()=> "my/tickets/"+J.Id(d,"id");
  string AT()=> "admin/tickets/"+J.Id(d,"id");
  JsonObject Copy(params string[] keys){var r=new JsonObject();foreach(var k in keys)if(d.ContainsKey(k))r[k]=d[k]?.DeepClone();return r;}
  switch(action){
   case "health":return await Call("health",anonymous:true);
   case "me":return await Call("me");
   case "passwordLogin":case "register":case "linkCredentials":{
    string u=J.G(d,"username").ToLowerInvariant(),p=J.G(d,"password");if(!Regex.IsMatch(u,@"^[a-z0-9._-]{3,32}$")||p.Length<12||p.Length>128)throw new Exception("Benutzername oder Passwort prüfen.");
    string proof=await Task.Run(()=>Convert.ToHexString(Rfc2898DeriveBytes.Pbkdf2(p,Encoding.UTF8.GetBytes("layer-mesh:password:v1:"+u),600000,HashAlgorithmName.SHA256,32)).ToLowerInvariant());
    var data=Copy("name","invite","loginKey");data["username"]=u;data["verifier"]=proof;
    var result=await Call(action=="register"?"register":action=="linkCredentials"?"link-credentials":"password-login","POST",data,action!="linkCredentials");
    session=J.G(result,"session");if(!Regex.IsMatch(session,@"^fms_[a-f0-9]{64}$"))throw new Exception("Sitzung fehlt.");store.Put("session",session);
    var owner=J.Id(result["user"],"id");store.Put("vault_key_"+owner,await Task.Run(()=>VendorVault.Derive(owner,p)));result.Remove("session");return result;
   }
   case "logout":try{return await Call("logout","POST");}finally{session="";store.Put("session","");}
   case "farms":return await Call("farms");
   case "inventory":return await Call("my/inventory");
   case "writeInventory":return await Call("my/inventory","PUT",d);
   case "liveScan":return await Call("my/live-scan");
   case "sendScan":return await Call("my/live-scan","POST",d);
   case "printerLive":return await Call("my/printer-live","POST",d);
   case "printRelay":return await Call("my/print-relay");
   case "writePrintRelay":return await Call("my/print-relay","POST",d);
   case "createFarm":return await Call("farms","POST",Copy("name"));
   case "invite":return await Call(Farm()+"/invites","POST",new(){["role"]="member"});
   case "members":return await Call(Farm()+"/members");
   case "removeMember":return await Call(Farm()+"/members/"+J.Id(d,"id"),"DELETE");
   case "records":return await Call(Rec()+(J.G(d,"after")==""?"":"?after="+J.Id(d,"after")));
   case "writeRecord":return await Call(Rec()+"/"+J.Id(d,"id"),"PUT",Copy("revision","data"));
   case "deleteRecord":return await Call(Rec()+"/"+J.Id(d,"id"),"DELETE",Copy("revision"));
   case "tutorials":return await Call("tutorials",anonymous:true);
   case "tickets":return await Call("my/tickets");
   case "ticket":return await Call(Ticket());
   case "newTicket":return await Call("my/tickets","POST",Copy("title","message"));
   case "reply":return await Call(Ticket()+"/messages","POST",Copy("message"));
   case "admin":return await Call("admin/dashboard");
   case "adminUsers":return await Call("admin/users");
   case "adminTicket":return await Call(AT());
   case "adminReply":return await Call(AT()+"/messages","POST",Copy("message"));
   case "adminClose":return await Call(AT()+"/close","POST");
   case "adminTutorial":return await Call("admin/tutorials/"+J.Id(d,"id"),"PUT",Copy("title","steps","published"));
   default:throw new Exception("Diese Aktion ist auf Windows noch nicht verfügbar.");
  }
 }
 public Task<JsonObject> GetVault()=>Call("my/vendor-vault");
 public Task<JsonObject> PutVault(int revision,string? envelope)=>Call("my/vendor-vault","PUT",new(){["revision"]=revision,["envelope"]=envelope});
 public void Dispose()=>http.Dispose();
}
sealed class MeshWindow:Form {
 const string Home="https://layermesh.local/index.html";
 readonly Store store=new();readonly MeshApi api;readonly WebView2 web=new(){Dock=DockStyle.Fill};
 readonly System.Windows.Forms.Timer timer=new(){Interval=60000};
 readonly HttpClient thumbnails=new(new HttpClientHandler{AllowAutoRedirect=false,UseCookies=false}){Timeout=TimeSpan.FromSeconds(6)};
 Vendor? vendor;string account="";bool refreshing,printing,decoding;int generation;DateTime lastPrint=DateTime.MinValue;
 CoreWebView2Environment? environment;
 public MeshWindow(){Text="Layer Mesh";Width=1440;Height=900;MinimumSize=new Size(850,600);BackColor=Color.FromArgb(23,37,45);Controls.Add(web);api=new(store);Shown+=async(_,_)=>await Init();timer.Tick+=async(_,_)=>{await SyncVault();await RefreshVendor();};FormClosed+=(_,_)=>{timer.Stop();timer.Dispose();api.Dispose();thumbnails.Dispose();vendor?.Dispose();};}
 static string Resource(string name){using var s=typeof(MeshWindow).Assembly.GetManifestResourceStream(name)??throw new Exception("Ressource fehlt.");using var r=new StreamReader(s);return r.ReadToEnd();}
 async Task Init(){try{
  string folder=Path.Combine(store.Root,"ui");Directory.CreateDirectory(folder);File.WriteAllText(Path.Combine(folder,"index.html"),Resource("LayerMesh.index.html").Replace("const liveScanDevice='android_'","const liveScanDevice='windows_'").Replace("if(printRelayBusy||","if(window.FarmAndroid?.desktop||printRelayBusy||").Replace("Live-Scan vom PC","Live-Scan vom anderen Gerät"),Encoding.UTF8);
  environment=await CoreWebView2Environment.CreateAsync(userDataFolder:Path.Combine(store.Root,"WebView"));
  await web.EnsureCoreWebView2Async(environment);var core=web.CoreWebView2;
  core.SetVirtualHostNameToFolderMapping("layermesh.local",folder,CoreWebView2HostResourceAccessKind.DenyCors);
  core.Settings.AreDevToolsEnabled=false;core.Settings.AreDefaultContextMenusEnabled=false;core.Settings.IsStatusBarEnabled=false;
  core.NavigationStarting+=(_,e)=>{if(e.Uri!=Home)e.Cancel=true;};
  core.NewWindowRequested+=(_,e)=>e.Handled=true;
  core.AddWebResourceRequestedFilter("*",CoreWebView2WebResourceContext.All);
  core.WebResourceRequested+=async(_,e)=>{
   if(e.Request.Uri.StartsWith("https://layermesh.local/",StringComparison.Ordinal)||e.Request.Uri.StartsWith("blob:",StringComparison.Ordinal)||e.Request.Uri.StartsWith("data:",StringComparison.Ordinal))return;
   var d=e.GetDeferral();
   try{
    if(e.ResourceContext!=CoreWebView2WebResourceContext.Image||e.Request.Method!="GET"||!Vendor.ThumbnailAllowed(e.Request.Uri))throw new Exception();
    using var req=new HttpRequestMessage(HttpMethod.Get,e.Request.Uri);
    using var res=await thumbnails.SendAsync(req,HttpCompletionOption.ResponseHeadersRead);
    string type=res.Content.Headers.ContentType?.MediaType??"";
    if(res.StatusCode!=HttpStatusCode.OK||!new[]{"image/png","image/jpeg","image/webp"}.Contains(type)||res.Content.Headers.ContentLength>1500000)throw new Exception();
    using var stream=await res.Content.ReadAsStreamAsync();using var cts=new CancellationTokenSource(TimeSpan.FromSeconds(5));var result=new MemoryStream();var buf=new byte[8192];int n;
    while((n=await stream.ReadAsync(buf.AsMemory(),cts.Token))>0){if(result.Length+n>1500000){result.Dispose();throw new Exception();}result.Write(buf,0,n);}
    result.Position=0;e.Response=environment.CreateWebResourceResponse(result,200,"OK","Content-Type: "+type+"\r\nCache-Control: private, max-age=120");
   }catch{e.Response=environment.CreateWebResourceResponse(new MemoryStream(),403,"Blocked","");}finally{d.Complete();}
  };
  core.PermissionRequested+=(_,e)=>{e.State=e.Uri.StartsWith("https://layermesh.local/",StringComparison.Ordinal)&&e.PermissionKind==CoreWebView2PermissionKind.Camera&&MessageBox.Show(this,"Webcam für QR-Scanner freigeben?","Kamera",MessageBoxButtons.YesNo)==DialogResult.Yes?CoreWebView2PermissionState.Allow:CoreWebView2PermissionState.Deny;};
  core.WebMessageReceived+=async(_,e)=>{if(e.Source==Home)await Message(e.WebMessageAsJson);};
  await core.AddScriptToExecuteOnDocumentCreatedAsync(Resource("LayerMesh.desktop.js"));core.Navigate(Home);
 }catch(Exception e){MessageBox.Show(this,"Layer Mesh benötigt Microsoft Edge WebView2 Runtime.\n"+e.Message+"\nhttps://developer.microsoft.com/microsoft-edge/webview2/","Start fehlgeschlagen");Close();}}
 async Task JS(string code){if(!IsDisposed&&web.CoreWebView2!=null)await web.CoreWebView2.ExecuteScriptAsync(code);}
 Task Notice(string text)=>JS("notify("+J.Str(text)+")");
 Task Callback(string name,params object?[] args)=>JS(name+"("+string.Join(",",args.Select(a=>JsonSerializer.Serialize(a)))+")");
 void Open(string url){if(Uri.TryCreate(url,UriKind.Absolute,out var u)&&u.Scheme=="https"&&string.IsNullOrEmpty(u.UserInfo))Process.Start(new ProcessStartInfo(u.AbsoluteUri){UseShellExecute=true});}
 string VendorKey=>"vendor_"+account;
 async Task SetAccount(string id){if(id==account)return;generation++;CloseCamera();vendor=null;timer.Stop();account=id;await Callback("desktopAccount",id);if(id!="")timer.Start();}
 async Task Message(string raw){
  string m="",id="";try{if(raw.Length>7_000_000)return;var message=J.O(JsonNode.Parse(raw));m=J.G(message,"method");var a=J.A(message["args"]);string Arg(int i)=>i<a.Count?J.S(a[i]):"";
   if(m=="mesh"){id=Arg(0);if(!Regex.IsMatch(id,@"^\d{1,12}$"))return;string action=Arg(1);var result=await api.Dispatch(action,J.O(JsonNode.Parse(Arg(2))));
    if(action=="me")await SetAccount(J.Id(result,"id"));else if(action=="logout")await SetAccount("");
    await Callback("meshResult",id,result.ToJsonString());return;}
   if(m=="ready")return;
   if(m=="openUpdates"||m=="checkUpdates"){Open("https://github.com/Layerworkers/Layermesh/releases");return;}
   if(m=="openBuilds"){Open("https://github.com/Layerworkers/Layermesh/actions");return;}
   if(m=="openMeshAdmin"){Open("https://layermesh-cloud.mio-raphael.workers.dev/admin");return;}
   if(m=="openCloud"||m=="openOfficialApp"){Open("https://cloud-universe.anycubic.com/file");return;}
   if(m=="openCamera"){if(MessageBox.Show(this,"Externen HTTPS-Kameralink öffnen?","Kamera",MessageBoxButtons.YesNo)==DialogResult.Yes)Open(Arg(0));return;}
   if(account=="")throw new Exception("Bitte zuerst anmelden.");
   switch(m){
    case "restoreVendor":await SyncVault();if(vendor==null)await RestoreVendor();break;
    case "loginCloud":await LoginVendor();break;
    case "configureCloud":await ConfigureVendor();break;
    case "refreshCloud":await SyncVault();if(vendor==null)await LoginVendor();else await RefreshVendor();break;
    case "disconnectCloud":generation++;CloseCamera();vendor=null;store.Put(VendorKey,"");await Callback("cloudDisconnected");await SyncVault(revoke:true);break;
    case "listCloudFiles":await Callback("filesResult",int.Parse(Arg(0)),(await RequireVendor().Files(int.Parse(Arg(0)))).ToJsonString());break;
    case "cloudFileDetail":await Callback("fileDetailResult",(await RequireVendor().Details(Arg(0))).ToJsonString());break;
    case "openModelCatalog":Open(Arg(0)=="makerworld"?"https://makerworld.com/de":"https://www.makeronline.com/en");break;
    case "controlPrint":await ControlPrint(Arg(0),Arg(1),Arg(2));break;
    case "printerSetting":await PrinterSetting(Arg(0),Arg(1),Arg(2));break;
    case "prepareCloudPrint":await Print(Arg(0),Arg(1),J.A(JsonNode.Parse(Arg(2))),Arg(3)=="true");break;
    case "refreshPrintJobs":await Callback("printJobsResult",(await RequireVendor().Jobs()).ToJsonString());break;
    case "cloudCamera":await Camera(Arg(0));break;
    case "closeCloudCamera":CloseCamera();break;
    case "positionCamera":PositionCamera(Arg(0),J.S(a[1]),J.S(a[2]),J.S(a[3]),J.S(a[4]),J.S(a[5]),Arg(6)=="true");break;
    case "decodeQr":await Decode(Arg(0));break;
    case "chooseBackup":using(var d=new OpenFileDialog{Filter="JSON (*.json)|*.json"})if(d.ShowDialog(this)==DialogResult.OK&&new FileInfo(d.FileName).Length<=5_000_000)await Callback("desktopBackup",File.ReadAllText(d.FileName));break;
    case "saveFile":case "savePng":using(var d=new SaveFileDialog{FileName=Path.GetFileName(Arg(0)),Filter=m=="savePng"?"PNG (*.png)|*.png":"Alle Dateien|*.*"})if(d.ShowDialog(this)==DialogResult.OK){if(m=="savePng")File.WriteAllBytes(d.FileName,Convert.FromBase64String(Arg(1)));else File.WriteAllText(d.FileName,Arg(1));}break;
    case "configureLocal":await Notice("LAN-Verbindung auf Windows noch nicht integriert. Anycubic Cloud oder manuelle Verwaltung nutzen.");break;
    case "pollLocal":case "removeLocal":break;
   }
  }catch(Exception e){string error=e.Message;switch(m){case "mesh":if(id!="")await Callback("meshResult",id,new JsonObject{["error"]=error}.ToJsonString());break;case "listCloudFiles":await Callback("filesError",error);break;case "cloudFileDetail":await Callback("fileDetailError",error);break;case "refreshPrintJobs":await Callback("printJobsError");break;case "cloudCamera":await Callback("cameraClosed",cameraId);await Notice(error);break;case "decodeQr":await Callback("desktopQrResult","");break;default:await Notice(error);break;}}
 }
 Vendor RequireVendor()=>vendor??throw new Exception("Anycubic-Konto am PC einmal verbinden (Drucker → Anycubic verbinden).");
 readonly System.Threading.SemaphoreSlim vaultLock=new(1,1);
 async Task SyncVault(bool publish=false,bool revoke=false){
  if(account=="")return;await vaultLock.WaitAsync();var id=account;int g=generation;
  try{
   if(id=="")return;
   var key=store.Get("vault_key_"+id);if(key==""){await Callback("vendorSyncStatus","Gemeinsame Anmeldung: Schlüssel fehlt. Einmal bei Layer Mesh ab- und wieder anmelden.");if(publish||revoke)await Notice("Für die gemeinsame Sitzung einmal bei Layer Mesh neu anmelden.");return;}
   var remote=await api.GetVault();if(account!=id||g!=generation)return;
   int revision=J.N(remote,"revision",0);var known=store.Get("vault_revision_"+id);var local=store.Get("vendor_"+id);
   if(revoke||publish&&local!=""||revision==0&&local!=""){
    var result=await api.PutVault(revision,revoke?null:VendorVault.Encrypt(id,key,local));if(account==id){store.Put("vault_revision_"+id,J.G(result,"revision"));await Callback("vendorSyncStatus",revoke?"Gemeinsame Sitzung getrennt.":"Gemeinsame Sitzung verschlüsselt gespeichert.");}return;
   }
   if(revision==0){await Callback("vendorSyncStatus","Keine Anycubic-Sitzung im Layer-Mesh-Konto gespeichert.");return;}if(revision.ToString()==known){await Callback("vendorSyncStatus",remote["envelope"]==null?"Gemeinsame Sitzung getrennt.":"Gemeinsame Sitzung synchronisiert.");return;}
   if(remote["envelope"]==null){store.Put("vendor_"+id,"");store.Put("vault_revision_"+id,revision.ToString());generation++;CloseCamera();vendor=null;await Callback("cloudDisconnected");return;}
   var raw=VendorVault.Decrypt(id,key,J.G(remote,"envelope"));var r=J.O(JsonNode.Parse(raw));
   if(J.G(r,"token").Length<20||!Regex.IsMatch(J.G(r,"app"),@"^[A-Za-z0-9]{32}$")||!Regex.IsMatch(J.G(r,"secret"),@"^[A-Za-z0-9]{32}$"))throw new Exception("Sitzungsdaten ungültig.");
   store.Put("vendor_"+id,raw);store.Put("vault_revision_"+id,revision.ToString());generation++;CloseCamera();vendor=null;await Callback("vendorSyncStatus","Gemeinsame Sitzung übernommen; Anycubic wird geprüft.");await RestoreVendor();
  }catch{if(account==id){await Callback("vendorSyncStatus","Gemeinsame Sitzung nicht abrufbar. Cloudflare-Worker, Internet oder Layer-Mesh-Anmeldung prüfen.");if(publish||revoke)await Notice("Gemeinsame Anycubic-Sitzung nicht bestätigt. Server oder Layer-Mesh-Anmeldung prüfen.");}}finally{vaultLock.Release();}
 }
 async Task RestoreVendor(){try{var raw=store.Get(VendorKey);if(raw=="")return;var j=J.O(JsonNode.Parse(raw));vendor=new Vendor(J.G(j,"app"),J.G(j,"secret"),J.G(j,"token"));await RefreshVendor();}catch{await Callback("cloudFailure","Gespeicherte Anycubic-Verbindung nicht verfügbar.");}}
 async Task ConnectVendor(string token,string app="",string secret=""){
  var owner=account;int g=++generation;await Callback("cloudLoading");
  try{if(app==""){(app,secret)=await Vendor.Discover();}var c=new Vendor(app,secret,token);var rows=await c.Read(true);if(g!=generation||owner!=account){c.Dispose();return;}
   vendor?.Dispose();vendor=c;store.Put(VendorKey,new JsonObject{["app"]=app,["secret"]=secret,["token"]=token}.ToJsonString());await Callback("cloudResult",rows.ToJsonString());timer.Start();await SyncVault(publish:true);await RefreshJobs(c,g);
  }catch(Exception e){if(g==generation)await Callback("cloudFailure",e.Message);}
 }
 async Task RefreshJobs(Vendor c,int g){try{var jobs=await c.Jobs();if(g==generation)await Callback("printJobsResult",jobs.ToJsonString());}catch{if(g==generation)await Callback("printJobsError");}}
 async Task RefreshVendor(){if(vendor==null||refreshing)return;refreshing=true;var c=vendor;int g=generation;
  try{var rows=await c.Read(false);if(g==generation){await Callback("cloudResult",rows.ToJsonString());timer.Start();await RefreshJobs(c,g);}}
  catch{if(g==generation)await Callback("cloudFailure","Anycubic nicht erreichbar oder Sitzung abgelaufen. Gespeicherte Daten bleiben erhalten.");}finally{refreshing=false;}
 }
 async Task LoginVendor(){
  var owner=account;using var form=new Form{Text="Anycubic verbinden",Width=1100,Height=790,StartPosition=FormStartPosition.CenterParent};
  var v=new WebView2{Dock=DockStyle.Fill};var b=new Button{Text="Drucker übernehmen",Dock=DockStyle.Top,Height=44};var status=new Label{Text="Melde dich bei der offiziellen Anycubic-Cloud an und übernimm danach die Drucker.",Dock=DockStyle.Top,Height=32};form.Controls.Add(v);form.Controls.Add(b);form.Controls.Add(status);b.Enabled=false;string token="";
  form.Shown+=async(_,_)=>{try{var env=await CoreWebView2Environment.CreateAsync(userDataFolder:Path.Combine(store.Root,"VendorWeb",owner));await v.EnsureCoreWebView2Async(env);v.CoreWebView2.NavigationStarting+=(_,e)=>{if(!Uri.TryCreate(e.Uri,UriKind.Absolute,out var u)||u.Scheme!="https"||!new[]{"cloud-universe.anycubic.com","uc.makeronline.com","makeronline.com","www.makeronline.com"}.Contains(u.Host))e.Cancel=true;};v.CoreWebView2.NewWindowRequested+=(_,e)=>e.Handled=true;b.Enabled=true;v.CoreWebView2.Navigate("https://cloud-universe.anycubic.com/file");}catch{status.Text="Anycubic-Anmeldung konnte nicht geöffnet werden.";}};
  b.Click+=async(_,_)=>{try{if(v.Source?.Host!="cloud-universe.anycubic.com")throw new Exception();var t=await v.CoreWebView2.ExecuteScriptAsync("localStorage.getItem('XX-Token')||''");token=JsonSerializer.Deserialize<string>(t)??"";if(token.Length<20||token.Length>10000||token.Any(char.IsWhiteSpace))throw new Exception();form.DialogResult=DialogResult.OK;form.Close();}catch{status.Text="Anmeldung vollständig abschließen, dann erneut übernehmen.";}};if(form.ShowDialog(this)==DialogResult.OK&&account==owner)await ConnectVendor(token);
 }
 async Task ConfigureVendor(){using var f=new Form{Text="Anycubic API-Verbindung",Width=500,Height=300,StartPosition=FormStartPosition.CenterParent};var l=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,Padding=new Padding(16)};f.Controls.Add(l);TextBox Field(string text,bool password=false){l.Controls.Add(new Label{Text=text,AutoSize=true});var t=new TextBox{Width=420,UseSystemPasswordChar=password};l.Controls.Add(t);return t;}var a=Field("App-ID");var s=Field("App-Schlüssel",true);var t=Field("Web-Token",true);var b=new Button{Text="Verbinden",DialogResult=DialogResult.OK};l.Controls.Add(b);f.AcceptButton=b;if(f.ShowDialog(this)==DialogResult.OK){if(!Regex.IsMatch(a.Text,@"^[A-Za-z0-9]{32}$")||!Regex.IsMatch(s.Text,@"^[A-Za-z0-9]{32}$")||t.Text.Length<20||t.Text.Any(char.IsWhiteSpace))throw new Exception("API-Daten prüfen.");await ConnectVendor(t.Text,a.Text,s.Text);}}
 async Task PrinterSetting(string printer,string project,string kind){
  if(printing||!new[]{"fan","speed","light"}.Contains(kind))throw new Exception("Einstellung gerade nicht verfügbar.");
  var c=RequireVendor();int g=generation;printing=true;
  try{
   var options=(await c.SettingChoices(printer,project,kind)).OfType<JsonObject>().ToList();if(g!=generation)return;
   using var f=new Form{Text=(kind=="fan"?"Bauteillüfter":kind=="speed"?"Druckgeschwindigkeit":"Beleuchtung")+" (Beta)",Width=430,Height=210,StartPosition=FormStartPosition.CenterParent};
   var l=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,Padding=new Padding(16)};f.Controls.Add(l);
   l.Controls.Add(new Label{Text="Einstellung auswählen und am Drucker überprüfen.",AutoSize=true});
   var picker=new ComboBox{DropDownStyle=ComboBoxStyle.DropDownList,Width=360};foreach(var item in options)picker.Items.Add(J.G(item,"label"));l.Controls.Add(picker);
   var btn=new Button{Text="Anwenden",AutoSize=true,DialogResult=DialogResult.OK,Enabled=false};picker.SelectedIndexChanged+=(_,_)=>btn.Enabled=picker.SelectedIndex>=0;l.Controls.Add(btn);
   if(f.ShowDialog(this)!=DialogResult.OK||g!=generation||picker.SelectedIndex<0)return;
   var selected=options[picker.SelectedIndex];if(MessageBox.Show(this,J.G(selected,"label")+" anwenden? Drucker und Material vor der Änderung prüfen.","Einstellung bestätigen",MessageBoxButtons.YesNo,MessageBoxIcon.Warning)!=DialogResult.Yes||g!=generation)return;
   await c.ApplySetting(printer,project,kind,J.N(selected,"value"));if(g==generation){await Notice("Befehl gesendet. Tatsächlichen Druckerstatus prüfen.");await RefreshVendor();}
  }finally{printing=false;}
 }
 async Task ControlPrint(string printer,string project,string action){
  if(printing||!new[]{"pause","resume","stop"}.Contains(action))throw new Exception("Druckersteuerung gerade nicht verfügbar.");
  var c=RequireVendor();int g=generation;
  var label=action=="pause"?"Pausieren":action=="resume"?"Fortsetzen":"Abbrechen";
  if(MessageBox.Show(this,label+"? "+(action=="stop"?"Der laufende Druck wird endgültig abgebrochen.":"Situation am Drucker prüfen."),"Drucksteuerung",MessageBoxButtons.YesNo,MessageBoxIcon.Warning)!=DialogResult.Yes||g!=generation||printing)return;
  printing=true;try{await c.ControlPrint(printer,project,action);if(g==generation){await Notice("Befehl gesendet. Druckerstatus prüfen.");await RefreshVendor();}}finally{printing=false;}
 }
 async Task Print(string printer,string file,JsonArray mapping,bool verified){
  if(!verified||printing||DateTime.UtcNow-lastPrint<TimeSpan.FromSeconds(30))throw new Exception("Druckdaten prüfen oder laufende Anfrage abwarten.");
  var c=RequireVendor();printing=true;int g=generation;try{
   var plan=await c.Prepare(printer,file,mapping);if(g!=generation)return;
   if(MessageBox.Show(this,J.G(plan,"file")+"\nDrucker: "+J.G(plan,"printer")+"\nProfil: "+J.G(plan,"profile")+"\n\nDruckbett frei? Düse, Material, Modell und sichere Umgebung geprüft?","Druck verbindlich starten?",MessageBoxButtons.YesNo,MessageBoxIcon.Warning)!=DialogResult.Yes)return;
   var fresh=await c.Prepare(printer,file,mapping);if(g!=generation||!JsonNode.DeepEquals(plan,fresh))throw new Exception("Druckerdaten geändert. Neu prüfen.");
   lastPrint=DateTime.UtcNow;await c.Submit(J.O(fresh["order"]));await Callback("printSent","Druckauftrag gesendet. Bestätigung am Drucker prüfen.");
  }finally{printing=false;}
 }
 string cameraId="";WebView2? cameraView;
 void CloseCamera(){cameraId="";var c=cameraView;cameraView=null;if(c!=null){Controls.Remove(c);c.Dispose();}}
 void PositionCamera(string id,string x,string y,string w,string h,string scale,bool show){
  if(cameraView==null||cameraId!=id)return;
  double N(string s)=>double.TryParse(s,System.Globalization.NumberStyles.Float,System.Globalization.CultureInfo.InvariantCulture,out var n)&&double.IsFinite(n)?n:0;
  double factor=Math.Clamp(N(scale),0.5,4);var rect=new Rectangle((int)Math.Clamp(N(x)*factor,-5000,5000),(int)Math.Clamp(N(y)*factor,-5000,5000),(int)Math.Clamp(N(w)*factor,1,5000),(int)Math.Clamp(N(h)*factor,1,5000));
  cameraView.Visible=show&&ClientRectangle.Contains(rect);if(cameraView.Visible){cameraView.Bounds=rect;cameraView.BringToFront();}
 }
 async Task Camera(string id){
  CloseCamera();cameraId=id;var c=RequireVendor();int g=generation;
  var session=await c.Camera(id);if(g!=generation||cameraId!=id)return;
  const string url="https://layermesh-camera.local/camera.html";
  var folder=Path.Combine(store.Root,"camera");Directory.CreateDirectory(folder);File.WriteAllText(Path.Combine(folder,"camera.html"),Resource("LayerMesh.camera.html"));File.WriteAllText(Path.Combine(folder,"camera.js"),Resource("LayerMesh.camera.js"));
  var v=new WebView2{Visible=false};cameraView=v;Controls.Add(v);v.BringToFront();
  try{
   var env=await CoreWebView2Environment.CreateAsync(userDataFolder:Path.Combine(store.Root,"CameraWeb"));await v.EnsureCoreWebView2Async(env);if(cameraView!=v)return;
   var core=v.CoreWebView2;core.SetVirtualHostNameToFolderMapping("layermesh-camera.local",folder,CoreWebView2HostResourceAccessKind.DenyCors);
   core.Settings.AreDevToolsEnabled=false;core.Settings.AreDefaultContextMenusEnabled=false;core.Settings.IsWebMessageEnabled=false;
   core.NavigationStarting+=(_,e)=>{if(e.Uri!=url)e.Cancel=true;};core.NewWindowRequested+=(_,e)=>e.Handled=true;
   core.PermissionRequested+=(_,e)=>e.State=CoreWebView2PermissionState.Deny;
   core.NavigationCompleted+=async(_,e)=>{if(cameraView==v&&e.IsSuccess)try{await core.ExecuteScriptAsync("startCamera("+session.ToJsonString()+")");}catch{}};
   core.Navigate(url);
  }catch{if(cameraView==v)CloseCamera();throw;}
 }
 async Task Decode(string base64){if(decoding){await Callback("desktopQrResult","");return;}decoding=true;try{string code=await Task.Run(()=>{using var ms=new MemoryStream(Convert.FromBase64String(base64));using var img=new Bitmap(ms);if(img.Width*img.Height>2_000_000)return "";var rgb=new byte[img.Width*img.Height*3];for(int y=0;y<img.Height;y++)for(int x=0;x<img.Width;x++){var c=img.GetPixel(x,y);int k=(y*img.Width+x)*3;rgb[k]=c.R;rgb[k+1]=c.G;rgb[k+2]=c.B;}var reader=new ZXing.BarcodeReaderGeneric{AutoRotate=true};return reader.Decode(new ZXing.RGBLuminanceSource(rgb,img.Width,img.Height,ZXing.RGBLuminanceSource.BitmapFormat.RGB24))?.Text??"";});await Callback("desktopQrResult",code);}finally{decoding=false;}}
}
