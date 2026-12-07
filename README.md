# Layer Mesh

**Deine 3D-Druckfarm. Ein Netzwerk.**

Layer Mesh ist eine zentrale Android-App zur Verwaltung von 3D-Druckern, Filamentrollen, Druckkosten und gemeinsamen Druckfarmen. Verbinde deine Geräte, behalte den Materialbestand im Blick und organisiere deine Projekte gemeinsam mit Freunden über Layer Mesh Cloud.

## Funktionen

- Druckerübersicht mit Status und Temperaturen
- Anycubic-Kontoverbindung, ACE-Daten und Kamera (modellabhängig)
- Moonraker und OctoPrint: Statusabfrage im Netzwerk
- Filamentlager, NFC-Zuordnung und QR-Etiketten
- Kostenrechner, Druckhistorie, Sicherung und Wiederherstellung

## Einrichtung

Eine APK aus dem gewünschten Build installieren. In der App unter Hilfe & Tutorial stehen die ersten Schritte. Drucker über das entsprechende Verbindungsprofil hinzufügen. Nicht unterstützte Modelle lassen sich manuell verwalten. Anycubic verwendet eine inoffizielle Schnittstelle; LAN-Anbindungen hängen von Firmware und Serverkonfiguration ab. HTTPS bevorzugen. Lokale HTTP-Verbindungen übertragen API-Schlüssel unverschlüsselt; nur vertrauenswürdige private Netze nutzen.

## Entwicklung

Android SDK 35, JDK 17, Gradle 8.9. `gradle :app:testDebugUnitTest :app:assembleDebug` und `node tests/printer-ui.cjs`. Die Oberfläche liegt in `app/src/main/assets/index.html`; neue Druckeradapter werden in `PrinterAdapters.java` ergänzt. Sitzungstoken und API-Schlüssel werden mit Android Keystore verschlüsselt, nicht in JSON-Sicherungen exportiert.

## Updates und Veröffentlichung

Die Paket-ID und das Signaturzertifikat müssen bei Updates identisch bleiben. Vor einem Wechsel der Signatur eine JSON-Sicherung exportieren. Private Test-Builds verwenden eine zwischengespeicherte Testsignatur. Der Workflow verweigert eine APK, wenn dieser Schlüssel fehlt oder sein Zertifikat abweicht. Für dauerhaft verfügbare Updates ist eine gesicherte Release-Signatur erforderlich. **Vor Veröffentlichung** eine eigene dauerhaft gesicherte Release-Signatur konfigurieren (siehe `docs/RELEASE.md`), private Test-Caches löschen und die Lizenz sowie Drittanbieter-Hinweise prüfen. Die Testsignatur darf nicht als öffentliche Release-Signatur verwendet werden. Keine Anmeldedaten oder Signaturschlüssel committen.

## Schnittstellen

- [Anycubic-Protokoll](https://github.com/Nino6689/anycubic-cloud-client/blob/main/docs/PROTOCOL.md)
- [Moonraker API](https://moonraker.readthedocs.io/en/latest/external_api/printer/)
- [OctoPrint API](https://docs.octoprint.org/en/master/api/printer.html)

## Druckdateien (0.9)

Geslicete Anycubic-Cloud-Dateien seitenweise abrufen, Dateidetails anzeigen, Drucker und ACE-Plätze auswählen. Zwei ausdrückliche Bestätigungen, aktuelle Online-/Bereitprüfung, Slicer-Modellprüfung und Materialabgleich; bei fehlenden Farbdaten oder inkompatiblen Modellen wird nicht gestartet. Cloud-Quittung ist keine bestätigte Ausführung. Keine automatischen Startwiederholungen, kein Löschen von Cloud-Dateien. Lokale Dateien/Uploads, Pause/Fortsetzen und weitere Hersteller-Startadapter sind noch nicht implementiert. Android-Benachrichtigungen für fertige/fehlgeschlagene/abgebrochene Anycubic-Aufträge in Einstellungen aktivieren. Vordergrundabfrage ca. 60 Sekunden, WorkManager im Hintergrund mindestens 15 Minuten, möglicherweise später. Kein Echtzeit-Push, keine Garantie bei Force-Stop oder abgelaufener Sitzung. Die erste Abfrage dient als Ausgangsbestand. Echte Hardware-/Konto-Tests stehen aus. Quellen: [Community-Protokoll](https://github.com/Nino6689/anycubic-cloud-client/blob/main/docs/PROTOCOL.md), [Android WorkManager](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest).

## Layer Mesh Cloud

Gemeinsame Farmen, Einladungen, Filament- und Druckerbestände, Projekte, Wartung, Druckhistorie, Kosten, Support und Online-Tutorials. Gemeinsame Datensätze werden direkt in D1 gespeichert und während der Ansicht regelmäßig aktualisiert. Der lokale Bestand bleibt separat; Kopieren in eine gemeinsame Farm ist freiwillig. Hersteller-Zugangsdaten werden nicht synchronisiert. Die Administratorrechte werden serverseitig geprüft.

## Download und Entwicklungsstand

Die Android-Testdatei `Layer-Mesh-v1.0.5.apk` steht nach erfolgreichem Build unter [Actions](https://github.com/Layerworkers/LayerMesh/actions) zur Verfügung. Vor öffentlicher Verteilung müssen die Release-Signatur, Live-Integrationstests, Datenschutz, Lizenz und Sicherheitsprüfung abgeschlossen werden. Noch keine iOS-Version, keine gemeinsame Herstellerkontensteuerung und kein automatisches APK-Update.

Das Cloudflare-Backend befindet sich unter `cloudflare/`. Siehe [Einrichtung und API](cloudflare/README.md).

Ab 1.0.3: Einstieg mit Anmeldung/Registrierung, optionalem lokalen Modus und geführter Einführung. Bestehende Zugangsschlüssel bleiben gültig.

Ab 1.0.4 ist die Anmeldung verpflichtend. Google OAuth erfordert einmalige Anbieterkonfiguration (siehe Cloud-Dokumentation). Updates prüfen öffentliche GitHub-Releases und öffnen die passende APK zum Download; Installation erfolgt mit Android-Bestätigung. Vor öffentlicher Verteilung sind Release-Signatur und Live-Tests erforderlich.

## 1.0.5
Einrichtungsassistent mit Drucker- und Filamentanlage, Kostenkonfiguration; Google-Anmeldung entfernt. Bambu Lab LAN (MQTT/TLS, IP, Seriennummer, LAN-Code, Zertifikat-Pinning) und Snapmaker U1 LAN (Moonraker) als Statusprofile. Hardwaretests stehen aus. Der Updater verwendet weiterhin öffentliche GitHub-Releases.
