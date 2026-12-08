# Cloud-Backend (Beta)

Das Backend läuft als Cloudflare Worker mit D1. Es ist unabhängig von der Android-App. Die App 0.9 ist noch nicht verbunden.

## Bereitstellung

Im Cloudflare-Dashboard Workers & Pages → GitHub-Repository Layerworkers/FarmManager wählen. Einstellungen:
- Worker name: `farmmanager-api`
- Production branch: `main`
- Root directory: `cloudflare`
- Build command: leer (oder `npm test`)
- Deploy command: `npx wrangler deploy`
- Node: 22.12+ (z. B. Variable NODE_VERSION=22.16.0)

Wrangler provisioniert die D1-Bindung DB beim ersten Deployment automatisch, sofern Cloudflare die erforderlichen Rechte hat. Nicht manuell eine zweite Datenbank erzeugen. Falls die automatische Einrichtung nicht funktioniert, D1 in der Dashboard-Bindung zuordnen; die Datenbank-ID in wrangler.json ergänzen.

Nach erfolgreichem Deploy unter Worker → Settings → Variables and Secrets einen **Secret** namens `SETUP_SECRET` mit einem zufälligen, mindestens 32 Zeichen langen Wert erstellen. Nicht in Git speichern oder im Chat weitergeben. Öffne die Worker-URL im Browser. Dort einmalig Administrator und Farm anlegen. Zugangsschlüssel sicher speichern (er ist das Passwort). Secret nach erfolgreicher Einrichtung löschen. Die einmalige Initialisierung erstellt die Tabellen und erste Tutorials. Die Einrichtung ist durch einen eindeutigen Datenbankeintrag gegen Wiederholung gesperrt.

## API

JSON unter /v1; Bearer-Session für private Routen. Zugangsschlüssel und Einladungen sind zufällige 256-Bit-Werte; nur SHA-256-Hashes werden gespeichert. Sessions laufen nach 30 Tagen ab, Einladungen nach 7 Tagen; Konten und Nutzdaten haben keine automatische Ablaufzeit.

- GET /v1/health, POST /v1/setup, POST /v1/login, POST /v1/join, GET /v1/me, POST /v1/logout
- GET/POST /v1/farms; GET /v1/farms/:farm/members; DELETE /v1/farms/:farm/members/:user; POST /v1/farms/:farm/invites
- GET /v1/farms/:farm/records/:kind?after=ID; GET/PUT/DELETE /v1/farms/:farm/records/:kind/:id
- GET/POST /v1/tickets; GET/PATCH /v1/tickets/:id; POST /v1/tickets/:id/messages
- GET /v1/tutorials; PUT /v1/tutorials/:id (Admin)

Farmdaten: spools, printers, jobs, projects, maintenance, settings, connections. PUT erwartet {revision:0,data:{...}} zum Anlegen, sonst die aktuelle Revision. DELETE erwartet {revision:n}. Konflikte geben HTTP 409. Tombstones bleiben bis zu einem späteren dokumentierten Bereinigungsprozess erhalten. Stabile IDs (UUIDs) müssen bei der Android-Anbindung ergänzt werden. Herstellerkonten werden bisher nur als Metadaten abgebildet; Hersteller-Token, Passwörter und LAN-Adressen werden nicht synchronisiert. Die tatsächliche gemeinsame Druckersteuerung ist noch nicht implementiert.

Support ohne Anhänge; Antworten und veröffentlichte Tutorials sind über API änderbar. Keine öffentlichen Registrierungen ohne Einladung. Keine E-Mail-Passwortwiederherstellung; Zugangsschlüsselverlust ist ein Blocker. Vor öffentlichem Betrieb: Rate Limits/WAF, sichere Recovery/Schlüsselrotation, Datenlöschung/Export, Backups, Datenschutz, Security-Review, tatsächliche D1-Integrationstests und Android-Synchronisierung mit Konfliktbehandlung. Keine Zugangsdaten in Supportnachrichten. Das Setup ist nur eine Testoberfläche, kein fertiges öffentliches Adminportal.

## Tests

`cd cloudflare && npm test` (Node 22+). Tests laufen gegen SQLite mit einem D1-Adapter; kein Ersatz für einen echten Cloudflare-End-to-End-Test.

## Sicherheitsupdate nach Einrichtung

Die öffentliche Setup-Seite enthält kein Admin-Erstellungsformular mehr. `/v1/setup` wird nach dem ersten Setup auch mit dem richtigen Secret abgewiesen. `SETUP_SECRET` in Cloudflare nach Einrichtung löschen. Nur die in `setup.user_id` festgeschriebene Identität erhält Admin-Berechtigung; Farm-Eigentümer oder ein manipuliertes `users.admin`-Feld können diese nicht erteilen. `/admin` ist eine separate Browser-Anmeldung, alle Admin-Daten werden erst über authentifizierte API-Routen geladen. `/v1/my/tickets` beschränkt auch beim Administrator die normale App auf eigene Anfragen. `/v1/rotate-key` verlangt aktuellen Schlüssel und Session und widerruft bestehende Sitzungen. Kein öffentliches Account-Recovery, Rate Limits und externer Sicherheitstest stehen noch aus. Bestehende D1-Datenbank farmmanager-data und Worker-Bindung beibehalten.

## LayerMesh 1.0.1

Gemeinsame Farmdatensätze werden in einem getrennten Android-Bereich direkt gespeichert und während der Anzeige alle zwei Minuten aktualisiert. Der lokale Bestand wird nicht überschrieben; Kopieren ist bewusst explizit und erzeugt neue IDs. Keine Hersteller-Zugangsdaten oder LAN-Adressen werden kopiert. Admin-Benutzerliste, Support und Tutorial-Verwaltung sind in der App integriert. Rate-Limits sind Cloudflare-bindungsbasiert und standortabhängig, nicht global strikt. Die App nutzt weiterhin den bestehenden D1-Datensatz. Für öffentliche Verteilung fehlen insbesondere Live-Integrationstests, Recovery, Backups, Datenschutzprozesse und Release-Signierung.

## Anmeldung ab 1.0.3

Registrierung per eindeutigen Benutzernamen und Passwort (mindestens 12 Zeichen). Android leitet einen 256-Bit-Verifier mit PBKDF2-HMAC-SHA256/600.000 Iterationen und domainsepariertem, normalisiertem Benutzernamen als Salt ab. Der Server erhält den Verifier über TLS und speichert nur dessen individuell gesalzenen Hash. Der Verifier ist ein wiederverwendbares Anmeldegeheimnis und darf niemals protokolliert werden. Diese Architektur vermeidet teure KDF-Arbeit im Workers-Free-Plan; sie erfordert vor öffentlichem Betrieb ein Security-Review. Neue Konten sind niemals Admin. Bestehende Konten können nach Schlüsselanmeldung mit demselben Wiederherstellungsschlüssel Benutzernamen und Passwort einrichten. E-Mail-Verifizierung und E-Mail-Reset sind nicht implementiert. Der einmalig ausgegebene Wiederherstellungsschlüssel ermöglicht die Anmeldung und erneute Passwortvergabe. Die neue credentials-Tabelle wird ohne Löschen bestehender Tabellen bei Registrierung/Verknüpfung angelegt. Rate-Limits gelten auch für neue Auth-Routen.

## 1.0.4: Google-Anmeldung

Google Cloud Console → Google Auth Platform → OAuth-Client vom Typ Webanwendung anlegen. Exakte Weiterleitungs-URI: `https://layermesh-cloud.mio-raphael.workers.dev/v1/google/callback`. Google OAuth Client-ID als `GOOGLE_CLIENT_ID` und Client-Secret als Cloudflare-Secret `GOOGLE_CLIENT_SECRET` konfigurieren; keine Zugangsdaten committen. Google benötigt nur `openid profile`. Der Worker tauscht den Code serverseitig mit PKCE aus; die App erhält ausschließlich eine Layer-Mesh-Sitzung. Google-sub identifiziert ein separates normales Konto, niemals automatische Verknüpfung per E-Mail/Name oder Admin-Erhöhung. Vor öffentlichem Betrieb echten Google-Test, Datenschutz/Recovery und Release-Signatur abschließen. Administratoren/Altbenutzer müssen in 1.0.3 ihre bisherigen Schlüssel nutzen, um Benutzernamen und Passwort einzurichten; ab 1.0.4 ist die Schlüsseloberfläche entfernt. Neue Passwortkonten erhalten keinen Wiederherstellungsschlüssel, eine automatische Passwort-Wiederherstellung fehlt noch.

## 1.0.5
Google OAuth entfernt; Kontoanmeldung verpflichtend. Registrierung per Benutzername/Passwort. Einrichtungsassistent in Android. LAN-Verbindungen bleiben gerätelokal, Zugangsdaten nicht in D1. Bambu MQTT/TLS mit expliziter Erstbestätigung und SHA-256-Zertifikat-Pinning, nur Statusanfrage; Snapmaker U1 über Moonraker (7125 bzw. 80 je nach Firmware). Kein echter Hardwaretest vorhanden. Private Testsignatur, Passwort-Recovery und abschließendes Security-Review bleiben Release-Blocker.

## Konto wiederherstellen

`/recover` ermöglicht Benutzern mit bereits vorhandenen Zugangsschlüsseln die Passwort-Neuvergabe über die bestehende Authentifizierung. Der Schlüssel wird nicht neu erzeugt; Administratoridentität und Farmen bleiben erhalten. `/v1/health` meldet `api:2` und `passwordLogin:true`, um alte Deployments zu erkennen. Aktualisierte Worker müssen tatsächlich bereitgestellt werden. Windows verwendet denselben PBKDF2-Verifier und dieselben Farm-APIs; die Sitzung ist nur im Arbeitsspeicher. Keine Windows-Hardwareadapter in dieser Version.

## Web-App für iPhone, iPad und Browser

Nach Deployment des bestehenden Workers ist die Web-App unter `/app` erreichbar. Der bestehende Worker und seine D1-Bindung bleiben erhalten. In Safari: Teilen → Zum Home-Bildschirm. Web-Login verwendet dieselben Layer-Mesh-Benutzernamen und Passwörter (PBKDF2-Verifier); das Session-Token wird ausschließlich in einem Secure/HttpOnly/SameSite-Cookie gespeichert. Kein Hersteller-Token wird an den Browser übertragen. Web-API ist same-origin und auf eine explizite Routenliste beschränkt.

Für Zusammenarbeit: Farm-Eigentümer lädt ein, Freund registriert sich mit eigenem Konto und Einladungscode. Gemeinsame Datensätze erscheinen in der Farm; private Handy-Sicherungen sind nur unter „Mein persönlicher Handy-Bestand“ des jeweiligen Kontos lesbar. Keine automatische Übertragung privater Daten in eine Farm. Web unterstützt Anzeige von Druckern/Filamenten, Restgewicht-Änderungen an gemeinsamen Rollen, Einladungen, manuelle Scans und kontoeigene übermittelte Cloud-Dateilisten. Direkte Anycubic-Live-Daten, Drucksteuerung, Kamera, NFC und Kamera-QR-Scan sind nicht Bestandteil dieses ersten Web-Stands. Keine Offline-Datenhaltung.

Bereitstellung: bestehendes Cloudflare-Projekt mit GitHub main synchronisieren (Root `cloudflare`, Deploy `npx wrangler deploy`). Nicht die D1-Datenbank neu anlegen oder Setup erneut ausführen. Nach Deployment `/v1/health` (webApp:true) und `/app` prüfen. Browser-/iOS-Gerätetest erforderlich.
