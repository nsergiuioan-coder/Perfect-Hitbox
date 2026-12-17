# Perfect Hitbox 0.6.0-alpha.16

Prove locali del 17 dicembre 2026 con Minecraft 1.21.1 e NeoForge 21.1.268. SHA-256 del JAR di sviluppo `24d5c2621d70e315091421709f0e4ade957abc0a9e4dfb687d29fb06022e04a1`. Il traguardo del 99% per ciascun tipo rimane aperto.

## Cambiamenti

La registrazione consulta le dimensioni della posa anche sui prototipi appena creati. Se l'animazione cambia tra prototipi, può stimare quanto l'identificativo numerico dell'entità sposta la fase. Confronta una sequenza di riferimento e 13 istanze temporanee, controlla la periodicità e riserva una sonda alla verifica indipendente. Il server ricava il tempo dal proprio tracciamento e usa l'ID del proprio mob. Il profilo di Flare ha dato un periodo di circa 48,332 tick e uno sfasamento di 3 tick per ID. Nessuno di questi valori è nel codice della mod.

Un modello con vertici non finiti viene scartato interamente. Il registratore può inizializzare le matrici su un prototipo isolato e riprovare una volta. Durante la cattura privata, le scritture dirette al buffer principale passano al campionatore sullo stesso thread. Il client può acquisire il profilo successivo mentre comprime il precedente. Restano necessari i privilegi del proprietario o di un operatore livello 4 e una richiesta pendente per tipo. La cache corrente è `poses-v8`, con lettura delle generazioni 5, 6 e 7 e aggiornamento alla prima sessione autorizzata. Usare la stessa build sui due lati per l'importazione automatica.

## Geometria sul dedicato

Il registratore sincrono di laboratorio ha generato tutti i 320 profili. Il server li ha ricaricati prima dell'ingresso di un giocatore ordinario. La griglia confronta il modello client con la selezione del server sul medesimo UUID, in sei pose controllate con 121 raggi per posa. Le portate sono 12, 16 e 20 blocchi. La griglia copre l'area della hitbox fisica e i bordi. Può non coprire interamente le appendici più lunghe.

| Gruppo | Richiesti | Valutabili | Almeno 99% | Falsi positivi | Falsi negativi | Accordo complessivo |
|---|---:|---:|---:|---:|---:|---:|
| Mob delle 19 mod | 239 | 228 | 188 | 721 | 1.243 | 98,81% |
| Mob vanilla nel pacchetto | 81 | 81 | 74 | 207 | 333 | 99,08% |

Esclusi sei tipi non selezionabili, quattro con un'altra entità sulla traiettoria e Sculptor, il cui modello di riferimento non era ancora valido subito dopo la creazione. L'elenco completo è in `all320/evaluated-modded.json`. Il riepilogo grezzo include anche i non selezionabili e non va usato per il conteggio dei successi. In una prova separata con quattro tick iniziali sulla alpha.15, Sculptor ha dato 711/726 su ciascuno di tre esemplari. Nella stessa sessione il serpente marino ha dato 82,64%, contro il 100% subito dopo la creazione. Un singolo stato non garantisce tutte le animazioni.

Sui 227 tipi in comune con la prova `all239` della alpha.10, gli errori sono scesi da 5.751 a 1.964, i tipi al 99% sono saliti da 156 a 187. Dragonfly, Ferret, Jumping Spider, Red Panda e Thrasher sono passati sotto soglia. Tra avvii diversi cambiano gli esemplari, lo stato iniziale e i tempi di rendering. I sette tipi vanilla sotto soglia sono axolotl, bat, drowned, hoglin, pillager, snow_golem e tropical_fish.

La seconda prova della alpha.14 con quattro tick di aggiornamento iniziale ha dato 151/221 tipi al 99%, contro 117/221 sulla alpha.10. È un limite da approfondire. I risultati della alpha.16 sulla griglia principale riguardano il momento della creazione. Sui 91 tipi storici con la cache precedente, le 637 righe mantengono le stesse maschere, gli stessi eventi di attacco e gli stessi valori del danno della alpha.7.

## Colpi in gioco

Il server integrato ha ricevuto tutti i 170 attacchi vanilla inviati e tutti i 216 inviati contro i mob moddati. Si è verificato un calo della salute in 170 e 210 casi rispettivamente. In 30 delle 200 prove vanilla e in 16 delle 232 prove moddate il client non ha inviato un attacco. La serie moddata è statica, la serie vanilla comprende 100 prove in movimento. Gli esiti di invio e ricezione coincidono con la alpha.7.

Due processi distinti su TCP locale con ritardi aggiunti di 0 e 150 ms. Il laboratorio conta gli eventi di attacco e annulla il danno. I tentativi sul vuoto sono pacchetti inviati intenzionalmente quando il client non ha selezionato il bersaglio. Un'altra sessione integrata è stata eseguita contemporaneamente a parte delle prove di rete.

| Bersagli | In movimento | Fermi | Accettati nel vuoto |
|---|---:|---:|---:|
| Mucca | 78/79 | 32/32 | 0/53 |
| Quattro tipi moddati | 28/29 | 15/16 | 2/98 |

La mucca ha perso un colpo nella prima serie a 3 blocchi con 0 ms aggiunti. Nei test moddati le quattro discrepanze sono su Hippocampus. La prova ha riutilizzato le quattro sequenze apprese dall'amministratore nella alpha.5. Bluegill non ha prodotto attacchi positivi in movimento e Modern Remnant non ne ha prodotti in movimento a 150 ms. Non si può dedurre una buona copertura da questi casi.

## Riproduzione

Preparare Windows, JDK 21, NeoForge e `launch.json` come indicato in [lab/multiplayer/README.md](../lab/multiplayer/README.md). Estrarre i risultati in `verifica`. Gli hash delle 29 dipendenze condivise sono in `all320/game-mods.json`. La cartella mods deve contenere solo le dipendenze. I profili nell'archivio servono per ripetere la prova a cache calda. Non vengono distribuiti nel JAR.

```powershell
python -B lab/multiplayer/evaluate.py verifica/all320
python -B lab/multiplayer/synced.py --hidden --launch launch.json --mods mods --jar perfecthitbox-0.6.0-alpha.16.jar --cache verifica/poses-v8 --manifest verifica/all.txt --out nuova-prova
python -B lab/multiplayer/evaluate.py nuova-prova
python -B lab/multiplayer/run.py accuracy --hidden --launch launch.json --jar perfecthitbox-0.6.0-alpha.16.jar --cache verifica/poses-v8 --out mucca --delays 0,150 --gap --static
python -B lab/multiplayer/run.py accuracy --hidden --launch launch.json --jar perfecthitbox-0.6.0-alpha.16.jar --cache verifica/poses-v8 --out quattro --delays 0,150 --gap --static --pack --mods mods --transitions verifica/transitions-v1
```

Per ripetere la griglia dopo l'inizializzazione aggiungere `--settle 4` e scegliere un'altra cartella di uscita. I risultati di rete e le pose non sono deterministici tra sessioni. La prova di generazione completa ha usato il registratore accelerato. Nella alpha.14 una prova di importazione in partita ha ricreato 8 profili moddati su 8 rimossi da una cache preesistente. Il tempo completo di creazione da zero durante il gioco e l'importazione di tutti i tipi da un amministratore remoto sono ancora da verificare.

## Prestazioni

Due confronti su TCP locale con ordine invertito. Cache calda, 16 blocchi di portata, F3+B spento, 4 secondi di riscaldamento e 8 secondi misurati per scena. Nessun altro gioco di laboratorio in parallelo. Il client ha usato Intel Graphics. Gli FPS delle due prove sono mediati per configurazione. Il segno positivo indica FPS più alti con la mod.

| Mob in movimento | FPS senza | FPS con | Variazione media | Prima coppia | Seconda coppia |
|---|---:|---:|---:|---:|---:|
| 32 | 1.403,16 | 1.490,32 | +6,21% | +7,27% | +5,19% |
| 100 | 689,21 | 679,49 | −1,41% | −3,59% | +0,90% |
| 300 | 267,72 | 273,75 | +2,25% | +5,51% | −1,06% |

La perdita maggiore osservata è del 3,59%. Tutti i 192 attacchi inviati a mod attiva durante le prove sono stati accettati. Il server ha mantenuto circa 20 TPS. Le variazioni tra avvii non permettono di concludere che la mod aumenti gli FPS. La prova non copre la generazione delle pose da zero, F3+B, il boss o le prestazioni con 300 mob provenienti da mod diverse.

```powershell
python -B lab/multiplayer/run.py perf --hidden --launch launch.json --jar perfecthitbox-0.6.0-alpha.16.jar --cache verifica/poses-v8 --out ab --reach 16 --seconds 8 --warm 4 --order off,on
python -B lab/multiplayer/run.py perf --hidden --launch launch.json --jar perfecthitbox-0.6.0-alpha.16.jar --cache verifica/poses-v8 --out ba --reach 16 --seconds 8 --warm 4 --order on,off
```

## Controlli di convalida

Nove scenari superati in nove tentativi in tempo reale con sintesi in `live/summary.json`. Il banco comprende due controlli positivi, parete, bersaglio più vicino, cambio di mira, invisibilità, riduzione della portata, teletrasporto e duplicazione del pacchetto. Nessun colpo inatteso. La verifica riguarda questi scenari controllati.

```powershell
python -B lab/multiplayer/guard.py --hidden --launch launch.json --jar perfecthitbox-0.6.0-alpha.16.jar --cache verifica/poses-v8 --live --out protezioni
```
