# NFD Clock

Wecker, Timer, Stoppuhr und Weltuhr für Android, auch ohne Google (GrapheneOS). **Stand:** 0.2, frühe Version.

- Wecker mit Wochentagen oder für einen Tag, Name, Farbe, eigenen Klängen, langsam lauter, Schlummern
- Geht durch Wischen aus, auf Wunsch erst nach ein paar Rechenaufgaben
- Klingelt auch nach einem Neustart, noch bevor das Handy entsperrt ist
- Setzt an Feiertagen von selbst aus, mit NFD Calendar auch in den Ferien. Einmal auslassen geht mit einem Tipp
- Warnt am Abend, wenn morgen früh ein Termin im Kalender steht und kein Wecker gestellt ist
- Mehrere Timer zugleich, mit Namen
- Stoppuhr mit Runden, Weltuhr mit Zeitunterschied
- Widget mit Uhrzeit und den nächsten Weckern
- Sicherung in einen Ordner, als lesbare Datei

Kein Internet, keine Google-Dienste. Aus NFD Calendar liest die App nur, welche Tage frei sind und wann der erste Termin beginnt, und nur, wenn man es erlaubt.

## Installieren

In [Obtainium](https://github.com/ImranR98/Obtainium) die Adresse dieses Repos eintragen: `https://github.com/NFD-Joel/NFD-Clock`

## Für Entwickler

Aufbau und Gestaltung stehen im [Profil der NFD-Apps](https://github.com/NFD-Joel/app-template/blob/main/NFD-APPS.md). Entwickelt wird auf `dev`, jeder Push auf `main` ist ein Release. Die eigenen Klänge erzeugt `scripts/tones.py`.
