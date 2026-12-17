# Benchmark multiplayer di Perfect Hitbox

Il laboratorio avvia due processi separati su Windows, uno per il client e uno per il server GameTest. Il collegamento TCP usa esclusivamente 127.0.0.1. Ogni processo usa un desktop privato, inclusa la compilazione delle fixture. Se la creazione del desktop fallisce il programma si ferma. Il client richiede comunque una sessione Windows con driver OpenGL funzionante.

I [controlli della alpha.25](../../docs/alpha25.md) distinguono la selezione normale dal confronto di forma isolato. Con `--solo` il laboratorio rende temporaneamente invisibili gli altri mob sul server durante il calcolo della griglia, per poi ripristinarli nello stesso tick. Questa opzione va usata soltanto per misurare la geometria in isolamento. Il [rapporto della alpha.24](../../docs/alpha24.md) descrive i controlli sui modelli disegnati in più passate e la riproduzione delle misure. Le prove della [alpha.23](../../docs/alpha23.md) includono movimenti laterali più ampi e un controllo del percorso rapido nel renderer. Per la prova visiva della [alpha.22](../../docs/alpha22.md) consultare le opzioni e la procedura di verifica riportate nel documento. La cache corrente è v13. Le prove storiche su v12 richiedono le rispettive versioni del prodotto e del laboratorio.

## Materiale richiesto

- Windows, Python 3.11 o successivo e JDK 21 con `JAVA_HOME` impostato. Il runner usa solo la libreria standard di Python.
- Minecraft 1.21.1 e NeoForge 21.1.268 in ambiente ModDevGradle, con i file di avvio e gli asset già predisposti localmente.
- Un JAR di Perfect Hitbox da verificare. Deve esporre le API di `AttackPick` e, per la misura delle prestazioni, di `AutoPose`.
- Una directory `poses-v15` già popolata con i file `.ph` della configurazione da provare. Per generarla, attendere il completamento della profilazione automatica su un server con Perfect Hitbox e un amministratore autorizzato con la mod. Copiare la cartella da `config/perfecthitbox/poses-v15` a server fermo. Il test ordinario usa un giocatore senza privilegi e copia questa cache solo nel server di prova. Per la prova di importazione con operatore temporaneo, consultare [alpha.20](../../docs/alpha19.md).
- Per le scene moddate, una cartella separata con i JAR delle mod e delle loro dipendenze, compatibili sia con il client sia con il server. Non includere un secondo JAR di Perfect Hitbox.

Non sono distribuiti JAR di gioco, dipendenze, profili o asset. Non usare dati di avvio o JAR di origine non attendibile, perché il laboratorio esegue codice locale.

## Creare i file di avvio

Se esiste già un `launch.json` nel formato ModDevGradle del laboratorio, usare quello. Tenere con il progetto la directory `build/moddev` e la cache Gradle. Se il campo `cp` è vuoto, fornire con `--runtime-log` il log di `runClient --info` dello stesso progetto. Il runner cerca in automatico `ninfo.log` accanto a `launch.json` oppure nella directory superiore.

Per creare una configurazione nuova usare una cartella Gradle **separata e vuota**. Copiare `settings.gradle.example` e `build.gradle.example` come `settings.gradle` e `build.gradle`. Usare un wrapper Gradle 9.2.1 già disponibile, per esempio quello del progetto Perfect Hitbox, o un'installazione locale della stessa versione. Eseguire nella nuova cartella, con PowerShell 7 e Gradle installato nel PATH, il comando seguente.

```powershell
gradle --console=plain --info runClient 2>&1 | Set-Content -Encoding utf8 -Path ninfo.log
```

La configurazione di esempio aggiunge `-version` alla JVM del task per farla terminare prima di eseguire il gioco. Gradle prepara le dipendenze e può scaricarle. Il primo avvio può richiedere diversi minuti. Il task scrive un JSON con `cp`, `compile`, `args` ed `env`. Il runner legge il classpath di compilazione da `compile` e quello di esecuzione da `cp` o dal comando DevLaunch registrato nel log. Usa i file `clientRunVmArgs.txt` e `clientRunProgramArgs.txt` di ModDevGradle e ricava gli argomenti del server sostituendo il target di lancio. La directory di gioco negli argomenti deve essere `.`. I percorsi sono locali alla macchina su cui è stato eseguito Gradle. Non pubblicare il log Gradle o il JSON generato.

## Esecuzione

Esempi da questa directory, con una cartella sorella `inputs` contenente i dati indicati. Ogni esecuzione richiede una nuova directory di output.

```powershell
$common = @('--hidden', '--jar', '../inputs/perfecthitbox.jar', '--launch', '../inputs/runtime/launch.json', '--cache', '../inputs/poses-v15')
python -B run.py accuracy @common --check
python -B run.py perf @common --check
python -B run.py accuracy @common --out out/quick --delays 0,60 --reaches 3,16 --gap
python -B run.py accuracy @common --out out/series --gap --static
python -B run.py accuracy @common --out out/server-only --server-only
python -B run.py accuracy @common --out out/modded --pack --mods ../inputs/mods --gap
python -B run.py calibrate @common --pack --mods ../inputs/mods --out out/training
python -B run.py accuracy @common --pack --mods ../inputs/mods --transitions out/training/cache --out out/restart --gap --static
python -B run.py accuracy @common --pack --mods ../inputs/mods --transitions out/training/cache --out out/restart-server-only --server-only
python -B run.py perf @common --out out/ab --warm 5 --seconds 10
python -B run.py perf @common --out out/ba --order on,off --warm 5 --seconds 10
```

`--check` verifica la presenza degli input, la struttura dei file di avvio e la separazione dei JAR. Non compila, non avvia Java e non certifica la compatibilità tra mod, cache e giochi. Usare `--help` per tutte le opzioni.

## Calibrazione e prova dopo il riavvio

`calibrate` richiede un JAR con il protocollo `Transitions`, le mod del pacchetto completo in `--mods` e la cache di base in `--cache`. Nel laboratorio originale la cache conteneva 318 profili. La simulazione concede temporaneamente il livello 4 al solo giocatore locale con nome casuale, controlla il permesso sia sul server sia sul client e verifica che entrambi i canali di osservazione siano disponibili. Non invia direttamente dati di addestramento. È la mod a raccogliere le osservazioni.

La scena esegue per impostazione predefinita due passate sui quattro mob di `--pack` alle rispettive portate di 3, 12, 16 e 20 blocchi, più una mucca a 3 blocchi. Ogni mob compare all'età di zero tick e resta per 68 tick. Le opzioni `--passes`, `--cow-reach` e `--settle` impostano il numero di passate, la distanza della mucca e l'attesa finale in tick, pari a 60 per impostazione predefinita. Il server revoca i permessi alla fine della prova.

L'output `calibration.json` elenca gli hash dei profili di transizione esportati in `cache`. La mod può saltare i modelli statici o già osservati. Se non salva alcun profilo la calibrazione fallisce. La modalità `accuracy` avvia ogni volta un server nuovo, copia i profili di base in `poses-v15` e, se presente, il contenuto di `--transitions` in `transitions-v1` prima dell'avvio. Usare lo stesso JAR, la stessa cache di base e le stesse dipendenze in entrambe le fasi. Il giocatore torna senza privilegi nel test di precisione.

`--server-only` è disponibile in modalità `accuracy`, anche con `--transitions`. Il JAR della mod compare solo in `game-mods.json`. Il client controlla l'assenza di Perfect Hitbox nell'elenco delle mod caricate prima di collegarsi e usa la selezione vanilla. Le altre mod richieste dal pacchetto rimangono installate sui due lati.

## Interpretare la precisione

La prova standard usa una mucca, portate 3, 12, 16 e 20 blocchi e ritardi aggiunti di 0, 30, 60, 100, 150 e 250 ms. Il proxy locale applica metà del ritardo per direzione. La latenza misurata può differire per carico e pianificazione dei thread. Non si simulano perdita di pacchetti o condizioni di una rete pubblica. Il server forza i chunk della scena e mantiene un ritmo nominale di 20 TPS.

- `moving` invia l'attacco se il client seleziona il bersaglio. `--static` aggiunge la stessa verifica a bersaglio fermo.
- `--gap` aggiunge prove negative che inviano un attacco quando il raggio client non seleziona il bersaglio. Un evento server in questa modalità segnala una discrepanza da analizzare. Tenere separati i denominatori delle prove positive e negative.
- `--server-only` mantiene Perfect Hitbox solo sul server e usa la selezione vanilla sul client. `--type` sostituisce la mucca con un ID di mob presente nella configurazione.
- `--pack` usa nell'ordine `aquaculture:bluegill`, `cataclysm:modern_remnant`, `iceandfire:hippocampus` e `cataclysm:ignited_berserker`, uno per posizione nella lista delle portate. Fornire le versioni appropriate di Aquaculture, Cataclysm, Ice and Fire e tutte le dipendenze.
- `results.csv` conserva i dati per caso e `summary.json` aggrega per RTT e modalità. `probes` conta i tentativi, `sent` i pacchetti richiesti, `accepted` gli eventi di attacco sul server. L'evento viene annullato dalla fixture per mantenere il bersaglio intatto. Non si misura il danno. Se `sent` è zero la frazione resta indefinita. Il test non dimostra l'accordo su altri modelli o su ogni posa.

## Interpretare le prestazioni

La prova `perf` usa connessione diretta senza ritardo artificiale. Le scene da 32, 100 e 300 mob vanilla alternano mucche, maiali, pecore e polli senza IA con spostamento sinusoidale. Un bersaglio centrale riceve un tentativo ogni cinque tick client, con portata predefinita di 16 blocchi. F3+B e VSync sono disattivati. La finestra è 1280 × 720 con limite a 260 FPS. Ogni braccio avvia una coppia di JVM e riusa il mondo tra le scene. Evitare carichi concorrenti e ripetere a ordine invertito. Per una verifica breve usare `--scenes 32`. L'opzione sperimentale `--boss --mods ../inputs/boss` richiede il pacchetto completo di Tensura con il renderer di Charybdis e dipendenze. Il runner non prepara né modifica il pacchetto. Controllare i conteggi degli attacchi, perché il boss può rimanere fuori portata.

`comparison.json` confronta le configurazioni e ciascuna sottocartella contiene `metrics.json`, tempi dei frame, dei clic e dei tick. `mspt` misura gli intervalli tra eventi Post sottraendo l'attesa intenzionale, includendo il lavoro nella coda di rete. `tick_body_ms` misura solo da Pre a Post. `tps` è la frequenza effettiva dei tick. L'intervallo campionato dal server può differire di qualche tick da quello del client per la sincronizzazione. Una misura a FPS limitati o su singola macchina non consente di generalizzare ad altro hardware.

I file `setup.json` e `*-mods.json` registrano gli hash locali. Conservare i log solo per diagnosi e controllarli prima di condividerli, perché possono contenere percorsi locali.
