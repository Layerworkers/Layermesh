using System.Diagnostics;
using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;

namespace LayerMesh;
static class Program {
 [STAThread] static void Main() { ApplicationConfiguration.Initialize(); Application.Run(new MeshWindow()); }
}
sealed class MeshApi : IDisposable {
 readonly HttpClient http = new(new HttpClientHandler { AllowAutoRedirect = false }) { BaseAddress = new Uri("https://layermesh-cloud.mio-raphael.workers.dev/v1/"), Timeout = TimeSpan.FromSeconds(20), MaxResponseContentBufferSize = 2*1024*1024 };
 string session = "";
 public static string Proof(string username,string password) {
  if(!System.Text.RegularExpressions.Regex.IsMatch(username,"^[a-zA-Z0-9._-]{3,32}$") || password.Length<12 || password.Length>128) throw new Exception("Benutzername oder Passwort prüfen (mind. 12 Zeichen).");
  return Convert.ToHexString(Rfc2898DeriveBytes.Pbkdf2(password,Encoding.UTF8.GetBytes("layer-mesh:password:v1:"+username.ToLowerInvariant()),600000,HashAlgorithmName.SHA256,32)).ToLowerInvariant();
 }
 public async Task<JsonObject> Call(string path,HttpMethod? method=null,JsonObject? data=null,bool anonymous=false) {
  using var req=new HttpRequestMessage(method??HttpMethod.Get,path);
  if(!anonymous && session.Length>0) req.Headers.Authorization=new AuthenticationHeaderValue("Bearer",session);
  if(data!=null)req.Content=new StringContent(data.ToJsonString(),Encoding.UTF8,"application/json");
  using var res=await http.SendAsync(req);
  var j=JsonNode.Parse(await res.Content.ReadAsStringAsync()) as JsonObject ?? throw new Exception("Ungültige Serverantwort.");
  if(!res.IsSuccessStatusCode){if(res.StatusCode==HttpStatusCode.Unauthorized&&!anonymous)session="";throw new Exception(j["error"]?.GetValue<string>()??("Cloud HTTP "+(int)res.StatusCode));}
  return j;
 }
 public async Task<JsonObject> Login(string username,string password,string? name,string invite) {
  var h=await Call("health",anonymous:true);
  if(h["passwordLogin"]?.GetValue<bool>()!=true)throw new Exception("Cloud-Version veraltet. Bitte den Worker aktualisieren.");
  string proof=await Task.Run(()=>Proof(username,password));
  var d=new JsonObject{["username"]=username.ToLowerInvariant(),["verifier"]=proof};
  if(name!=null){d["name"]=name;if(invite.Length>0)d["invite"]=invite;}
  var j=await Call(name==null?"password-login":"register",HttpMethod.Post,d,true);
  session=j["session"]?.GetValue<string>()??throw new Exception("Sitzung fehlt.");
  return (JsonObject)j["user"]!.DeepClone();
 }
 public async Task Logout(){try{if(session.Length>0)await Call("logout",HttpMethod.Post);}finally{session="";}}
 public void Dispose(){session="";http.Dispose();}
}
sealed class MeshWindow : Form {
 readonly MeshApi api=new();
 readonly Color bg=Color.FromArgb(17,23,31), panel=Color.FromArgb(27,36,47), accent=Color.FromArgb(34,139,112), muted=Color.FromArgb(158,174,189);
 readonly FlowLayoutPanel root=new(){Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,Padding=new Padding(24)};
 readonly FlowLayoutPanel sidebar=new(){Dock=DockStyle.Left,Width=218,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,Padding=new Padding(12,20,12,12),Visible=false};
 readonly FlowLayoutPanel content=new(){FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoSize=true};
 readonly Dictionary<string,Button> navButtons=new();
 JsonObject? inventory; string screen="dashboard"; string inventoryNotice="Noch nicht geladen";
 readonly Label status=new(){AutoSize=true,MaximumSize=new Size(850,0)};
 readonly ComboBox farmBox=new(){DropDownStyle=ComboBoxStyle.DropDownList,Width=320},kindBox=new(){DropDownStyle=ComboBoxStyle.DropDownList,Width=240};
 readonly DataGridView grid=new(){ReadOnly=true,AllowUserToAddRows=false,AllowUserToDeleteRows=false,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.Fill,SelectionMode=DataGridViewSelectionMode.FullRowSelect,MultiSelect=false,Width=850,Height=390,RowHeadersVisible=false};
 readonly List<JsonObject> farms=new(),records=new();
 JsonObject? user; bool busy,initializing; string kind="spools";
 readonly System.Windows.Forms.Timer liveTimer=new(){Interval=4000};
 readonly string liveDevice="windows_"+Guid.NewGuid().ToString("N");
 readonly Label liveResult=new(){AutoSize=true,MaximumSize=new Size(850,0),Font=new Font("Segoe UI",13,FontStyle.Bold)};
 readonly Label liveStatus=new(){AutoSize=true};
 string liveSeen="";DateTime lastInventoryCheck=DateTime.MinValue;
 static readonly (string Key,string Label)[] kinds=[("spools","Filament"),("printers","Drucker"),("jobs","Druckhistorie"),("projects","Projekte"),("maintenance","Wartung"),("settings","Druckkosten")];
 static readonly Dictionary<string,string[]> fields=new(){
 ["spools"]=["brand","name","material","color","total","remain","price","location","tag","sku","localCode","tare","lastWeighed"],
 ["printers"]=["brand","name","type","protocol","status"],
 ["jobs"]=["name","date","printer","grams","hours","price","status","material","note","project"],
 ["projects"]=["name","desc","status"],["maintenance"]=["name","printer","date","note","status","task","due"],["settings"]=["electric","power"]};
 static readonly Dictionary<string,string> labels=new(){{"brand","Hersteller"},{"name","Name"},{"material","Material"},{"color","Farbe (#RRGGBB)"},{"total","Gewicht (g)"},{"remain","Rest (g)"},{"price","Preis (€)"},{"location","Lagerort"},{"tag","NFC-Tag"},{"sku","Artikelnummer"},{"type","Modell"},{"protocol","Verbindung"},{"status","Status"},{"date","Datum"},{"printer","Drucker"},{"grams","Gramm"},{"hours","Stunden"},{"note","Notiz"},{"project","Projekt"},{"desc","Beschreibung"},{"task","Aufgabe"},{"due","Fällig"},{"electric","Strompreis"},{"power","Leistung"},{"localCode","Lokale Rollen-ID"},{"tare","Leergewicht (g)"},{"lastWeighed","Zuletzt gewogen"}};
 static readonly HashSet<string> numeric=["total","remain","price","grams","hours","electric","power","tare"];
 public MeshWindow(){Text="Layer Mesh";Size=new Size(1250,850);MinimumSize=new Size(970,680);BackColor=bg;ForeColor=Color.White;Font=new Font("Segoe UI",11);Controls.Add(root);Controls.Add(sidebar);sidebar.BackColor=panel;root.Resize+=(_,_)=>ResizeContent();liveTimer.Tick+=async(_,_)=>await PollScan();ShowLogin();FormClosed+=(_,_)=>{liveTimer.Stop();liveTimer.Dispose();api.Dispose();};}
 static string S(JsonNode? n)=>n is JsonValue v&&v.TryGetValue<string>(out var s)?s:n?.ToJsonString()??"";
 static string Get(JsonObject? o,string k)=>S(o?[k]);
 static IEnumerable<JsonObject> Rows(JsonNode? n)=>n is JsonArray a?a.OfType<JsonObject>():Enumerable.Empty<JsonObject>();
 static string Id(JsonObject o)=>Uri.EscapeDataString(Get(o,"id"));
 Label TextLabel(string t,int size=11)=>new(){Text=t,AutoSize=true,Font=new Font("Segoe UI",size,size>14?FontStyle.Bold:FontStyle.Regular),MaximumSize=new Size(850,0),Margin=new Padding(3,8,3,5)};
 Button Btn(string t,Func<Task> action){var b=new Button{Text=t,AutoSize=true,MinimumSize=new Size(110,38),FlatStyle=FlatStyle.Flat,BackColor=accent,ForeColor=Color.White,Cursor=Cursors.Hand};b.FlatAppearance.BorderSize=0;b.Click+=async(_,_)=>await Run(action);return b;}
 FlowLayoutPanel Line(params Control[] controls){var l=new FlowLayoutPanel{AutoSize=true,WrapContents=true,MaximumSize=new Size(1100,0)};l.Controls.AddRange(controls);return l;}
 TextBox Field(bool secret=false)=>new(){Width=350,UseSystemPasswordChar=secret,BackColor=panel,ForeColor=Color.White,BorderStyle=BorderStyle.FixedSingle};
 void Reset(){root.SuspendLayout();root.Controls.Clear();root.Controls.Add(TextLabel("Layer Mesh",27));var caption=TextLabel("PRINT & MATERIAL");caption.ForeColor=muted;root.Controls.Add(caption);status.Text="";status.ForeColor=muted;root.Controls.Add(status);root.ResumeLayout();}
 void ResizeContent(){int width=Math.Max(650,root.ClientSize.Width-64);content.Width=width;grid.Width=width;grid.Height=Math.Max(280,root.ClientSize.Height-340);}
 void StyleGrid(DataGridView g){g.BackgroundColor=panel;g.ForeColor=Color.White;g.BorderStyle=BorderStyle.None;g.GridColor=Color.FromArgb(49,62,76);g.EnableHeadersVisualStyles=false;g.ColumnHeadersDefaultCellStyle.BackColor=Color.FromArgb(38,49,62);g.ColumnHeadersDefaultCellStyle.ForeColor=Color.White;g.ColumnHeadersHeight=42;g.RowTemplate.Height=42;g.DefaultCellStyle.BackColor=panel;g.DefaultCellStyle.ForeColor=Color.White;g.DefaultCellStyle.SelectionBackColor=accent;g.DefaultCellStyle.SelectionForeColor=Color.White;g.AlternatingRowsDefaultCellStyle.BackColor=Color.FromArgb(31,42,54);g.CellBorderStyle=DataGridViewCellBorderStyle.SingleHorizontal;g.AutoSizeRowsMode=DataGridViewAutoSizeRowsMode.AllCells;}
 void Nav(string key,string label){var b=new Button{Text=label,Width=190,Height=42,TextAlign=ContentAlignment.MiddleLeft,Padding=new Padding(12,0,0,0),FlatStyle=FlatStyle.Flat,BackColor=panel,ForeColor=Color.White,Cursor=Cursors.Hand,Margin=new Padding(0,2,0,2)};b.FlatAppearance.BorderSize=0;b.Click+=async(_,_)=>await Run(()=>Navigate(key));navButtons[key]=b;sidebar.Controls.Add(b);}
 void SetupSidebar(){sidebar.Controls.Clear();navButtons.Clear();sidebar.Controls.Add(TextLabel("LAYER MESH",17));sidebar.Controls.Add(TextLabel("WORKSPACE"));Nav("dashboard","Übersicht");Nav("printers","Drucker");Nav("spools","Filamentlager");Nav("scanner","Scanner");sidebar.Controls.Add(TextLabel("PRODUKTION"));Nav("files","Druckdateien");Nav("jobs","Druckhistorie");Nav("projects","Projekte");Nav("maintenance","Wartung");Nav("settings","Druckkosten");sidebar.Controls.Add(TextLabel("SYSTEM"));Nav("shared","Gemeinsame Farm");Nav("account","Konto & Updates");sidebar.Visible=true;}
 Control Metric(string title,string number,string detail){var p=new FlowLayoutPanel{Width=205,Height=116,FlowDirection=FlowDirection.TopDown,WrapContents=false,BackColor=panel,Padding=new Padding(14),Margin=new Padding(0,0,12,12)};var a=TextLabel(title);a.ForeColor=muted;p.Controls.Add(a);p.Controls.Add(TextLabel(number,24));p.Controls.Add(TextLabel(detail,9));return p;}
 async Task RefreshInventory(){try{var j=await api.Call("my/inventory");inventory=j["inventory"] as JsonObject;inventoryNotice=inventory==null?"Noch keine Handy-Sicherung. Öffne Layer Mesh 1.0.12 am Handy.":"Kontobestand geladen";}catch(Exception e){inventoryNotice="Kontobestand nicht erreichbar: "+e.Message;}}
 IEnumerable<JsonObject> InventoryRows(string key)=>Rows(inventory?[key]);
 async Task Navigate(string key){screen=key;foreach(var (k,b) in navButtons)b.BackColor=k==key?accent:panel;content.SuspendLayout();content.Controls.Clear();try{
  if(key is "dashboard" or "printers" or "spools"){await RefreshInventory();var sp=InventoryRows("spools").ToList();var pr=InventoryRows("printers").ToList();
   content.Controls.Add(TextLabel(key=="dashboard"?"Deine Druckfarm":key=="printers"?"Drucker":"Filamentlager",25));content.Controls.Add(TextLabel(inventoryNotice));content.Controls.Add(Btn("Aktualisieren",()=>Navigate(key)));
   if(key=="dashboard"){content.Controls.Add(Line(Metric("Drucker",pr.Count.ToString(),"Im Kontobestand"),Metric("Filamentrollen",sp.Count.ToString(),"Im Kontobestand"),Metric("Material",sp.Sum(x=>double.TryParse(Get(x,"remain"),NumberStyles.Float,CultureInfo.InvariantCulture,out var g)?g:0).ToString("N0")+" g","Verbleibend")));content.Controls.Add(TextLabel("Druckerübersicht",17));}
   if(key is "printers" or "dashboard"){foreach(var p in pr){var box=new FlowLayoutPanel{Width=Math.Max(550,root.ClientSize.Width-80),Height=92,BackColor=panel,FlowDirection=FlowDirection.TopDown,WrapContents=false,Padding=new Padding(12),Margin=new Padding(0,4,0,8)};box.Controls.Add(TextLabel(Get(p,"name"),17));box.Controls.Add(TextLabel(Get(p,"type")+"  ·  "+(Get(p,"cloudId")!=""?"Anycubic-Kontodrucker":"Lokal / manuell")+"  ·  Live-Steuerung derzeit am Handy"));content.Controls.Add(box);}if(pr.Count==0)content.Controls.Add(TextLabel("Keine Drucker im Kontobestand."));}
   if(key=="spools"){var table=new DataGridView{ReadOnly=true,AllowUserToAddRows=false,AllowUserToDeleteRows=false,RowHeadersVisible=false,AutoSizeColumnsMode=DataGridViewAutoSizeColumnsMode.Fill,Width=Math.Max(650,root.ClientSize.Width-64),Height=470};StyleGrid(table);foreach(var label in new[]{"Rollen-ID","Hersteller","Farbe","Material","Rest (g)","Lagerort"})table.Columns.Add(label,label);foreach(var s in sp)table.Rows.Add(Get(s,"id"),Get(s,"brand"),Get(s,"name"),Get(s,"material"),Get(s,"remain"),Get(s,"location"));content.Controls.Add(table);content.Controls.Add(TextLabel("Handy-Bestand (gesicherte Kopie). Bearbeitung am Handy; gemeinsame Farm separat."));}
  }else if(key=="scanner"){content.Controls.Add(TextLabel("Filament scannen",25));content.Controls.Add(TextLabel("NFC- und QR-Scans vom Handy erscheinen oben. USB-Scanner oder Rollen-ID hier eingeben."));var scan=Field();scan.PlaceholderText="RFID / NFC / QR-Code";scan.KeyDown+=async(_,e)=>{if(e.KeyCode==Keys.Enter){e.SuppressKeyPress=true;var code=scan.Text;scan.Clear();await Run(()=>FindSpool(code));}};content.Controls.Add(Line(scan,Btn("Scannen",()=>FindSpool(scan.Text))));}
  else if(key=="files"){await ShowPrintFiles();}
  else if(key=="account"){content.Controls.Add(TextLabel("Konto & Einstellungen",25));content.Controls.Add(TextLabel(Get(user,"name"),18));content.Controls.Add(Line(Btn("Abmelden",async()=>{try{await api.Logout();}finally{ShowLogin();}}),Btn("Updates",()=>{Open("https://github.com/Layerworkers/Layermesh/releases");return Task.CompletedTask;})));if(user?["admin"]?.GetValue<bool>()==true)content.Controls.Add(Btn("Administration",()=>{Open("https://layermesh-cloud.mio-raphael.workers.dev/admin");return Task.CompletedTask;}));}
  else{content.Controls.Add(TextLabel(key=="shared"?"Gemeinsame Farm":kinds.First(x=>x.Key==key).Label,25));if(key!="shared"){kind=key;kindBox.SelectedIndex=Array.FindIndex(kinds,x=>x.Key==key);}content.Controls.Add(Line(TextLabel("Farm"),farmBox,TextLabel("Bereich"),kindBox));content.Controls.Add(Line(Btn("Aktualisieren",LoadRecords),Btn("Neu",()=>Edit(null)),Btn("Bearbeiten",()=>Edit(Selected())),Btn("Löschen",Delete),Btn("Neue Farm",async()=>{var n=Ask("Farm erstellen","Name");if(n==null)return;await api.Call("farms",HttpMethod.Post,new(){["name"]=n});await LoadFarms();}),Btn("Einladen",async()=>{if(Farm==null||Get(Farm,"role")!="owner")throw new Exception("Nur Eigentümer können einladen.");var j=await api.Call("farms/"+Id(Farm)+"/invites",HttpMethod.Post,new(){["role"]="member"});MessageBox.Show(this,Get(j,"invite"),"Einladung (7 Tage)");})));content.Controls.Add(grid);if(kind=="spools")content.Controls.Add(Btn("Wiegen",()=>Weigh(Selected())));await LoadRecords();}
 }finally{content.ResumeLayout();ResizeContent();}}

 async Task Run(Func<Task> action){if(busy)return;busy=true;try{status.Text="Verbindung …";await action();status.Text="Bereit";}catch(Exception e){status.Text=e.Message;}finally{busy=false;}}
 void Open(string url)=>Process.Start(new ProcessStartInfo(url){UseShellExecute=true});
 void ShowLogin(bool reg=false){
  liveTimer.Stop();sidebar.Visible=false;inventory=null;liveSeen="";liveResult.Text="";user=null;farms.Clear();records.Clear();grid.Rows.Clear();Reset();root.Controls.Add(TextLabel(reg?"Konto erstellen":"Anmelden",19));
  var username=Field();var password=Field(true);var name=Field();var invite=Field(true);var repeat=Field(true);
  if(reg){root.Controls.Add(TextLabel("Anzeigename"));root.Controls.Add(name);}
  root.Controls.Add(TextLabel("Benutzername"));root.Controls.Add(username);root.Controls.Add(TextLabel("Passwort"));root.Controls.Add(password);
  if(reg){root.Controls.Add(TextLabel("Passwort wiederholen"));root.Controls.Add(repeat);root.Controls.Add(TextLabel("Einladungscode (optional)"));root.Controls.Add(invite);}
  root.Controls.Add(Btn(reg?"Registrieren":"Anmelden",async()=>{if(reg&&(password.Text!=repeat.Text||string.IsNullOrWhiteSpace(name.Text)))throw new Exception("Name und Passwortbestätigung prüfen.");
   string pwd=password.Text;password.Clear();repeat.Clear();user=await api.Login(username.Text.Trim(),pwd,reg?name.Text.Trim():null,invite.Text.Trim());await Dashboard();
  }));
  root.Controls.Add(Btn(reg?"Anmelden":"Registrieren",()=>{ShowLogin(!reg);return Task.CompletedTask;}));
  root.Controls.Add(Btn("Updates",()=>{Open("https://github.com/Layerworkers/LayerMesh/releases");return Task.CompletedTask;}));
 }
 JsonObject? Farm=>farmBox.SelectedIndex>=0&&farmBox.SelectedIndex<farms.Count?farms[farmBox.SelectedIndex]:null;
 bool CanWrite=>Get(Farm,"role") is "owner" or "member";
 string Base=>Farm!=null?"farms/"+Id(Farm)+"/records/"+kind:throw new Exception("Farm auswählen.");
 async Task ShowPrintFiles(){
  content.Controls.Add(TextLabel("Druckdateien",25));content.Controls.Add(TextLabel("Wähle eine Anycubic-Druckdatei am PC. Die verbundene Android-App prüft den Auftrag und bestätigt den Druckstart."));
  await RefreshInventory();var pr=InventoryRows("printers").Where(p=>Get(p,"cloudId")!="").ToList();
  var picker=new ComboBox{DropDownStyle=ComboBoxStyle.DropDownList,Width=320};foreach(var p in pr)picker.Items.Add(Get(p,"name"));if(pr.Count>0)picker.SelectedIndex=0;
  content.Controls.Add(Line(TextLabel("Zieldrucker"),picker));
  var j=await api.Call("my/print-relay");var files=Rows(j["files"]).ToList();
  var list=new ListBox{Width=Math.Max(650,root.ClientSize.Width-64),Height=340,BackColor=panel,ForeColor=Color.White,BorderStyle=BorderStyle.FixedSingle,Font=new Font("Segoe UI",12)};foreach(var f in files)list.Items.Add(Get(f,"name"));content.Controls.Add(list);
  content.Controls.Add(TextLabel(files.Count+" Cloud-Dateien · Handy-App muss verbunden und geöffnet sein."));
  content.Controls.Add(Line(Btn("Dateiliste am Handy abrufen",async()=>{await api.Call("my/print-relay",HttpMethod.Post,new(){["action"]="request",["kind"]="refresh"});MessageBox.Show(this,"Anfrage gesendet. Öffne Layer Mesh auf dem verbundenen Handy und aktualisiere danach die Liste am PC.","Druckdateien");}),Btn("Liste aktualisieren",()=>Navigate("files")),Btn("Druck vorbereiten",async()=>{if(picker.SelectedIndex<0||list.SelectedIndex<0)throw new Exception("Drucker und Datei auswählen.");var p=pr[picker.SelectedIndex];var f=files[list.SelectedIndex];if(MessageBox.Show(this,"Datei "+Get(f,"name")+" für "+Get(p,"name")+" zur Prüfung an das Handy senden?","Druck vorbereiten",MessageBoxButtons.YesNo)!=DialogResult.Yes)return;await api.Call("my/print-relay",HttpMethod.Post,new(){["action"]="request",["kind"]="prepare",["printer"]=Get(p,"cloudId"),["file"]=Get(f,"id")});MessageBox.Show(this,"Anfrage gesendet. Am Handy Material, Druckprofil und freies Druckbett prüfen und den Druck dort bestätigen.","Druck vorbereiten");})));
 }
 async Task Dashboard(){
  Reset();SetupSidebar();root.Controls.Add(TextLabel("Konto: "+Get(user,"name"),16));liveResult.Text="Noch kein Scan";liveStatus.Text="Live-Scan: wartet auf Verbindung";liveResult.ForeColor=Color.White;liveStatus.ForeColor=muted;root.Controls.Add(liveResult);root.Controls.Add(liveStatus);root.Controls.Add(content);
  initializing=true;kindBox.Items.Clear();foreach(var k in kinds)kindBox.Items.Add(k.Label);kindBox.SelectedIndex=0;kind="spools";
  farmBox.SelectionChangeCommitted-=FarmChanged;kindBox.SelectionChangeCommitted-=KindChanged;farmBox.SelectionChangeCommitted+=FarmChanged;kindBox.SelectionChangeCommitted+=KindChanged;
  StyleGrid(grid);initializing=false;await LoadFarms();await Navigate("dashboard");liveTimer.Start();
 }
 async void FarmChanged(object? s,EventArgs e){if(!initializing&&!busy)await Run(LoadRecords);}
 async void KindChanged(object? s,EventArgs e){if(!initializing&&!busy&&kindBox.SelectedIndex>=0){kind=kinds[kindBox.SelectedIndex].Key;await Run(LoadRecords);}}
 async Task LoadFarms(){var j=await api.Call("farms");initializing=true;farms.Clear();farms.AddRange(Rows(j["farms"]));farmBox.Items.Clear();foreach(var f in farms)farmBox.Items.Add(Get(f,"name")+" · "+Get(f,"role"));if(farms.Count>0)farmBox.SelectedIndex=0;initializing=false;await LoadRecords();}
 async Task LoadRecords(){
  records.Clear();grid.Rows.Clear();grid.Columns.Clear();
  foreach(var k in fields[kind])grid.Columns.Add(k,labels.GetValueOrDefault(k,k));
  if(Farm==null)return;
  string path=Base,after="";do{var j=await api.Call(path+(after==""?"":"?after="+Uri.EscapeDataString(after)));records.AddRange(Rows(j["records"]).Where(r=>r["deleted"]?.GetValue<bool>()!=true));after=Get(j,"next");if(records.Count>10000)throw new Exception("Zu viele Datensätze.");}while(after!="");
  foreach(var r in records){var d=r["data"] as JsonObject;grid.Rows.Add(fields[kind].Select(k=>(object)Get(d,k)).ToArray());}
 }
 static string NormalTag(string v)=>v.Trim().Replace(":","").Replace("-","").Replace(" ","").ToUpperInvariant();
 void ShowScan(string code,JsonObject? data,string source){
  liveResult.Text=source+": "+(data==null?"Code "+code+" · keine passende Rolle":string.Join(" · ",new[]{Get(data,"brand"),Get(data,"name"),Get(data,"material"),Get(data,"remain")!=""?Get(data,"remain")+" g":""}.Where(x=>x!="")));
  root.ScrollControlIntoView(liveResult);
 }
 async Task<JsonObject?> MatchScan(string code,string serial=""){
  if(Farm==null)return null;
  if(kind!="spools"){kind="spools";kindBox.SelectedIndex=0;}await LoadRecords();
  var matches=records.Select((r,i)=>(r,i)).Where(x=>{var d=x.r["data"] as JsonObject;return (Get(d,"tag")!=""&&NormalTag(Get(d,"tag"))==NormalTag(serial==""?code:serial))||(serial==""&&(Get(d,"localCode").Equals(code.Trim(),StringComparison.OrdinalIgnoreCase)||Get(x.r,"id").Equals(code.Trim(),StringComparison.OrdinalIgnoreCase)));}).ToList();
  if(matches.Count!=1)return null;
  grid.ClearSelection();grid.Rows[matches[0].i].Selected=true;grid.CurrentCell=grid.Rows[matches[0].i].Cells[0];
  return matches[0].r["data"] as JsonObject;
 }
 async Task FindSpool(string code){
  if(string.IsNullOrWhiteSpace(code))return;code=code.Trim();
  var data=InventoryRows("spools").FirstOrDefault(d=>Get(d,"id").Equals(code,StringComparison.OrdinalIgnoreCase)||(Get(d,"tag")!=""&&NormalTag(Get(d,"tag"))==NormalTag(code)));if(data==null)data=await MatchScan(code);ShowScan(code,data,"Lokaler Scan");
  try{
   var j=await api.Call("my/live-scan",HttpMethod.Post,new(){["code"]=code,["device"]=liveDevice,["spool"]=data?.DeepClone()});
   liveSeen=Get(j["scan"] as JsonObject,"id");liveStatus.Text="Live-Scan: gesendet";
  }catch{liveStatus.Text="Live-Scan: offline / Cloud nicht erreichbar";}
 }
 async Task PollScan(){
  if(busy||user==null||IsDisposed)return;busy=true;
  try{
   if((screen is "dashboard" or "printers" or "spools")&&DateTime.UtcNow-lastInventoryCheck>TimeSpan.FromSeconds(20)){lastInventoryCheck=DateTime.UtcNow;var before=inventory?.ToJsonString();await RefreshInventory();if(before!=inventory?.ToJsonString())await Navigate(screen);}var j=await api.Call("my/live-scan");if(IsDisposed)return;liveStatus.Text="Live-Scan: verbunden";
   var v=j["scan"] as JsonObject;if(v==null||Get(v,"id")==liveSeen)return;
   if(Get(v,"device")==liveDevice){liveSeen=Get(v,"id");return;}
   var code=Get(v,"code");var data=v["spool"] as JsonObject;
   if(data==null){var uid=Get(v,"serial");data=InventoryRows("spools").FirstOrDefault(d=>(uid==""&&Get(d,"id").Equals(code,StringComparison.OrdinalIgnoreCase))||(Get(d,"tag")!=""&&NormalTag(Get(d,"tag"))==NormalTag(uid==""?code:uid)));}if(data==null&&Farm!=null&&screen=="shared")data=await MatchScan(code,Get(v,"serial"));
   if(IsDisposed)return;liveSeen=Get(v,"id");ShowScan(code,data,"Live-Scan vom Handy");
  }catch{if(!IsDisposed)liveStatus.Text="Live-Scan: offline / Cloud nicht erreichbar";}finally{busy=false;}
 }
 async Task Weigh(JsonObject row){
  if(kind!="spools"||!CanWrite)throw new Exception("Beschreibbare Filamentrolle auswählen.");
  var data=(JsonObject)row["data"]!.DeepClone();var net=Ask("Wiegen","Nettogewicht des Filaments in Gramm (ohne Leerrolle)");if(net==null)return;
  if(!double.TryParse(net.Replace(',','.'),NumberStyles.Float,CultureInfo.InvariantCulture,out double n)||!double.IsFinite(n)||n<0||n>data["total"]!.GetValue<double>())throw new Exception("Nettogewicht prüfen.");
  data["remain"]=n;data["lastWeighed"]=DateTime.UtcNow.ToString("O");await api.Call(Base+"/"+Id(row),HttpMethod.Put,new(){["revision"]=row["revision"]!.GetValue<int>(),["data"]=data});await LoadRecords();
 }
 JsonObject Selected(){if(grid.SelectedRows.Count==0)throw new Exception("Datensatz auswählen.");return records[grid.SelectedRows[0].Index];}
 string? Ask(string title,string caption){using var d=new Form{Text=title,Size=new Size(440,175),StartPosition=FormStartPosition.CenterParent};var f=new TextBox{Dock=DockStyle.Top};var b=new Button{Text="OK",Dock=DockStyle.Bottom,DialogResult=DialogResult.OK};d.Controls.Add(f);d.Controls.Add(new Label{Text=caption,Dock=DockStyle.Top});d.Controls.Add(b);d.AcceptButton=b;return d.ShowDialog(this)==DialogResult.OK?f.Text.Trim():null;}
 async Task Edit(JsonObject? row){
  if(!CanWrite)throw new Exception("Keine Schreibberechtigung.");
  using var d=new Form{Text=row==null?"Neuer Datensatz":"Datensatz bearbeiten",Size=new Size(570,660),StartPosition=FormStartPosition.CenterParent};
  var body=new FlowLayoutPanel{Dock=DockStyle.Fill,FlowDirection=FlowDirection.TopDown,WrapContents=false,AutoScroll=true,Padding=new Padding(15)};
  var edits=new Dictionary<string,TextBox>();var old=row?["data"] as JsonObject;foreach(var k in fields[kind]){body.Controls.Add(new Label{Text=labels.GetValueOrDefault(k,k),AutoSize=true});var f=new TextBox{Width=480,MaxLength=2000,Text=Get(old,k)};if(row==null&&kind=="spools"&&(k=="total"||k=="remain"))f.Text="1000";body.Controls.Add(f);edits[k]=f;}
  var save=new Button{Text="Speichern",Dock=DockStyle.Bottom,Height=42,DialogResult=DialogResult.OK};d.Controls.Add(body);d.Controls.Add(save);d.AcceptButton=save;
  if(d.ShowDialog(this)!=DialogResult.OK)return;
  var data=old!=null?(JsonObject)old.DeepClone():new JsonObject();
  foreach(var (k,f) in edits){if(f.Text.Trim().Length==0){data.Remove(k);continue;}if(numeric.Contains(k)){if(!double.TryParse(f.Text.Replace(',','.'),NumberStyles.Float,CultureInfo.InvariantCulture,out var n)||!double.IsFinite(n)||n<0)throw new Exception("Zahlen prüfen.");data[k]=n;}else data[k]=f.Text.Trim();}
  await api.Call(Base+"/"+(row==null?Guid.NewGuid().ToString():Id(row)),HttpMethod.Put,new(){["revision"]=row?["revision"]?.GetValue<int>()??0,["data"]=data});await LoadRecords();
 }
 async Task Delete(){if(!CanWrite)throw new Exception("Keine Schreibberechtigung.");var r=Selected();if(MessageBox.Show(this,"Gemeinsamen Datensatz für alle Farmmitglieder löschen?","Löschen",MessageBoxButtons.YesNo)!=DialogResult.Yes)return;await api.Call(Base+"/"+Id(r),HttpMethod.Delete,new(){["revision"]=r["revision"]!.GetValue<int>()});await LoadRecords();}
}
