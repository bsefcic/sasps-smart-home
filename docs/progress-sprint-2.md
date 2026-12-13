# Notă de progres — Smart Home, Sprint 2 (Milestone 2)

**Review: 14 decembrie 2026 (săptămâna 12).** Commit verificat pe `main`: `a4e2c12d983b7a72649082e9591e257a3e22ffc6`.

În Sprintul 2 am extins ambele variante (`Baseline` și `Patterns`) sub același contract REST v1/S2 și am livrat infrastructura completă de evaluare empirică și AI. Suita `.\mvnw.cmd clean verify` trece cu **563 de teste** (`0` failures, `0` errors, `0` skipped), iar guard-ul arhitectural `ArchitectureBoundaryTest` confirmă absența dependențelor directe între `baseline`, `patterns`, Spring și Jackson în modulele de domeniu. [Demo-ul REST S2](demo-sprint-2.md) verifică end-to-end răspunsuri și stări identice pe ambele procese pornite din același JAR (`:8080` și `:8081`).

## Arhitectura integrată în Sprintul 2

```mermaid
flowchart LR
    Client["Client REST"] --> Server["Spring: validare JSON/X-Member și HomeSession"]
    Server --> API["SmartHome: contract Java comun"]
    API --> B["BaselineHome: control direct, expandare plată, reguli în Household"]
    API --> P["PatternsHome: Command, Adapter (A/B), Composite, Observer, Strategy, Proxy"]
    B --> V["Simulatoare Vendor A și B"]
    P --> V
```

Toate cele șase șabloane planificate sunt integrate și verificate prin aceleași teste de acceptanță și HTTP ([matricea de testare](testing.md)):

| Șablon | Implementare în `Patterns` | Echivalent în `Baseline` |
| --- | --- | --- |
| **Adapter** | `VendorALightAdapter`, `VendorAThermostatAdapter` (deci-°C) și `VendorBThermostatAdapter` (°F, `S2-02`) traduc la interfețele `Light` / `Thermostat`. | `BaselineHome` apelează direct API-urile `VendorALight`, `VendorAThermostat` și `VendorBThermostat` și face conversiile local. |
| **Command** | `SetLightPowerCommand` și `SetTargetTemperatureCommand` încapsulează execuția și permit reutilizarea între comenzi simple, scene și automatizări. | `BaselineHome` selectează ramura după tipul cererii și apelează direct simulatorul. |
| **Composite** | `SceneCompiler` construiește arborele de `SceneCommand` (`S2-03`), detectează ciclurile pe traseul activ, verifică limitele (adâncime 5 / 50 frunze) și localizează erorile prin `commandPath`. | `BaselineHome.expand(...)` expandează recursiv definițiile într-o listă plată prevalidată înainte de execuție. |
| **Observer** | `MotionSensor` (`S2-04`) și `TemperatureSensor` (`S2-05`) notifică abonații prin `SensorListeners` fără ca senzorii să cunoască acțiunea declanșată. | `BaselineHome.reportMotion` și `reportTemperature` mențin starea senzorului și invocă direct logica de reacție. |
| **Strategy** | `TemperatureAutomation` deleagă decizia către politica activă `Comfort` (<21,0°C → 22,0°C) sau `Eco` (<17,0°C → 18,0°C) (`S2-05`). | `BaselineHome` alege pragul și ținta printr-o ramificare pe `TemperatureMode`. |
| **Proxy** | `HouseholdProxy` verifică rolul din `X-Member` înaintea operațiilor pe `Household` (`S2-10`), fără ca lista de membri să cunoască regulile de autorizare. | `Household` verifică rolul la începutul metodelor sale, apelat din `BaselineHome`. |

**Decizie anti-pattern (eliminarea Singleton).** În `S1-07`, `Household` folosea `Household.INSTANCE` (Singleton). În `S2-10` (PR `#30`) am eliminat complet Singleton-ul: starea globală partajată producea cuplaj ascuns între instanțe `SmartHome`, între teste și între sesiuni independente. Fiecare `BaselineHome` și `PatternsHome` își deține acum propria instanță `Household`.

## Măsurători reproductibile (`S2-06` și `S2-08`)

Măsurătorile oficiale M2 au rulat pe commitul curat `a4e2c12d983b7a72649082e9591e257a3e22ffc6` (`commitDirty: false`) la `2026-12-13T13:05:05Z` (15:05 București), pe Windows 11 (`10.0`, `amd64`, 16 procesoare logice JVM), OpenJDK `21.0.13.1` (Eclipse Adoptium) și Maven `3.9.11`, cu comanda:

```powershell
java -jar benchmarks/target/smart-home-benchmarks.jar
```

Rapoarte brute versionate: [LOC](results/sprint-2/loc.json), [complexitate](results/sprint-2/complexity.json) și [runtime](results/sprint-2/runtime.json).

### 1. Dimensiune și complexitate ciclomatică (Ipoteza H2)

| Măsură | Baseline (S1 → S2) | Patterns (S1 → S2) | Comun (S1 → S2) |
| --- | ---: | ---: | ---: |
| Linii fizice cod producție (LOC) | 233 → **440** | 440 → **768** | 177 → **452** |
| Fișiere `.java` producție | 4 → **4** | 17 → **23** | 14 → **26** |
| Metode analizate (McCabe) | **35** | **83** | **64** |
| Complexitate totală | **85** | **140** | **109** |
| Complexitate medie / mediană | **2,43** / **2,0** | **1,69** / **1,0** | **1,70** / **1,0** |
| Complexitate maximă | **9** (`BaselineHome.expand`) | **6** (`PatternsHome.validate`, `SceneCompiler.compile`) | **7** (`CommandResult.atPath`) |

**Constatare H2.** `Patterns` are cu 74,5% mai multe linii de cod (`768` vs. `440` LOC) și aproape de 6 ori mai multe fișiere (`23` vs. `4`), dar distribuie ramificațiile în metode scurte: complexitatea mediană este `1,0` (vs. `2,0` în `Baseline`), media scade de la `2,43` la `1,69`, iar vârful de complexitate scade de la `9` (`BaselineHome.expand`) la `6`.

### 2. Localizarea schimbărilor pe extensiile S2 (Ipoteza H1)

Extras reproductibil cu `java -jar benchmarks/target/smart-home-benchmarks.jar diff <commit>` (citire directă din Git fără checkout):

| Extensie S2 (PR) | Baseline: mod / add / del (linii) | Patterns: mod / add / del (linii) | Δ LOC / Δ CC max (B vs. P) | Raport |
| --- | --- | --- | --- | --- |
| `S2-04` Observer mișcare (`#25`) | `1 / 0 / 0` (`+19 / -0`) | `1 / 3 / 0` (`+73 / -0`) | `+16 / +0` vs. `+59 / +0` | [diff S2-04](results/sprint-2/diff-s2-04-motion-observer.json) |
| `S2-02` Adapter Vendor B (`#27`) | `1 / 0 / 0` (`+29 / -8`) | `1 / 1 / 0` (`+37 / -0`) | `+19 / +0` vs. `+28 / +0` | [diff S2-02](results/sprint-2/diff-s2-02-vendor-b.json) |
| `S2-03` Composite scene (`#29`) | `1 / 0 / 0` (`+80 / -0`) | `2 / 1 / 0` (`+152 / -2`) | `+77 / +1` vs. `+131 / +0` | [diff S2-03](results/sprint-2/diff-s2-03-nested-scenes.json) |
| `S2-10` Proxy fără Singleton (`#30`) | `2 / 1 / 1` (`+144 / -56`) | `4 / 1 / 1` (`+158 / -83`) | `+80 / +0` vs. `+68 / -2` | [diff S2-10](results/sprint-2/diff-s2-10-household-proxy.json) |
| `S2-05` Strategy Confort/Eco (`#31`) | `1 / 0 / 0` (`+41 / -5`) | `2 / 4 / 0` (`+143 / -16`) | `+31 / +0` vs. `+101 / +0` | [diff S2-05](results/sprint-2/diff-s2-05-temperature-strategy.json) |

**Constatare H1.** Pentru integrarea unui producător nou (`S2-02`), `PatternsHome` s-a modificat cu doar `+4/-0` linii (restul de `33` linii fiind izolate în noul `VendorBThermostatAdapter`), față de `+29/-8` linii direct în `BaselineHome`. Pentru extensiile de comportament (`S2-04`, `S2-05`), `Patterns` adaugă 3–4 clase noi dedicate și păstrează complexitatea maximă nemodificată (iar în `S2-10` o reduce de la `8` la `6`), dar necesită mai multe linii totale decât modificările directe din `BaselineHome`.

### 3. Cost la execuție (Ipoteza H3)

Fiecare workload a rulat cu `warmupSteps = 200.000`, `10` runde × `1.000.000` pași, instanțe resetate între runde și ordine alternată între variante (`checkedFinalSnapshot` identic înaintea cronometrării):

| Workload (`pas`) | Baseline mediană (`ns/pas`) | Baseline interval (`ms`) | Patterns mediană (`ns/pas`) | Patterns interval (`ms`) |
| --- | ---: | ---: | ---: | ---: |
| `light-toggle` (comandă) | **6,78** | 5,63 – 14,98 | **7,18** | 5,92 – 10,17 |
| `thermostat` (comandă) | **11,53** | 10,60 – 13,32 | **87,60** | 85,32 – 95,81 |
| `scene` (scenă plată) | **16,04** | 15,51 – 19,62 | **99,95** | 98,88 – 101,74 |
| `cycle` (9 operații S2) | **866,09** | 844,79 – 876,97 | **857,09** | 830,91 – 984,04 |

**Constatare H3.** Pentru comenzi simple repetitive (`thermostat`, `scene`), `Baseline` rămâne de 6–7,6× mai rapid datorită absenței alocării obiectelor `Command` și delegării prin adaptoare/compilere. Pe ciclul complet S2 de 9 operații (`Vendor B` + `Observer` mișcare + `Eco`/`Confort` + scenă imbricată pe 3 niveluri), medianele sunt practic egale (`866,09` vs. `857,09 ns/ciclu`, cu intervale suprapuse), deoarece costul validărilor contractuale, al căutărilor și al expansiunii scenei imbricate domină diferența de orchestrare. Rezultatele măsoară execuția directă pe JVM fără HTTP/Spring, pe o singură mașină.

## Pilotul AI în workspace-uri izolate (`S2-07`, Ipoteza H4)

Am validat infrastructura de experiment AI ([protocol](../experiments/pilot/PROTOCOL.md), [rezultate CSV](../experiments/results/pilot-summary.csv), [sumar Markdown](../experiments/results/pilot-summary.md)) pe cerința pilot `toggle-light` (distinctă de cele 3 extensii rezervate evaluării finale S3 din [scope](scope.md)), pornind din commitul înghețat `e088b4a` cu grader extern ascuns (`13` teste HTTP + `3` teste Engine + `Spotless`):

| Model (Harness) | Variantă | Teste / Spotless | Durată (1st Edit) | Turns / Tools | Tokeni Total / Output | Prod `+/−` (`Home Δ`) |
| --- | --- | :---: | ---: | :---: | ---: | :---: |
| Google Carbon (Antigravity) | Baseline | `16/16` / OK | `283,0 s` (`120,0 s`) | `18 / 63` | `1,44M / 27,4k` | `+71/-32` (`65`) |
| Google Carbon (Antigravity) | Patterns | `16/16` / OK | `372,0 s` (`166,0 s`) | `23 / 84` | `2,02M / 31,0k` | `+73/-25` (`45`) |
| Claude Opus (Antigravity) | Patterns | `16/16` / FAIL | `211,0 s` (`56,0 s`) | `19 / 28` | `1,63M / 23,5k` | `+78/-25` (`47`) |
| Claude Opus (Antigravity) | Baseline | `16/16` / FAIL | `163,0 s` (`54,0 s`) | `18 / 27` | `1,53M / 17,8k` | `+68/-27` (`67`) |
| GPT 6.2 Sol (Codex) | Baseline | `16/16` / OK | `282,3 s` (`66,5 s`) | `23 / 22` | `1,35M / 10,7k` | `+66/-26` (`66`) |
| GPT 6.2 Sol (Codex) | Patterns | `16/16` / OK | `233,5 s` (`56,2 s`) | `23 / 22` | `1,23M / 7,8k` | `+70/-19` (`47`) |

**Concluzii metodologice pentru Sprintul 3 (`S3-01`, `S3-02`):**
1. **Corectitudine și aderență spontană:** `6/6` rulări au trecut `16/16` teste funcționale externe, iar toate cele 3 modele au creat spontan `ToggleLightCommand` în `Patterns` fără indicii în prompt (`-30%` linii modificate în `PatternsHome`: `45–47` vs. `65–67` în `BaselineHome`).
2. **Separarea corectitudinii de formatare:** Ambele rulări Claude Opus au picat doar verificarea `Spotless`; în `S3-01` vom raporta separat trecerea testelor funcționale și conformitatea de formatare.
3. **Neutralizarea numelor reziduale și comparații pereche în cadrul aceluiași harness:** În Antigravity, costul de navigare peste mai multe fișiere a făcut `Baseline` mai rapid (`Carbon -24%`, `Opus -23%`), în timp ce în Codex `Patterns` a fost cu `17%` mai rapid și a folosit `-27%` tokeni de output. Comparațiile pereche rămân valide în interiorul aceluiași harness; înainte de `S3-02`, vom neutraliza indiciile reziduale de denumire (`BaselineHome` / `PatternsHome`).

## Împărțirea prezentării Milestone 2 (14 decembrie 2026)

- **Diana Tudor** (slide-urile 1–2, demo Strategy, slide 12): evoluția M1 → M2, contractul REST S2 (`#28`), politicile Confort/Eco (`#31`) și planificarea Sprintului 3.
- **Ionuț Hodoroagă** (slide-urile 3 și 6, demo Composite / Observer / Proxy): harta celor 6 șabloane, arhitectura în oglindă, scene imbricate (`#29`), senzori Observer (`#25`) și renunțarea la Singleton în `HouseholdProxy` (`#30`).
- **Vlad Tălmaciu** (slide-urile 4–5): validarea empirică a ipotezelor H1–H3, analiza LOC/complexitate (`S2-08`), diff-ul structural și benchmark-ul `cycle` (`S2-06`, `#32`, `#34`).
- **Bogdan Sefcic** (slide-urile 7–9, demo live `:8080`/`:8081`, slide 11): stadiul integrat pe `main` (`a4e2c12`), Vendor B (`#27`), metodologia și rezultatele pilotului AI `S2-07` (`#33`), execuția `replay-sprint-2.py` și progresul echipei.
