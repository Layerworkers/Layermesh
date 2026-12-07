# Veröffentlichung

Das Repository bleibt bis zur Freigabe privat. Keine Zugangsdaten oder Schlüssel in Git speichern.

1. Auf einem eigenen Rechner mit JDK einen Release-Keystore erzeugen und offline sichern: `keytool -genkeypair -keystore farmmanager-release.p12 -storetype PKCS12 -alias farmmanager -keyalg RSA -keysize 3072 -validity 10000`.
2. Den Base64-Inhalt des Keystores als GitHub Actions Secret `FARMMANAGER_KEYSTORE_B64` hinterlegen. Die Passwörter als Secrets `FARMMANAGER_STORE_PASSWORD` und `FARMMANAGER_KEY_PASSWORD`, den Alias als Variable `FARMMANAGER_KEY_ALIAS` setzen. Variable `FARMMANAGER_RELEASE_SIGNING=true` setzen.
3. Einen Build erzeugen und die Signatur prüfen. Die Testsignatur kann nicht durch die Release-Signatur ersetzt werden, ohne einmalig neu zu installieren und eine zuvor exportierte Sicherung einzulesen. Seit 0.8 prüft der private Test-Workflow das Zertifikat und bricht bei fehlendem Cache ab, statt eine inkompatible APK zu veröffentlichen.
4. Alle privaten Testsignatur-Caches löschen. Für öffentliche Builds ausschließlich den Release-Schlüssel nutzen; nie einen Signaturschlüssel als Build-Artefakt hochladen.
5. Lizenzentscheidung treffen und Drittanbieter-Lizenzen prüfen. Erst dann das Repository öffentlich machen. Für eine öffentliche Veröffentlichung sollte ein nicht debuggbarer Release-Build verwendet werden. Der aktuelle Workflow ist ein privater Test-Build.
6. Eine getestete APK als GitHub Release veröffentlichen. Künftige Releases behalten dieselbe Paket-ID und dasselbe Zertifikat.
