# Pilot Results (`S2-07` — `toggle-light`)

| Run ID | Variant | Model | Pass | HTTP | Engine | Spotless | Time (s) | 1st Edit (s) | Turns | Tools | Uncached In | Cached In | Out | Total Tok | Prod +/− | Core Home Δ |
| --- | --- | --- | :---: | :---: | :---: | :---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | :---: | ---: |
| `01-carbon-baseline` | `baseline` | Google Carbon | PASS | 13/13 | 3/3 | OK | 283.0 | 120.0 | 18 | 63 | 127183 | 1280764 | 27373 | 1435320 | +71/-32 | 65 |
| `02-carbon-patterns` | `patterns` | Google Carbon | PASS | 13/13 | 3/3 | OK | 372.0 | 166.0 | 23 | 84 | 264100 | 1727011 | 30972 | 2022083 | +73/-25 | 45 |
| `03-opus-patterns` | `patterns` | Claude Opus | FAIL | 13/13 | 3/3 | FAIL | 211.0 | 56.0 | 19 | 28 | 144168 | 1462584 | 23500 | 1630252 | +78/-25 | 47 |
| `04-opus-baseline` | `baseline` | Claude Opus | FAIL | 13/13 | 3/3 | FAIL | 163.0 | 54.0 | 18 | 27 | 123536 | 1389031 | 17815 | 1530382 | +68/-27 | 67 |
| `05-gpt62sol-baseline` | `baseline` | GPT 6.2 Sol | PASS | 13/13 | 3/3 | OK | 282.28 | 66.52 | 23 | 22 | 56009 | 1279616 | 10738 | 1346363 | +66/-26 | 66 |
| `06-gpt62sol-patterns` | `patterns` | GPT 6.2 Sol | PASS | 13/13 | 3/3 | OK | 233.46 | 56.17 | 23 | 22 | 54970 | 1167744 | 7837 | 1230551 | +70/-19 | 47 |
