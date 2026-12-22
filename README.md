# Smart Home — SASPS

Simulator de casă inteligentă în **Java 21 și Spring Boot**, cu două engines echivalente: **baseline** (control direct) și **patterns** (Command, Adapter, Composite, Observer, Strategy, Proxy și Mediator). Spring este o interfață comună peste engines, nu parte din logica de design comparată.

**Nou în echipă?** Începe cu [ghidul de arhitectură și diagramele](docs/architecture.md): explică scopul comparației, structura aplicației, fluxul unei comenzi și diferența dintre starter și ținta S1. Apoi citește [contractul v1](docs/contracts-v1.md) și [taskurile explicate pas cu pas](docs/tasks-sprint-1.md). Contractele sunt deja decise.

## Pornire

Instalează JDK 21 și configurează JAVA_HOME către el. Maven verifică folosirea JDK 21; compilarea țintește Java 21. Maven Wrapper descarcă Maven 3.9.11 și dependențele la prima rulare; Maven nu trebuie instalat separat. Importă pom.xml din rădăcină în IDE și setează Project SDK și language level la 21.

macOS/Linux:

```sh
git clone https://github.com/bsefcic/sasps-smart-home.git
cd sasps-smart-home
./mvnw clean verify
java -jar server/target/smart-home-server.jar
```

Windows PowerShell:

```powershell
git clone https://github.com/bsefcic/sasps-smart-home.git
cd sasps-smart-home
.\mvnw.cmd clean verify
java -jar server/target/smart-home-server.jar
```

Configurația implicită folosește patterns pe http://127.0.0.1:8080. Verifică în browser `/api/v1/health`, `/api/v1/home` sau `/openapi.yaml`.

Pentru baseline, într-un al doilea terminal:

```sh
java -jar server/target/smart-home-server.jar --smart-home.variant=baseline --server.port=8081
```

Fiecare proces păstrează o casă în memorie între requests; restartul resetează starea. Variantele folosesc aceleași endpoint-uri și formate. Configurația cu o variantă necunoscută este respinsă la pornire.

## Exemplu HTTP

```sh
curl -X POST http://127.0.0.1:8080/api/v1/commands -H "Content-Type: application/json" -d '{"type":"set-light-power","deviceId":"living-light","power":true}'
```

Pentru PowerShell poți folosi:

```powershell
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8080/api/v1/commands -ContentType application/json -Body '{"type":"set-light-power","deviceId":"living-light","power":true}'
```

[Exemplele REST S1](docs/http/smart-home.http) și [exemplele REST S2](docs/http/smart-home-sprint-2.http) folosesc aceleași payload-uri JSON ca suita HTTP. Rulează-le în IntelliJ HTTP Client sau VS Code REST Client pe portul 8080 pentru patterns, apoi schimbă `baseUrl` la portul 8081 pentru baseline (sau folosește scriptul [replay-sprint-2.py](docs/http/replay-sprint-2.py)). Erorile 400/403/404/409/422 păstrează starea, iar erorile dintr-o comandă a scenariului includ `commandIndex` (plate) sau `commandPath` (imbricate).

## Ce funcționează acum

- Server Spring Boot 3.5.16, validare strictă a JSON-ului, erori uniforme, selectarea engine-ului și CORS configurat pentru un React local viitor.
- Health, citirea stării, control on/off pentru `living-light` și temperatură pentru termostatele `living-thermostat` (Vendor A) și `bedroom-thermostat` (Vendor B) în ambele variante.
- Citirile pentru `living-motion` pot aprinde becul din living la trecerea de la lipsa mișcării la mișcare.
- Command, Adapter, Composite, Observer, Strategy și Proxy în patterns; API direct în baseline.
- Contracte Java și exemple complete pentru termostat și scenarii, cu teste de validare.
- Simulator VendorAThermostat în Java simplu și adaptorul patterns către interfața Thermostat în Celsius; conectate la engines prin control direct în baseline și Command/Adapter în patterns. Simulatorul pornește la 200 deci-grade Celsius, acceptă 50–350 și păstrează stare independentă per instanță.
- Teste HTTP reale comune pentru ambele engines, inclusiv păstrarea stării și concurență; CI pe JDK 21.

**S1-04 și S1-05 implementate:** control manual și scenarii plate de 1–50 comenzi în ambele engines. Scenariile se validează integral înainte de execuție; ID-urile necunoscute sau incompatibile nu lasă efecte parțiale, iar eroarea include commandIndex. Ordinea este respectată; ultima setare a unui dispozitiv rămâne în stare.

**S2-03 implementat:** scene imbricate cu definiții locale în `scenes` și referințe `scene-ref`, în ambele engines. Parcurgerea este în adâncime, de la stânga la dreapta; o subscenă refolosită se execută la fiecare referință. Referințele lipsă, ciclurile, adâncimea peste 5, peste 50 de comenzi expandate, definițiile inaccesibile și comenzile invalide din subscene sunt respinse fără efecte, cu `commandPath`. Vezi [contractul S2](docs/contracts-sprint-2.md#scene-imbricate).

**S2-05 implementat:** în ambele variante, o citire de 16°C setează termostatul din living la 22°C în Confort și la 18°C în Eco. Modul selectat se păstrează până la următoarea selecție sau până la restart. Vezi [contractul S2](docs/contracts-sprint-2.md#automatizarea-temperaturii) și [exemplele REST](docs/http/smart-home-sprint-2.http).

**S2-10 implementat:** membrii casei se gestionează prin `/api/v1/household/members` și `/api/v1/household/owner`, în ambele engines. Membrul care face cererea se trimite în header-ul `X-Member`; orice membru citește lista, iar doar proprietarul o modifică și transferă rolul `owner`. Fiecare casă are propriii membri, fără Singleton. Vezi [contractul S2](docs/contracts-sprint-2.md#membrii-casei).

**S3-07 implementat:** automatizările contradictorii pe același dispozitiv sunt arbitrate determinist prin priorități (`SAFETY > RESTRICTION > AUTOMATION`): fereastra deschisă (`POST /api/v1/sensors/window`) suprimă încălzirea `Confort`/`Eco` pe `living-thermostat`, iar modul liniște (`POST /api/v1/automation/quiet-mode`) suprimă aprinderea `living-light` la mișcare (`AutomationMediator` în patterns, verificări directe în baseline). Vezi [contractul S3](docs/contracts-sprint-3.md) și [exemplele REST S3](docs/http/smart-home-sprint-3.http).

React nu este implementat și nu este necesar pentru S1–S2. Îl putem conecta ulterior la API; origin-urile implicite permise sunt http://localhost:5173 și http://localhost:3000. Nu sunt necesare hardware, baze de date, Docker sau chei API.

## Module

| Modul | Rol |
| --- | --- |
| shared/contracts | Requests, results și snapshots imuabile, fără Spring/Jackson |
| shared/simulators | API-uri fictive de producători |
| implementations/baseline | Engine cu control direct |
| implementations/patterns | Engine cu patterns justificate |
| server | Spring Boot, HTTP, DI și sincronizarea sesiunii |
| app | Demo CLI opțional din bootstrap-ul Java |
| acceptance-tests | Suită de acceptanță comună și fixtures JSON |
| benchmarks / experiments | Runner-ul LOC, complexitate, diff Git și runtime ([benchmarks/README.md](benchmarks/README.md)); protocol, izolator, grader și pilot AI S2 ([experiments/README.md](experiments/README.md)) |

Structură Java standard: src/main/java, src/test/java și src/test/resources. Nu partajăm logica de execuție/scenarii între engines.

## Experimentul AI final · S3-01 și S3-02

[Promptul original pentru modul de noapte](experiments/final/PROMPT.md) · [Cum repeți experimentul](docs/experiment-ai.md) · [Rezultatele celor 18 rulări](experiments/results/final-summary.md)

## Verificări

Matricea comună pentru ambele engines și limitele guard-ului arhitectural sunt descrise în [docs/testing.md](docs/testing.md).

- `./mvnw clean verify`: compilare strictă, teste, packaging și formatare Java.
- `./mvnw spotless:apply`: formatare automată Java.
- `./mvnw test`: compilare și teste, fără toate verificările verify.

Pe Windows înlocuiește ./mvnw cu `.\mvnw.cmd`. CI verifică și pornirea JAR-ului Spring. Demo-ul vechi rămâne disponibil după build prin `java -jar app/target/smart-home.jar baseline` sau `patterns`; nu este interfața web principală.

## Cum preiei un task

1. Citește [arhitectura](docs/architecture.md), apoi [ghidul complet S1](docs/tasks-sprint-1.md) și issue-ul, inclusiv dependențele.
2. Urmează [CONTRIBUTING.md](CONTRIBUTING.md) și instrucțiunile [AGENTS.md](AGENTS.md), inclusiv cele locale.
3. Implementează specificația fixată; nu mai există taskuri care cer să decideți contractele.
4. Adaugă teste, rulează verificările și deschide un PR pentru minimum două aprobări de la colegi diferiți de autor.

## Documentație

- [Contract v1 pentru API-ul disponibil](docs/contracts-v1.md)
- [Contractul REST pentru Sprintul 2](docs/contracts-sprint-2.md)
- [Contractul REST pentru Sprintul 3 (S3-07)](docs/contracts-sprint-3.md)
- [Taskuri S1 cu pași și rezultate așteptate](docs/tasks-sprint-1.md)
- [Scope](docs/scope.md) și [plan/calendar](docs/plan.md)
- [Demo S2](docs/demo-sprint-2.md), [notă de progres S2](docs/progress-sprint-2.md) și [rezultate Sprint 2](docs/results/sprint-2/loc.json)
- [Arhitectură](docs/architecture.md), [lucru cu AI](docs/ai-workflow.md), [evaluare](docs/evaluation.md)

Comparăm metrici structurale (LOC, complexitate ciclomatică, diff Git), corectitudine, execuție și efort AI. Măsurăm engines direct; latența HTTP/Spring se raportează separat. Pilotul AI S2 (`toggle-light`) este finalizat, iar evaluarea finală S3 folosește workspace-uri izolate pe extensiile rezervate. Nu presupunem că patterns câștigă la toate metricile.
