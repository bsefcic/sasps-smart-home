# S3-01 și S3-02 · Modul de noapte în Baseline și Patterns

21 decembrie 2026 · Java 21 · Evaluator v2

**18 din 18 predări au trecut evaluarea**. Fiecare agent a lucrat pe o singură implementare a aceleiași cerințe. Am alternat cele două variante de trei ori pentru fiecare dintre cele trei instrumente. Astfel putem vedea și cât variază rezultatele de la o încercare la alta.

Baseline și Patterns au obținut fiecare **9/9**. Cele trei teste Java și cele trei teste HTTP au trecut la fiecare predare, adică **108/108 verificări**. Am înregistrat 234 de apeluri la model, dintre care 57 în Codex, 95 în Claude Code și 82 în Antigravity.

[Ghid de reproducere](../../docs/experiment-ai.md) · [Metodă și verificare](final-methodology.md) · [Tabel CSV](final-summary.csv) · [Rezultate JSONL](final-runs.jsonl)

Fișierele pentru [Codex](final-codex-calls.csv), [Claude Code](final-claude-calls.csv) și [Antigravity](final-antigravity-calls.csv) au același format, cu un rând pe sesiune. [Metodologia](final-methodology.md#cum-comparăm-cele-trei-instrumente) explică diferențele de contabilizare și detaliile păstrate în audit.

## Rezultate pe variantă

Durata este mediana în secunde, urmată de minim și maxim. Apelurile, tokenii și liniile sunt mediane pentru câte trei încercări.

**Intrarea include citirile din cache la Codex și Claude Code. Antigravity le raportează separat.** Calculăm mediana fiecărei coloane independent.

| Instrument | Variantă | PASS | Secunde | Apeluri | Intrare | Cache citit | Ieșire | Linii adăugate / șterse |
|---|---|---:|---:|---:|---:|---:|---:|---:|
| Codex | Baseline | 3/3 | 91,4 (91,4–98,1) | 9 | 138 236 (incl. cache) | 126 019 | 2 802 | +52 / −8 |
| Codex | Patterns | 3/3 | 82,3 (62,6–92,4) | 9 | 147 573 (incl. cache) | 135 211 | 2 890 | +54 / −7 |
| Claude Code | Baseline | 3/3 | 95,9 (73,3–106,6) | 15 | 572 067 (incl. cache) | 516 490 | 10 417 | +156 / −7 |
| Claude Code | Patterns | 3/3 | 89,0 (86,1–97,1) | 17 | 830 376 (incl. cache) | 752 166 | 9 546 | +168 / −8 |
| Antigravity | Baseline | 3/3 | 115,8 (89,7–120,9) | 12 | 66 706 (fără cache) | 410 161 | 8 268 | +139 / −7 |
| Antigravity | Patterns | 3/3 | 124,0 (103,8–129,1) | 15 | 74 834 (fără cache) | 566 474 | 9 322 | +138 / −7 |

## Ce arată rezultatele

Pentru modul de noapte, ambele variante au trecut toate verificările. **Diferența de timp depinde de instrument.** Față de Baseline, timpul median de implementare cu Patterns a fost cu 10,0% mai mic în Codex, cu 7,1% mai mic în Claude Code și cu 7,0% mai mare în Antigravity. Am calculat procentele din medianele nerotunjite, cu Baseline ca referință.

Un timp mai scurt nu înseamnă automat un consum mai mic. În Claude Code, de exemplu, timpul median a scăzut de la 95,9 la 89,0 secunde, dar numărul median de apeluri a crescut de la 15 la 17. Intervalele de timp ale celor două variante se suprapun pentru fiecare instrument. Cele trei repetări pe combinație descriu variația pentru o singură cerință.

## Cum ar putea influența complexitatea rezultatul

**Ipoteza noastră este că avantajul Patterns ar putea crește pe măsură ce mai multe reguli interacționează și pot trimite comenzi contradictorii aceluiași dispozitiv.** În experiment am variat instrumentul și arhitectura. Am păstrat aceeași cerință, deci nu am măsurat efectul complexității.

Pentru o modificare locală, Baseline are un avantaj practic. Agentul poate urmări în `BaselineHome` atât alegerea temperaturii, cât și verificarea ferestrei. În Patterns, agentul trebuie să urmărească legătura dintre `TemperatureAutomation`, care stabilește temperatura țintă, și `AutomationMediator`, care decide dacă permite comanda. Pentru o regulă simplă, parcurgerea acestor clase poate cere timp în plus.

Să presupunem că adăugăm un program orar și o limită de consum, iar protecția la fereastră deschisă trebuie să aibă în continuare prioritate. Ce se întâmplă dacă fereastra se închide, dar limita de consum rămâne activă? În Patterns, fiecare regulă poate folosi mecanismul comun de priorități. Asta ar putea reduce numărul de locuri în care agentul trebuie să verifice interacțiunile și riscul de a reactiva încălzirea prea devreme. Beneficiul depinde de cât de bine se potrivesc regulile noi cu prioritățile existente.

**Cum am testa ipoteza.** Am compara trei cerințe de dificultate crescătoare, de la un prag nou la un program orar și apoi la mai multe restricții simultane. Pentru fiecare cerință am păstra același prompt între variante, aceleași modele, bugetul și numărul de repetări. Am urmări mai întâi câte soluții trec testele de conflict și de regresie, apoi timpul median și apelurile pentru soluțiile corecte. Ipoteza ar primi sprijin dacă, în cadrul aceluiași instrument, diferența de timp în favoarea Patterns ar crește odată cu numărul de reguli care interacționează, la o rată de succes cel puțin egală.

## Cele 18 sesiuni

| ID | Variantă | Secunde | Apeluri | Cache la primul apel | Teste externe | Verdict |
|---|---|---:|---:|---:|---:|---|
| R01 | Baseline | 91,4 | 9 | 8192 | 6/6 | PASS |
| R02 | Patterns | 62,6 | 9 | 8192 | 6/6 | PASS |
| R03 | Baseline | 98,1 | 12 | 8192 | 6/6 | PASS |
| R04 | Patterns | 82,3 | 9 | 8192 | 6/6 | PASS |
| R05 | Baseline | 91,4 | 9 | 8192 | 6/6 | PASS |
| R06 | Patterns | 92,4 | 9 | 8192 | 6/6 | PASS |
| R07 | Patterns | 97,1 | 18 | 5626 | 6/6 | PASS |
| R08 | Baseline | 95,9 | 15 | 5626 | 6/6 | PASS |
| R09 | Patterns | 86,1 | 16 | 7583 | 6/6 | PASS |
| R10 | Baseline | 106,6 | 17 | 7583 | 6/6 | PASS |
| R11 | Patterns | 89,0 | 17 | 7623 | 6/6 | PASS |
| R12 | Baseline | 73,3 | 12 | 7583 | 6/6 | PASS |
| R13 | Baseline | 89,7 | 11 | 0 | 6/6 | PASS |
| R14 | Patterns | 124,0 | 15 | 0 | 6/6 | PASS |
| R15 | Baseline | 115,8 | 12 | 0 | 6/6 | PASS |
| R16 | Patterns | 103,8 | 12 | 0 | 6/6 | PASS |
| R17 | Baseline | 120,9 | 15 | 0 | 6/6 | PASS |
| R18 | Patterns | 129,1 | 17 | 0 | 6/6 | PASS |

## Cum citim tabelul

R01–R06 sunt sesiunile Codex, R07–R12 sunt sesiunile Claude Code și R13–R18 sunt sesiunile Antigravity. Coloana de cache indică numărul de tokeni citiți din cache la primul apel. Comparăm consumul între variante în cadrul aceluiași instrument, deoarece fiecare instrument contabilizează diferit tokenii de intrare.

Pentru această cerință, Codex a avut cei mai mici timpi mediani pe ambele variante. Duratele includ și testele pe care agentul a ales să le ruleze.
