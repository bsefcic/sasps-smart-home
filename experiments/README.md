# Experimente AI

Runner-ul și pregătirea pentru pilotul AI (`[S2-07]`) se află în `experiments/pilot/` și `experiments/scripts/`.

- `experiments/pilot/PROTOCOL.md` — protocolul pilotului A/B (6 rulări, ordine alternată, reguli de izolare și validitate).
- `experiments/pilot/PROMPT.md` — promptul funcțional exact pentru cerința pilot (`toggle-light`).
- `experiments/pilot/NEUTRAL_AGENTS.md` — instrucțiunile neutre copiate în workspace-urile izolate.
- `experiments/pilot/grader/` — suita externă de acceptanță (HTTP + Engine/Contract), păstrată în afara workspace-urilor editabile.
- `experiments/scripts/prepare_workspaces.py` — generează cele 6 workspace-uri izolate în `experiments/workspaces/pilot/` (neversionat) pornind de la commitul înghețat.
- `experiments/scripts/grade_and_collect.py` — evaluează o copie temporară a fiecărui workspace cu suita externă, calculează diff-ul și extrage telemetria reală (tokeni, durată, pași) în `experiments/results/`.

Workspace-urile temporare din `experiments/workspaces/` nu se versionază.
