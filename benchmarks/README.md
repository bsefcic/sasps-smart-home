# Benchmark-uri

Output-ul temporar este ignorat în `output/`.

Rularea măsoară, pentru ambele engines (`baseline` și `patterns`):

- **LOC** (`loc`): numărul de linii de cod din `implementations/baseline`, `implementations/patterns` și `shared/*`, adică linii fizice din fișierele `.java` care conțin cod în afara comentariilor. Liniile goale și cele doar cu comentarii nu se numără.
- **Complexitatea ciclomatică** (`complexity`): complexitatea McCabe pentru fiecare metodă, pe aceleași categorii ca LOC. Se raportează numărul de metode, totalul, media, mediana, maximul, distribuția (câte metode au fiecare valoare de complexitate) și cele mai complexe 5 metode. Distribuția și top 5 apar doar în JSON, consola rămâne concisă.
- **Diff-ul din Git** (`diff`): fișierele modificate, adăugate și șterse, plus liniile adăugate și șterse, pe aceleași categorii ca LOC, plus, înainte și după (cu diferența): LOC, numărul de metode, complexitatea medie și maximă pe metodă. `diff <commit>` compară commitul cu primul său părinte (de exemplu, commitul unei extensii din S2 cu `main` de dinainte). `diff` fără commit compară directorul de lucru, inclusiv modificările necomise și fișierele noi, cu punctul de ramificare din `main`. Nu rulează implicit.
- **Timpul de execuție** (`runtime`): durata apelurilor directe către engine, pentru patru workloads. Pentru fiecare se raportează timpii bruți ai fiecărei runde, mediana, minimul și maximul (ms), plus mediana per pas (ns/comandă, ns/scenă sau ns/ciclu).

## Workloads

| Workload | Un pas | Ce rulează |
| --- | --- | --- |
| `light-toggle` | comandă | `SetLightPower` pe `living-light`, alternativ aprins/stins |
| `thermostat` | comandă | `SetTargetTemperature` pe `living-thermostat` (Vendor A), alternativ 20,5 / 21,5 °C |
| `scene` | scenă | scene plate `arrive-home` / `leave-home` (lumină + temperatură), alternativ |
| `cycle` | ciclu de 9 operații | operatiile descrise mai jos |

Un ciclu `cycle` rulează, în ordine:

1. `SetTargetTemperature` pe `bedroom-thermostat` (Vendor B), 22,1 °C.
2. Citire de mișcare `true` pe `living-motion`: automatizarea aprinde lumina.
3. Citire de mișcare `false`: senzorul se rearmează, lumina rămâne aprinsă.
4. Modul `eco`.
5. Citire de temperatură 16,0 °C: politica Eco setează ținta la 18,0 °C (1 comandă).
6. Modul `comfort`.
7. Citire de 16,0 °C: politica Confort setează ținta la 22,0 °C (1 comandă).
8. Citire de 21,0 °C: politica Confort păstrează ținta (0 comenzi).
9. Scenă imbricată `reset-home`, pe 3 niveluri: stinge lumina și readuce ambele termostate la 20,0 °C (3 comenzi).

## Verificări

Pentru fiecare workload, în această ordine:

1. **Înainte de cronometrare:** fiecare engine rulează secvența verificată pe o instanță nouă. Starea finală trebuie să fie identică între engines. Snapshot-ul comun se salvează în JSON ca `checkedFinalSnapshot`. Dacă o verificare eșuează, rularea se oprește fără să măsoare.
2. **Warm-up:** pe câte o instanță nouă pentru fiecare engine.
3. **Runde:** fiecare rundă folosește instanțe noi (reset între runde), cu ordinea engine-urilor alternată. Se cronometrează doar bucla de pași. După oprirea cronometrului, orice rezultat neașteptat sau o stare finală greșită oprește rularea, deci o rundă invalidă nu este înregistrată.

## Rulare

Toate comenzile se rulează din rădăcina repository-ului. Este nevoie doar de JDK 21; nu trebuie pornit niciun server.

1. Construiește proiectul (compilează, rulează testele, verifică formatarea și creează JAR-ul):

   ```powershell
   .\mvnw.cmd clean verify
   ```

   Pe Linux/macOS: `./mvnw clean verify`.

2. Rulează măsurătorile:

   ```powershell
   java -jar benchmarks/target/smart-home-benchmarks.jar            # loc, complexity, runtime
   java -jar benchmarks/target/smart-home-benchmarks.jar loc        # doar LOC
   java -jar benchmarks/target/smart-home-benchmarks.jar complexity # doar complexitatea
   java -jar benchmarks/target/smart-home-benchmarks.jar runtime    # doar runtime
   java -jar benchmarks/target/smart-home-benchmarks.jar diff e088b4a # diff-ul unui commit
   java -jar benchmarks/target/smart-home-benchmarks.jar diff       # diff-ul față de main
   ```

   Din alt director, adaugă `--root <cale-către-repo>` la final.

3. Rezultatele sunt scrise în `benchmarks/output/results_DDMMYY_HHMMSS/` (ora locală), în câte un fișier per mod (`loc.json`, `complexity.json`, `runtime.json`). Modul `diff` scrie direct în `benchmarks/output/`: `diff_<sha scurt>_<subiectul commitului>.json` pentru un commit (de exemplu `diff_e088b4a_s2-05-regleaza-temperatura-in-modurile-confort-si-eco.json`) și `diff_current.json` pentru directorul de lucru. O nouă rulare a aceluiași diff suprascrie fișierul. Consola afișează un sumar pentru fiecare mod și commit-ul asociat.

## Reproducere

Fiecare raport conține în `provenance`:

- `commitSha`, `commitShaSource` și `commitDirty`: pentru `runtime`, commit-ul încorporat în JAR la build; pentru `loc`, HEAD-ul citit din `.git`;
- `reproduceCommands`: comenzile care refac rularea, de exemplu `git checkout <sha>`, `./mvnw clean verify` și comanda `java -jar` cu aceleași argumente;
- `mavenVersion`, `javaVersion`, `javaVendor`, `javaVmName`, sistemul de operare, arhitectura și numărul de procesoare;
- `arguments` și momentul rulării (`timestampUtc`).

Parametrii (`warmupSteps`, `rounds`, `stepsPerRound`) sunt în `results.config`.

Un rezultat citabil trebuie produs dintr-un build fără modificări necomise (`commitDirty: false`); altfel `git checkout <sha>` nu reface exact codul măsurat. Rebuild-ul este necesar după orice modificare a engine-urilor; altfel JAR-ul măsoară codul vechi.

## Exemplu

Rulare reală din 12 decembrie 2026 (Windows 11, amd64, JDK 21.0.12.1, 20 de procesoare logice), pe branch-ul acestui task, cu modificări necomise (`commitDirty: true`), deci doar ca ilustrare a formatului:

```text
Physical lines in .java files with code outside comments; blank and comment-only lines excluded (not logical LOC).
  baseline      440 lines in    4 files
  patterns      768 lines in   23 files
  shared        452 lines in   26 files
  total        1660 lines in   53 files
Commit: e088b4affadfc2b7f4ea87e6b28927f264282615 (.git)
Running runtime benchmark Config[warmupSteps=200000, rounds=10, stepsPerRound=1000000] ...
light-toggle:
  baseline   median 7.912 ms (min 5.415, max 11.331), 7.9 ns/command
  patterns   median 9.486 ms (min 5.904, max 13.147), 9.5 ns/command
thermostat:
  baseline   median 10.022 ms (min 9.271, max 12.722), 10.0 ns/command
  patterns   median 94.939 ms (min 90.306, max 114.746), 94.9 ns/command
scene:
  baseline   median 17.796 ms (min 17.385, max 21.789), 17.8 ns/scene
  patterns   median 108.806 ms (min 106.137, max 110.072), 108.8 ns/scene
cycle:
  baseline   median 1055.460 ms (min 1030.999, max 1078.698), 1055.5 ns/cycle
  patterns   median 1017.912 ms (min 999.933, max 1034.025), 1017.9 ns/cycle
Commit: e088b4affadfc2b7f4ea87e6b28927f264282615 (build, uncommitted changes)
```

Fragment din `runtime.json` al aceleiași rulări:

```json
"provenance" : {
  "commitSha" : "e088b4affadfc2b7f4ea87e6b28927f264282615",
  "commitShaSource" : "build",
  "commitDirty" : true,
  "reproduceCommands" : [ "git checkout e088b4affadfc2b7f4ea87e6b28927f264282615", "./mvnw clean verify", "java -jar benchmarks/target/smart-home-benchmarks.jar" ],
  "mavenVersion" : "3.9.11",
  "javaVersion" : "21.0.12.1",
  [...]
},
"results" : {
  "config" : { "warmupSteps" : 200000, "rounds" : 10, "stepsPerRound" : 1000000 },
  "workloads" : {
    "cycle" : {
      "stepUnit" : "cycle",
      "checkedFinalSnapshot" : { "devices" : [
        { "id" : "bedroom-thermostat", "kind" : "thermostat", "targetTemperature" : 20.0 },
        { "id" : "living-light", "kind" : "light", "power" : false },
        { "id" : "living-thermostat", "kind" : "thermostat", "targetTemperature" : 20.0 } ] },
      "rounds" : [ { "round" : 1, "order" : [ "baseline", "patterns" ], "ms" : { [...] } }, [...] ],
      "engines" : { "baseline" : { "rawMs" : [ [...] ], "medianMs" : [...], [...] }, [...] }
    }, [...]
  }
}
```


## Fișiere sursă

Cod (`src/main/java/ro/upb/sasps/smarthome/benchmarks/`):

| Fișier | Descriere |
| --- | --- |
| `MetricsMain.java` | Punctul de intrare. Citește argumentele (`loc`, `complexity`, `runtime`, `diff [<commit>]`, `--root`), rulează modurile cerute, afișează sumarul și scrie rapoartele JSON în folderul rulării (pentru `diff`, direct în `benchmarks/output/`). |
| `ComplexityCounter.java` | Calculează complexitatea ciclomatică per metodă cu JavaParser: 1 + `if`, bucle, `catch`, `?:`, `&&`, `\|\|` și etichete `case`. |
| `DiffCounter.java` | Statistica diff-ului din Git pe categoriile LOC: rulează `git diff --name-status` și `--numstat` cu opțiuni fixe și salvează comenzile pentru reproducere. Măsoară LOC și complexitatea pe ambele versiuni, citite direct din Git, fără checkout. |
| `LocCounter.java` | Numără liniile de cod din `implementations/baseline`, `implementations/patterns` și `shared/*` (doar `src/main/java`). Exclude liniile goale și pe cele care conțin doar comentarii. |
| `RuntimeBenchmark.java` | Măsoară timpul de execuție: verificarea dinainte de cronometrare (rezultate și stare finală identică între engines), warm-up, apoi runde pe instanțe noi, cu ordinea engine-urilor alternată. Calculează mediana, minimul și maximul în ms și mediana în ns/pas. |
| `Workload.java` | Interfața unui scenariu de măsurat: bucla de pași (singura parte cronometrată), verificarea dinainte de cronometrare și verificarea stării finale. |
| `LightToggle.java` | Workload: aprinde/stinge alternativ `living-light`; un pas este o comandă. |
| `ThermostatChange.java` | Workload: setează alternativ temperatura țintă la 20.5 și 21.5 °C; un pas este o comandă. |
| `SceneToggle.java` | Workload: execută alternativ scenele `arrive-home` și `leave-home` (lumină + temperatură); un pas este o scenă. |
| `HomeCycle.java` | Workload: ciclul de 9 operații din Sprintul 2 (Vendor B, mișcare, politicile Confort/Eco, scenă imbricată); verifică fiecare operație înainte de cronometrare. |
| `HomeChecks.java` | Verificări comune ale stării casei (lumină, cele două termostate), făcute în afara cronometrării. |
| `Stats.java` | Statistici descriptive pe valorile brute: mediană, minim, maxim. |
| `Provenance.java` | Contextul fiecărui rezultat: commit SHA (din JAR sau din `.git`), comenzile de reproducere, momentul rulării, argumentele, versiunile Maven și JDK, sistemul de operare, arhitectura și numărul de procesoare. |


Teste (`src/test/java/ro/upb/sasps/smarthome/benchmarks/`):

| Fișier | Descriere |
| --- | --- |
| `StatsTest.java` | Verifică mediana pentru un număr impar și par de valori, plus minimul și maximul. |
| `ComplexityCounterTest.java` | Măsoară un fișier Java fictiv, fix, cu valori numărate manual. Verifică `summarize()` pe o categorie goală și pe seturi cu număr impar și par de metode: total, medie, mediană, maxim, distribuție și top 5 (ordinea la egalitate și tăierea la 5). |
| `DiffCounterTest.java` | Grupează pe categorii o ieșire `git diff` fictivă, fixă (modificat, adăugat, redenumit, șters, nou necomis). |
| `LocCounterTest.java` | Numără liniile unui fișier Java fictiv, fix, cu comentarii, linii goale și un string care conține `//`; se așteaptă 6 linii de cod. |
| `HomeCycleTest.java` | Pe ambele engines: ciclul dă rezultatele așteptate, revine în starea inițială și eșuează când o operație nu are efect. |
| `RuntimeBenchmarkTest.java` | Rulează toate workloads cu parametri mici; verifică ordinea alternată și un timp pe rundă. |
| `ProvenanceTest.java` | Verifică comenzile de reproducere, cu și fără commit cunoscut. |
