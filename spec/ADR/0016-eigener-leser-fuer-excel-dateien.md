# ADR 16: Hochgeladene Excel-Dateien liest ein eigener Leser

Status: angenommen (26.12.2026)

## Kontext

Benutzer laden Excel-Dateien hoch: Listen von Prüfungsblöcken (U20) und Bewertungen (U8). Eine
solche Datei kann präpariert sein. Eine Bibliothek, die aus der Datei ein Modell der ganzen
Arbeitsmappe baut, begrenzt dabei weder Zeit noch Speicher: Mit Apache POI (`XSSFWorkbook`) füllte
eine Datei von 3 KB den Speicher, bis die Anwendung niemandem mehr antwortete, und eine von 10 KB
rechnete Stunden. Die Grenze für die entpackte Größe hilft dagegen nicht, denn der Aufwand hing vom
Inhalt ab: von überlappenden Spaltenbereichen oder davon, wie oft die Arbeitsmappe dasselbe
Tabellenblatt nennt.

## Entscheidung

`adapter.excel` liest hochgeladene Dateien selbst. Es entpackt das Archiv bis zur Grenze und liest
nur die Teile, die es braucht: jeden einmal von vorn nach hinten mit dem XML-Parser des JDK, das
Tabellenblatt Zeile für Zeile. Kein Teil wird als Baum gehalten. Zeit und Speicher hängen so nur
von der entpackten Größe ab.

Was sich viele Zellen teilen, zählt für jede Zelle, die es liest. Das gilt vor allem für Texte:
Ihre Länge wird gezählt und begrenzt, bevor mit ihnen gearbeitet wird.

Apache POI rechnet nur noch einzelne Werte um, zum Beispiel eine Zahl in ein Datum. Der Teil von
POI, der Arbeitsmappen liest und schreibt (`poi-ooxml`), gehört nur noch zu den Tests.

**Nicht gewählt:**

- **Die Ereignis-Schnittstelle von POI (`XSSFReader`):** Sie liest das Tabellenblatt Zeile für
  Zeile, öffnet das Archiv aber wie bisher und baut die Formate der Zellen als Baum. Was dieser
  Code mit präparierten Dateien kostet, lässt sich nur durch Ausprobieren finden.
- **Bekannte präparierte Formen vorher ablehnen:** Die Ursache bliebe, die nächste Form auch.
- **Die Bibliothek in einem eigenen Prozess mit Grenzen für Zeit und Speicher:** ein weiterer
  Prozess im Container, der gestartet, überwacht und beendet werden muss.
- **Das Lesen nach einer Frist abbrechen:** Die JVM kann einen Thread nicht sicher beenden, und ein
  voller Speicher trifft alle Anfragen, bevor die Frist abläuft.

## Folgen

- Der Leser kennt nur, was die Anwendung braucht: Texte, Zahlen, Wahrheitswerte, Fehlerwerte, die
  gespeicherten Werte von Formeln und die Zahlenformate für Datum und Uhrzeit.
- Er ist strenger als Excel. Zeilen und Zellen müssen in der Datei von oben nach unten und von
  links nach rechts stehen, wie Excel und LibreOffice sie schreiben. Ein Dokumenttyp (DTD) in
  einem Teil macht die Datei unlesbar. Das Format "Strict Open XML" liest er nicht.
- Für jeden Teil gelten die Grenzen, die das JDK seinem XML-Parser vorgibt: höchstens 100 Ebenen,
  200 Attribute je Element und Namen mit 1000 Zeichen. Arbeitsmappen bleiben weit darunter. Die
  Grenzen für Entitäten sind dagegen auf die entpackte Größe angehoben: Der Parser zählt auch
  jedes `&amp;` und `&lt;` als Entität, und davon darf ein Text beliebig viele enthalten.
- Die Tests schreiben ihre Dateien mit POI oder als Text. Ob Dateien aus Excel und LibreOffice
  richtig gelesen werden, wird deshalb zusätzlich von Hand geprüft.
- Jeder weitere Leser, zuerst der für Bewertungen (U8), öffnet Dateien mit derselben Funktion
  ([architecture.md, Abschnitt 5.2.6](../architecture.md#526-adapterexcel-und-adapterweb)) und
  zählt Texte, bevor er mit ihnen arbeitet.
- Schreibt die Anwendung später selbst Excel-Dateien, zum Beispiel eine Vorlage, darf sie dafür
  `poi-ooxml` wieder verwenden: Was sie schreibt, bestimmt sie selbst.
