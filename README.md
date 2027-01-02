# MBoard

**MBoard ist eine Android-Tastatur. Sie passt sich extrem an die eigenen Schreibgewohnheiten an. Sie schickt nichts ins Internet.**


## Installieren

| | MBoard (Tastatur) | MBoard Voice (optional) |
|---|---|---|
| **Obtainium** (empfohlen, Updates kommen automatisch) | [In Obtainium hinzufügen](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.martin27222.mboard%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmartin27222%2Fmboard-official%22%2C%22author%22%3A%22martin27222%22%2C%22name%22%3A%22MBoard%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22MBoard%5B.%5Dapk%24%5C%22%7D%22%7D) | [In Obtainium hinzufügen](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.martin27222.mboard.voice%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmartin27222%2Fmboard-official%22%2C%22author%22%3A%22martin27222%22%2C%22name%22%3A%22MBoard%20Voice%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22MBoard-Voice%5C%22%7D%22%7D) |
| **APK direkt** (neueste Version, Updates von Hand) | [MBoard.apk](https://github.com/martin27222/mboard-official/releases/latest/download/MBoard.apk) | [MBoard-Voice.apk](https://github.com/martin27222/mboard-official/releases/latest/download/MBoard-Voice.apk) |
| **QR-Code für Obtainium** (am PC öffnen, mit dem Handy scannen; öffnet Obtainium mit fertigem Eintrag) | [QR-Code zeigen](art/install/qr_obtainium_mboard.svg) | [QR-Code zeigen](art/install/qr_obtainium_voice.svg) |

**Diktieren (Sprache zu Text)** (optional): Enter halten und sprechen; ein Anbieter im Netz oder ein Modell auf dem Handy macht Text daraus.  Dafür gibt es die Zusatz-App „MBoard Voice“, weil die Tastatur bewusst kein Internet-Recht hat: so kann nichts Getipptes das Handy verlassen.  MBoard zeigt den Weg auch selbst: Einstellungen → „Dictation (speech to text)“.

**MBoard schon über Obtainium installiert?**  Ein Release enthält jetzt zwei APKs.  MBoard in Obtainium löschen und über den Link oben neu hinzufügen; die App selbst bleibt installiert.  (Oder von Hand: in Obtainium bei MBoard Einstellungen der App → „APKs nach regulärem Ausdruck filtern“ → `MBoard[.]apk$` eintragen.)

**Echtheit prüfen** mit [AppVerifier](https://github.com/soupslurpr/AppVerifier): Text unten kopieren und an AppVerifier teilen (beide Apps haben denselben Schlüssel).

```
io.github.martin27222.mboard
8C:CD:8C:B8:E0:4D:85:3D:15:69:46:66:E2:97:B0:93:26:8D:05:25:AA:7C:20:FF:DE:9A:7C:B6:52:7C:17:E3
```

```
io.github.martin27222.mboard.voice
8C:CD:8C:B8:E0:4D:85:3D:15:69:46:66:E2:97:B0:93:26:8D:05:25:AA:7C:20:FF:DE:9A:7C:B6:52:7C:17:E3
```

**Große & optimierte Wörterbücher dazu laden** (Link antippen lädt die Datei; danach in MBoard unter Einstellungen → „Wörterbuch“ hinzufügen):
[Deutsch](https://github.com/martin27222/mboard-official/raw/main/dicts/main_de_mboard.dict) ·
[Englisch](https://github.com/martin27222/mboard-official/raw/main/dicts/main_en_mboard.dict) ·
[Spanisch (Lateinamerika)](https://github.com/martin27222/mboard-official/raw/main/dicts/main_es_mboard.dict) ·
[Ungarisch](https://github.com/martin27222/mboard-official/raw/main/dicts/main_hu_mboard.dict) ·
andere Sprachen: [HeliBoard-Wörterbücher](https://codeberg.org/Helium314/aosp-dictionaries)

## 1. MBoard lernt, wie du die Tasten triffst

- **Wo triffst du die Taste im Schnitt?** MBoard merkt sich, wo der Finger jede Taste im Schnitt trifft und wie stark die Treffer streuen (Mittelwert und Standardabweichung).  Hoch- und Querformat getrennt.
- **Welche Taste war davor?** Der Finger trifft je nach Taste davor etwas anders.  Deshalb gilt: je mehr Treffer nach genau dieser Taste vorliegen, desto mehr zählen sie.
- **Welche Taste wolltest du tippen?** MBoard vergleicht den Treffpunkt mit den gelernten Glockenkurven und wählt die Taste, zu der er am besten passt.

**Ergebnis:** Du vertippst dich seltener, und das Tippen fühlt sich viel "smoother" an.

## 2. MBoard hat eine sehr genaue Autokorrektur

| Tippfehler                               | Beispiel (HeliBoard in Klammern)         | HeliBoard korrigiert | MBoard korrigiert |
| ---------------------------------------- | ---------------------------------------- | -------------------- | ----------------- |
| Richtig getippt (bleibt stehen)          |                                          | 100 %                | 100 %             |
| Nachbartaste getroffen                   | „nut“ → „nur“ (bleibt „nut“)             | 89 %                 | 98 %              |
| Buchstabe fehlt                          | „Tich“ → „Tisch“ („Sich“)                | 48 %                 | 78 %              |
| Buchstabe doppelt                        | „Kuuchen“ → „Kuchen“ („Küchen“)          | 80 %                 | 94 %              |
| Buchstaben vertauscht                    | „sher“ → „sehr“ („aber“)                 | 82 %                 | 95 %              |
| Zwei Fehler in einem Wort                | „Teempertur“ → „Temperatur“ (bleibt)     | 14 %                 | 77 %              |
| 3+ Fehler in einem Wort (bei 15% Vertippern) | „Otppukn“ → „Option“ (bleibt) | 11 %                 | 69 %              |
| Umlaut vergessen                         | „ware“ → „wäre“ (bleibt)                 | 76 %                 | 86 %              |
| Großschreibung vergessen                 | „schule“ → „Schule“ (bleibt)             | 89 %                 | 93 %              |
| Leerzeichen vergessen                    | „bittevorsichtig“ → „bitte vorsichtig“ (bleibt) | 81 %                 | 96 %              |
| Buchstabe statt Leertaste                | „dochbschon“ → „doch schon“ („dich schon“) | 74 %                 | 99 %              |
| Leerzeichen und Buchstabe vergessen      | „warfalch“ → „war falsch“ (bleibt)       | 15 %                 | 80 %              |
| Neues Wort, das in keinem Wörterbuch steht, bleibt stehen | „Überraschungstouren“ („Überraschungstüten“) | 59 %                 | 95 %              |
| Tippfehler in so einem neuen Wort        | „Überraschujgstouren“ → „Überraschungstouren“ (bleibt) | 0 %                  | 92 %              |

Gemessen mit denselben Eingaben für beide: Wörter aus 230 deutschen Alltagssätzen mit künstlich eingebauten Tippfehlern (meist 250 je Zeile; Umlaut 29, Großschreibung 56), 600 Wörter aus weiteren Sätzen mit zwei Fehlern und 500 seltene lange Wörter, die für den Test aus dem Wörterbuch entfernt wurden.  Beide Tastaturen frisch installiert, ohne Gelerntes, mit demselben Wörterbuch und derselben Wortsuche (der von HeliBoard; MBoard sucht bei mehreren Fehlern zusätzlich selbst in seinen 20.000 häufigsten Wörtern); HeliBoard mit seinen Standard-Einstellungen.  Die Zeile „3+ Fehler“ stammt aus einer eigenen Messung: Wörter aus echten deutschen Sätzen, jede Taste mit 15 % Fehlerquote, davon 246 Wörter mit 3 oder mehr Fehlern.  Die Zahlen zeigen den Unterschied der beiden Tastaturen, nicht die genaue Trefferquote im Alltag.


## 3. MBoard lernt deine häufig getippten Wörter

Wörter, die du öfter tippst, werden gelernt und bei der Korrektur berücksichtigt.
- Ein Name wie „Kowalczyk“ wird nach Zurücknehmen der Korrektur nicht mehr zu „Kowalski“ geändert.
- Eigene, typische Tippfehler werden schneller erkannt. („ubd“ → „und“)
- Du kannst eigene, feste Kürzel konfigurieren: „mfg“ → „Mit freundlichen Grüßen“.


## Warum funktioniert das gut?

Für jedes mögliche Wort rechnet MBoard zwei Zahlen und multipliziert sie: Wie oft wird das Wort geschrieben, auch nach dem Wort davor?  Und wie wahrscheinlich sind die Tippfehler, die vom gemeinten Wort zum Getippten führen?  Das größte Ergebnis gewinnt (Satz von Bayes).


**Frage 1: Wie wahrscheinlich ist das Wort?**
| Eingang | Beispiel |
|---|---|
| Häufigkeit im Wörterbuch | „Tisch“ ist häufiger als „Tusch“ |
| Eigene, oft getippte Wörter | der eigene Nachname zählt mehr, je öfter er getippt wird |
| Sprache des Satzes, gemischt nach eigenem Anteil | wer zu 85 % deutsch und 15 % englisch schreibt, wird genau so gerechnet; im englischen Satzteil zählt Englisch mehr |
| Wort davor (Wortpaare aus Wörterbuch und eigenem Tippen) | nach „ich“ ist „bin“ wahrscheinlicher als „bon“ |
| Neue Wörter, die zur Sprache passen (Buchstabenfolgen) | „Glumpf“ klingt deutsch, „Xqzt“ nicht |
| Neue Beugungen bekannter Wörter | „Merinoschafe“ bleibt, auch wenn nur „Merinoschaf“ bekannt ist |
| Neue Zusammensetzungen | „Schulvorgänger“ aus „Schul“ + „vorgänger“ |
| Groß- und Kleinschreibung, Satzanfang | „haus“ → „Haus“ |

**Frage 2: Wie wahrscheinlich ist der Tippfehler?**
| Eingang | Beispiel |
|---|---|
| Tipp-Ort auf der Taste (eigener Mittelwert und Streuung je Taste, mit Taste davor) | „b“ ganz links getroffen → „v“ war vielleicht gemeint |
| Eigene Quote je Fehlerart: Nachbartaste, Buchstabe fehlt, zu viel, vertauscht | wer oft Buchstaben vertauscht, bekommt „Tsich“ → „Tisch“ schneller korrigiert |
| Leerzeichen vergessen | „weißnicht“ → „weiß nicht“ |
| Taste neben der Leertaste getroffen | „dunbist“ → „du bist“ |
| Umschreibungen ohne eigene Taste | „ss“ statt „ß“, „ae“ statt „ä“ |
| Akzent oder Umlaut vergessen | „u“ statt „ü“, „e“ statt „é“ |
| Umschalttaste vergessen | „berlin“ → „Berlin“ |
| Eigene typische Tippfehler (Korrektur-Paare) | wer oft „udn“ tippt und korrigiert, bekommt „und“ sofort |
| Zurückgenommene Korrekturen | einmal zurückgenommen, wird es seltener wieder geändert |


**Beispiele: Wie MBoard rechnet**
| Tippfehler | Getippt (mit Wort davor) | HeliBoard macht | MBoard: Platz 1 bis 3 |
|---|---|---|---|
| Nachbartaste | Was „wolken“ | „Wolken“ | **„wollen“ 99,8 %**<br>„Wolken“ 0,1 %<br>„wollten“ 0,1 % |
| Buchstabe fehlt | den „Tich“ | „Tuch“ | **„Tisch“ 94,2 %**<br>„Teich“ 3,4 %<br>„Tuch“ 1,5 % |
| Buchstabe zu viel | den „Kuuchen“ | „Küchen“ | **„Kuchen“ 99,9 %**<br>„Küchen“ 0,1 %<br>„Kuschen“ < 0,1 % |
| Vertauscht | den „Tsich“ | „Teich“ | **„Tisch“ 98,8 %**<br>„Stich“ 0,9 %<br>„Teich“ 0,2 % |
| Zwei Fehler | das „übrriges“ | „Übriges“ | **„übrigens“ 77,8 %**<br>„übriges“ 18,4 %<br>„Übriges“ 3,5 % |
| Umschreibung | einen „grossen“ | „Größen“ | **„großen“ 99,9 %**<br>„großem“ 0,1 %<br>„Großen“ < 0,1 % |
| Leerzeichen vergessen | auf „jedenFall“ | „jedenfalls“ | **„jeden Fall“ 99,9 %**<br>„jedenfalls“ 0,1 %<br>„jedem Fall“ < 0,1 % |
| Buchstabe statt Leertaste | du „dochbschon“ | „dich schon“ | **„doch schon“ 91,8 %**<br>„dich schon“ 8,2 %<br>„dich schön“ 0,1 % |
| Leerzeichen und Buchstabe vergessen | das „nichtmer“ | „nicht er“ | **„nicht mehr“ 98,8 %**<br>„nicht er“ 1,1 %<br>„nicht der“ < 0,1 % |

Das Getippte stehen zu lassen, liegt in allen Fällen unter 0,1 %.  Gerechnet wie in der Messung oben: frisch installiert, gleiches Wörterbuch für beide.  Ausgesuchte Fälle; das Wort davor kann eine Rechnung auch kippen.



**Rechenbeispiel:**
 „Tosch“, das „o“ wurde weit links getroffen, nah am „i“ (Beispielzahlen, gerundet):
| Schritt                          | „Tisch“ gemeint             | „Tosch“ gemeint             | Vorteil          |
| -------------------------------- | --------------------------- | --------------------------- | ---------------- |
| 1. Wahrscheinlichkeit Wort       | 1 : 10.000                  | 1 : 10.000.000              | 1000x „Tisch“    |
| 2. Wahrscheinlichkeit Tippfehler | Vermutlich „i“ gemeint: 33% | Vermutlich „o“ gemeint: 67% | 2x „Tosch“       |
| Ergebnis                         |                             |                             | **500x „Tisch“** |

„Tisch“ ist 500-mal wahrscheinlicher, also wird korrigiert.

## Privatsphäre

- Die App hat **keine Internet-Berechtigung**. Alles Gelernte bleibt auf dem Gerät.
- Nur die Zusatz-App „MBoard Voice“ hat Internet. Sie bekommt nur, was gesprochen wird, nie Getipptes. Mit einem Modell auf dem Handy geht es nach dem einmaligen Laden ganz ohne Internet; nur ein Tipp auf „Style“ schickt den Text an den dafür eingestellten Anbieter.
- Gelerntes kann exportiert und wieder eingespielt werden, z. B. beim Handywechsel.
- Jede Funktion lässt sich einzeln ausschalten (Einstellungen → „Personal autocorrect“).

**Welche App braucht welches Recht?**

| App | Recht | Wofür | Abschalten |
|---|---|---|---|
| MBoard (Tastatur) | Mikrofon | Aufnahme beim Diktieren (Enter halten); Android fragt beim ersten Mal | Android-Einstellungen → Apps → MBoard → Berechtigungen; dann geht nur Diktieren nicht |
| MBoard (Tastatur) | Kontakte (optional) | Namen aus den Kontakten vorschlagen; nur nach Einschalten in den Einstellungen | dort ausschalten oder Recht entziehen |
| MBoard (Tastatur) | Internet | **keins** | – |
| MBoard Voice | Internet | Ton an den Anbieter senden, Text formen („Style“), Modell einmalig laden | Mit Modell auf dem Handy nur zum Laden nötig.  Ein Schalter dafür hängt vom Handy ab (z. B. GrapheneOS: Recht „Netzwerk“), sonst eine Firewall-App |
| MBoard Voice | Mikrofon | **keins**: Voice bekommt den fertigen Ton von der Tastatur | – |

## Herkunft und Lizenz

- MBoard basiert auf [HeliBoard](https://github.com/Helium314/HeliBoard), einer Weiterentwicklung von OpenBoard und AOSP LatinIME.
- Lizenz: **GPL-3.0** ([LICENSE](LICENSE)), AOSP-Teile Apache-2.0 ([LICENSE-Apache-2.0](LICENSE-Apache-2.0)).
- MBoard ist eine eigene App und kann parallel zu HeliBoard genutzt werden (eigene Paket-ID).

<br>

---

---

# English

**MBoard is an Android keyboard. It adapts closely to your own typing habits. It sends nothing to the internet.**

## Install

| | MBoard (keyboard) | MBoard Voice (optional) |
|---|---|---|
| **Obtainium** (recommended, updates arrive automatically) | [Add to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.martin27222.mboard%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmartin27222%2Fmboard-official%22%2C%22author%22%3A%22martin27222%22%2C%22name%22%3A%22MBoard%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22MBoard%5B.%5Dapk%24%5C%22%7D%22%7D) | [Add to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.martin27222.mboard.voice%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmartin27222%2Fmboard-official%22%2C%22author%22%3A%22martin27222%22%2C%22name%22%3A%22MBoard%20Voice%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22MBoard-Voice%5C%22%7D%22%7D) |
| **APK directly** (latest version, manual updates) | [MBoard.apk](https://github.com/martin27222/mboard-official/releases/latest/download/MBoard.apk) | [MBoard-Voice.apk](https://github.com/martin27222/mboard-official/releases/latest/download/MBoard-Voice.apk) |
| **QR code for Obtainium** (open on a PC, scan with the phone; opens Obtainium with the entry ready) | [Show QR code](art/install/qr_obtainium_mboard.svg) | [Show QR code](art/install/qr_obtainium_voice.svg) |

**Dictation (voice to text)** (optional): hold Enter and speak; a provider on the internet or a model on the phone turns it into text.  This needs the companion app "MBoard Voice", because the keyboard deliberately has no internet permission: that way nothing typed can leave the phone.  MBoard also shows the way itself: Settings → "Dictation (speech to text)".

**MBoard already installed via Obtainium?**  A release now contains two APKs.  Remove MBoard in Obtainium and add it again via the link above; the app itself stays installed.  (Or by hand: in Obtainium, for MBoard: app settings → "Filter APKs by regular expression" → enter `MBoard[.]apk$`.)

**Verify authenticity** with [AppVerifier](https://github.com/soupslurpr/AppVerifier): copy the text below and share it to AppVerifier (both apps use the same key).

```
io.github.martin27222.mboard
8C:CD:8C:B8:E0:4D:85:3D:15:69:46:66:E2:97:B0:93:26:8D:05:25:AA:7C:20:FF:DE:9A:7C:B6:52:7C:17:E3
```

```
io.github.martin27222.mboard.voice
8C:CD:8C:B8:E0:4D:85:3D:15:69:46:66:E2:97:B0:93:26:8D:05:25:AA:7C:20:FF:DE:9A:7C:B6:52:7C:17:E3
```

**Load large, optimized dictionaries** (tapping a link downloads the file; then add it in MBoard under Settings → "Dictionaries"):
[German](https://github.com/martin27222/mboard-official/raw/main/dicts/main_de_mboard.dict) ·
[English](https://github.com/martin27222/mboard-official/raw/main/dicts/main_en_mboard.dict) ·
[Spanish (Latin America)](https://github.com/martin27222/mboard-official/raw/main/dicts/main_es_mboard.dict) ·
[Hungarian](https://github.com/martin27222/mboard-official/raw/main/dicts/main_hu_mboard.dict) ·
other languages: [HeliBoard dictionaries](https://codeberg.org/Helium314/aosp-dictionaries)

## 1. MBoard learns how you hit the keys

- **Where do you hit the key on average?** MBoard remembers where your finger hits each key on average and how widely the hits spread (mean and standard deviation).  Portrait and landscape separately.
- **Which key came before?** Your finger hits a key slightly differently depending on the key before.  So the more hits there are after exactly this key, the more they count.
- **Which key did you mean?** MBoard compares the touch point with the learned bell curves and picks the key it fits best.

**Result:** You make fewer typos, and typing feels much "smoother".

## 2. MBoard has a very accurate autocorrect

| Typo | Example (HeliBoard in brackets) | HeliBoard corrects | MBoard corrects |
|---|---|---|---|
| Typed correctly (stays) | | 100% | 100% |
| Neighbouring key hit | “stoll” → “still” (“Stoll”) | 92% | 100% |
| Letter missing | “nither” → “neither” (“mother”) | 39% | 74% |
| Letter doubled | “playeed” → “played” (“players”) | 59% | 84% |
| Letters swapped | “tnoight” → “tonight” (“thought”) | 59% | 89% |
| Two typos in one word | “diffrenet” → “different” (stays) | 3% | 70% |
| 3+ typos in one word (at a 15% typo rate) | “otppukn” → “option” (stays) | 5% | 63% |
| Apostrophe forgotten | “dont” → “don't” (also “don't”) | 45% | 46% |
| Capital letter forgotten | “friday” → “Friday” (also “Friday”) | 100% | 100% |
| Space forgotten | “rightI” → “right I” (“eighth”) | 68% | 94% |
| Letter instead of space bar | “inna” → “in a” (“Inna”) | 32% | 99% |
| Space and letter forgotten | “Wednesdayafternoo” → “Wednesday afternoon” (“Wednesday after no”) | 0% | 73% |
| New word that is in no dictionary stays | “Phonotype” (“Phenotype”) | 74% | 72% |
| Typo in such a new word | “Weatgerproofness” → “Weatherproofness” (stays) | 0% | 53% |

Measured with the same inputs for both: words from 350 English everyday sentences with artificially added typos (mostly 250 per row; apostrophe 71, capital letter 9), 600 words from further sentences with two typos and 500 rare long words that were removed from the dictionary for the test.  Both keyboards freshly installed, without anything learned, each with its own dictionary (HeliBoard: `main_en_US` from the [HeliBoard dictionaries](https://codeberg.org/Helium314/aosp-dictionaries), the same one HeliBoard has built in; MBoard: [English](https://github.com/martin27222/mboard-official/raw/main/dicts/main_en_mboard.dict)) and the same word search (HeliBoard's; with several typos MBoard also searches its 20,000 most frequent words itself); HeliBoard with its default settings.  The row “3+ typos” comes from a separate measurement: words from real English sentences, every key with a 15% typo rate, 156 of them with 3 or more typos.  The numbers show the difference between the two keyboards, not the exact hit rate in everyday use.

## 3. MBoard learns the words you type often

Words you type often are learned and taken into account when correcting.
- A name like “Kowalczyk” is no longer changed to “Kowalski” after you undo the correction.
- Your own typical typos are recognised faster (“adn” → “and”).
- You can set up your own fixed shortcuts: “brb” → “be right back”.

## Why does this work well?

For every possible word, MBoard calculates two numbers and multiplies them: How often is the word written, also after the previous word?  And how likely are the typos that lead from the intended word to what was typed?  The biggest result wins (Bayes' theorem).


**Question 1: How likely is the word?**

| Input | Example |
|---|---|
| Frequency in the dictionary | “time” is more common than “tome” |
| Your own, often typed words | your own surname counts more the more often you type it |
| Language of the sentence, mixed by your own share | if you write 85% English and 15% German, that is exactly how it is calculated; in the German part of a sentence, German counts more |
| Previous word (word pairs from the dictionary and your own typing) | after “I”, “am” is more likely than “an” |
| New words that fit the language (letter sequences) | “blorf” sounds English, “xqzt” does not |
| New forms of known words | “unfriended” stays, even if only “unfriend” is known |
| New compound words | “doomscroll” from “doom” + “scroll” |
| Upper and lower case, start of sentence | “monday” → “Monday” |

**Question 2: How likely is the typo?**

| Input | Example |
|---|---|
| Touch point on the key (your own mean and spread per key, with the key before) | “b” hit far left → “v” was perhaps meant |
| Your own rate per error type: neighbouring key, letter missing, extra, swapped | if you often swap letters, “teh” → “the” gets corrected sooner |
| Space forgotten | “seeyou” → “see you” |
| Key next to the space bar hit | “inna” → “in a” |
| Apostrophe forgotten | “dont” → “don't” |
| Shift key forgotten | “london” → “London” |
| Your own typical typos (correction pairs) | if you often type “adn” and correct it, you get “and” right away |
| Undone corrections | once undone, it is changed less often |


**Examples: How MBoard calculates**

| Typo | Typed (with previous word) | HeliBoard makes | MBoard: places 1 to 3 |
|---|---|---|---|
| Neighbouring key | I “stoll” | “Stoll” | **“still” > 99.9%**<br>“stroll” < 0.1%<br>“Stoll” < 0.1% |
| Letter missing | Me “nither” | “mother” | **“neither” 99.6%**<br>“mother” 0.1%<br>“hither” 0.1% |
| Letter extra | we “playeed” | “players” | **“played” 99.7%**<br>“player” 0.2%<br>“players” 0.1% |
| Swapped | back “tnoight” | “thought” | **“tonight” > 99.9%**<br>“thought” < 0.1%<br>“tonight's” < 0.1% |
| Space forgotten | That “wouldbe” | “would've” | **“would be” 62.5%**<br>“would-be” 35.2%<br>“would've” 1.8% |
| Letter instead of space bar | you “knowntomorrow” | “known tomorrow” | **“know tomorrow” 99.9%**<br>“known tomorrow” 0.1%<br>“knows tomorrow” < 0.1% |
| Space and letter forgotten | on “Wednesdayafternoo” | “Wednesday after no” | **“Wednesday afternoon” > 99.9%**<br>“Wednesdayafternoon” < 0.1%<br>“Wednesday after no” < 0.1% |

Leaving the typed word as it is is below 0.1% in all cases.  Calculated as in the measurement above: freshly installed, each with its own dictionary.  Selected cases; the previous word can also tip a calculation.  Not listed: two typos (HeliBoard almost always leaves them as they are) and a forgotten apostrophe (“Im” becomes “In” with both).



**Worked example:**
 “fosh”, the “o” was hit far left, close to the “i” (example numbers, rounded):

| Step                          | “fish” meant                | “fosh” meant                | Advantage        |
| ----------------------------- | --------------------------- | --------------------------- | ---------------- |
| 1. Probability of the word    | 1 : 10,000                  | 1 : 10,000,000              | 1000x “fish”     |
| 2. Probability of the typo    | Probably “i” meant: 33%     | Probably “o” meant: 67%     | 2x “fosh”        |
| Result                        |                             |                             | **500x “fish”**  |

“fish” is 500 times more likely, so it gets corrected.

## Privacy

- The app has **no internet permission**. Everything it learns stays on the device.
- Only the companion app "MBoard Voice" has internet. It receives only what is spoken, never anything typed. With a model on the phone it works without any internet after the one-time download; only tapping "Style" sends the text to the provider set up for it.
- What it has learned can be exported and imported again, e.g. when switching phones.
- Every feature can be switched off on its own (Settings → "Personal autocorrect").

**Which app needs which permission?**

| App | Permission | What for | Switch off |
|---|---|---|---|
| MBoard (keyboard) | Microphone | Recording for dictation (hold Enter); Android asks the first time | Android settings → Apps → MBoard → Permissions; then only dictation stops working |
| MBoard (keyboard) | Contacts (optional) | Suggest names from contacts; only after switching it on in the settings | switch it off there or revoke the permission |
| MBoard (keyboard) | Internet | **none** | – |
| MBoard Voice | Internet | Send the audio to the provider, shape the text ("Style"), download a model once | With a model on the phone only needed for the download.  A switch for it depends on the phone (e.g. GrapheneOS: permission "Network"), otherwise a firewall app |
| MBoard Voice | Microphone | **none**: Voice gets the finished audio from the keyboard | – |

## Origin and license

- MBoard is based on [HeliBoard](https://github.com/Helium314/HeliBoard), a further development of OpenBoard and AOSP LatinIME.
- License: **GPL-3.0** ([LICENSE](LICENSE)), AOSP parts Apache-2.0 ([LICENSE-Apache-2.0](LICENSE-Apache-2.0)).
- MBoard is a separate app and can be used alongside HeliBoard (own package ID).
