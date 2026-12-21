# S3-01 și S3-02 · Metoda și verificarea datelor

[Rezultate](final-summary.md) · [Protocol v2](https://github.com/bsefcic/sasps-smart-home/blob/18ed22e0c52ae8d9500554593663ac5dfcd16c6e/experiments/final/PROTOCOL.md) · [Prompt](../final/PROMPT.md) · [Teste externe v2](https://github.com/bsefcic/sasps-smart-home/tree/18ed22e0c52ae8d9500554593663ac5dfcd16c6e/experiments/final/grader/)

## Sursele comune celor 18 rulări din 21 decembrie 2026

Cerința comună a fost adăugarea modului de temperatură `night` în Java și HTTP,
distinctă de `toggle-light` din pilot. Am folosit aceleași surse pentru toate
cele 18 încercări. Commitul de referință de pe branch-ul experimentului
includea S3-07 înainte de integrarea [PR #36](https://github.com/bsefcic/sasps-smart-home/pull/36).
După integrare, `python3 experiments/final/run.py verify-reference` a confirmat
identitatea tuturor intrărilor folosite pentru generarea proiectelor.

```text
Identical experiment inputs: 5b36245ea58d4bde10beec472d5df9e97956636a and 92dc7905b9c712135c13521b2f6b7b0ccdc3caed
```

Primul SHA este referința înghețată, al doilea este versiunea verificată din
`main`. Comparația se poate repeta local, chiar dacă ulterior avansează `main`.

```sh
git diff --exit-code 5b36245ea58d4bde10beec472d5df9e97956636a 92dc7905b9c712135c13521b2f6b7b0ccdc3caed -- \
  .mvn mvnw mvnw.cmd pom.xml server shared implementations acceptance-tests .java-version .editorconfig
```

| Obiect | Amprenta SHA-256 |
|---|---|
| A · Baseline | `5c0bd4ce1577fb48d93d162a3743d77fca192b4af387311a0e42abc8a6e942a5` |
| B · Patterns | `72f549b7741a059fb44097bd365216dbaf0953a8288cf0a25ac1682bfba513ea` |
| Protocol inițial | `2194bb7a14b80c3d579367a43ce1085f1354deea5c0b582f5aa32e4b0ff21530` |
| Evaluator v2, toate predările | `3c785a312170987258e69f82c91775fa9d7fb707db720daddf8a1228aef0db60` |
| Prompt | `2b08f57a5538548306d8fa96c4ba4cc58cfebd77a14f1e4478bef1d5af4ae6b2` |

## Cum am măsurat

Raportul cuprinde seria integrală din 21 decembrie 2026. Am pornit trei procese noi pentru fiecare combinație de instrument și variantă, cu același prompt și câte o copie curată a unei singure variante. Am alternat variantele în ordinea din [ghid](../../docs/experiment-ai.md).

Bugetul a fost de 1.800 de secunde pe sesiune. Am cronometrat procesul agentului de la lansare până la terminare, inclusiv inițializarea și comenzile de testare. Pregătirea proiectului, transferul și evaluarea externă sunt în afara acestui interval. Pentru fiecare grup de trei durate raportăm valoarea din mijloc după sortare și intervalul minim–maxim.

Evaluatorul extern verifică fișierele modificate și rulează buildul cu testele predate și cu testele originale. Pentru PASS cerem și trecerea tuturor celor șase teste externe. Cele trei teste Java și cele trei HTTP verifică pragul de temperatură, citirile repetate, schimbarea modului, validarea și prioritatea protecției la fereastră deschisă.

## Modele și izolare

În [tabelul CSV](final-summary.csv), `effortRequested` este nivelul cerut la lansare. Completăm `effortReported` doar când instrumentul returnează nivelul într-un câmp separat. Codex a raportat `medium` în toate cele șase sesiuni. Pentru Claude Code și Antigravity, celula goală indică absența acelui câmp. În cazul Antigravity, nivelul apare în identificatorul modelului.

- **Codex, R01–R06.** Jurnalele confirmă Astra 6.3 și efortul medium. Fiecare proces a folosit directoare personale temporare, instrucțiuni neutre și acces restricționat la fișiere.
- **Claude Code, R07–R12.** CLI 2.1.353 a raportat Opus 5.5 la inițializare, în răspunsuri și în rezultatul final. Pentru efort consemnăm parametrul cerut `--effort medium`. Pachetul de pe al doilea laptop a inclus doar proiectele și instrumentele de rulare. Evaluatorul a rămas pe laptopul operatorului. Am cerut modul restricționat și executarea comenzilor în sandbox.
- **Antigravity, R13–R18.** Toate cele 82 de răspunsuri identifică modelul `gemini-4-neon-medium`. Cele 12 probe de acces la fișiere au confirmat izolarea. Comenzile au rămas în sandbox, iar verificările HTTP locale au avut loc la evaluarea externă.

## Apeluri și tokeni

O sesiune cuprinde mai multe apeluri către model până la predarea codului. Codex include tokenii din cache în intrare. Pentru Claude Code am însumat intrarea nouă, scrierea în cache și citirea din cache. Pentru ieșire am folosit totalurile finale concordante din `usage` și `modelUsage`. Antigravity raportează cache-ul separat. Valoarea de la primul apel măsoară volumul reutilizat, fără să identifice conținutul.

### Cum comparăm cele trei instrumente

Fiecare CSV conține șase rânduri, câte unul pentru fiecare sesiune. Coloanele sunt aceleași ca în [tabelul comun](final-summary.csv). `id` și `variant` identifică rularea și varianta de cod. `calls` numără apelurile, iar `input`, `output` și `cached` arată consumul sesiunii. `firstCached` indică partea din `cached` citită la primul apel.

| Instrument | Sesiuni | Apeluri |
|---|---|---:|
| [Codex](final-codex-calls.csv) | R01–R06 | 57 |
| [Claude Code](final-claude-calls.csv) | R07–R12 | 95 |
| [Antigravity](final-antigravity-calls.csv) | R13–R18 | 82 |
| **Total** | **18** | **234** |

În [auditul JSONL](final-audit.jsonl), fiecare linie corespunde unei sesiuni. Pentru Claude Code, lista `calls` păstrează contoarele intermediare ale fiecărui apel. Pentru Antigravity, `observed.generations` păstrează generările în ordine. Pentru Codex, runnerul a numărat valorile cumulative pozitive distincte din evenimentele `token_count`. S-au păstrat totalurile pe sesiune și contoarele `observed.firstInput` și `observed.firstCached` de la primul apel. Consumul individual al celor 57 de apeluri nu poate fi reconstruit din aceste date.

## Verificare locală

Din rădăcina repository-ului, cu Python 3.12 sau mai nou, rulează

```sh
python3 -B experiments/results/verify_final.py
```

Scriptul compară [rezultatele](final-runs.jsonl), [tabelul](final-summary.csv), [auditul](final-audit.jsonl) și contoarele pentru [Codex](final-codex-calls.csv), [Claude Code](final-claude-calls.csv) și [Antigravity](final-antigravity-calls.csv). Rezultatul așteptat este `18 PASS / 18`. Verificarea datelor publicate se face offline. Testarea codului predat necesită copiile proiectelor păstrate local.
