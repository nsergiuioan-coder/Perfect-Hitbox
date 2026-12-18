# Griglia storica di 91 tipi

Il test usa un server dedicato NeoForge 21.1.268 per Minecraft 1.21.1 e un giocatore simulato. Ripete le interrogazioni e le proposte di attacco della alpha.7. Non misura la rete e non acquisisce nuovi modelli.

Preparare Windows, Python 3.11 o successivo, JDK 21 con `JAVA_HOME` impostato e il runtime descritto nel [laboratorio multiplayer](../README.md). Servono il JAR da verificare, i 13 JAR esterni elencati in `inputs.json`, il file storico `rays.txt` incluso nel laboratorio e la directory storica `cache` con 250 profili in `poses-v6` e quattro varianti in `poses-v5/variants-v1`. I file esterni non sono inclusi. Si può ripetere `--mods` per cercare i JAR in più directory. Vengono copiati solo quelli del manifest.

Da questa cartella in PowerShell, con gli input in una cartella separata, eseguire

```powershell
$common = @('--hidden', '--jar', '../../inputs/perfecthitbox.jar', '--launch', '../../inputs/runtime/launch.json', '--mods', '../../inputs/legacy-mods', '--cache', '../../inputs/legacy/cache', '--rays', 'rays.txt')
python -B legacy.py @common --check
python -B legacy.py @common --out ../../results/legacy91
```

`--check` verifica gli input senza compilare né avviare Java. Se necessario indicare `--runtime-log` con il log Gradle del runtime. Se lo script è fuori da `lab/multiplayer/legacy`, indicare `--lab` con la directory che contiene `launch.py` e `hidden.py`.

La prova completa richiede una nuova directory di output. La compilazione della fixture e il server usano un desktop Windows privato. Verificare `summary.json` e `grid.csv`. Le 637 righe comprendono sei griglie di 121 raggi per tipo e una riga di controllo per lo spazio vuoto. Il confronto con la alpha.7 esclude solo `query_ns`. Il programma termina con errore se il risultato diverge. Aggiungere `--reference percorso/alpha7.csv` per ottenere anche gli indici delle righe diverse a partire da zero.
