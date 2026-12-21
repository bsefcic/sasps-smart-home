# Cum am testat modul de noapte cu trei agenți AI

Am vrut să vedem cum se descurcă același agent când primește aceeași cerință pe două versiuni ale aplicației. În **A (Baseline)**, logica de control e implementată direct. În **B (Patterns)**, ea folosește șabloane de proiectare. Fiecare agent a primit o singură variantă, cu același nume de modul, `local`.

## Ce le-am cerut agenților

Am folosit [același prompt în engleză](../experiments/final/PROMPT.md) în toate cele 18 sesiuni. Am cerut adăugarea modului `night` în Java și în API-ul HTTP, actualizarea OpenAPI și teste de regresie.

De exemplu, la 18,9 °C, termostatul trebuie să primească o comandă pentru 19,5 °C la fiecare citire, chiar dacă temperatura se repetă. La exact 19 °C nu se trimite comanda. O fereastră deschisă are prioritate. După închidere, încălzirea poate reporni la următoarea citire.

Codul generat a rămas în copiile de experiment. Aplicația din repository nu a primit modul `night`.

## Cum verificăm prioritățile din S3-07

Am pornit de la [regulile de arbitraj deja implementate](contracts-sprint-3.md).
În Patterns, `AutomationMediator` decide dacă o comandă se execută. În Baseline,
`BaselineHome` verifică direct condițiile. Agentul trebuia să extindă logica de
temperatură păstrând prioritatea protecției (`SAFETY`) față de încălzire
(`AUTOMATION`). Două dintre cele șase teste externe verifică acest conflict.

| Test | Scenariu | Rezultat așteptat |
|---|---|---|
| [Java · safetyAndResume](../experiments/final/grader/FinalCoreTest.java) | Deschidem fereastra, alegem `night` și raportăm 5 °C. Închidem fereastra și raportăm 15 °C. | Cu fereastra deschisă, ținta rămâne 10 °C. Închiderea nu pornește încălzirea. La 15 °C se execută o comandă pentru 19,5 °C. |
| [HTTP · windowProtection](../experiments/final/grader/FinalHttpTest.java) | Alegem `night` înainte să deschidem fereastra. Raportăm 16 °C, apoi închidem fereastra și raportăm 19 °C și 16 °C. | Primele două citiri nu trimit comenzi și ținta rămâne 10 °C. Ultima trimite o comandă pentru 19,5 °C. |

[Testele de regresie comune](../acceptance-tests/src/test/java/ro/upb/sasps/smarthome/acceptance/AutomationConflictAcceptanceTest.java)
verifică și că modul liniște blochează aprinderea automată a luminii la mișcare
și că restricțiile unei locuințe nu afectează altă instanță. Aceste verificări
fac parte din buildul Maven. Experimentul măsoară extinderea cu `night`, nu
implementarea de la zero a unui Mediator.

## De ce 18 rulări și nu 6?

Două variante de cod și trei instrumente dau **6 combinații**. Cu o singură încercare pe combinație, fiecare rezultat ar depinde de răspunsul dat de agent într-o singură sesiune. Același agent poate alege altă soluție sau poate petrece mai mult timp investigând codul, chiar dacă primește același prompt.

Am ales minimul cerut în S3-02, trei încercări independente pentru fiecare combinație. Așadar, **2 variante × 3 instrumente × 3 încercări = 18 rulări**. Fiecare ID de la R01 la R18 reprezintă o sesiune nouă, pornită de la o copie curată, cu un buget de 30 de minute. Cele șase teste externe verifică o predare și nu intră în calculul numărului de sesiuni.

De exemplu, Antigravity a lucrat pe Baseline în R13, R15 și R17 și pe Patterns în R14, R16 și R18. Am alternat A și B ca să nu rulăm toate încercările unei variante la început. Trei observații permit raportarea medianei și a intervalului, dar sunt prea puține pentru a generaliza la alte cerințe.

## Ce am obținut pe 21 decembrie 2026

**Toate cele 18 soluții au trecut evaluarea.** Fiecare variantă a trecut de 9 ori prin cele două builduri și prin toate cele șase teste externe. Tabelul arată durata mediană a celor trei încercări pentru fiecare combinație.

| Instrument și model | Rulări | Ordine | Baseline | Patterns |
|---|---|---|---:|---:|
| Codex · Astra 6.3 | R01–R06 | A B A B A B | 91,4 s | 82,3 s |
| Claude Code · Opus 5.5 | R07–R12 | B A B A B A | 95,9 s | 89,0 s |
| Antigravity · Gemini Neon | R13–R18 | A B A B A B | 115,8 s | 124,0 s |

Am cerut efortul medium în toate sesiunile. Pentru această cerință, Patterns a fost mai rapid în Codex și Claude Code, iar Baseline în Antigravity. De exemplu, cele trei durate Codex pe Patterns au variat între 62,6 și 92,4 secunde. O singură încercare putea schimba concluzia comparației.

Am testat o singură cerință. O [ipoteză pentru scenarii mai complexe](../experiments/results/final-summary.md#cum-ar-putea-influența-complexitatea-rezultatul) este că Patterns ar putea economisi mai mult timp când mai multe automatizări concurează pentru același dispozitiv. În raport explicăm cum am verifica această ipoteză.

Vezi [toate cele 18 rulări](../experiments/results/final-summary.md) și [tabelul CSV](../experiments/results/final-summary.csv). Ca să verifici datele fără conturi AI, rulează `python3 -B experiments/results/verify_final.py` din rădăcina proiectului.

## Cum repeți experimentul

Seria din 21 decembrie a folosit [evaluatorul v2](https://github.com/bsefcic/sasps-smart-home/tree/18ed22e0c52ae8d9500554593663ac5dfcd16c6e/experiments/final). Pașii de mai jos folosesc [v3](../experiments/final/PROTOCOL.md#evaluator-v3-pentru-seriile-noi), care acceptă teste în clase `@Nested` existente și verifică și câmpurile suplimentare la selectarea modului `night`. Raportează separat rezultatele obținute cu fiecare versiune.

### 1. Pregătește o copie separată

Folosește Git, Python 3.12+ și JDK 21. Comenzile automate folosesc sandbox-ul macOS. Pentru celelalte medii, urmează [protocolul manual](../experiments/final/PROTOCOL.md#rulări) într-un mediu izolat.

Deschide un terminal într-un director în care vrei să creezi o clonă nouă. Păstrează ghidul deschis pe GitHub.

```sh
git clone https://github.com/bsefcic/sasps-smart-home.git sasps-experiment
cd sasps-experiment
git fetch origin refs/pull/37/head
git switch --detach FETCH_HEAD
./mvnw clean verify
python3 experiments/final/run.py freeze --ref 92dc7905b9c712135c13521b2f6b7b0ccdc3caed
```

Comanda `git switch --detach FETCH_HEAD` selectează versiunea runnerului din PR #37, iar `--ref 92dc7905b9c712135c13521b2f6b7b0ccdc3caed` fixează codul verificat din `main` (identic ca surse cu referința înghețată a experimentului) din care se generează proiectele. `freeze` creează cele 18 copii în `experiments/workspaces/final/`. Rulează-l o singură dată în această clonă. La acest pas, **0/6 teste externe trecute pe fiecare proiect de control** este rezultatul așteptat, fiindcă modul de noapte lipsește încă.

### 2. Configurează modelele

Verifică dacă ai acces la modelele din tabel. Dacă folosești alt model, consemnează schimbarea separat. Etichetele de mai jos trebuie să corespundă modelelor cerute de [scriptul de lansare](../experiments/scripts/series.py).

```sh
cat > experiments/workspaces/final/models.json <<'MODELS'
{
  "Codex": "Astra 6.3 Medium",
  "Claude Code": "Opus 5.5 Medium",
  "Antigravity Gemini": "Gemini Neon Medium"
}
MODELS
python3 experiments/final/run.py lock-models
./experiment list
```

Ar trebui să vezi câte șase rulări în așteptare pentru fiecare instrument. Până aici nu ai trimis promptul niciunui agent.

### 3. Rulează fiecare încercare într-un mediu separat

Păstrează clona la operator. Agentul primește doar conținutul directorului `experiments/workspaces/final/Rxx/project/` într-un mediu curat, fără istoricul altor sesiuni sau acces la celelalte variante și la evaluator. Pregătește Maven offline și verifică izolarea înainte de a trimite promptul. Urmează [configurația fiecărui instrument](../experiments/results/final-methodology.md#modele-și-izolare).

În seria publicată am cronometrat automat procesul fiecărui agent. Pentru automatizare, [runnerul din repository](../experiments/README.md) poate lansa serii. Configurează separat restricțiile de acces și colectarea datelor de audit.

Pentru o repetare manuală, urmează pașii de mai jos pentru fiecare ID, în ordinea din tabel. Raportează separat timpii manuali, care includ și intervențiile operatorului.

Din terminalul operatorului, pe macOS, copiază promptul și pornește cronometrul.

```sh
id=R01
pbcopy < experiments/final/PROMPT.md
python3 experiments/final/run.py start "$id"
```

Trimite imediat promptul într-o sesiune nouă, fără instrucțiuni suplimentare. La predare, oprește cronometrul în același terminal.

```sh
python3 experiments/final/run.py stop "$id" --status submitted
```

Transferă proiectul predat înapoi în `Rxx/project/`. Completează `Rxx/usage.json` conform [protocolului](../experiments/final/PROTOCOL.md), folosind contoarele raportate de instrument. Evaluează copia, apoi treci la următorul ID.

```sh
python3 experiments/final/run.py grade "$id"
```

### 4. Compară rezultatele

```sh
python3 experiments/final/run.py report > experiments/workspaces/final/report.jsonl
```

Verifică dacă sunt 18 predări. Grupează-le după instrument și variantă. Compară numărul de predări conforme, apoi durata mediană, apelurile, tokenii și dimensiunea modificărilor cu [rezultatele publicate](../experiments/results/final-runs.jsonl).
