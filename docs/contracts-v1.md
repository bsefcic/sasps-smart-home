# Contract REST v1 — funcționalități disponibile

Acesta este contractul comun baseline/patterns. Include cererile Sprintului 1 și extensiile pentru Vendor B și mișcare. [Contractul pentru Sprintul 2](contracts-sprint-2.md) descrie scenele imbricate, automatizarea temperaturii și membrii casei, iar [contractul pentru Sprintul 3](contracts-sprint-3.md) descrie arbitrajul automatizărilor contradictorii (`S3-07`).

## Cum pornim serverele

Java 21, Maven Wrapper, Spring Boot 3.5.16. Build din rădăcină: `./mvnw clean verify` (Windows: `.\mvnw.cmd clean verify`).

```sh
java -jar server/target/smart-home-server.jar
java -jar server/target/smart-home-server.jar --smart-home.variant=baseline --server.port=8081
```

Primul server folosește patterns pe 127.0.0.1:8080; al doilea baseline pe 127.0.0.1:8081. Nu schimbăm varianta dintr-un request. Altă valoare de configurare decât baseline/patterns împiedică pornirea. Fiecare proces are o singură casă independentă, în memorie, păstrată între requests și resetată la restart.

## Endpoints și răspunsuri

| Metodă / cale | Input | Succes |
| --- | --- | --- |
| GET /api/v1/health | fără body | 200, `{"status":"UP"}` |
| GET /api/v1/home | fără body | 200, HomeSnapshot |
| POST /api/v1/commands | Command | 200, ExecutionResponse |
| POST /api/v1/scenes/execute | SceneRequest sau [NestedSceneRequest](contracts-sprint-2.md#scene-imbricate) | 200, ExecutionResponse |
| POST /api/v1/sensors/motion | MotionReading | 200, ExecutionResponse |
| POST /api/v1/automation/temperature-mode | [Selecție Confort/Eco](contracts-sprint-2.md#automatizarea-temperaturii) | 200, TemperatureModeResponse |
| POST /api/v1/sensors/temperature | [Citire de temperatură](contracts-sprint-2.md#automatizarea-temperaturii) | 200, ExecutionResponse (0–1 comenzi executate) |
| POST /api/v1/sensors/window | [Senzor de fereastră (`SAFETY`)](contracts-sprint-3.md#1-senzor-de-fereastră-post-apiv1sensorswindow) | 200, ExecutionResponse (0–1 comenzi executate) |
| POST /api/v1/automation/quiet-mode | [Mod liniște (`RESTRICTION`)](contracts-sprint-3.md#2-mod-liniște-post-apiv1automationquiet-mode) | 200, QuietModeResponse |
| GET / POST /api/v1/household/members | [Membrii casei](contracts-sprint-2.md#membrii-casei) (`X-Member`) | 200, MembersResponse |
| GET / PUT / DELETE /api/v1/household/members/{name} | [Membru după nume](contracts-sprint-2.md#membrii-casei) (`X-Member`) | 200, MemberResponse / MembersResponse |
| POST /api/v1/household/owner | [Transfer proprietar](contracts-sprint-2.md#membrii-casei) (`X-Member`) | 200, MembersResponse |

POST folosește Content-Type: application/json. OpenAPI este versionat în `server/src/main/resources/static/openapi.yaml` și servit la `/openapi.yaml`.
Contractul Sprintului 2 descrie și [scenariile imbricate](contracts-sprint-2.md#scene-imbricate) și [endpointurile pentru membrii casei](contracts-sprint-2.md#membrii-casei).

### Comenzi — exact aceste câmpuri

```json
{"type":"set-light-power","deviceId":"living-light","power":true}
```

```json
{"type":"set-target-temperature","deviceId":"living-thermostat","temperature":22.1}
```

- type este unul dintre cele două string-uri de mai sus, case-sensitive.
- deviceId respectă `[a-z][a-z0-9-]{0,63}`. Nu normalizăm și nu facem trim implicit.
- power este JSON boolean, nu string/număr.
- temperature este JSON number finit, între **5.0 și 35.0 inclusiv**, cu pas de **0.1°C**. 22 și 22.0 sunt valide; 22.25 este invalid. Nu rotunjim inputul.
- Toate câmpurile sunt obligatorii și nenule; câmpurile suplimentare sunt respinse, inclusiv temperature pe o comandă de bec. Tipurile nu sunt convertite implicit din string.
- JSON invalid, proprietăți duplicate și tokeni suplimentari după obiect sunt respinși.
- Cererile Java sunt records SetLightPower și SetTargetTemperature; constructorii verifică ID/range/precizie și aruncă IllegalArgumentException pentru valori invalide. Inventarul se verifică în fiecare engine, nu în contracte.

### Scenariu plat

```json
{"name":"leave-home","commands":[{"type":"set-light-power","deviceId":"living-light","power":false},{"type":"set-target-temperature","deviceId":"living-thermostat","temperature":18}]}
```

name este string nenul, neblank, de maximum 64 de unități UTF-16 (String.length), păstrat exact. Pentru forma plată, commands conține **1–50** de comenzi nenule, fără scenarii în interior; forma extinsă cu definiții locale `scenes` și localizare prin `commandPath` este descrisă în [contractul Sprintului 2](contracts-sprint-2.md#scene-imbricate). Nu există registru persistent sau salvare de scenarii între cereri: trimitem cererea și o executăm.

Ordinea este cea din listă; două setări ale aceluiași dispozitiv sunt permise, ultima rămâne în stare. Verificăm întâi forma/valorile tuturor comenzilor la granița HTTP, apoi existența și compatibilitatea dispozitivelor în engine pentru TOATĂ lista, înainte de execuție. Returnăm prima eroare din fiecare etapă, de la stânga la dreapta; o eroare de formă poate preceda o eroare de inventar dintr-o comandă anterioară.

O listă invalidă nu schimbă nimic. S1 nu simulează defecte ale hardware-ului: nu promitem rollback după un efect fizic sau compensări. SceneRequest copiază defensiv lista.

### ExecutionResponse

```json
{
  "ok": true,
  "executedCommands": 1,
  "snapshot": {
    "devices": [
      {"id":"bedroom-thermostat","kind":"thermostat","targetTemperature":20.0},
      {"id":"living-light","kind":"light","power":true},
      {"id":"living-thermostat","kind":"thermostat","targetTemperature":20.0}
    ]
  }
}
```

`executedCommands` este 1 la o comandă sau la o citire de mișcare acceptată și este lungimea listei la un scenariu plat. `snapshot` este starea de după operație, capturată în aceeași secțiune sincronizată. Ambele servere oferă același format.

### Inventarul inițial și HomeSnapshot

Ambele variante pornesc cu dispozitivele de mai jos, ordonate crescător după `id`.

```json
{
  "devices": [
    {"id":"bedroom-thermostat","kind":"thermostat","targetTemperature":20.0},
    {"id":"living-light","kind":"light","power":false},
    {"id":"living-thermostat","kind":"thermostat","targetTemperature":20.0}
  ]
}
```

`living-thermostat` este Vendor A, iar `bedroom-thermostat` este Vendor B. Trimite aceeași comandă `set-target-temperature` cu ID-ul dorit în `deviceId`. Ambele termostate primesc `temperature` și expun `targetTemperature` în Celsius. API-ul nativ al Vendor B stochează valoarea în Fahrenheit (41–95°F, inițial 68°F). Clienții găsesc dispozitivele după `id`, deoarece adăugarea unui dispozitiv modifică pozițiile în lista sortată.

Un bec expune `power`, iar un termostat expune `targetTemperature`. Snapshot-urile sunt records imuabile cu o listă copiată defensiv. Setările identice repetate sunt permise, fără efecte suplimentare.

### Citire de mișcare

```json
{"sensorId":"living-motion","motion":true}
```

Sunt acceptate exact `sensorId` (aceeași sintaxă ca `deviceId`) și `motion` (boolean JSON). Senzorul `living-motion` pornește cu `false`. Trecerea de la `false` la `true` aprinde `living-light`. Un `true` repetat lasă becul în starea curentă. O citire `false` permite o nouă declanșare și lasă becul în starea curentă. Senzorul este adresabil prin endpointul de citire, separat de lista `devices`.

O citire acceptată returnează 200 cu `executedCommands: 1`, inclusiv când becul rămâne în aceeași stare. Un ID de senzor necunoscut întoarce 404 `UNKNOWN_DEVICE`, iar un payload invalid întoarce 400 `INVALID_REQUEST`. Erorile păstrează starea și ultima citire.

## Erori

```json
{"ok":false,"error":{"code":"UNKNOWN_DEVICE","message":"Unknown device: missing"}}
```

La o comandă din scenariu adăugăm `commandIndex` zero-based în error (a doua comandă = 1). La o eroare a întregului body sau la o comandă individuală nu trimitem commandIndex. Erorile nu includ snapshot, executedCommands sau stack trace.

| HTTP | Code | Când |
| --- | --- | --- |
| 400 | INVALID_REQUEST | JSON/shape/tipuri/ID invalid, câmp lipsă/null/suplimentar, duplicate/trailing tokens |
| 400 | INVALID_COMMAND | type string necunoscut |
| 400 | INVALID_SCENE | nume blank/prea lung, commands nu este array sau are 0/>50 elemente |
| 404 | UNKNOWN_DEVICE | ID valid sintactic, inexistent în inventar |
| 404 | NOT_FOUND | endpoint inexistent |
| 422 | INVALID_TEMPERATURE | număr în afara intervalului sau cu precizie peste o zecimală |
| 422 | INCOMPATIBLE_DEVICE | set-target-temperature către bec sau set-light-power către termostat |
| 405 | INVALID_REQUEST | metodă HTTP nepermisă |
| 415 | INVALID_REQUEST | Content-Type neacceptat |
| 500 | INTERNAL_ERROR | eroare neașteptată; mesaj public generic |

Ordinea la comandă: JSON → obiect/type → câmpuri obligatorii/permise → tipuri/ID → temperatură → inventar/compatibilitate → execuție. Codurile și statusurile sunt contractuale; mesajele de validare pot explica eroarea fără să fie parsate de client. Mesajele de inventar sunt generate prin fabricile din CommandResult.

## API Vendor A — decis, nu de proiectat în stories

- VendorALight există deja: constructor String id, Power.ENABLED/DISABLED, setPower(Power), readPower(), id(). Starea inițială DISABLED.
- VendorAThermostat(String id): target inițial **200 deci-grade Celsius**; metode `setTargetDeciCelsius(int)`, `readTargetDeciCelsius()` și `id()`. Acceptă 50–350 inclusiv; în afara intervalului aruncă IllegalArgumentException. Fiecare obiect are stare proprie; fără I/O sau întârzieri.
- În patterns, interfața Thermostat are `id()`, `setTargetTemperature(double)` și `targetTemperature()`. VendorAThermostatAdapter convertește Celsius ↔ deci-grade, fără rotunjirea inputului invalid. Comanda este SetTargetTemperatureCommand.
- În baseline apelăm direct API-ul Vendor A. Nu partajăm engine-ul sau prevalidarea inventarului între variante.

## Concurență și UI viitor

HomeSession serializează accesul la engine pentru comenzi, scenarii și citiri; snapshot-ul răspunsului se capturează sub același lock. Politica este identică pentru ambele variante. Ordinea cererilor concurente nu este garantată; nu există tranzacții între requests sau retry automat. Benchmark-ul principal compară engines direct, separat de HTTP/Spring.

CORS permite implicit origin-urile http://localhost:5173 și http://localhost:3000, metode GET/POST/PUT/DELETE/OPTIONS, headere Content-Type și X-Member, fără credentials. Se configurează prin smart-home.cors.allowed-origins. React nu este implementat și nu este necesar pentru S1–S2. Serverul ascultă implicit numai pe 127.0.0.1; nu include autentificare.
