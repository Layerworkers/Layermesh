# Layer Mesh

**Deine 3D-Druckfarm. Ein Netzwerk.**

Layer Mesh bündelt Druckerverwaltung, Filamentlager, Druckkosten und gemeinsame Projekte in einer zentralen Anwendung. Verwalte deine eigene Druckfarm oder arbeite gemeinsam mit Freunden über Layer Mesh Cloud.

## Funktionen

- Druckerübersicht mit Status, Temperaturen und Fortschritt (schnittstellenabhängig)
- Anycubic Cloud: Druckerimport, ACE-Filamentinformationen, Kamera und kompatible Cloud-Druckaufträge
- Lokale Druckerüberwachung per Bambu LAN, Moonraker und OctoPrint
- Filamentlager mit Hersteller-, Material- und Farbvoreinstellungen, Wiegefunktion, Restbestand, Preisen und Lagerorten
- NFC-Zuordnung und QR-Etiketten unter Android
- Druckhistorie, Kostenrechner, Projekte, Wartung und Statistiken
- Gemeinsame Farmen mit Benutzerkonten, Einladungen und Zugriffsrechten
- Gemeinsame Datensätze auf mehreren Geräten, Support und Updates über GitHub

## Drucker und Schnittstellen

| Hersteller / System | Verbindung | Funktionsumfang |
| --- | --- | --- |
| Anycubic Kobra 4, Kobra S1, Kobra 3 und weitere kompatible Cloud-Modelle | Anycubic Cloud (inoffizielle Schnittstelle) | Status, Temperatur, ACE, Kamera und Cloud-Druckstart je nach Modell |
| Bambu Lab, kompatible LAN-fähige Modelle | MQTT/TLS, IP, Seriennummer und LAN-Code | Status, Temperatur, Fortschritt |
| Snapmaker U1 | Moonraker/LAN | Status und Temperatur, firmwareabhängig |
| Klipper / Moonraker | LAN/API | Status, Temperatur, Fortschritt |
| OctoPrint | LAN/API | Status und Temperatur |
| Creality, Prusa, Elegoo, Qidi, Voron und andere | Manuell oder kompatibler LAN-Adapter | Verwaltung; Live-Daten bei unterstützter Schnittstelle |

Die tatsächliche Verfügbarkeit einzelner Funktionen hängt von Druckermodell, Firmware und Netzwerkeinstellungen ab. Bambu LAN und Snapmaker U1 sind noch nicht an echten Geräten vollständig geprüft.

## Plattformen

- **Android:** Druckerverbindungen, lokale Verwaltung und gemeinsame Cloud-Farmen.
- **Windows:** gemeinsame Farmen und Datensätze mit demselben Konto; lokale Druckersteuerung, Kamera, NFC und Hersteller-Cloud-Anbindung sind noch nicht enthalten.

## Download

Verfügbare Veröffentlichungen: [GitHub Releases](https://github.com/Layerworkers/LayerMesh/releases).

---

**Layer Mesh by Layerworkers**
