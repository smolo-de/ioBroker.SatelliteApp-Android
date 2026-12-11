# ioBroker Satellite

[English version](README.md)

ioBroker Satellite macht aus einem Android-Handy oder Wandtablet einen Sprachsatelliten mit Touch-Display für
[ioBroker.assistant](https://github.com/ioBroker/ioBroker.assistant) (Sprache) und
[ioBroker.satellite-display](https://github.com/sadam6752-tech/ioBroker.satellite-display) (Kachelseiten). Für beide
Adapter sieht die App aus wie der
[Waveshare-ESP32-S3-AUDIO-Sprachsatellit mit Touch-Display](https://github.com/sadam6752-tech/esphome-waveshare-esp32-s3-audio-va).

Die App ist ein Fork von [Ava](https://github.com/brownard/Ava) von brownard, einem ESPHome-Sprachsatelliten für
Home Assistant (Apache-2.0). Die ganze Sprachtechnik stammt aus Ava; was der Fork geändert hat, steht in
[NOTICE.md](NOTICE.md).

> **Stand: Version 0.2.0, noch nicht auf einem echten Gerät getestet.** Die App wird gebaut und ist durch
> Unit-Tests abgedeckt, aber Mikrofon, Aktivierungswort und Wiedergabe liefen noch nie auf einem echten Handy oder
> Tablet. Bitte melde, was du findest.

## Was die App kann

- **Sprache mit Aktivierungswort.** Das Aktivierungswort erkennt das Gerät selbst; Spracherkennung, Antwort und
  Sprachausgabe laufen in ioBroker.assistant. Bis zu zwei Aktivierungswörter können gleichzeitig aktiv sein.
  Mitgeliefert: „ioBroker“ (nach der Installation aktiv), „Hey Bro“, „Alisa“ und Avas Modelle („Okay Nabu“,
  „Hey Jarvis“, „Alexa“ und weitere). Aktivierungswörter, die du in ioBroker.assistant hochlädst, lädt die App
  herunter, sobald du sie aktivierst.
- **Sprechtaste.** Die runde Mikrofontaste auf der Uhrseite startet eine Anfrage ohne Aktivierungswort.
- **Ohne Aktivierungswort (wahlweise).** Die App kann das Mikrofon aus lassen, solange nichts passiert, und es nur
  für eine Anfrage öffnen, die die Sprechtaste, die Assistenten-Taste des Geräts oder ioBroker startet (siehe
  [Ohne Aktivierungswort](#ohne-aktivierungswort)).
- **Digitaler Assistent (wahlweise).** Die App lässt sich als App für den digitalen Assistenten von Android wählen;
  die Assistenten-Taste startet dann eine Anfrage.
- **Abbrechen.** „Abbrechen“ im Anfragefenster oder ein Tippen auf die Sprechtaste während einer Anfrage beendet
  Aufnahme, Warten und gesprochene Antwort sofort.
- **Antwort auf dem Bildschirm.** Was erkannt wurde, der Antworttext und die Tasten „Ja“ / „Nein“, wenn der
  Assistent nachfragt.
- **Zeitmessung.** Jede Anfrage wird auf dem Gerät gemessen: Aufnahme, Warten, Antwort und Gesamt.
- **Verlauf.** Die letzten 5 Anfragen mit erkanntem Text, Antwort, Aktivierungswort, Uhrzeit, Dauern und der
  Mikrofonaufnahme (abschaltbar). Bleibt nur auf dem Gerät.
- **Kachelseiten.** Bis zu 4 Seiten mit Kacheln aus ioBroker.satellite-display: Wert, Rundanzeige, Balken,
  Diagramm, Schalter, Dimmer, Taste, Thermostat, Gruppe, Tank, Batterie, Status. Schalter, Dimmer, Taste und
  Thermostat reagieren auf Berührung.
- **Bildschirmsperre** mit PIN, eingestellt in ioBroker.satellite-display.
- **Timer und Durchsagen** von ioBroker.assistant; ein klingelnder Timer zeigt bildschirmfüllend „Stopp“.
- **Steuerelemente in ioBroker**: Mikrofon stumm, Aktivierungston, Nachtmodus, Helligkeit, Mikrofonverstärkung,
  Empfindlichkeit des Aktivierungsworts, Timer-Zustand, Neustart und mehr (siehe
  [Steuerelemente in ioBroker](#steuerelemente-in-iobroker)).
- **Sprachen:** Deutsch und Englisch, nach der Systemsprache oder in den Einstellungen gewählt.

## Was du brauchst

- Ein Android-Handy oder -Tablet mit Android 8.0 oder neuer.
- ioBroker mit **ioBroker.assistant** (für Sprache) und/oder **ioBroker.satellite-display** (für Kacheln). Jeder
  der beiden funktioniert auch ohne den anderen.
- Gerät und ioBroker im selben lokalen Netz. Beide Adapter verbinden sich **zur App** auf TCP-Port 6053; das Gerät
  braucht deshalb eine feste IP-Adresse: richte im Router eine DHCP-Reservierung dafür ein.

## Installieren

Lade `ioBrokerSatellite-<version>.apk` von der
[Releases-Seite](https://github.com/smolo-de/ioBroker.SatelliteApp-Android/releases) herunter. Das ist der
Release-Build, signiert mit dem Release-Schlüssel des Projekts. Installiere ihn auf eine dieser Arten:

- Mit dem Browser des Geräts herunterladen und öffnen (oder auf das Gerät kopieren und mit einem Dateimanager
  öffnen). Android fragt einmal, ob diese App „unbekannte Apps installieren“ darf.
- Von einem Rechner mit USB-Debugging: `adb install -r ioBrokerSatellite-<version>.apk`.
- Eine selbst gebaute APK (siehe [docs/BUILD.md](docs/BUILD.md)): auf dem Build-Rechner `python tools/serve-apk.py`
  starten, die angezeigte Adresse (`http://<rechner>:8765/`) im Browser des Geräts öffnen, auf „APK herunterladen“
  tippen und die Datei öffnen.

Android aktualisiert eine installierte App nur mit einer APK derselben Signatur. Eine veröffentlichte APK und eine
selbst gebaute Debug-APK (signiert mit dem Debug-Schlüssel des Rechners, der sie gebaut hat) haben verschiedene
Signaturen, ebenso Debug-APKs von zwei Rechnern: zum Wechseln die App erst deinstallieren (dabei gehen Einstellungen
und Verlauf verloren).

## App einrichten

1. **ioBroker Satellite** öffnen. Mikrofon und (ab Android 13) Benachrichtigungen erlauben.
2. Der Startbildschirm zeigt eine runde Mikrofontaste und rechts eine kleine Taste **Start**. Auf **Start**
   tippen. Der Satellit läuft jetzt als Vordergrunddienst mit einer dauerhaften Benachrichtigung, und die Uhrseite
   erscheint.
3. Optional: in den Einstellungen (siehe unten) den **Namen** prüfen. Unter diesem Namen sehen die Adapter das
   Gerät; nach der Installation ist es der Gerätename aus Android. Eine Änderung von Name oder Port gilt nach einem
   Neustart des Satelliten (Systemseite, **Neustart**).
4. IP-Adresse des Geräts notieren: von der Uhr nach rechts wischen, die Seite **System** zeigt
   `IP: <adresse>:6053`.

## ioBroker.assistant einrichten

Die Schritte folgen der Dokumentation von ioBroker.assistant (ESPHome-Sprachsatelliten).

1. In den Instanzeinstellungen, Reiter **Satelliten**, **Auch ESPHome-Sprachsatelliten ansteuern** einschalten.
2. Eine Zeile für das Gerät anlegen: **Adresse** = IP-Adresse des Geräts, **Port** leer (= 6053) oder `6053`,
   **Raum** nach Wunsch. Passwort und Verschlüsselungsschlüssel leer lassen: die App hat keins von beiden.
3. Speichern. Der Adapter verbindet sich, schreibt Gerätename und aktives Aktivierungswort ins Log, und das Gerät
   erscheint unter `assistant.0.satellites.*`. Auf der Systemseite der App steht unter „Verbunden“ dann
   „ioBroker.assistant ●“ (der Punkt markiert den Client mit der Sprachverbindung).
4. **Sprachschwelle:** Handy-Mikrofone sind leiser als die Voreinstellung des Adapters (RMS 250). Reagiert das
   Aktivierungswort, wird danach aber nichts erkannt, die **Sprachschwelle** dieser Zeile auf etwa 100 senken oder in
   der App die **Mikrofonverstärkung** erhöhen (siehe [Fehlersuche](#fehlersuche)).
5. Jede gesprochene Antwort holt das Gerät per HTTP vom Medien-Server des Adapters (**Port des Medien-Servers**,
   Standard 8099). Dieser Port auf dem ioBroker-Rechner muss vom Gerät aus erreichbar sein (Firewall).

**Aktivierungswörter.** „ioBroker“, „Hey Bro“ und „Alisa“ sind schon in der App; du musst sie nicht aus dem Adapter
installieren. Welche aktiv sind, wählst du mit den Wake-Word-Chips in den Geräteeinstellungen des Adapters
(Zahnrad im Reiter **Satelliten**), über den Datenpunkt `assistant.0.satellites.<id>.wakeWords` oder in den
App-Einstellungen. Ein Aktivierungswort, das du im Adapter hochlädst (**Eigenes Wake-Word hochladen**, nur
microWakeWord-`.tflite`), lädt die App vom Medien-Server herunter, sobald du es aktivierst. Schlägt der Download
fehl, bleibt die bisherige Auswahl.

## ioBroker.satellite-display einrichten

1. In den Instanzeinstellungen, Reiter **Satelliten**, eine Zeile anlegen: **Raum oder Name**, **IP-Adresse** des
   Geräts, **API-Port** `6053`. Den API-Schlüssel leer lassen. Das Gerät **nicht** bei den Tablets eintragen: das ist
   die Web-App für Browser, nicht diese App.
2. Speichern. Auf der Systemseite der App steht unter „Verbunden“ dann
   „ioBroker.satellite-display satellite-display.0“.
3. Reiter **Kacheln**: Gerät und Seite wählen, Kacheln anlegen, speichern. Von der Uhr nach links wischen, dort
   erscheinen sie.
4. Bildschirmsperre (optional): Reiter **Satelliten**, „Bildschirmsperre“ und „PIN (4-6 Ziffern)“; im Reiter
   **Authentifizierung** legt „Bildschirm wieder sperren“ fest, wann wieder gesperrt wird.

Seitentitel bleiben leer: der Adapter schickt Satelliten keine. Rückfragen des Adapters (`overlay_ask`) sind
standardmäßig aus, weil der Adapter die Antwort eines Satelliten noch nicht empfangen kann.

## Erste Schritte

1. Die Uhrseite zeigt Uhrzeit, Datum und die Sprechtaste, darunter „Tippen und sprechen“. Steht dort „Kein
   Assistent verbunden“, ist ioBroker.assistant noch nicht verbunden.
2. Aktivierungswort („ioBroker“) und deine Anfrage sagen, oder auf die Sprechtaste tippen und sprechen.
3. Der Bildschirm zeigt „Ich höre zu …“, dann „Einen Moment …“, dann die Antwort, während sie gesprochen wird. Die
   Zeile unten zeigt die Zeiten. Tippen auf den Antworttext beendet die Antwort, „Abbrechen“ beendet jede Phase.
4. Fragt der Assistent nach („… Sag ja oder nein.“), „Ja“ oder „Nein“ sagen oder auf **Ja** / **Nein** tippen.
   Solange das Mikrofon offen ist (nach dem Aktivierungswort, der Sprechtaste und jeder Rückfrage), läuft unten ein
   blauer Balken. Er leert sich bis zu dem Moment, in dem der Assistent aufgibt, wenn niemand spricht („noch 4 s“;
   die letzten zwei Sekunden gelb); sobald du sprichst, zeigt er „Sprache erkannt“ und wie lange du noch reden kannst.
5. Das Verlaufssymbol neben dem Zahnrad auf der Uhrseite öffnet die letzten 5 Anfragen, mit einer Abspieltaste für
   jede Aufnahme.

Der Bildschirm: von der Uhr nach rechts wischen führt zur Seite **System** (Version, Gerät, IP und Port, Laufzeit,
verbundene Adapter, Sprache, **App-Einstellungen**, **Neustart**), nach links zu den Kachelseiten. Ohne Berührung
kehrt der Bildschirm nach einer Minute zur Uhr zurück. Das Mikrofonsymbol oben rechts zeigt den Zustand des
Assistenten.

## Einstellungen

Du öffnest sie auf der Systemseite (**App-Einstellungen**) oder über das Zahnrad auf der Uhrseite und dann das
Zahnrad oben rechts im Startbildschirm.

| Gruppe | Einstellung | Standard | Wirkung |
|---|---|---|---|
| | Sprache | Systemsprache | Systemsprache, Deutsch oder English. „Systemsprache“ heißt: Deutsch auf einem deutschen Gerät, sonst Englisch. Gilt sofort. |
| | Name | Gerätename | Der Name, den die Adapter sehen. Gilt nach einem Neustart des Satelliten. |
| | Aktivierungswort 1, Aktivierungswort 2 | ioBroker, Aus | Die aktiven Aktivierungswörter. |
| | Eigene Aktivierungswörter | keiner | Ein Ordner mit eigenen microWakeWord-Modellen (`.tflite` und `.json`). |
| Anzeige | Helligkeit | wie das System | Helligkeit am Tag, 5–100 %. ioBroker kann sie auch einstellen. |
| | Nachtmodus | aus | Im Ruhezustand gilt die Nachthelligkeit und der Aktivierungston ist aus. Eine Berührung, der Assistent oder ein Timer macht den Bildschirm für 10 s hell. |
| | Nachthelligkeit | 0 % | 0 % = dunkel. |
| | Bildschirm anlassen | Beim Laden | Nie, Beim Laden, Immer; gilt, solange der Satellitenbildschirm angezeigt wird. |
| | Vollbild | aus | Blendet Status- und Navigationsleiste auf dem Satellitenbildschirm aus. Wischen vom Rand zeigt sie. |
| Sprachassistent & Mikrofon | Auf das Aktivierungswort hören | an | Aus: Das Mikrofon ist nur während einer Anfrage an; Anfragen startet die Sprechtaste oder die Assistenten-Taste. Spart Energie (siehe [unten](#ohne-aktivierungswort)). Gilt sofort. |
| | Als digitalen Assistenten anbieten | aus | Die App lässt sich dann als App für den digitalen Assistenten von Android wählen, und die Assistenten-Taste startet eine Anfrage. Darunter zeigen die Einstellungen, ob die App der digitale Assistent ist, und eine Taste **Auswählen**, die die Android-Seite öffnet. Solange die App der digitale Assistent ist, ist der eigene Assistent des Geräts („Hey Google“) aus. |
| | Mikrofonverstärkung | 0 dB | 0–30 dB in Schritten von 3 dB, digital. Verstärkt den Ton, der an den Assistenten geht; das Aktivierungswort bleibt unberührt. |
| | Empfindlichkeit des Aktivierungsworts | Wenig empfindlich | Wenig / Mittel / Sehr empfindlich oder Eigener Schwellwert. |
| | Schwellwert des Aktivierungsworts | 0,90 | Nur bei „Eigener Schwellwert“: niedriger = empfindlicher. |
| | Aufnahmen behalten | an | Behält den Ton der letzten 5 Anfragen im Verlauf. |
| | Anzeigesprache vom Assistenten übernehmen | aus | ioBroker.assistant stellt die Sprache der App auf seine Sprachausgabe. Startet den Satelliten neu. |
| | Rückfragen von satellite-display anzeigen (overlay_ask, experimentell) | aus | Der Adapter kann die Antwort noch nicht empfangen. Startet den Satelliten neu. |
| Start | Mit dem Gerät starten | aus | Startet den Satelliten, wenn die App geöffnet wird und nachdem das Gerät gestartet ist (siehe unten). |
| | Als Startbildschirm anbieten | aus | Die App lässt sich dann als Startbildschirm-App von Android wählen. |
| Töne | Aktivierungston, Eigener Aktivierungston | an | Ton, wenn das Aktivierungswort erkannt wurde. |
| | Timer-Ton wiederholen, Eigener Timer-Ton | an | Der Timer-Ton klingt, bis du „Stop“ sagst oder den Bildschirm berührst. |
| | Fehlerton, Eigener Fehlerton | aus | Ton, wenn eine Anfrage fehlschlägt. |
| Erweitert | Audioverarbeitung | | Mikrofonquelle und Modi, siehe [docs/AUDIO_PROCESSING.md](docs/AUDIO_PROCESSING.md) (englisch). |
| | Port | 6053 | Der Port, auf dem die Adapter sich verbinden. Gilt nach einem Neustart des Satelliten. |
| | Allen SSL-Zertifikaten vertrauen | aus | Erlaubt HTTPS-Verbindungen zu Servern mit nicht vertrauenswürdigen, selbst signierten Zertifikaten. |

### Steuerelemente in ioBroker

ioBroker.assistant zeigt diese Steuerelemente des Geräts unter `assistant.0.satellites.<id>.controls`:

| Steuerelement | Art | Bedeutung |
|---|---|---|
| `microphone_mute` | Schalter | Mikrofon aus (Aktivierungswort und Sprechtaste tun nichts). |
| `wake_sound` | Schalter | Ton, wenn das Aktivierungswort erkannt wurde. |
| `repeat_timer_sound` | Schalter | Timer-Ton wiederholen, bis er gestoppt wird. |
| `night_mode` | Schalter | Nachtmodus wie in den Einstellungen. |
| `display_brightness` | Zahl 5–100 % | Helligkeit am Tag. |
| `display_night_brightness` | Zahl 0–100 % | Nachthelligkeit. |
| `mic_gain` | Zahl 0–30 dB | Mikrofonverstärkung wie in den Einstellungen. |
| `wake_word_sensitivity` | Auswahl | Slightly / Moderately / Very sensitive / Custom. |
| `wake_word_threshold` | Zahl 0,5–0,99 | Der Schwellwert bei „Custom“. |
| `timer_ringing` | Schalter | An, solange ein Timer klingelt; Ausschalten stoppt ihn. |
| `next_timer` | Sensor, s | Sekunden bis zum nächsten Timer, -1 = keiner. |
| `next_timer_name` | Text | Name des nächsten Timers, `-` = keiner. |
| `restart` | Taste | Startet den Satellitendienst neu. |
| `media_title` | Text | Titel in der Wiedergabeleiste. |
| `confirm_answer` | Ereignis | Ein Tippen auf Ja / Nein. |
| `display_language` | Auswahl | Nur vorhanden, solange „Anzeigesprache vom Assistenten übernehmen“ an ist. |

## Wandtablet

1. **Einstellungen → Anzeige → Bildschirm anlassen:** „Beim Laden“ (Standard) für ein Tablet am Ladegerät, sonst
   „Immer“.
2. **Vollbild:** an.
3. **Start → Mit dem Gerät starten:** an. Ab Android 10 kann sich die App nach dem Gerätestart nur mit der
   Berechtigung „Über anderen Apps einblenden“ selbst öffnen; fehlt sie, zeigen die Einstellungen einen Hinweis mit
   **Erlauben**. Ohne die Berechtigung erscheint nach dem Gerätestart die Benachrichtigung „ioBroker Satellite
   starten“; darauf tippen.
4. **Start → Als Startbildschirm anbieten:** an, dann die Home-Taste drücken und ioBroker Satellite und „Immer“
   wählen. Als Startbildschirm-App erscheint sie nach jedem Start von selbst.
5. In den Android-Einstellungen die App von der Akku-Optimierung ausnehmen (der Ort ist je nach Hersteller
   verschieden, meist Apps → ioBroker Satellite → Akku → Nicht eingeschränkt).

## Ohne Aktivierungswort

Um ihr Aktivierungswort zu hören, muss die App das Mikrofon ständig offen halten und die Erkennung auf dem
Hauptprozessor laufen lassen. „Hey Google“ macht dasselbe auf einem eigenen Stromspar-Chip, den nur der Assistent des
Systems nutzen darf. Auf einem Wandtablet am Ladegerät spielt das keine Rolle, auf einem **Handy im Akkubetrieb**
schon. Dafür gibt es:

1. **Einstellungen → Sprachassistent & Mikrofon → Auf das Aktivierungswort hören:** aus. Solange nichts passiert,
   nimmt die App gar nicht auf (die Mikrofonanzeige von Android geht aus). Eine Anfrage startet die Sprechtaste auf
   der Uhrseite, die Assistenten-Taste (unten) oder ioBroker (eine Durchsage, die zurückfragt). Das Mikrofon öffnet
   sich, wenn die Anfrage beginnt, und bleibt offen, bis der Assistent wieder ruht: während er zuhört, nachdenkt und
   antwortet, bei einer Folgefrage und solange ein Timer klingelt. „Stopp“ während einer Antwort oder eines
   klingelnden Timers wirkt also weiter. Die Aktivierungswörter bleiben eingestellt, und ioBroker.assistant sieht sie
   weiterhin. Unter der Sprechtaste steht dann „Nur Tippen – kein Aktivierungswort“.
2. Wahlweise **Als digitalen Assistenten anbieten:** an, dann **Auswählen** und ioBroker Satellite als App für den
   digitalen Assistenten wählen (Android: Einstellungen → Apps → Standard-Apps → App für digitalen Assistenten; die
   Namen unterscheiden sich je nach Hersteller). Danach öffnet die Assistenten-Taste des Geräts die App und startet
   eine Anfrage, als wäre das Aktivierungswort gehört worden. Was die Assistenten-Taste ist, hängt vom Gerät und der
   Android-Version ab: meist langes Drücken auf die Home-Taste oder, bei Gestensteuerung, Wischen aus einer unteren
   Ecke nach oben; manche Geräte bieten auch langes Drücken der Ein-/Aus- oder Seitentaste (oft muss sie dafür erst
   in den Geräteeinstellungen auf den Assistenten gestellt werden). Probiere aus, was dein Gerät bietet.
3. **Die Folge:** Solange ioBroker Satellite der digitale Assistent ist, ist der eigene Assistent des Geräts („Hey
   Google“, Google Assistant oder Gemini) aus. Um ihn zurückzubekommen, ihn wieder als App für den digitalen
   Assistenten wählen.

Läuft der Satellit nicht, wenn du die Assistenten-Taste drückst, startet die App ihn und beginnt die Anfrage, sobald
ioBroker.assistant verbunden ist (sie wartet bis zu 15 Sekunden; sonst bleibt „Kein Assistent verbunden“ stehen). Ist
das Mikrofon stummgeschaltet oder der Bildschirm mit der PIN gesperrt, startet die Assistenten-Taste nichts, und der
Bildschirm zeigt den Grund.

## Energie sparen

Der Satellit hört den ganzen Tag zu: Mikrofon, Erkennung des Aktivierungsworts und WLAN laufen, solange er läuft, auch
bei ausgeschaltetem Bildschirm. Ein Wandtablet gehört ans Ladegerät; ein Handy im Akkubetrieb ist viel schneller leer
als sonst. Was du tun kannst:

- **Die veröffentlichte APK verwenden** (oder einen eigenen Release-Build, siehe [docs/BUILD.md](docs/BUILD.md))
  statt eines Debug-Builds: sie läuft spürbar schneller und protokolliert weniger.
- **Nachtmodus mit Nachthelligkeit 0 %:** solange nichts passiert, ist der Bildschirm schwarz und nichts darauf wird
  aktualisiert; eine Berührung, der Assistent oder ein klingelnder Timer macht ihn für 10 s hell. Auf einem
  OLED-Bildschirm kostet Schwarz fast nichts; ein LCD lässt seine Hintergrundbeleuchtung auf der niedrigsten Stufe an,
  solange der Bildschirm an ist.
- **Bildschirm anlassen:** auf einem Handy „Beim Laden“ (Standard) oder „Nie“. Mit „Nie“ schaltet Android den
  Bildschirm nach seiner üblichen Zeit aus; der Satellit hört weiter zu. Solange der Bildschirm aus ist oder eine andere
  App vorne ist, arbeitet der Satellitenbildschirm gar nicht.
- **Helligkeit:** volle Helligkeit nur, wo sie nötig ist; ioBroker kann sie zu bestimmten Zeiten senken
  (`display_brightness`).
- **Ein Aktivierungswort statt zwei:** jedes aktive Aktivierungswort lässt sein eigenes Erkennungsmodell über den
  Mikrofonton laufen.
- **Ganz ohne Aktivierungswort:** mit **Auf das Aktivierungswort hören** aus laufen Mikrofon, Tonverarbeitung und
  Erkennungsmodelle nur während einer Anfrage (siehe [oben](#ohne-aktivierungswort)). Das spart die ständige
  Tonverarbeitung; wie viel Akku das ausmacht, hängt vom Gerät ab und ist noch nicht gemessen. Schlafen kann das
  Gerät dadurch nicht: Prozessor und WLAN bleiben wach wie bisher, damit die Adapter die App erreichen, die Kacheln
  aktuell bleiben und Durchsagen und Timer weiter funktionieren.
- **Mikrofon aus, wenn es nicht gebraucht wird:** solange `microphone_mute` an ist (oder ioBroker.assistant nicht
  verbunden ist), nimmt die App gar nicht auf. Aktivierungswort, Sprechtaste und Sprache tun dann nichts; die Kacheln
  funktionieren weiter.
- **Akku-Optimierung:** die App muss davon ausgenommen sein, sonst beendet Android den Satelliten nach einer Weile.
  Der Preis: Android kann das Gerät nicht schlafen legen, solange der Satellit läuft (er hält Prozessor und WLAN wach,
  damit die Adapter ihn erreichen). Halte den Satelliten an (**Stopp** im Startbildschirm), wenn du ihn nicht brauchst.

## Fehlersuche

| Problem | Was tun |
|---|---|
| Das Aktivierungswort reagiert, aber nichts wird erkannt. | Handy-Mikrofone sind leiser als die Sprachschwelle, die der Adapter voreinstellt (RMS 250). In der App die **Mikrofonverstärkung** erhöhen (oder `mic_gain` in ioBroker) oder in ioBroker.assistant die **Sprachschwelle** der Gerätezeile senken, z. B. auf 100. Das Adapter-Log zeigt die Pegel. |
| Die Antwort wird nicht abgespielt. | Das Gerät muss den Medien-Server von ioBroker.assistant (Standard-Port 8099) per HTTP erreichen. Firewall des ioBroker-Rechners prüfen. |
| satellite-display schreibt „the firmware has no tile_set, …“ ins Log. | Die App ist ein alter Build, oder der Satellitendienst läuft nicht (in der App auf **Start** tippen). |
| Ein Adapter verbindet sich nicht. | IP-Adresse auf der Systemseite prüfen. Die Adresse darf sich nicht ändern: DHCP-Reservierung einrichten. Gerät und ioBroker müssen im selben Netz sein. Im Adapter weder Schlüssel noch Passwort eintragen. |
| Der Satellit hört nach einiger Zeit auf. | Die Akku-Optimierung von Android beendet den Dienst: App davon ausnehmen. |
| Die App öffnet sich nach einem Neustart des Geräts nicht. | „Mit dem Gerät starten“ braucht die Berechtigung „Über anderen Apps einblenden“ oder die App als Startbildschirm; sonst auf die Benachrichtigung tippen. |
| Eine neuere APK lässt sich nicht installieren. | Sie hat eine andere Signatur (veröffentlichte APK über einer selbst gebauten Debug-APK oder umgekehrt, oder auf einem anderen Rechner gebaut): App zuerst deinstallieren. |
| Ein heruntergeladenes Aktivierungswort erscheint nicht. | Das Gerät muss den Medien-Server von ioBroker.assistant erreichen. Schlägt Download oder Modell fehl, behält die App die bisherige Auswahl. |

## Bekannte Grenzen

- Noch nichts wurde auf echter Hardware getestet.
- Rückfragen von satellite-display (`overlay_ask`) sind standardmäßig aus: der Adapter kann die Antwort eines
  Satelliten nicht empfangen.
- Seitentitel bleiben leer: der Adapter schickt Satelliten keine.
- Die Mikrofonverstärkung ist digital (sie skaliert das aufgenommene Signal), keine Hardware-Verstärkung.
- `timer_ringing` einschalten bewirkt nichts; nur Ausschalten (Stopp) wirkt.
- `display_language` gibt es nur mit der Einstellung „Anzeigesprache vom Assistenten übernehmen“ und nach einem
  Neustart des Satelliten (die Einstellung startet ihn neu).
- Avas Tasker-Anbindung wurde entfernt: ihre Bibliothek steht unter GPL-3.0, diese App unter Apache-2.0.
- Der Knotenname verliert Buchstaben außerhalb von ASCII: aus „Küche Tablet“ wird `k-che-tablet-xxxxxx`. Der
  Anzeigename behält sie.
- Das Verhalten mit Home Assistant nach den Änderungen des Forks ist ungetestet.
- Der Countdown des Zuhör-Balkens verwendet die Zeiten von ioBroker.assistant 1.19.0 (5 s nach dem
  Aktivierungswort, 8 s nach der Sprechtaste und einer Rückfrage, höchstens 12,6 s Aufnahme); der Adapter schickt sie
  nicht mit. „Sprache erkannt“ schätzt die App selbst aus dem Mikrofonpegel; liegt sie falsch, korrigiert sich der
  Balken, wenn die Zeit abläuft und der Adapter noch zuhört.

## Sicherheit

Die ESPHome-Native-API auf Port 6053 ist unverschlüsselt und ohne Passwort, wie bei der fertigen Waveshare-Firmware.
Jeder im selben Netz kann sich verbinden, die Kacheln steuern, die Mikrofon-Pipeline starten und Aktivierungswörter
zum Download anbieten. Nutze die App nur in einem vertrauenswürdigen Heimnetz und leite Port 6053 nie ins Internet
weiter.

## Bauen

Gebaut wird mit Gradle (JDK 17, Android SDK 36, NDK): `./gradlew :app:assembleDebug`. Werkzeuge, Tests,
Versionierung, Signatur und das Übernehmen von Änderungen aus Ava stehen in [docs/BUILD.md](docs/BUILD.md)
(englisch); der Aufbau in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Lizenz und Dank

Apache License 2.0, siehe [LICENSE.md](LICENSE.md). Beruht auf [Ava](https://github.com/brownard/Ava) von brownard.
Die ioBroker-Aktivierungswörter stammen aus
[esphome-waveshare-esp32-s3-audio-va](https://github.com/sadam6752-tech/esphome-waveshare-esp32-s3-audio-va) (MIT),
die Symbole aus [Material Design Icons](https://pictogrammers.com/library/mdi/) (Apache-2.0). Alles Material von
Dritten mit seinen Lizenzen steht in [NOTICE.md](NOTICE.md).
