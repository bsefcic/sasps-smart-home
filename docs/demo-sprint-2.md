# Demo REST — Sprint 2 (Milestone 2), 14 decembrie 2026

Același JAR, două procese: `patterns` pe portul `8080` și `baseline` pe portul `8081`. În 5–6 minute demonstrăm toate funcționalitățile Sprintului 2: termostat Vendor B (°F intern), scene imbricate cu detecție de cicluri și `commandPath`, senzor de mișcare (Observer), moduri de temperatură Confort/Eco (Strategy) și gestionarea membrilor casei cu roluri prin `X-Member` (Proxy, fără Singleton).

Aplicația demonstrată este construită din commitul `a4e2c12d983b7a72649082e9591e257a3e22ffc6`, cu `S2-01`–`S2-08` și `S2-10` integrate pe `main`. [Captura HTTP](results/sprint-2/http.txt) provine din acel build. Scriptul de replay este în [replay-sprint-2.py](http/replay-sprint-2.py), iar cazurile HTTP manuale complete sunt în [smart-home-sprint-2.http](http/smart-home-sprint-2.http).

## Pregătire

Din rădăcina repository-ului, cu JDK 21 activ și porturile `8080` și `8081` libere:

```sh
git rev-parse HEAD
./mvnw clean verify
```

Pe Windows PowerShell folosește `.\mvnw.cmd clean verify`. Pornește cele două servere în două terminale separate, din rădăcina repository-ului:

```sh
java -jar server/target/smart-home-server.jar
```

```sh
java -jar server/target/smart-home-server.jar --smart-home.variant=baseline --server.port=8081
```

Așteaptă pornirea ambelor procese (`GET /api/v1/health` întoarce `200 {"status":"UP"}`). Fiecare proces păstrează în memorie propria casă și propria listă de membri; repornește-le înainte de fiecare repetiție.

## Ordinea demonstrației

Rulează `python3 docs/http/replay-sprint-2.py` (pe Windows, `python docs/http/replay-sprint-2.py` sau `py -3 docs/http/replay-sprint-2.py`). Secvența implicită corespunde [slide-ului 10 din prezentarea M2](https://docs.google.com/presentation/d/1S3x4j_0J5ZgG5x2Zw3xz-Cx2zoNLxvdcdMPQiin0dx0/edit#slide=id.p8), folosește doar biblioteca standard Python, verifică statusurile, payload-urile și păstrarea stării după erori, și compară răspunsurile între variante. Alternativ, poți trimite manual cererile din [smart-home-sprint-2.http](http/smart-home-sprint-2.http) întâi pe `8080`, apoi pe `8081`.

| Pas | Cerere sub `/api/v1` | Rezultat observat pe ambele servere |
| --- | --- | --- |
| Inventar inițial | `GET /home` | `200`, `bedroom-thermostat` `20.0°C`, `living-light` oprit, `living-thermostat` `20.0°C` |
| Vendor B & scenă imbricată (`evening`) | `POST /scenes/execute` | `200`, `executedCommands=3`, subscena `warm → bedroom` reutilizată, `bedroom-thermostat` la `22.1°C` |
| Ciclu direct (`direct-cycle`) | `POST /scenes/execute` | `400 SCENE_CYCLE`, `commandPath=[1, 0]` |
| Verificare stare după ciclu | `GET /home` | `200`, `living-light` rămâne oprit și `bedroom-thermostat` rămâne `22.1°C` (zero efecte parțiale) |
| Mișcare detectată (`Observer`) | `POST /sensors/motion` (`motion=true`, apoi `false`) | `200`, `executedCommands=1`, tranziția `false→true` aprinde `living-light`; `false` rearmează senzorul |
| Mod Eco + citire sub prag (`Strategy`) | `POST /automation/temperature-mode` (`eco`), apoi `POST /sensors/temperature` (`16.0`) | `200`, `executedCommands=1`, `living-thermostat` devine `18.0°C` (`bedroom-thermostat` rămâne `22.1°C`) |
| Citire la prag în Eco | `POST /sensors/temperature` (`17.0`) | `200`, `executedCommands=0`, `living-thermostat` rămâne `18.0°C` |
| Citire membri (`Proxy`) | `GET /household/members` (`X-Member: ioana`) | `200`, lista inițială: `ana` (`owner`), `mihai` (`adult`), `ioana` (`child`) |
| Adăugare neautorizată (`child`) | `POST /household/members` (`X-Member: ioana`) | `403 ACCESS_DENIED`, lista de membri rămâne neschimbată |
| Adăugare autorizată (`owner`) | `POST /household/members` (`X-Member: ana`, `Radu2`) | `200`, `radu2` adăugat la final cu litere mici |
| Stare și membri finali | `GET /home`, `GET /household/members` | `200`, stări și liste identice între `:8080` (`patterns`) și `:8081` (`baseline`) |

În scena `direct-cycle`, prima comandă ar aprinde `living-light`, dar referința următoare intră într-un ciclu `loop → loop`. Validarea completă a scenei înainte de execuție oprește cererea la `[1, 0]` și garantează că nici prima comandă nu se aplică.

Pentru o repetiție completă a tuturor cazurilor din [smart-home-sprint-2.http](http/smart-home-sprint-2.http), pornește procese curate și rulează cu `--extended`:

```sh
python docs/http/replay-sprint-2.py --extended
```

Modul extins verifică în plus: `/health`, modul implicit `comfort` (`16.0°C → 22.0°C` și prag `21.0°C`), referință lipsă (`400 UNKNOWN_SCENE`, `[1]`), ciclu indirect (`400 SCENE_CYCLE`, `[0, 0, 0]`), adâncime 6 (`400 SCENE_LIMIT_EXCEEDED`, `[0, 0, 0, 0, 0]`), depășire 50 de comenzi (`400 SCENE_LIMIT_EXCEEDED`, `[2, 2, 1, 0]`), temperatură invalidă în frunză (`422 INVALID_TEMPERATURE`, `[1, 0, 0]`), erori de validare pe senzori (`400`/`422`/`404`), `X-Member` lipsă (`400`), non-membru (`403`), schimbare de rol (`PUT`), `409 OWNER_CONSTRAINT`, ștergere (`DELETE`) și transfer de proprietate (`POST /household/owner`).

Încheie demonstrația cu [nota de progres Sprint 2](progress-sprint-2.md): harta celor șase șabloane față de `Baseline`, renunțarea la `Singleton`, rezultatele reproductibile `S2-06`/`S2-08` și concluziile pilotului AI `S2-07`. Benchmark-ul rulează separat de demo, fără servere pornite.

**Rezervă pentru prezentare:** [transcript HTTP](results/sprint-2/http.txt), [LOC](results/sprint-2/loc.json), [complexitate ciclomatică](results/sprint-2/complexity.json), [runtime](results/sprint-2/runtime.json) și [diff-urile structurale pe extensiile S2](results/sprint-2/diff-s2-02-vendor-b.json).
