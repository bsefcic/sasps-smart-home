# S3-01 și S3-02 • Experimentul AI final

## Înainte de măsurare

Evaluăm adăugarea modului de temperatură `night` în Java și HTTP. Cerința completă
este în [PROMPT.md](PROMPT.md). Diferă de toggle-light din pilot. Nu implementăm
soluția în versiunile de referință. A este Baseline, B este Patterns.
Pe 20 decembrie 2026 am ales commitul `5b36245ea58d4bde10beec472d5df9e97956636a`
de pe `feat/s3-01-02-ai-final` pentru ambele variante. Acesta include S3-07
(`84ac21a77edbde7abf17da93934587ac5b92acbf` din [PR #36](https://github.com/bsefcic/sasps-smart-home/pull/36)).
Înghețăm sursele după integrarea pe branch-ul de experiment, înainte de merge în main.
Runner-ul compară toate căile folosite pentru generarea proiectelor, inclusiv
wrapper-ul Maven, cu versiunea din #36. Modificările locale necomise sunt excluse.

După merge-ul #36 rulează `python3 experiments/final/run.py verify-reference`.
Comanda actualizează `origin/main` prin `git fetch origin`, folosind conexiunea
SSH sau HTTPS configurată în clonă. Apoi compară aceleași
căi cu SHA-ul din lock.json, inclusiv la squash merge. Salvează ieșirea alături
de rezultate. Dacă apar diferențe, păstrează datele originale și evaluează
impactul înainte de raportare. Verificarea nu rescrie referința sau rezultatele.

Cerințe pentru operator pe macOS/Linux: Python 3.12+, Git, JDK 21, Maven Wrapper,
cache Maven populat prin `./mvnw clean verify` la rădăcină și porturi locale
disponibile. Rulează comenzile din rădăcina repository-ului. Într-o clonă nouă
folosește referința din `main` care include PR-ul #36.

```sh
./mvnw clean verify
runner=experiments/final/run.py
python3 "$runner" preview
python3 "$runner" report --preview
```

Preview este opțional și separat. Execută o singură dată din rădăcina proiectului:

```sh
python3 experiments/final/run.py freeze --ref 92dc7905b9c712135c13521b2f6b7b0ccdc3caed
```

Fără `--ref`, freeze folosește origin/main. Înainte de R01 completează în
`experiments/workspaces/final/models.json`
identificatorul exact al fiecărui model, versiunea aplicației și snapshot-ul
afișat sau mențiunea că snapshot-ul este indisponibil. Nu folosi selecție automată.
Verifică accesul la proiect, rularea Java și exportul rezultatului cu un proiect
neutru separat. Dacă un instrument nu poate executa Maven offline, consemnează
limitarea înainte de start.

```sh
python3 "$runner" lock-models
python3 "$runner" report
```

Comanda `freeze` construiește ambele variante, cere șase teste externe nereușite pe fiecare
control inițial și generează 18 copii. Verifică și cauzele în control-A/B
(NIGHT absent și HTTP 400). Nu modifica ulterior protocolul, scripturile, sursele
sau modelele. Arhivează separat lock.json și models.lock.json cu SHA-ul comun, amprentele proiectelor,
ordinea și modelele. Niciun director existent nu este suprascris.

## Configurația experimentului din 21 decembrie 2026

Am folosit [același prompt](PROMPT.md) în 18 sesiuni independente. Fiecare instrument a lucrat de trei ori pe Baseline (A) și de trei ori pe Patterns (B).

| Sesiuni | Instrument | Model | Identificator raportat | Efort cerut | Ordine |
|---|---|---|---|---|---|
| R01–R06 | Codex | Astra 6.3 | `gpt-6.3-astra` | medium | A B A B A B |
| R07–R12 | Claude Code | Opus 5.5 | `claude-opus-5-5` | medium | B A B A B A |
| R13–R18 | Antigravity | Gemini Neon | `gemini-4-neon-medium` | medium | A B A B A B |

**Buget de timp.** Fiecare sesiune a avut la dispoziție cel mult 30 de minute (1.800 de secunde), inclusiv pentru testele rulate de agent. Pregătirea proiectului, transferul și evaluarea externă au fost în afara timpului măsurat.

**Buget de tokeni.** Nu am impus un plafon de tokeni pe sesiune sau pe instrument. Toate sesiunile au avut aceeași limită de timp. Am înregistrat consumul efectiv raportat de fiecare instrument în [tabelul rezultatelor](../results/final-summary.csv). Coloanele `input`, `output` și `cached` se interpretează conform [metodologiei](../results/final-methodology.md#apeluri-și-tokeni).

[Auditul](../results/final-audit.jsonl) confirmă efortul medium pentru Codex și îl indică în numele modelului Antigravity. Claude Code 2.1.353 a confirmat modelul și a primit `--effort medium`, fără să raporteze separat efortul efectiv. Pentru Codex și Antigravity versiunile CLI nu apar în audit. Pentru niciunul dintre modele nu avem un identificator separat de snapshot.

## Rulări

O sesiune nouă fără memorie, istoric, alte proiecte sau instrucțiuni personale
la fiecare încercare. Folosește o mașină virtuală curată cu numai copia
`project/` montată ca director de lucru, Java și cache Maven locale.
Nu deschide directorul părinte în IDE. Instrucțiunile din proiect nu sunt o
barieră de acces. Păstrează evaluatorul, rezultatele și șabloanele pe sistemul
operatorului. Pentru Codex deschide doar copia `project/` într-o sesiune nouă.
Folosește [NEUTRAL.md](NEUTRAL.md) și promptul identic, fără alte indicii.
Sunt permise editarea, căutarea locală, terminalul și Maven offline.
Nu sunt permise web, alți agenți, sugestii umane, corecții sau retry selectiv.

Pentru o repetare manuală, oprește agentul la termen. Runnerul manual înregistrează
depășirea, dar nu controlează aplicațiile. Cronometrarea manuală începe la
trimiterea promptului și include transferul rezultatului. Raportează acești timpi
separat de măsurătorile automate din seria publicată.
Pentru proiecte la distanță, transferă copia completă înapoi în `project/`
fără editări, păstrând permisiunea de execuție a mvnw. Nu extrage arhive
neverificate peste directorul operatorului. Pentru fiecare ID, în ordine:

```sh
runner=experiments/final/run.py
id=R01
python3 "$runner" start "$id"
# Trimite imediat promptul. La predare sau expirare, oprește sesiunea.
python3 "$runner" stop "$id" --status submitted
# Completează usage.json din datele reale înainte de evaluare.
python3 "$runner" grade "$id"
python3 "$runner" report > experiments/workspaces/final/report.jsonl
```

Folosește failed la eșec sau timeout la expirare. Fără proiect returnat,
păstrează copia inițială și consemnează eșecul. Pentru repetiții folosește
--preview la fiecare comandă. După start, `checkpoint R01` poate salva o
predare intermediară, fără a da feedback agentului. Pentru comparația principală
folosește o singură predare finală pentru toate instrumentele. firstPassingSeconds
indică prima predare observată în buget care trece verificările, nu momentul
intern al ultimei editări. Nu include timpul de evaluare.

## Date și interpretare

În experiments/workspaces/final/Rxx/usage.json introdu input, output, cached
și calls (apeluri de model), numere întregi din raportul instrumentului. Păstrează
null dacă lipsesc. Nu estima, nu aduna cached de două ori. Păstrează local dovezile
redactate și limitările în Rxx/notes.md. Nu include secrete sau sesiuni private.
Evaluează codul primit într-un mediu de unică folosință, fără acreditări sau rețea,
cu Maven pregătit. Inspectează modificările înainte de execuție. Verifică separat
actualizarea OpenAPI și noteaz-o în notes.md. Grader-ul automat măsoară comportamentul.

Pentru fiecare predare rămân sursele, diff-ul, logurile și XML-urile JUnit.
Sunt admise surse Java și OpenAPI și teste noi, fără ștergeri.
Se aplică regula de mai jos pentru fișierele de test existente. O modificare nepermisă invalidează predarea. Rezultatul
distinge testele indisponibile de eșecuri. Succesul necesită submitted în buget,
clean verify și 6/6 teste externe (3 core, 3 HTTP). Păstrează toate cele
18 rezultate, inclusiv încercările incomplete. Compară A/B în cadrul fiecărui
instrument, raportând rata de succes din trei, medianele și intervalele.
Documentează diferențele de mediu. Nu atribui efectele instrumentului arhitecturii.

## Amendament de evaluare v2 • 20 decembrie 2026

După predarea R01, înainte de verdictul oficial, am constatat că regula inițială
respingea și adăugările de teste de regresie cerute în prompt. R01 ar fi fost
invalidată prin acea regulă. Aplicăm v2 tuturor celor 18 predări, inclusiv R01,
fără reluarea generării. Raportăm această schimbare la interpretarea rezultatelor.

În fișierele Java de test existente acceptăm metode JUnit noi cu nume noi
și importurile suplimentare. După eliminarea lor prin parserul JDK 21, sursa
inițială trebuie să rămână identică, exceptând liniile goale și CRLF. Verificăm
atât proiectul predat, cât și o copie cu testele originale restaurate integral.
Ambele builduri și cele șase teste externe trebuie să treacă. Nu modificăm
cerința, testele externe, bugetul, modelele sau momentul predării.

Pentru seriile deja înghețate păstrăm lock.json intact. Fișierul local
evaluator-v2.json leagă amprenta inițială (original) de noua amprentă (updated)
și de SHA-ul surselor (sha). Orice altă modificare invalidează verificarea.
Fiecare rezultat include amprenta evaluatorului folosit.

## Evaluator v3 pentru seriile noi

Regulile din v2 se aplică și metodelor de test adăugate în clase JUnit
`@Nested` existente. Verificăm numele în cadrul fiecărei clase. Conținutul
inițial al claselor și metodelor rămâne protejat.

În `invalidSelectionsPreserveMode` verificăm și că cererea
`{"mode":"night","extra":1}` primește HTTP 400 și păstrează modul selectat.
Este un caz suplimentar în același test. Numărul de teste externe rămâne șase.

Folosește un director nou pentru `freeze`. Cele 18 predări din 21 decembrie
rămân evaluate cu [v2](https://github.com/bsefcic/sasps-smart-home/tree/18ed22e0c52ae8d9500554593663ac5dfcd16c6e/experiments/final).
