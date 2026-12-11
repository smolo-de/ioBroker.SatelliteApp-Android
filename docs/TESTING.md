# Gerätetest: Checkliste

Diese Liste ist für den ersten Test auf einem echten Handy und einem echten Tablet. Bisher lief die App nur in
Unit-Tests und in Bildschirm-Renderings auf dem Rechner; auf einem Gerät lief noch nichts.

So gehst du vor:

- Arbeite die Abschnitte von oben nach unten ab, erst auf dem Handy, dann auf dem Tablet. Hake ab, was wie
  beschrieben funktioniert (`[x]`).
- Punkte mit **[wichtig]** konnten die Entwickler ohne Gerät gar nicht prüfen. Dort sind Fehler am
  wahrscheinlichsten; nimm sie besonders genau.
- Schreib für jeden Fehler gleich auf, was du gemacht hast und was passiert ist (siehe [Rückmeldung](#rückmeldung)
  am Ende).
- Logs: das Log beider Adapter in ioBroker (Instanz auf „debug“ stellen) und, wenn möglich, das App-Log per
  `adb logcat` (siehe Rückmeldung).

Vorbereitung: beide Adapter installiert, Gerät im WLAN mit DHCP-Reservierung, die APK bereit: die veröffentlichte
`ioBrokerSatellite-<version>.apk` von der
[Releases-Seite](https://github.com/smolo-de/ioBroker.SatelliteApp-Android/releases) oder eine selbst gebaute (siehe
[BUILD.md](BUILD.md)). Die Einrichtungsschritte stehen im [README](../README.de.md).

Notiere für jedes Gerät: Modell, Android-Version, App-Version (Systemseite).

| | Handy | Tablet |
|---|---|---|
| Modell | | |
| Android-Version | | |
| App-Version | | |

## 1. Installation und Berechtigungen

- [ ] **APK installieren.** Die veröffentlichte APK im Browser des Geräts herunterladen und öffnen (oder per
  Dateimanager oder `adb install -r`); eine selbst gebaute auch über `tools/serve-apk.py`. Ist schon eine APK mit
  anderer Signatur installiert (selbst gebaute Debug-APK statt veröffentlichter oder umgekehrt), die App vorher
  deinstallieren. Erwartet: Installation klappt, die App heißt „ioBroker Satellite“.
- [ ] **[wichtig] Erster Start, Berechtigungen.** App öffnen. Erwartet: Android fragt nach dem Mikrofon und (ab
  Android 13) nach Benachrichtigungen. Beides erlauben. Danach erscheint der Startbildschirm mit Sprechtaste und
  rechts der Taste „Start“.
- [ ] **[wichtig] Berechtigung verweigert.** App deinstallieren, neu installieren, Mikrofon verweigern. Erwartet:
  der Startbildschirm bleibt, keine Uhrseite, kein Absturz. „Start“ fragt erneut nach dem Mikrofon. Danach
  Mikrofon in den Android-Einstellungen erlauben und in die App zurück: die Uhrseite erscheint, sobald der Satellit
  läuft.
- [ ] **Benachrichtigung verweigert** (Android 13+). Erwartet: der Satellit startet trotzdem.
- [ ] **Satellit starten.** Auf „Start“ tippen. Erwartet: eine dauerhafte Benachrichtigung (Kanal „Satellitendienst“)
  erscheint, kurz danach die Uhrseite.
- [ ] **[wichtig] Doppelt starten.** Satellit stoppen, dann zweimal schnell auf „Start“ tippen. Erwartet: er startet
  einmal, beide Adapter verbinden sich; nach „Stopp“ verschwindet die Benachrichtigung und ein neues „Start“ klappt.
- [ ] **[wichtig] Gerätename.** Einstellungen öffnen (Systemseite → „App-Einstellungen“). Erwartet: „Name“ ist der
  Gerätename aus den Android-Einstellungen (sonst das Modell), nicht „Android Voice Assistant“.
- [ ] **Seiten.** Erwartet: von der Uhr nach rechts wischen zeigt „System“ mit App-Version, Gerät, `IP: …:6053`,
  Laufzeit, „Verbunden“, Sprache, „App-Einstellungen“ und „Neustart“. Nach links wischen zeigt Kachelseiten (ohne
  Kacheln keine).

## 2. Verbindung zu beiden Adaptern

- [ ] **ioBroker.assistant verbinden** (Gerätezeile mit IP, Port leer, Raum). Erwartet: im Adapter-Log Gerätename
  und aktives Aktivierungswort; unter „Verbunden“ in der App „ioBroker.assistant ●“; das Gerät erscheint unter
  `assistant.0.satellites.*`, die Steuerelemente unter `…controls`.
- [ ] **ioBroker.satellite-display verbinden** (Reiter Satelliten: Name, IP, API-Port 6053). Erwartet: kein Fehler
  im Log (insbesondere nicht „the firmware has no tile_set …“); in der App unter „Verbunden“ zusätzlich
  „ioBroker.satellite-display satellite-display.0“.
- [ ] **Beide gleichzeitig.** Erwartet: beide Einträge bleiben stehen; Sprache funktioniert, während Kacheln
  angezeigt werden.
- [ ] **Netzwerksuche** von ioBroker.assistant („Netzwerk nach ESPHome-Satelliten durchsuchen“). Erwartet: das Gerät
  wird als Sprachsatellit gelistet. (Nicht nötig für den Betrieb, aber interessant.)
- [ ] **Uhrseite ohne Assistent.** ioBroker.assistant-Instanz stoppen. Erwartet: unter der Sprechtaste „Kein
  Assistent verbunden“, die Taste ist gesperrt. Instanz wieder starten: „Tippen und sprechen“.

## 3. Aktivierungswort

- [ ] **[wichtig] „ioBroker“ erkennen.** Aus 1 m, 3 m und 5 m normal laut „ioBroker“ sagen. Erwartet: Aktivierungston,
  „Ich höre zu …“. Notiere, ab welcher Entfernung es nicht mehr klappt.
- [ ] **[wichtig] Fehlauslösungen.** 30 Minuten normaler Alltag (Gespräch, Fernseher). Erwartet: keine oder kaum
  Auslösungen. Anzahl notieren.
- [ ] **[wichtig] Zweites Aktivierungswort.** In den Einstellungen „Aktivierungswort 2“ = „Hey Bro“ (oder „Alisa“).
  Erwartet: beide Wörter lösen aus.
- [ ] **Auswahl aus ioBroker.** Im Adapter die Aktivierungswörter wechseln (Chips in den Geräteeinstellungen oder
  `assistant.0.satellites.<id>.wakeWords`). Erwartet: das Gerät reagiert auf das neue Wort, nicht mehr auf das alte.
- [ ] **[wichtig] Empfindlichkeit.** „Empfindlichkeit des Aktivierungsworts“ auf „Sehr empfindlich“, dann auf
  „Eigener Schwellwert“ mit verschiedenen Werten. Erwartet: die Erkennung wird spürbar leichter bzw. schwerer; das
  Mikrofon läuft nach der Änderung weiter (es wird neu gestartet).
- [ ] **Mikrofon stumm.** `microphone_mute` in ioBroker einschalten. Erwartet: Aktivierungswort wirkt nicht,
  Sprechtaste zeigt „Mikrofon aus“. Wieder aus: alles geht wieder.
- [ ] **Aktivierungston aus.** „Aktivierungston“ ausschalten. Erwartet: kein Ton beim Aktivieren.

## 4. Sprechtaste und Abbrechen

- [ ] **[wichtig] Sprechtaste.** Auf die runde Taste tippen und sprechen. Erwartet: Anfrage startet ohne
  Aktivierungswort; der Ring pulsiert blau beim Zuhören, wird gelb beim Warten und grün bei der Antwort.
- [ ] **Abbrechen beim Zuhören.** Anfrage starten, sofort „Abbrechen“ tippen. Erwartet: Aufnahme endet sofort,
  zurück zur Uhr, im Verlauf „abgebrochen“.
- [ ] **Abbrechen beim Warten** („Einen Moment …“). Erwartet: es kommt keine Antwort mehr.
- [ ] **Abbrechen während der Antwort.** Erwartet: die gesprochene Antwort bricht sofort ab.
- [ ] **Tippen auf die Sprechtaste während einer Anfrage** („Tippen zum Abbrechen“). Erwartet: wie Abbrechen.
- [ ] **Tippen auf den Antworttext.** Erwartet: die Antwort stoppt und das Fenster schließt (außer wenn Ja/Nein
  erwartet wird).

## 5. Antworten, Ja/Nein, Zeitmessung

- [ ] **[wichtig] Antwort hören.** „ioBroker, wie spät ist es?“. Erwartet: Antwort wird hörbar und vollständig
  abgespielt; der Bildschirm zeigt die erkannte Frage in «…» und den Antworttext.
- [ ] **[wichtig] Spracherkennung mit Handy-Mikrofon.** Erwartet: die Frage wird erkannt. Wenn nicht („nichts
  erkannt“ oder Adapter-Log meldet verworfene Äußerung): „Mikrofonverstärkung“ in 3-dB-Schritten erhöhen und notieren,
  ab welchem Wert es klappt; alternativ die „Sprachschwelle“ im Adapter senken. Notiere beide Werte.
- [ ] **[wichtig] Reicht die Mikrofonverstärkung?** Bei 30 dB: wird die Sprache verzerrt? (Aufnahme im Verlauf
  anhören.)
- [ ] **Ja/Nein.** Eine Frage stellen, die eine Rückfrage auslöst (z. B. ein Gerät schalten, das der Assistent
  bestätigen lässt). Erwartet: „Ja“ und „Nein“ erscheinen mit dem Hinweis „Sag „Ja“ oder „Nein“ - oder tippe“. Einmal
  „Ja“ sagen, einmal auf „Nein“ tippen. Erwartet: der Assistent nimmt die Antwort an; im Verlauf als „Folgefrage“.
- [ ] **Zeitmessung.** Erwartet: während der Anfrage läuft die Zeit der aktuellen Phase („Aufnahme 1,2 s“); danach
  stehen „Aufnahme … · Warten … · Antwort …“ da. Die Werte sollen grob zur Stoppuhr passen.
- [ ] **Fehler.** ioBroker.assistant während „Einen Moment …“ stoppen. Erwartet: „Fehler“ oder Rückkehr zur Uhr,
  kein Hängenbleiben.

## 6. Verlauf

- [ ] **Liste.** Verlaufssymbol neben dem Zahnrad tippen. Erwartet: „Verlauf“ mit den letzten Anfragen, neueste
  oben, je Uhrzeit, Auslöser („ioBroker“ / „Taste“ / „Folgefrage“), Frage, Antwort und Zeiten.
- [ ] **[wichtig] Aufnahme abspielen.** Abspieltaste eines Eintrags. Erwartet: deine Aufnahme ist zu hören.
- [ ] **Nur 5.** Sechs Anfragen stellen. Erwartet: nur die letzten 5 bleiben.
- [ ] **Aufnahmen behalten aus.** Schalter im Verlauf (oder in den Einstellungen) aus, eine Anfrage stellen.
  Erwartet: Eintrag ohne Abspieltaste („keine Aufnahme“).
- [ ] **Löschen.** „Löschen“ → Rückfrage bestätigen. Erwartet: „Noch keine Anfragen“.
- [ ] **Gesperrt.** Bei gesperrtem Bildschirm (Abschnitt 10). Erwartet: Verlauf nicht erreichbar.

## 7. Timer und Klingeln

- [ ] **Timer stellen.** „ioBroker, stelle einen Timer auf 1 Minute“. Erwartet: der Timer läuft sichtbar auf der
  Uhrseite; `next_timer` zählt in ioBroker herunter, `next_timer_name` zeigt den Namen.
- [ ] **Klingeln per Berührung stoppen.** Erwartet: beim Ablauf orangefarbener Bildschirm „Stopp“ und Ton; eine
  Berührung irgendwo stoppt ihn.
- [ ] **Klingeln per Sprache stoppen.** Erwartet: „Stop“ sagen beendet das Klingeln.
- [ ] **Klingeln aus ioBroker stoppen.** `timer_ringing` auf aus setzen. Erwartet: Klingeln endet. (Einschalten
  bewirkt absichtlich nichts.)
- [ ] **Timer-Ton wiederholen aus.** Erwartet: der Ton klingt nur einmal.
- [ ] **Timer im Nachtmodus.** Erwartet: der klingelnde Timer macht den Bildschirm hell.

## 8. Musik, Durchsagen und Lautstärke

- [ ] **[wichtig] Durchsage.** `assistant.0.satellites.<id>.tts` mit einem Text beschreiben. Erwartet: der Text
  wird gesprochen und angezeigt.
- [ ] **[wichtig] Musik/Radio.** Eine Musik-URL über ioBroker abspielen (z. B. Radio-Kachel von ioBroker.webradio
  oder der Player von ioBroker.assistant). Erwartet: Wiedergabe, Wiedergabeleiste mit Titel („Musik“ oder
  `media_title`).
- [ ] **Durchsage während Musik.** Erwartet: die Durchsage ist verständlich. Notiere, was mit der Musik passiert
  (leiser, Pause, weiter danach?).
- [ ] **Lautstärke.** Lautstärke aus ioBroker ändern. Erwartet: Lautstärkebalken erscheint kurz, die Lautstärke
  ändert sich hörbar.
- [ ] **Aktivierungswort während Musik.** Erwartet: wird erkannt, die Antwort ist verständlich.

## 9. Kachelseiten

Lege in ioBroker.satellite-display auf Seite 1 und 2 Kacheln jedes Typs an.

- [ ] **Wert** (Zahl mit Einheit, auch Text). Erwartet: Wert aktualisiert sich, wenn der Datenpunkt sich ändert.
- [ ] **Rundanzeige**, **Balken**, **Diagramm** (letzte 60 Werte). Erwartet: richtig skaliert, Diagramm wächst.
- [ ] **Schalter.** Tippen. Erwartet: Kachel schaltet sofort um, Datenpunkt in ioBroker folgt; Änderung in ioBroker
  erscheint auf der Kachel.
- [ ] **Dimmer.** Schalter tippen, Schieber ziehen und loslassen. Erwartet: Wert wird beim Loslassen geschrieben.
- [ ] **[wichtig] Dimmer-Schieber und Seitenwechsel.** Den Schieber waagerecht ziehen. Erwartet: der Schieber bewegt
  sich, die Seite wechselt dabei nicht.
- [ ] **Taste.** Tippen. Erwartet: `true` im Datenpunkt.
- [ ] **Thermostat.** Mehrmals − und + tippen. Erwartet: Sollwert ändert sich sofort auf dem Bildschirm; etwa 1 s
  nach dem letzten Tippen wird er geschrieben (nicht bei jedem Tippen).
- [ ] **Gruppe**, **Tank**, **Batterie**, **Status**. Erwartet: Darstellung wie im Editor-Vorschaubild.
- [ ] **Seiten.** Erwartet: Seiten ohne Kacheln werden übersprungen; nach einer Minute ohne Berührung zurück zur Uhr.
- [ ] **Hoch- und Querformat** (Handy drehen). Erwartet: Raster füllt den Bildschirm, nichts abgeschnitten.
- [ ] **Text-Overlay.** Eine Bildschirmmeldung aus satellite-display schicken (falls im Adapter verfügbar).
  Erwartet: Text erscheint über der Seite und verschwindet wieder.

## 10. Bildschirmsperre

- [ ] **PIN setzen.** In satellite-display „Bildschirmsperre“ an, PIN (4–6 Ziffern). Erwartet: neben dem Zahnrad
  erscheint ein offenes Schloss.
- [ ] **Sofort sperren.** Offenes Schloss tippen. Erwartet: nur Uhr und Datum, geschlossenes Schloss statt Zahnrad,
  Wischen zu anderen Seiten geht nicht, Sprechtaste zeigt „Gesperrt“, Aktivierungswort wirkt nicht.
- [ ] **Entsperren.** Bildschirm berühren, PIN eingeben. Erwartet: entsperrt sofort nach der letzten Ziffer.
- [ ] **Falsche PIN.** 5-mal falsch. Erwartet: „PIN falsch“, danach „Gesperrt: 60 s“ mit Countdown;
  `satellites.<name>.failedPins` zählt mit.
- [ ] **Timer und Durchsagen gesperrt.** Erwartet: klingen trotzdem.
- [ ] **Modus „Nach einigen Minuten ohne Berührung“.** Erwartet: sperrt nach der eingestellten Zeit.
- [ ] **Modus „Wenn die Anzeige von selbst zur Uhr zurückkehrt“.** Erwartet: sperrt, wenn die Anzeige nach einer
  Minute zur Uhr zurückgeht.
- [ ] **Modus „Nur von Hand“.** Erwartet: sperrt nur über das Schloss.
- [ ] **Aus ioBroker.** `satellites.<name>.locked` setzen. Erwartet: sperrt/entsperrt.
- [ ] **Nach Neustart.** App-Satellit neu starten (Systemseite „Neustart“). Erwartet: Sperre bleibt bestehen.

## 11. Helligkeit und Nachtmodus

- [ ] **[wichtig] Helligkeit.** „Helligkeit“ in den Einstellungen auf 20 % und 100 %. Erwartet: der Bildschirm wird
  sichtbar dunkler/heller (gilt für die App, nicht systemweit).
- [ ] **[wichtig] Helligkeit aus ioBroker.** `display_brightness` ändern. Erwartet: wie oben; der Schieber in den
  Einstellungen folgt.
- [ ] **[wichtig] Nachtmodus.** `night_mode` an, „Nachthelligkeit“ 0 %. Erwartet: im Ruhezustand schwarz; eine
  Berührung, das Aktivierungswort oder ein Timer macht den Bildschirm für etwa 10 s hell; kein Aktivierungston.
- [ ] **Nachthelligkeit 20 %.** Erwartet: im Ruhezustand gedimmt statt schwarz.

## 12. Steuerelemente aus ioBroker

Jedes Steuerelement unter `assistant.0.satellites.<id>.controls` einmal schreiben bzw. beobachten:

- [ ] `microphone_mute`: an → Aktivierungswort und Sprechtaste aus; Zustand der App stimmt mit ioBroker überein.
- [ ] `wake_sound`: aus → kein Aktivierungston; Schalter in den Einstellungen folgt.
- [ ] `repeat_timer_sound`: aus → Timer-Ton nur einmal.
- [ ] `night_mode`: siehe Abschnitt 11; Schalter in den Einstellungen folgt.
- [ ] `display_brightness` (5–100 %): siehe Abschnitt 11.
- [ ] `display_night_brightness` (0–100 %): wirkt im Nachtmodus.
- [ ] `mic_gain` (0–30 dB): Wert in den Einstellungen folgt; im Verlauf ist die Aufnahme lauter.
- [ ] `wake_word_sensitivity`: Auswahl folgt in den Einstellungen; **[wichtig]** das Mikrofon läuft danach weiter.
- [ ] `wake_word_threshold` (0,5–0,99): wirkt nur bei „Custom“.
- [ ] `timer_ringing`: an während ein Timer klingelt, aus stoppt ihn.
- [ ] `next_timer` / `next_timer_name`: -1 bzw. `-` ohne Timer, sonst Sekunden bzw. Name.
- [ ] **[wichtig]** `restart`: drücken → Satellit startet neu, beide Adapter verbinden sich wieder.
- [ ] `media_title`: Text setzen während Musik läuft → erscheint in der Wiedergabeleiste.
- [ ] `confirm_answer`: bei Ja/Nein tippen → Ereignis kommt im Adapter an (Abschnitt 5).
- [ ] `display_language`: siehe Abschnitt 14.
- [ ] Media-Player: Lautstärke, Stopp aus ioBroker wirken.

## 13. Externe Aktivierungswörter

- [ ] **[wichtig] Hochladen und aktivieren.** In ioBroker.assistant ein microWakeWord-Modell hochladen („Eigenes
  Wake-Word hochladen“) und am Gerät aktivieren. Erwartet: das Gerät lädt es vom Medien-Server (Port 8099) über WLAN
  herunter und reagiert danach darauf; im Adapter wird es als aktiv zurückgelesen.
- [ ] **[wichtig] Modellprüfung.** Ein ungültiges Modell anbieten (falls möglich). Erwartet: die bisherige Auswahl
  bleibt vollständig erhalten.
- [ ] **Medien-Server nicht erreichbar.** Port 8099 kurz in der Firewall sperren und ein Wort aktivieren. Erwartet:
  bisherige Auswahl bleibt, kein Absturz.
- [ ] **Nach Neustart.** Erwartet: das heruntergeladene Wort steht in den Einstellungen weiter zur Auswahl.

## 14. Sprache umschalten

- [ ] **[wichtig] In den Einstellungen.** „Sprache“ auf „English“. Erwartet: sofort alles englisch, Uhrseite,
  Einstellungen, Startbildschirm. Dann „Deutsch“, dann „Systemsprache“.
- [ ] **[wichtig] Benachrichtigungstexte.** Nach dem Umschalten die dauerhafte Benachrichtigung ansehen (ggf.
  Satellit neu starten). Erwartet: in der gewählten Sprache.
- [ ] **Systemsprache.** Android auf Englisch stellen, App mit „Systemsprache“. Erwartet: App englisch.
- [ ] **[wichtig] Über den Assistenten.** „Anzeigesprache vom Assistenten übernehmen“ einschalten. Erwartet:
  Satellit startet neu; `display_language` erscheint im Adapter, der Adapter setzt die Sprache auf seine
  Sprachausgabe, die App wechselt die Sprache. Wieder ausschalten: `display_language` verschwindet nach dem Neustart.

## 15. Autostart, Startbildschirm, Bildschirm an, Vollbild

- [ ] **[wichtig] Mit dem Gerät starten, ohne Overlay-Berechtigung.** „Mit dem Gerät starten“ an. Erwartet: auf
  Android 10+ erscheint der rote Hinweis mit „Erlauben“. Gerät neu starten. Erwartet: Benachrichtigung „ioBroker
  Satellite starten“; Tippen öffnet die App und startet den Satelliten.
- [ ] **[wichtig] Mit Overlay-Berechtigung.** „Erlauben“ → „Über anderen Apps einblenden“ erlauben. Gerät neu
  starten. Erwartet: die App öffnet sich selbst und der Satellit läuft.
- [ ] **App öffnen mit Autostart an.** Im Startbildschirm (Zahnrad auf der Uhrseite) mit „Stopp“ den Satelliten
  beenden, die App aus den letzten Apps wischen, dann die App öffnen. Erwartet: der Satellit startet von selbst.
- [ ] **[wichtig] Als Startbildschirm anbieten.** Einschalten, Home-Taste. Erwartet: Android fragt nach der
  Startbildschirm-App; „ioBroker Satellite“ und „Immer“ wählen → Home-Taste führt zur App. Gerät neu starten:
  die App erscheint als Startbildschirm, der Satellit läuft (mit „Mit dem Gerät starten“ an). Wieder ausschalten:
  der alte Launcher ist wieder wählbar.
- [ ] **[wichtig] Bildschirm anlassen „Beim Laden“.** Am Ladegerät: Bildschirm bleibt an. Ladegerät abziehen:
  Bildschirm geht nach der Android-Zeit aus. Einstecken: bleibt wieder an.
- [ ] **Bildschirm anlassen „Immer“ / „Nie“.** Erwartet: entsprechend.
- [ ] **[wichtig] Vollbild.** Einschalten. Erwartet: Status- und Navigationsleiste sind auf dem Satellitenbildschirm
  weg; Wischen vom Rand zeigt sie kurz. In den Einstellungen sind sie wieder da.
- [ ] **[wichtig] Neustart aus den Einstellungen.** Eine Einstellung ändern, die den Satelliten neu startet (z. B.
  „Rückfragen von satellite-display anzeigen“). Erwartet: kurzer Neustart, beide Adapter verbinden sich wieder.
- [ ] **Name und Port ändern.** Name ändern, Systemseite → „Neustart“. Erwartet: der Adapter sieht den neuen Namen.

## 16. WLAN-Abbruch und Adapter-Neustarts

- [ ] **WLAN aus und wieder an** (am Gerät, 1 Minute). Erwartet: beide Adapter verbinden sich danach von selbst
  wieder; Sprache und Kacheln funktionieren ohne Eingriff in der App.
- [ ] **ioBroker.assistant neu starten.** Erwartet: verbindet sich wieder; „Kein Assistent verbunden“ nur
  zwischendurch; satellite-display bleibt unberührt.
- [ ] **ioBroker.satellite-display neu starten.** Erwartet: verbindet sich wieder, Kacheln kommen zurück; Sprache
  bleibt unberührt.
- [ ] **Router-Neustart.** Erwartet: wie WLAN-Abbruch, gleiche IP-Adresse (DHCP-Reservierung).
- [ ] **App-Neustart.** Satellit über „Stopp“ und „Start“ im Startbildschirm (Zahnrad auf der Uhrseite). Erwartet: beide Adapter verbinden sich
  wieder.

## 17. Akku und Wärme (Handy)

- [ ] **Akku.** Handy 2 Stunden ohne Ladegerät mit laufendem Satelliten liegen lassen. Erwartet: Akkuverlust notieren
  (% pro Stunde).
- [ ] **Wärme.** Nach 2 Stunden am Ladegerät mit „Bildschirm anlassen: Beim Laden“: wird das Gerät warm?
- [ ] **Akku-Optimierung.** Ohne Ausnahme für die App: läuft der Satellit nach 1 Stunde mit ausgeschaltetem Bildschirm
  noch (reagiert er auf das Aktivierungswort)? Mit Ausnahme wiederholen.

## 18. Ohne Aktivierungswort und Assistenten-Taste (ab 0.2.0)

Erst auf dem Handy. Vorher: Satellit läuft, ioBroker.assistant verbunden.

**Ohne Aktivierungswort** (Einstellungen → Sprachassistent & Mikrofon → „Auf das Aktivierungswort hören“ aus):

- [ ] **Hinweis.** Erwartet: unter der Sprechtaste steht „Nur Tippen – kein Aktivierungswort“; das Aktivierungswort
  bewirkt nichts mehr. Wieder an: „Tippen und sprechen“, das Aktivierungswort wirkt sofort wieder (ohne Neustart).
- [ ] **[wichtig] Mikrofonanzeige von Android.** Solange nichts passiert, ist die Mikrofonanzeige (grüner Punkt oben
  rechts, ab Android 12) aus. Auf die Sprechtaste tippen: sie geht an; nach dem Ende der Antwort geht sie nach etwa
  1 Sekunde wieder aus.
- [ ] **[wichtig] Anfang der Anfrage.** Auf die Sprechtaste tippen und **sofort** sprechen, einmal mit und einmal
  ohne Aktivierungston (Töne → Aktivierungston aus). Erwartet: die ersten Wörter werden erkannt (Verlauf → Aufnahme
  anhören). Mit „Auf das Aktivierungswort hören“ an zum Vergleich wiederholen.
- [ ] **[wichtig] „Stopp“ während einer Antwort.** Eine lange Antwort anfordern, währenddessen „Stopp“ sagen.
  Erwartet: die Antwort bricht ab.
- [ ] **[wichtig] Klingelnder Timer.** Einen Timer von 1 Minute stellen, warten, bis er klingelt; „Stopp“ sagen.
  Erwartet: das Mikrofon geht beim Klingeln an, „Stopp“ beendet es, danach geht die Mikrofonanzeige aus.
- [ ] **[wichtig] Durchsage mit Rückfrage aus ioBroker.** Eine Durchsage mit `start_conversation` (Folgefrage)
  auslösen. Erwartet: die Durchsage wird gesprochen, danach hört die App zu und die Antwort wird erkannt.
- [ ] **Folgefrage.** Eine Anfrage, auf die der Assistent zurückfragt („… Sag ja oder nein.“). Erwartet: das
  Mikrofon bleibt offen, „Ja“ wird erkannt.
- [ ] **Umschalten während einer Anfrage.** Während der Antwort die Einstellung ausschalten (zweites Gerät oder
  schnell in den Einstellungen). Erwartet: die Anfrage läuft zu Ende, dann geht das Mikrofon aus.
- [ ] **Stummschaltung.** `microphone_mute` an: die Sprechtaste ist gesperrt, das Mikrofon bleibt aus.
- [ ] **Akku.** Wie Abschnitt 17, Handy 2 Stunden ohne Ladegerät, einmal mit und einmal ohne Aktivierungswort;
  Akkuverlust pro Stunde notieren.

**Als digitalen Assistenten anbieten** (Einstellungen → Sprachassistent & Mikrofon):

- [ ] **[wichtig] Liste der Assistenten-Apps.** Einschalten, „Auswählen“ antippen. Erwartet: eine Android-Seite
  öffnet sich (Spracheingabe oder Standard-Apps); unter „App für digitalen Assistenten“ steht ioBroker Satellite zur
  Wahl. Notiere den Weg, falls die Seite eine andere ist. Wählen, zurück in die App: der Status zeigt „Diese App ist
  der digitale Assistent.“ Ausschalten: ioBroker Satellite verschwindet aus der Liste (Android 10+: Status prüfen).
- [ ] **[wichtig] Jede Assistenten-Auslösung des Geräts.** Langes Drücken auf Home, Wischen aus der unteren Ecke,
  langes Drücken der Ein-/Aus- oder Seitentaste (falls das Gerät es anbietet). Notiere, welche wirken. Erwartet:
  die App kommt nach vorn, eine Anfrage beginnt („Ich höre zu …“), im Verlauf steht „Assistenten-Taste“.
- [ ] **[wichtig] Aus anderen Seiten.** Assistenten-Taste, während die Einstellungen oder Avas Startbildschirm
  offen sind, und während eine andere App vorn ist. Erwartet: der Satellitenbildschirm kommt nach vorn, die Anfrage
  beginnt.
- [ ] **[wichtig] Kaltstart.** Satellit stoppen, App aus den letzten Apps wischen, Assistenten-Taste. Erwartet: die
  App startet, der Satellit startet, und sobald ioBroker.assistant verbunden ist (höchstens 15 s), beginnt die
  Anfrage. Ohne Verbindung bleibt „Kein Assistent verbunden“.
- [ ] **[wichtig] Gerät gesperrt (Android-Sperrbildschirm).** Bildschirm aus, Gerät mit Android-PIN gesperrt,
  Assistenten-Taste. Notiere, was passiert (fragt Android erst nach der Entsperrung? Startet die Anfrage danach?).
- [ ] **Drehen und Sprache.** Nach einer Assistenten-Anfrage das Gerät drehen und die Sprache umstellen. Erwartet:
  keine zweite Anfrage.
- [ ] **Während einer Anfrage.** Assistenten-Taste, während die App zuhört oder nachdenkt: nichts Neues. Während
  einer Antwort: eine neue Anfrage (wie beim Aktivierungswort). Während ein Timer klingelt: der Timer verstummt.
- [ ] **Gesperrt oder stumm.** Bildschirmsperre der App (PIN) an oder `microphone_mute` an, Assistenten-Taste.
  Erwartet: keine Anfrage, die Uhrseite zeigt den Grund („Gesperrt“ / „Mikrofon aus“).
- [ ] **[wichtig] „Hey Google“.** Solange die App der digitale Assistent ist, reagiert „Hey Google“ nicht. Google
  wieder wählen: es funktioniert wieder.

## 19. Zuhör-Balken und Countdown (ab 0.2.0)

Vorher: Satellit läuft, ioBroker.assistant verbunden, im Adapter das Debug-Log an (die Zeilen der Sprachaufnahme
zeigen, wann und warum er die Aufnahme beendet). Die Zeiten im Balken sind die von ioBroker.assistant 1.19.0.

- [ ] **[wichtig] Erste Anfrage, niemand spricht.** Aktivierungswort sagen, dann schweigen. Erwartet: unten ein
  blauer Balken mit Lauflicht, „noch 5 s“ zählt herunter, die letzten zwei Sekunden gelb; der Balken erreicht null,
  wenn der Adapter aufgibt (Adapter-Log vergleichen: nicht deutlich vorher, nicht deutlich nachher). Dasselbe mit der
  Sprechtaste: „noch 8 s“.
- [ ] **[wichtig] Rückfrage, niemand spricht.** Eine Anfrage mit Rückfrage („testLamp ausschalten?“), dann
  schweigen. Erwartet: Frage und **Ja** / **Nein** bleiben, darüber „Ich höre zu …“ mit „noch 8 s“, unten der Balken;
  er erreicht null, wenn der Adapter aufgibt (Log vergleichen).
- [ ] **[wichtig] Rückfrage aus der Entfernung.** Aus 3–4 m auf den Bildschirm sehen, während eine Rückfrage zuhört.
  Erwartet: eindeutig erkennbar, dass das Gerät zuhört (blauer Rahmen, Balken, „Ich höre zu …“).
- [ ] **[wichtig] Sprache erkannt.** Aktivierungswort, kurz warten, dann eine längere Anfrage sprechen. Erwartet:
  sobald du sprichst, steht „Sprache erkannt“ da und der Balken füllt sich wieder; nach dem Ende der Anfrage
  verschwindet er. Notiere, wie schnell der Wechsel kommt, und ob er bei Geräuschen (Klatschen, Tür) fälschlich kommt.
- [ ] **[wichtig] Nicht aufhören zu reden.** Nach dem Aktivierungswort ununterbrochen reden (vorlesen). Erwartet: der
  Balken erreicht null, wenn der Adapter nach etwa 12 s abbricht.
- [ ] **[wichtig] Dialogmodus des Adapters** (falls eingeschaltet). Erwartet: der Balken zählt zuerst wie bei einer
  Rückfrage herunter; hört der Adapter danach weiter zu, geht er auf „Sprache erkannt“ und später in ein Lauflicht
  ohne Zahl über, nie auf eine negative oder hängende Zahl. Notiere, was du siehst.
- [ ] **[wichtig] Abgesenkte Sprachschwelle.** In ioBroker.assistant die „Sprachschwelle“ des Geräts senken (z. B.
  auf 120) und leise sprechen. Erwartet: der Adapter versteht dich; notiere, ob „Sprache erkannt“ trotzdem erscheint
  oder erst die Selbstkorrektur nach Ablauf der Zeit greift.
- [ ] **Abbrechen.** Während der Balken läuft „Abbrechen“ tippen. Erwartet: der Balken verschwindet sofort.
- [ ] **Ruhe.** Ohne Anfrage: kein Balken, kein Lauflicht.

## Rückmeldung

Für jeden Fehler bitte:

1. **Der Schritt** (Abschnitt und Punkt dieser Liste) und was du genau gemacht hast.
2. **Was passiert ist** und was du erwartet hast; ein Bildschirmfoto, wenn es etwas zu sehen gibt.
3. **Gerät:** Modell und Android-Version, App-Version.
4. **Adapter-Logs:** die Zeilen von ioBroker.assistant und ioBroker.satellite-display rund um den Zeitpunkt
   (Instanz auf „debug“).
5. **App-Log**, wenn möglich: Handy per USB anschließen (USB-Debugging an) und

   ```bash
   adb logcat -d > ava-log.txt
   ```

   kurz nach dem Fehler ausführen, die Datei mitschicken. Die veröffentlichte APK schreibt nur Warnungen und Fehler
   ins Log; ein ausführliches Log gibt eine selbst gebaute Debug-APK.
