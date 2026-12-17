# Perfect Hitbox 0.6.0-alpha.24

Versione sperimentale per Minecraft 1.21.1, NeoForge 21.1.268 e Java 21. SHA-256 del JAR `326954b53c63039a42fe044f59cf1702fe1eafa08d6a39b0bba309fe4fae7428`.

## Sincronizzazione facoltativa

Aggiungere `-Dperfecthitbox.visualSync=true` agli argomenti JVM del client e del server dedicato per provare la correzione visiva. Il canale visual3 richiede entrambe le installazioni e invia riferimenti dal server. La connessione in memoria è esclusa. La cache ora usa `poses-v14` e l'importazione da un amministratore autorizzato usa il protocollo v9. Le vecchie cache valide rimangono disponibili fino all'aggiornamento. I dati dei test si trovano nell'archivio di verifica separato.

La mod confronta pose iniziali di istanze diverse. Per i modelli statici può registrare parti rigide instabili che occupano al massimo il 60% dei vertici dei triangoli, con uno spostamento limitato a metà del raggio e comunque entro due blocchi. Una seconda passata può riutilizzare la correzione solo se la maschera delle parti, le coordinate a tutti gli angoli registrati e i vertici disegnati corrispondono. Il codice mantiene le posizioni dei triangoli collassati quando il profilo li esclude. Le dimensioni del bersaglio sul server e la portata del giocatore restano invariate.

### Confronto tra modello originale, visualizzazione corretta e server

La prova mirata ha usato 19 esemplari di 8 tipi, con 6 pose e 121 raggi per posa. Nello stesso fotogramma il laboratorio ha misurato la geometria originale e quella sincronizzata rispetto al server. Il limite per esemplare è di 7 errori su 726.

| Tipo | Errori originali | Errori sincronizzati | Esito |
| --- | ---: | ---: | --- |
| Great Thrasher, 12 esemplari | 128 | 24 | 2 per esemplare |
| Thrasher | 2 | 2 | Superato |
| Guardian | 9 | 2 | Superato |
| Elder Guardian | 6 | 1 | Superato |
| Mucca | 0 | 0 | Superato |
| Sculptor | 6 | 6 | Superato |
| Naga | 54 | 54 | Sotto soglia |
| Wadjet | 10 | 10 | Sotto soglia |

Il Great Thrasher arriva al 99,72% di accordo dopo la correzione. Nelle 72 pose il confronto fra disegno e modello per il clic ha dato scarto zero. La coda può cambiare visibilmente posizione, con uno spostamento massimo dei vertici di 1,712 blocchi. Per Wadjet il confronto diretto fra disegno e clic non era disponibile. Il confronto dei raggi col server resta misurabile.

## Prova estesa

Sui 239 tipi di 19 mod, 226 dei 228 misurabili superano il 99%. Sugli 81 controlli vanilla ne passano 80 su 80 misurabili. In totale passano 306 tipi su 308, rispetto a 304 con la geometria originale negli stessi fotogrammi. La media del 99,932% su 223.608 raggi include 79 falsi positivi e 74 falsi negativi. Naga registra 71 errori su 726 (90,22%) e Wadjet 10 (98,62%). Le misure riguardano un esemplare per tipo e non certificano ogni possibile variante o animazione.

Sei varianti Umvuthana non erano selezionabili. Altri sei tipi avevano raggi ostruiti. Il resoconto di verifica li elenca separatamente. Una seconda prova vicino all’origine ha misurato Fallen Knight e Creeper Minion senza errori, per un totale di 308 tipi sopra soglia su 310 misurati. Elokosa Howler, Deepling Angler, Drowned Host e Strider rimangono ostruiti. Per ripetere il controllo usare il manifest `occluded24.txt` con `--near-origin`.

Per i 91 tipi storici il server ha ripetuto i calcoli sulla cache precedente, ripristinando 250 profili. Tutte le 637 righe coincidono con la alpha.7 a meno dei tempi. Un tentativo iniziale con una cache v4 non supportata aveva caricato zero profili ed è escluso dal confronto. Questa verifica misura le regressioni nella ricostruzione e non costituisce una nuova acquisizione dei modelli sul client.

## Attacchi reali

La prova su TCP usa Guardian con una transizione già appresa da un amministratore, movimento laterale moltiplicato per 1,65 e portate di 3, 12, 16 e 20 blocchi. Gli attacchi viaggiano sul protocollo di gioco. Le celle indicano colpi accettati sul totale inviato. Per il vuoto il valore desiderato è zero.

| Ritardo aggiunto | Movimento | Fermo | Vuoto |
| --- | ---: | ---: | ---: |
| 0 ms | 37/37 | 16/16 | 0/28 |
| 150 ms | 35/36 | 16/16 | 1/28 |

Quando l'ultimo marcatore autenticato è stato emesso nello stesso tick, il server usa quel riferimento temporale per l'animazione. Il calcolo di posizione conserva la propria stima del ritardo. Se il limite di conferme per tick viene superato, la sequenza incompleta non viene più usata per contare i passi dall'inizio. Restano un rifiuto a 12 blocchi e una falsa accettazione a 16 blocchi, entrambi con 150 ms aggiunti. La registrazione ordinaria non identifica con certezza la causa. Una prova separata con registrazione diagnostica del server ha riprodotto il problema. A 150 ms ha accettato 5 colpi nel vuoto su 27 e respinto 2 colpi validi su 53. Nelle sette discrepanze la ricostruzione del movimento non superava i limiti e il server poteva valutare la posizione corrente. Questa esecuzione usa un server strumentato, è separata dai dati sul JAR distribuito e si trova in `diagnostic24`.

I 175 test automatici del core e i 9 scenari di controllo degli attacchi remoti sono passati. Nessuno dei nove scenari è stato escluso.

## Prestazioni

Una coppia di prove, prima senza mod e poi con mod sui due lati, sincronizzazione attiva, portata 16, F3+B disattivato, 5 secondi di riscaldamento e 8 di misura. La prova usa Guardian in movimento e grafica Intel integrata. Sulle gerarchie di cubi riconosciute il client passa direttamente al renderer una copia corretta della posa della parte.

| Guardian | FPS senza | FPS con | Perdita | MSPT senza | MSPT con |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 32 | 1417,3 | 1408,3 | 0,63% | 3,71 | 3,35 |
| 100 | 887,8 | 784,1 | 11,68% | 1,76 | 1,98 |

Tutti i Guardian avevano la correzione attiva alla fine di ogni scena. Il server ha mantenuto circa 20 TPS. Il caso con 100 Guardian supera il limite del 5%. La variabilità tra esecuzioni e la scelta dei mob limitano la generalizzabilità del dato.

## Riproduzione

Estrarre lo ZIP di verifica, copiare il JAR nella cartella estratta ed eseguire `python -B audit_layers.py` con Python 3.11 o successivo. Lo script controlla gli hash del JAR e della cache, ricalcola i risultati dalle maschere, verifica le serie di attacco e ricalcola gli FPS dai tempi dei frame. Per ripetere le prove in gioco seguire i prerequisiti in `lab/multiplayer/README.md`. Usare i percorsi locali di JAR, configurazione di avvio, cache v14 e output, con `--hidden`.

- Per le griglie usare `synced.py --continuous --control --visual-sync --visual-noise --manifest continuous32020.txt` con la directory delle mod. Per la serie mirata sostituire il manifest con `layers24.txt` e aggiungere `--dispatcher`.
- Per il combattimento usare `run.py accuracy --visual-sync --type minecraft:guardian --delays 0,150 --reaches 3,12,16,20 --gap --static --travel 1.65 --audit-visual --transitions <transitions-v1>`. Le due transizioni allegate derivano dalla calibrazione della alpha.22.
- Per gli FPS usare `run.py perf --visual-sync --guardians --scenes 32,100 --warm 5 --seconds 8 --reach 16 --order off,on`.
- Per i controlli di sicurezza usare `guard.py --live` seguendo GUARD.md.

Queste verifiche riguardano il server dedicato. Il server integrato e l'intero ciclo di prima importazione richiedono una verifica separata sulla versione corrente.
