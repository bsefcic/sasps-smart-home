# Contract REST pentru Sprintul 2

Baseline și Patterns acceptă aceleași cereri și întorc aceleași răspunsuri. Păstrăm prefixul `/api/v1`, cererile din Sprintul 1 și semantica scenariilor plate din [PR #21](https://github.com/bsefcic/sasps-smart-home/pull/21).

| Funcție | Stadiu | Referință |
| --- | --- | --- |
| Termostat Vendor B | Implementat în PR #27 | [Contract v1](contracts-v1.md#inventarul-inițial-și-homesnapshot) |
| Citiri de mișcare | Implementat în PR #25 | [Contract v1](contracts-v1.md#citire-de-mișcare) |
| Scene imbricate | Implementat în S2-03 | [Scene imbricate](#scene-imbricate) |
| Citiri de temperatură și moduri Confort/Eco | Implementat în S2-05 | [Automatizarea temperaturii](#automatizarea-temperaturii) |
| Membrii casei și permisiuni pe roluri | Implementat în S2-10 | [Membrii casei](#membrii-casei) |

[`/openapi.yaml`](../server/src/main/resources/static/openapi.yaml) descrie API-ul disponibil, inclusiv scenele imbricate, automatizarea temperaturii și gestionarea membrilor casei. [OpenAPI pentru Sprintul 2](openapi-sprint-2.yaml) descrie aceleași operații și include direct exemplele de payload pentru automatizarea temperaturii. [Cererile REST de bază](http/smart-home.http) și [cererile pentru S2-03, S2-05 și S2-10](http/smart-home-sprint-2.http) se folosesc cu aceleași date pentru ambele variante.

## Vendor B

Inventarul inițial include `bedroom-thermostat` la 20,0°C. [PR #27](https://github.com/bsefcic/sasps-smart-home/pull/27) folosește acest ID în câmpul existent `deviceId`. Comanda și starea publică rămân în Celsius.

```json
{"type":"set-target-temperature","deviceId":"bedroom-thermostat","temperature":22.1}
```

Trimisă la `POST /api/v1/commands`, comanda întoarce 200 cu `executedCommands: 1` și actualizează numai `targetTemperature` al termostatului ales. Aceeași comandă se poate folosi într-un scenariu. O valoare de 22,25°C întoarce 422 `INVALID_TEMPERATURE`, iar o comandă `set-light-power` adresată termostatului întoarce 422 `INCOMPATIBLE_DEVICE`.

## Scene imbricate

`POST /api/v1/scenes/execute` acceptă în continuare forma plată `{name, commands}`. Forma extinsă are exact câmpurile `name`, `commands` și `scenes`. Prezența câmpului `scenes` selectează forma extinsă. `name` rămâne eticheta de cel mult 64 de unități UTF-16. `scenes` este un obiect cu 0–50 de definiții, indexate după ID. Fiecare definiție are exact câmpul `commands`. ID-urile respectă sintaxa `[a-z][a-z0-9-]{0,63}`.

Fiecare listă `commands` conține 1–50 de elemente. Un element este o comandă obișnuită sau o referință cu exact două câmpuri, `{"type":"scene-ref","sceneId":"warm"}`. Referințele se rezolvă numai în `scenes` din aceeași cerere. Pot indica definiții declarate mai jos în JSON. Fiecare definiție trebuie să fie accesibilă de la rădăcină, iar `name` nu introduce o definiție implicită.

```json
{
  "name": "evening",
  "commands": [
    {"type":"scene-ref","sceneId":"warm"},
    {"type":"set-target-temperature","deviceId":"bedroom-thermostat","temperature":18},
    {"type":"scene-ref","sceneId":"warm"}
  ],
  "scenes": {
    "warm": {"commands":[{"type":"scene-ref","sceneId":"bedroom"}]},
    "bedroom": {"commands":[{"type":"set-target-temperature","deviceId":"bedroom-thermostat","temperature":22.1}]}
  }
}
```

Parcurgerea este în adâncime, de la stânga la dreapta. Fiecare referință execută din nou subscena la poziția ei. Exemplul aplică pe rând 22,1°C, 18°C și 22,1°C. Răspunsul este 200 cu `executedCommands: 3`, iar snapshot-ul final arată 22,1°C la `bedroom-thermostat`.

### Limite și validare

- Adâncimea maximă este 5, cu rădăcina la nivelul 1. O referință adaugă un nivel. O comandă obișnuită se execută la nivelul scenei sale.
- După expandare se acceptă maximum 50 de comenzi obișnuite. Fiecare apariție contează, inclusiv când aceeași subscenă este reutilizată. Referințele nu se adaugă la `executedCommands`.
- Mai întâi se validează JSON-ul și structura rădăcinii, a registrului și a listelor. Apoi se parcurg elementele în ordinea de execuție, verificând forma și valorile comenzilor, rezolvarea referințelor și limitele. La o referință se verifică existența, apoi ciclul, apoi adâncimea. Se verifică apoi că toate definițiile sunt accesibile. La final se validează inventarul și compatibilitatea dispozitivelor în ordinea expandată.
- Un ciclu apare când o referință duce la o scenă aflată deja pe traseul activ. Regula prinde atât autoreferințele, cât și ciclurile indirecte. Două referințe către aceeași scenă pe trasee distincte sunt valide.
- Prima eroare din fiecare etapă oprește validarea, fără a aplica vreo comandă. Prima eroare de structură fără localizare este suficientă dacă mai multe liste au structură invalidă.

| HTTP | Cod | Condiție |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | JSON invalid, câmpuri sau tipuri invalide, ID cu sintaxă invalidă |
| 400 | `INVALID_SCENE` | Nume blank sau prea lung, listă de comenzi invalidă, peste 50 de definiții ori definiție inaccesibilă |
| 400 | `INVALID_COMMAND` | Tip de comandă necunoscut |
| 400 | `UNKNOWN_SCENE` | ID valid sintactic, fără definiție în cerere |
| 400 | `SCENE_CYCLE` | Referință către o scenă activă |
| 400 | `SCENE_LIMIT_EXCEEDED` | Referință care ar intra la nivelul 6 sau a 51-a comandă expandată |
| 404 | `UNKNOWN_DEVICE` | Dispozitiv de comandă necunoscut |
| 422 | `INVALID_TEMPERATURE` | Temperatură de comandă în afara intervalului sau cu precizie invalidă |
| 422 | `INCOMPATIBLE_DEVICE` | Comandă incompatibilă cu dispozitivul ales |

Erorile la un element al formei extinse includ `error.commandPath`, o listă de indici de la zero. Primul index este din lista rădăcinii. Fiecare index intermediar indică o referință, iar ultimul indică elementul care a produs eroarea. La o eroare a întregii cereri, inclusiv a unei liste de definiție înainte de expandare, `commandPath` lipsește. Forma plată continuă să folosească `commandIndex`. Cele două câmpuri nu apar împreună.

Dacă ultima comandă din definiția `bedroom` a exemplului are `temperature: 22.25`, prima apariție produce următorul răspuns 422. Intervalul și precizia se validează înainte de verificarea inventarului.

```json
{"ok":false,"error":{"code":"INVALID_TEMPERATURE","message":"temperature must be 5–35 Celsius in steps of 0.1","commandPath":[0,0,0]}}
```

Codul, statusul și localizarea sunt contractuale. Mesajele sunt informative.

## Automatizarea temperaturii

| Metodă și cale | Cerere | Răspuns 200 |
| --- | --- | --- |
| `POST /api/v1/automation/temperature-mode` | `{"mode":"comfort"}` sau `{"mode":"eco"}` | `{"ok":true,"mode":"comfort"}` sau `{"ok":true,"mode":"eco"}` |
| `POST /api/v1/sensors/temperature` | `{"sensorId":"living-temperature","temperature":16.0}` | `{ok, executedCommands, snapshot}` |

Modul inițial este `comfort`. Selectarea unui mod se păstrează în sesiunea casei până la următoarea selecție sau până la restart. Selectarea nu schimbă temperatura țintă. La pornire, ambele termostate au ținta de 20,0°C, iar `living-temperature` nu are o citire anterioară. Senzorul este adresabil prin endpointul de citire și nu apare în `devices`.

Fiecare citire acceptată, inclusiv cea repetată, aplică politica modului activ pentru `living-thermostat`. Citirile și comenzile folosesc aceleași limite: numere JSON finite, în Celsius, între 5,0 și 35,0 inclusiv, în pași de 0,1°C. API-ul validează valoarea zecimală exactă înainte de conversia la `double`.

| Mod | Citire sub prag | Citire egală cu pragul sau mai mare |
| --- | --- | --- |
| Confort (`comfort`) | Sub 21,0°C, setează ținta la 22,0°C | De la 21,0°C, păstrează ținta curentă |
| Eco (`eco`) | Sub 17,0°C, setează ținta la 18,0°C | De la 17,0°C, păstrează ținta curentă |

Când politica setează ținta, folosește comanda existentă `set-target-temperature` și răspunsul are `executedCommands: 1`, inclusiv când ținta avea deja acea valoare. Când politica păstrează ținta, răspunsul are `executedCommands: 0`. `snapshot` este starea imediat după citire, capturată sub lock. Citirile nu schimbă `bedroom-thermostat` și nu declanșează regula de mișcare. Citirile de mișcare și controlul manual își păstrează comportamentul.

De exemplu, pentru 16,0°C în modul `eco` răspunsul este 200 cu următorul snapshot, dacă restul inventarului este în starea inițială.

```json
{
  "ok": true,
  "executedCommands": 1,
  "snapshot": {
    "devices": [
      {"id":"bedroom-thermostat","kind":"thermostat","targetTemperature":20.0},
      {"id":"living-light","kind":"light","power":false},
      {"id":"living-thermostat","kind":"thermostat","targetTemperature":18.0}
    ]
  }
}
```

Aceeași citire în `comfort` întoarce 200 și ținta de 22,0°C. O citire de 17,0°C în `eco` întoarce 200 cu `executedCommands: 0` și păstrează ținta de 18,0°C stabilită mai sus.

| HTTP | Cod | Condiție |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | Mod necunoscut, câmp lipsă, nul sau suplimentar, tip greșit, JSON sau ID invalid |
| 404 | `UNKNOWN_DEVICE` | ID de senzor valid sintactic, dar necunoscut |
| 422 | `INVALID_TEMPERATURE` | Număr în afara intervalului sau cu precizie mai mare de o zecimală |

Se validează JSON-ul, câmpurile și tipurile, apoi valoarea temperaturii și existența senzorului. De exemplu, `{"sensorId":"living-temperature","temperature":"16.0"}` întoarce 400 `INVALID_REQUEST`. O cerere respinsă păstrează modul și starea casei. Toate cererile POST folosesc `Content-Type: application/json`, conform contractului v1.

## Membrii casei

Fiecare casă are propria listă de membri, ca și dispozitivele. Nu există stare globală: două case sau două procese nu își împart membrii, iar un restart revine la lista inițială. Lista inițială, în ordinea adăugării, este `ana` (`owner`), `mihai` (`adult`) și `ioana` (`child`).

| Metodă și cale | Cerere | Răspuns 200 | Permis pentru |
| --- | --- | --- | --- |
| `GET /api/v1/household/members` | — | `{ok, members}` | orice membru |
| `GET /api/v1/household/members/{name}` | — | `{ok, member}` | orice membru |
| `POST /api/v1/household/members` | `{"name":"radu","role":"child"}` | `{ok, members}` | proprietar |
| `PUT /api/v1/household/members/{name}` | `{"role":"adult"}` | `{ok, members}` | proprietar |
| `DELETE /api/v1/household/members/{name}` | — | `{ok, members}` | proprietar |
| `POST /api/v1/household/owner` | `{"name":"mihai"}` | `{ok, members}` | proprietar |

`members` este lista completă după operație, în ordinea adăugării. Schimbarea rolului păstrează poziția, iar un membru șters și adăugat din nou ajunge la final. Un membru are forma `{"name":"ana","role":"owner"}`. Rolurile sunt exact `owner`, `adult` și `child`.

```json
{"ok":true,"members":[{"name":"ana","role":"owner"},{"name":"mihai","role":"adult"},{"name":"ioana","role":"child"}]}
```

### Identificarea membrului

Membrul care face cererea se transmite în header-ul `X-Member`, obligatoriu pe endpointurile de membri și ignorat pe celelalte. Header-ul identifică membrul în simulare și nu reprezintă autentificare.

Numele membrilor, din header, din cale sau din body, respectă sintaxa `[A-Za-z][A-Za-z0-9]{0,63}`. Comparația nu ține cont de litere mari și mici, iar numele se păstrează și se întorc cu litere mici: `Radu2` devine `radu2`.

### Reguli și validare

- Casa are mereu exact un proprietar. Rolul `owner` nu se poate da prin adăugare sau prin schimbarea rolului, ci numai prin transfer. Proprietarul nu poate fi șters și nu își poate schimba rolul.
- Transferul face din membrul ales proprietar, iar fostul proprietar devine `adult`. Transferul către proprietarul curent nu schimbă nimic și întoarce 200.
- Se validează mai întâi header-ul, numele din cale, JSON-ul, câmpurile, tipurile și rolurile. Apoi se verifică permisiunea membrului din header. La final se aplică regulile listei, în ordinea din tabelul de mai jos pentru fiecare operație.
- Un nume care nu este membru și un membru fără rolul necesar primesc același răspuns 403, ca să nu se afle cine face parte din casă.
- O cerere respinsă nu schimbă lista.

| HTTP | Cod | Condiție |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | `X-Member` lipsă, nume cu sintaxă invalidă, JSON invalid, câmp lipsă, nul sau suplimentar, tip greșit, rol necunoscut |
| 403 | `ACCESS_DENIED` | Membrul din header nu face parte din casă sau nu are rolul necesar |
| 409 | `OWNER_CONSTRAINT` | Adăugare sau schimbare cu rolul `owner`; schimbarea rolului sau ștergerea proprietarului |
| 409 | `MEMBER_EXISTS` | Adăugarea unui nume deja existent |
| 404 | `UNKNOWN_MEMBER` | Citirea, schimbarea, ștergerea sau transferul către un nume care nu este membru |

Regulile listei se verifică în această ordine: la adăugare, `OWNER_CONSTRAINT`, apoi `MEMBER_EXISTS`; la schimbarea rolului, rolul `owner` cerut, apoi ținta care este proprietar, apoi `UNKNOWN_MEMBER`; la ștergere, ținta care este proprietar, apoi `UNKNOWN_MEMBER`.

De exemplu, `PUT /api/v1/household/members/ioana` cu `X-Member: mihai` și `{"role":"adult"}` întoarce 403, iar aceeași cerere cu `X-Member: ana` întoarce 200 cu `ioana` ca `adult`, pe aceeași poziție.

```json
{"ok":false,"error":{"code":"ACCESS_DENIED","message":"Access denied for mihai"}}
```

Codul și statusul sunt contractuale. Mesajele sunt informative.
