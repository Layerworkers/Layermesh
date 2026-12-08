export const schema = [
  "CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, name TEXT NOT NULL, key_hash TEXT NOT NULL UNIQUE, admin INTEGER NOT NULL DEFAULT 0, created_at INTEGER NOT NULL)",
  "CREATE TABLE IF NOT EXISTS credentials (username TEXT PRIMARY KEY, user_id TEXT NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE, salt TEXT NOT NULL, verifier_hash TEXT NOT NULL)",
  "CREATE TABLE IF NOT EXISTS setup (id INTEGER PRIMARY KEY CHECK(id=1), user_id TEXT NOT NULL REFERENCES users(id))",
  "CREATE TABLE IF NOT EXISTS sessions (hash TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, expires_at INTEGER NOT NULL)",
  "CREATE INDEX IF NOT EXISTS sessions_user ON sessions(user_id)",
  "CREATE TABLE IF NOT EXISTS live_scans (user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, payload TEXT NOT NULL, created_at INTEGER NOT NULL)",
  "CREATE TABLE IF NOT EXISTS account_inventory (user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, data TEXT NOT NULL, revision INTEGER NOT NULL, updated_at INTEGER NOT NULL)",
  "CREATE TABLE IF NOT EXISTS print_relay (user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, files TEXT, files_at INTEGER, request TEXT, request_id TEXT, request_at INTEGER)",
  "CREATE TABLE IF NOT EXISTS vendor_vault (user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, envelope TEXT, revision INTEGER NOT NULL)",
  "CREATE TABLE IF NOT EXISTS farms (id TEXT PRIMARY KEY, name TEXT NOT NULL, created_at INTEGER NOT NULL)",
  "CREATE TABLE IF NOT EXISTS members (farm_id TEXT NOT NULL REFERENCES farms(id) ON DELETE CASCADE, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, role TEXT NOT NULL CHECK(role IN ('owner','member','viewer')), PRIMARY KEY(farm_id,user_id))",
  "CREATE INDEX IF NOT EXISTS members_user ON members(user_id)",
  "CREATE TABLE IF NOT EXISTS invites (hash TEXT PRIMARY KEY, farm_id TEXT NOT NULL REFERENCES farms(id) ON DELETE CASCADE, role TEXT NOT NULL CHECK(role IN ('member','viewer')), expires_at INTEGER NOT NULL, used_by TEXT REFERENCES users(id))",
  "CREATE TABLE IF NOT EXISTS records (farm_id TEXT NOT NULL REFERENCES farms(id) ON DELETE CASCADE, kind TEXT NOT NULL, id TEXT NOT NULL, data TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 1, deleted INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, updated_by TEXT NOT NULL, PRIMARY KEY(farm_id,kind,id))",
  "CREATE TABLE IF NOT EXISTS tickets (id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id), title TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'open', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)",
  "CREATE INDEX IF NOT EXISTS tickets_user ON tickets(user_id,updated_at)",
  "CREATE TABLE IF NOT EXISTS messages (id TEXT PRIMARY KEY, ticket_id TEXT NOT NULL REFERENCES tickets(id) ON DELETE CASCADE, author TEXT NOT NULL REFERENCES users(id), body TEXT NOT NULL, created_at INTEGER NOT NULL)",
  "CREATE INDEX IF NOT EXISTS messages_ticket ON messages(ticket_id,created_at)",
  "CREATE TABLE IF NOT EXISTS tutorials (id TEXT PRIMARY KEY, title TEXT NOT NULL, steps TEXT NOT NULL, published INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL)"
];
export const seedTutorials = [
 {id:"connect",title:"Drucker verbinden",steps:[{title:"Drucker öffnen",text:"Öffne Drucker und füge einen Drucker hinzu.",route:"printers"},{title:"Verbindung wählen",text:"Wähle Anycubic, eine unterstützte LAN-Schnittstelle oder manuelle Verwaltung.",route:"cloud"}]},
 {id:"filament",title:"Filament und NFC",steps:[{title:"Rolle anlegen",text:"Speichere Material, Farbe und Gewicht.",route:"spools"},{title:"NFC zuordnen",text:"Halte deinen eigenen NFC-Tag ans Handy und ordne ihn der Rolle zu.",route:"scanner"}]},
 {id:"print",title:"Cloud-Druck starten",steps:[{title:"Datei wählen",text:"Wähle eine bereits geslicete Cloud-Datei.",route:"files"},{title:"Prüfen und bestätigen",text:"Prüfe Drucker, Profil, Material und freies Druckbett. Bestätige erst danach den Druckstart.",route:"files"}]}
];