# Perfect Hitbox 0.6.0-alpha.22

Prova sperimentale per Minecraft 1.21.1, NeoForge 21.1.268 e Java 21. SHA-256 del JAR `a66bf11bf0a6f3ca87f11742095112abd1781190f79ec50be06218d17648a807`.

## Attivazione facoltativa

La sincronizzazione visiva resta disattivata per impostazione predefinita. Per provarla, usare questa build sul client e sul server dedicato e aggiungere `-Dperfecthitbox.visualSync=true` agli argomenti JVM di entrambi prima dell'avvio. Il collegamento locale in memoria è escluso. Il server invia un riferimento quando inizia a tracciare per il giocatore un mob idoneo. Dopo un'importazione tardiva o una ricarica delle risorse può essere necessario riconnettersi. Togliendo l'opzione e riavviando si torna al rendering ordinario.

Il registratore confronta più esemplari indipendenti allo stesso istante e con gli stessi angoli. Contrassegna i vertici variabili di profili animati compatibili. Il server usa la propria cache verificata e invia al massimo 32 riferimenti per collegamento, ciascuno entro 30.000 byte. Il canale facoltativo è unidirezionale. Il client può allineare gruppi rigidi solo se almeno metà dei vertici rimane stabile. La trasformazione segue il corpo e agisce sia sui vertici visibili e sulle normali sia sulla selezione. I dati dei mob, le texture e la decisione finale del server rimangono invariati. Sono esclusi i profili con alternative multiple, i modelli incompatibili e i passaggi grafici ambigui.

La cache principale passa a `config/perfecthitbox/poses-v13`. I profili precedenti rimangono disponibili in lettura durante il rinnovo autorizzato. La nuova codifica prova a comprimere le differenze temporali prima di ridurre il dettaglio. Il protocollo facoltativo di importazione e quello delle transizioni cambiano versione. Usare lo stesso JAR per i due lati.

## Confronti sullo stesso esemplare

Due JVM su desktop nascosto, TCP locale. Per ciascun attore, sei pose su 42 tick simulati e 121 raggi per posa. Ogni raggio viene confrontato con la geometria del server sia prima sia dopo la correzione. Un secondo render originale controlla la variabilità. Le due specie identificate dal registratore sono emerse automaticamente fra 320 profili. Nessun identificativo di queste specie è usato nel prodotto.

| Campione paired22 | Errori originali | Errori con sincronizzazione | Spostamento massimo |
|---|---:|---:|---:|
| 9 Guardian | 71 / 6.534 | 9 / 6.534 | 0,685 blocchi |
| 9 Elder Guardian | 53 / 6.534 | 18 / 6.534 | 1,379 blocchi |

Per tutti i 18 esemplari il risultato corretto supera il 99%. In 108 pose su 108 i vertici acquisiti dal dispatcher di Minecraft coincidono con quelli della cattura CPU. La prova verifica i vertici emessi, senza confrontare i pixel sullo schermo. La mucca di controllo coincide. Per lo scheletro il dispatcher emette anche geometria aggiuntiva, 280 facce contro 84. Queste sei pose sono escluse dal confronto dei vertici. Nelle due prove con l'opzione attiva da un solo lato, nessuno spostamento tra le due catture CPU e zero cambi di esito su 14.520 raggi per prova. Entrambi i processi avevano il JAR.

Nel gruppo separato vicino all'origine, 51 dei 53 esemplari superano la soglia. Il Guardian passa da 64 a 9 errori su 6.534 raggi. Naga registra 15 errori e Sculptor 10 su 726. Nella serie estesa Sculptor ne registra 5. La precisione non è quindi stabile per ogni posa e posizione.

## Serie estesa e combattimento

In all22 superano la soglia 308 tipi su 311 misurabili, 81 su 81 vanilla e 227 su 230 moddati. Si contano 60 falsi positivi e 69 falsi negativi su 225.786 raggi. Naga registra 25 errori, Wadjet 12 e Great Thrasher 19 su 726 ciascuno. Sei tipi non selezionabili e tre ostruiti sono esclusi. Le identità e le ragioni si trovano in `all22/evaluated.json`. Questa serie comprende 239 tipi moddati e 81 vanilla. Manca una nuova verifica dei 91 precedenti.

Nella prova TCP con attacchi effettivi sul Guardian il giocatore guarda in avanti e il bersaglio si sposta lateralmente. Il client attacca solo quando rileva un bersaglio, salvo il controllo a vuoto. L'evento viene annullato dopo la verifica per poter riusare il bersaglio. La tabella mostra le accettazioni del server. I colpi a vuoto inviati sono troppo pochi per stimare un tasso di errore.

| RTT aggiunto | Movimento | Fermo | A vuoto accettati |
|---|---:|---:|---:|
| 0 ms | 53 / 62 | 16 / 16 | 0 / 1 |
| 150 ms | 56 / 63 | 16 / 16 | 0 / 1 |

La prova con traiettoria ripetuta evidenzia un problema concreto in movimento. Non misura la frequenza in una partita ordinaria. Il confronto sui raggi non sostituisce questa prova. Il nuoto libero e il comportamento su sessioni lunghe restano da verificare.

## Prestazioni e limite della calibrazione

Una coppia di prove, prima senza prodotto e poi con prodotto e opzione attiva su entrambi i lati. Risoluzione 1280 × 720, F3+B spento, 5 secondi di riscaldamento e 8 di misura. I contatori a fine scena indicano **zero allineamenti riusciti**, sia per 32 sia per 100 Guardian in movimento. I valori osservati, da 1.592 a 1.569 FPS e da 793 a 773 FPS, descrivono il percorso di ripiego. La perdita dell'1,47% e del 2,53% non dimostra il rispetto dell'obiettivo del 5% con la correzione in uso.

Una verifica diagnostica separata a 32 mob ha confermato la consegna del riferimento e 32 tentativi di calibrazione senza successo. Al tick 104 del primo soggetto, fra gli angoli dei triangoli non marcati come casuali, solo 180 distano al massimo 0,001 blocchi dal riferimento arrotondato. Altri 468 distano da 0,115 a 0,155 blocchi. Il requisito di almeno metà dei 792 angoli stabili non è soddisfatto in quella posa. Il campione non dimostra la causa di ogni singolo colpo rifiutato. La prova di combattimento non conta gli allineamenti riusciti.

## Riproduzione

Estrarre lo ZIP di verifica, copiare il JAR nella cartella estratta ed eseguire `python -B audit_visual.py` con Python 3.11 o successivo. Il controllo rilegge gli hash e le maschere, i colpi e i tempi dei frame. I 168 test del core sono passati.

Per ricreare le sessioni Windows, usare `lab/multiplayer/README.md` nei sorgenti e la cache allegata. Usare gli stessi JAR aggiuntivi elencati in `all22/game-mods.json` per le prove su griglia. Per le prove di attacco e FPS usare il solo prodotto oltre alle fixture. Il seed è 424242. La casualità interna può cambiare i risultati fra avvii.

- In `synced.py` usare `--hidden --continuous --control --visual-noise` e i percorsi richiesti. Per paired22, clientOnly22 e serverOnly22 aggiungere `--manifest compare22.txt --dispatcher` e rispettivamente `--visual-sync`, `--visual-client-only` o `--visual-server-only`.
- Per visual22 usare `--manifest focus20.txt --near-origin --visual-sync`. Per all22 usare `--manifest continuous32020.txt --visual-sync`.
- In `run.py` usare `accuracy --hidden --visual-sync --type minecraft:guardian --delays 0,150 --reaches 3,12,16,20 --gap --static` con i percorsi richiesti.
- Per gli FPS usare `perf --hidden --visual-sync --guardians --scenes 32,100 --order off,on --warm 5 --seconds 8 --reach 16` con i percorsi richiesti.
