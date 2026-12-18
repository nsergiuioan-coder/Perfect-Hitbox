# Test di Perfect Hitbox

I test Java del core si eseguono dalla radice con `./gradlew :core:test` oppure `.\gradlew.bat :core:test` su Windows. La griglia [passes.csv](fixture/passes.csv) è un input dei test.

Per i test Python del laboratorio servono Windows, Python 3.11 o successivo, NumPy e JDK 21 nel `PATH`. Esegui i comandi dalla radice con un solo JAR di Perfect Hitbox in `mod/build/libs`.

Le prove storiche di Charybdis richiedono anche due file esterni. Indica il percorso di `midnight.mesh.gz` in `PERFECTHITBOX_MESH` e quello di `Benchmark evidence.zip` in `PERFECTHITBOX_ARCHIVE`. I percorsi predefiniti e le impronte SHA-256 sono in [inputs.json](inputs.json).

```powershell
.\gradlew.bat :core:jar :mod:jar
python -B -m unittest discover -s lab -p 'test_*.py'
```

- [Server dedicato e prestazioni](multiplayer/README.md)
- [Server integrato](multiplayer/INTEGRATED.md)
- [Controlli del combattimento](multiplayer/GUARD.md)
- [Griglia storica di 91 tipi](multiplayer/legacy/README.md)

## Riprodurre le verifiche della versione 1.0.0

Il [tag v1.0.0](https://github.com/nsergiuioan-coder/Perfect-Hitbox/tree/v1.0.0) contiene i JAR, i dati grezzi, i [rapporti storici](https://github.com/nsergiuioan-coder/Perfect-Hitbox/tree/v1.0.0/docs) e gli script corrispondenti. Il codice della release coincide con quello della alpha.29. Le verifiche sui dati registrati usano il JAR originale per controllarne il digest.

Per verificare le misure salvate con Python 3.11 o successivo, dalla radice del repository crea una copia separata del tag. Questi comandi non avviano Minecraft.

```sh
git worktree add --detach ../perfect-hitbox-v1 v1.0.0
cd ../perfect-hitbox-v1
python -B lab/multiplayer/audit_candidate.py artifacts/0.6.0-alpha.29/perfecthitbox-0.6.0-alpha.29.jar lab/multiplayer/results/alpha29
python -B lab/cobblemon/verify.py
```

Per ripetere le sessioni in gioco servono anche Minecraft, le mod esterne e i profili descritti nelle [istruzioni del tag](https://github.com/nsergiuioan-coder/Perfect-Hitbox/blob/v1.0.0/lab/multiplayer/README.md).
