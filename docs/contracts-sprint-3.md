# Contract REST pentru Sprintul 3 — Arbitrajul automatizărilor contradictorii (`S3-07`)

Extensie rezultată din feedback-ul de la Review M2 (14 decembrie 2026). Ambele variante (`Baseline` și `Patterns`) implementează același comportament public, sub același prefix `/api/v1` și aceeași sincronizare din `HomeSession`.

## Ierarhia de priorități

```text
SAFETY (3)  >  RESTRICTION (2)  >  AUTOMATION (1)
```

| Conflict | Sursă prioritate mare | Sursă suprimată | Dispozitiv țintă |
| --- | --- | --- | --- |
| Fereastră deschisă vs. încălzire | `living-window` (`SAFETY`) | `living-temperature` (`Confort`/`Eco`, `AUTOMATION`) | `living-thermostat` |
| Mod liniște vs. lumină la mișcare | `quiet-mode` (`RESTRICTION`) | `living-motion` (`AUTOMATION`) | `living-light` |

În `Patterns`, arbitrajul se face prin `AutomationMediator` (o instanță per `PatternsHome`, fără stare globală): fiecare automatizare își înregistrează constrângerile sau trimite intenția (`Command` + `AutomationPriority`). În `Baseline`, aceleași reguli sunt implementate direct prin stări și condiții în `BaselineHome`.

## Endpointuri noi

| Metodă și cale | Cerere | Răspuns 200 |
| --- | --- | --- |
| `POST /api/v1/sensors/window` | `{"sensorId":"living-window","open":true}` | `{ok, executedCommands, snapshot}` |
| `POST /api/v1/automation/quiet-mode` | `{"enabled":true}` | `{"ok":true,"enabled":true}` |

### 1. Senzor de fereastră (`POST /api/v1/sensors/window`)

- `living-window` pornește închis (`open: false`) și nu apare în `HomeSnapshot.devices`.
- Tranziția `false → true`: activează constrângerea `SAFETY` pe `living-thermostat` și setează temperatura țintă la **`10.0°C`** (protecție anti-îngheț). Returnează `200` cu `executedCommands: 1` (chiar dacă ținta era deja `10.0°C`).
- Citirea repetată `open: true` menține constrângerea activă și returnează `200` cu `executedCommands: 0`.
- Cât timp `living-window` este deschisă, orice citire `POST /api/v1/sensors/temperature` (`living-temperature`) este acceptată (`200`), **suprimată** de constrângerea `SAFETY`, returnează `executedCommands: 0` și lasă `living-thermostat` neschimbat (`10.0°C`). `bedroom-thermostat` nu este afectat.
- Tranziția `true → false` (sau `false` repetat) eliberează constrângerea `SAFETY` și returnează `200` cu `executedCommands: 0`. Citirile ulterioare de temperatură reglează din nou normal `living-thermostat` conform modului activ (`comfort`/`eco`).
- Erori: câmp lipsă, null, suplimentar, `open` non-boolean sau `sensorId` invalid → `400 INVALID_REQUEST`; `sensorId` valid sintactic dar necunoscut → `404 UNKNOWN_DEVICE`. Cererile respinse păstrează starea și constrângerile active.

### 2. Mod liniște (`POST /api/v1/automation/quiet-mode`)

- Pornește dezactivat (`enabled: false`). Activarea sau dezactivarea nu modifică imediat starea curentă a becului `living-light`.
- Cât timp `enabled: true`, constrângerea `RESTRICTION` este activă pe `living-light`: citirile `POST /api/v1/sensors/motion` (`living-motion`) sunt în continuare acceptate (`200`, `executedCommands: 1`, conform [contractului v1](contracts-v1.md#citire-de-mișcare)) și actualizează starea senzorului, însă automatizarea de lumină este suprimată, iar `living-light` rămâne neschimbat (`false`).
- La `enabled: false`, constrângerea `RESTRICTION` este eliberată; următoarea tranziție `false → true` a senzorului `living-motion` aprinde normal becul.
- Erori: JSON invalid, câmp lipsă/null/suplimentar sau `enabled` non-boolean → `400 INVALID_REQUEST`, fără modificarea modului activ.

Comenzile manuale (`POST /api/v1/commands`) și scenele (`POST /api/v1/scenes/execute`) își păstrează integral comportamentul anterior.
