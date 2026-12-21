# Experimente AI

Runner-ul și pregătirea pentru pilotul AI (`[S2-07]`) se află în `experiments/pilot/` și `experiments/scripts/`.

- `experiments/pilot/PROTOCOL.md` — protocolul pilotului A/B (6 rulări, ordine alternată, reguli de izolare și validitate).
- `experiments/pilot/PROMPT.md` — promptul funcțional exact pentru cerința pilot (`toggle-light`).
- `experiments/pilot/NEUTRAL_AGENTS.md` — instrucțiunile neutre copiate în workspace-urile izolate.
- `experiments/pilot/grader/` — suita externă de acceptanță (HTTP + Engine/Contract), păstrată în afara workspace-urilor editabile.
- `experiments/scripts/prepare_workspaces.py` — generează cele 6 workspace-uri izolate în `experiments/workspaces/pilot/` (neversionat) pornind de la commitul înghețat.
- `experiments/scripts/grade_and_collect.py` — evaluează o copie temporară a fiecărui workspace cu suita externă, calculează diff-ul și extrage telemetria reală (tokeni, durată, pași) în `experiments/results/`.

Workspace-urile temporare din `experiments/workspaces/` nu se versionază.

## Experiment final S3-01 și S3-02

[Protocol și instrucțiuni](final/PROTOCOL.md) pentru 18 încercări independente.
`python3 experiments/final/run.py preview` pregătește exclusiv o repetiție tehnică.

[Rezultatele celor 18 rulări](results/final-summary.md) · [Metodologie](results/final-methodology.md) · [CSV](results/final-summary.csv) · [JSONL](results/final-runs.jsonl)

### Reproducerea experimentului cu promptul original

În [ghidul pentru colegi](../docs/experiment-ai.md) găsești cerința, rezultatele
și pașii pentru a pregăti o clonă nouă. Pentru rulările automate, scriptul citește
direct [promptul original](final/PROMPT.md).

### Serii automate pe macOS

Din rădăcina proiectului pe macOS, `./experiment list` creează șase directoare
de acces în `experiments/workspaces/series/{codex,claude,antigravity}/{Baseline,Patterns}`.
Fiecare conține trei legături relative către dosarele Rxx din final. Nu deschide
aceste directoare ca proiecte AI. Conțin și rezultate. Runner-ul dă agentului
numai copia temporară numită project. Predarea este în sample-*/source.

```sh
./experiment check
./experiment login claude
./experiment all
```

Comanda login este necesară doar pentru un instrument neautentificat.
`all` lansează până la trei serii paralele și poate consuma cota conturilor.
O serie fără autentificare nu pornește. Celelalte continuă. Pentru control
separat folosește în terminale diferite `./experiment codex`, `./experiment claude`
și `./experiment antigravity`. La revenire, pornește din nou seria dorită.
Runnerul păstrează rezultatele deja înregistrate. Lasă terminalul deschis până se încheie seria.

CLI-urile sunt căutate în experiments/workspaces/bin, ~/.local/bin și PATH.
Codex poate proveni și din aplicația ChatGPT pentru macOS. Comanda check
verifică accesul la CLI, nu garantează cota sau accesul la model. Verifică
disponibilitatea modelelor înainte de lansare. Folosește JDK 21, Python 3.12+
și cache-ul Maven deja populat. Nu sunt necesare chei în repository.

Cronometrul acoperă procesul CLI, inclusiv inițializarea. Pentru a reproduce condițiile seriei din 21 decembrie, configurează separat izolarea și auditul descrise în [metodologie](results/final-methodology.md).

Poți verifica rezultatele publicate offline cu `python3 -B experiments/results/verify_final.py`.
