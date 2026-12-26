# MBoard

**MBoard ist eine Android-Tastatur. Sie passt sich an die eigene Schreibweise an. Sie schickt nichts ins Internet.**


## Installieren

| | Link |
|---|---|
| **Obtainium** (empfohlen, Updates kommen automatisch) | [In Obtainium hinzufügen](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/martin27222/mboard-official) |
| **APK direkt** (neueste Version) | [MBoard.apk herunterladen](https://github.com/martin27222/mboard-official/releases/latest/download/MBoard.apk) |
| **Echtheit prüfen** mit [AppVerifier](https://github.com/soupslurpr/AppVerifier) | Text unten kopieren und an AppVerifier teilen |

```
io.github.martin27222.mboard
8C:CD:8C:B8:E0:4D:85:3D:15:69:46:66:E2:97:B0:93:26:8D:05:25:AA:7C:20:FF:DE:9A:7C:B6:52:7C:17:E3
```

**Wörterbuch dazu laden** (Link antippen lädt die Datei; danach in MBoard unter Einstellungen → „Wörterbuch“ hinzufügen):
[Deutsch](https://github.com/martin27222/mboard-official/raw/main/dicts/main_de_mboard.dict) ·
[Englisch](https://github.com/martin27222/mboard-official/raw/main/dicts/main_en_mboard.dict) ·
[Spanisch (Lateinamerika)](https://github.com/martin27222/mboard-official/raw/main/dicts/main_es_mboard.dict) ·
[Ungarisch](https://github.com/martin27222/mboard-official/raw/main/dicts/main_hu_mboard.dict) ·
andere Sprachen: [HeliBoard-Wörterbücher](https://codeberg.org/Helium314/aosp-dictionaries)

## Was bringt MBoard?

| Ärger mit normaler Autokorrektur | Mit MBoard |
|---|---|
| Eigene Namen oder Fachwörter werden ständig falsch korrigiert. | MBoard merkt sich oft getippte Wörter und verändert sie nicht. |
| Derselbe Tippfehler muss jedes Mal selbst korrigiert werden. | MBoard erkennt typische eigene Tippfehler schnell, z. B. „udn“ statt „und“. |
| Ein englisches Wort im deutschen Satz wird zu einem deutschen Wort gemacht. | MBoard erkennt die Sprache des Satzes und wählt das passende Wort. |
| Eine zurückgenommene Korrektur erscheint beim nächsten Mal wieder. | MBoard wiederholt zurückgenommene Korrekturen seltener. |
| Wer eine Taste oft daneben trifft, bekommt falsche Buchstaben. | MBoard merkt sich, wo die Finger die Tasten treffen. |
| Lange Formulierungen müssen ausgeschrieben werden. | MBoard ersetzt eigene Kürzel, z. B. „mfg“ → „Mit freundlichen Grüßen“. |

## Warum funktioniert das gut?

MBoard arbeitet nicht mit festen Regeln. Bei jedem Wort prüft das Programm:

1. Welche Wörter kommen infrage? Das Getippte, ähnliche Wörter aus dem Wörterbuch und selbst gelernte Wörter.
2. Wie wahrscheinlich ist jedes Wort? Es zählt, wie oft das Wort vorkommt, ob es zum Satz und zum Wort davor passt und wie leicht der Tippfehler auf der Tastatur passiert.
3. Das wahrscheinlichste Wort wird gewählt. Ist das Getippte selbst am wahrscheinlichsten, bleibt es stehen.

Beispiel: „Tosch“ wird zu „Tisch“, weil „o“ direkt neben „i“ liegt und „Tisch“ ein häufiges Wort ist. Ein Wort, das der Nutzer oft tippt, bleibt dagegen stehen, auch wenn es nicht im Wörterbuch steht.

Alte Gewohnheiten verlieren langsam an Bedeutung, neue setzen sich durch.

## Privatsphäre

- Die App hat **keine Internet-Berechtigung**. Alles Gelernte bleibt auf dem Gerät.
- Gelerntes kann exportiert und wieder eingespielt werden, z. B. beim Handywechsel.
- Jede Funktion lässt sich einzeln ausschalten (Einstellungen → „Persönliche Autokorrektur“).

## Herkunft und Lizenz

- MBoard basiert auf [HeliBoard](https://github.com/Helium314/HeliBoard), einer Weiterentwicklung von OpenBoard und AOSP LatinIME.
- Lizenz: **GPL-3.0** ([LICENSE](LICENSE)), AOSP-Teile Apache-2.0 ([LICENSE-Apache-2.0](LICENSE-Apache-2.0)).
- MBoard ist eine eigene App und kann parallel zu HeliBoard genutzt werden (eigene Paket-ID).
