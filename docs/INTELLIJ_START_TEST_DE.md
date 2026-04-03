# GitMC auf 26.1 in IntelliJ starten und testen

## 1) Voraussetzungen
- IntelliJ IDEA (Community oder Ultimate, aktuelle Version)
- JDK 25 installiert
- Internet fuer Gradle-Dependencies (Fabric, ModMenu, Cloth Config)

## 2) Projekt in IntelliJ oeffnen
1. `File -> Open` und den Ordner `GitMC` waehlen.
2. Import als `Gradle` Projekt bestaetigen.
3. In `Settings -> Build, Execution, Deployment -> Build Tools -> Gradle`:
   - `Gradle JVM` auf `JDK 25` setzen.
   - `Build and run using`: `Gradle`
4. In `Settings -> Kotlin` sicherstellen, dass das Projekt die Gradle/Kotlin-Konfiguration verwendet.

## 3) Build ausfuehren (muss gruen sein)
Im Terminal im Projektordner:

```powershell
.\gradlew.bat clean build
```

Erwartung:
- `BUILD SUCCESSFUL`
- Mod-JAR liegt unter `build\libs\`

## 4) Dev-Client starten
Im Terminal:

```powershell
.\gradlew.bat runClient
```

Erwartung in Logs:
- `Loading Minecraft 26.1`
- `gitmc 1.0.0`
- `modmenu 18.0.0-alpha.8`
- `cloth-config 26.1.154`

## 5) ModMenu + Config pruefen
1. Im Hauptmenue `Mods` -> `GitMC` -> `Config`.
2. Es muss der Cloth-Config-Screen aufgehen (Listen/Eintraege fuer Auto Commit, Remote, Input).
3. Werte aendern, speichern, erneut oeffnen und Persistenz pruefen.

## 6) Branch-Wechsel/World-Reload testen (wichtigster Flow)
1. Singleplayer-Welt starten.
2. GitMC GUI oeffnen und `Init` ausfuehren.
3. Commit erstellen (`Update world` oder eigener Text).
4. Branch `feature/test` erstellen.
5. In der Welt sichtbar etwas aendern (z. B. Block setzen) und committen.
6. Zurueck auf `main` checkouten (Branches-Tab oder Command).
7. Erwartung:
   - Es kommt ein Lade-/Progress-Transition (Reconnect in die Welt).
   - Die Welt entspricht sofort dem ausgecheckten Branch/Commit.
   - Kein Fehler `run\\saves\\run\\level.dat`.

## 7) Schnelle Fehlerdiagnose
- Logdatei: `run\\logs\\latest.log`
- Bei Config-Problemen: `config\\gitmc.json`
- Bei Branch-Reconnect-Problemen auf diese Marker achten:
  - `Checkout applied, but automatic world reload failed`
  - `Could not resolve current world id`
