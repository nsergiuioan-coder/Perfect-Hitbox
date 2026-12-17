# Verifica multiplayer della 0.6.0-alpha.7

Build del 17 dicembre 2026 per Minecraft 1.21.1 e NeoForge 21.1.268. SHA-256 del JAR verificato `5470c30164c9c3367826ba3ef3d65d23e97517709b4ba1ef18bace4909627443`.

Il risultato migliore riguarda la mucca con Perfect Hitbox su entrambi i lati. Rimangono problemi misurabili con i mob moddati. Questa build è una tappa di sviluppo.

## Selezione del bersaglio e rete

Il [banco TCP](../lab/multiplayer/README.md) usa un client nascosto, un processo GameTestServer su distribuzione dedicata, un collegamento locale e un ritardo aggiunto. Il giocatore non ha permessi di amministratore. Il server ha una cache di 318 profili prodotti automaticamente in precedenza. Le prove registrano l'evento di attacco e annullano il danno. Il mirino rimane fisso mentre la mucca si muove lateralmente. Il numero di attacchi inviati può cambiare perché il client non vede sempre lo stesso fotogramma. Le quattro portate sono 3, 12, 16 e 20 blocchi.

| Ritardo aggiunto | Accettati in movimento | Accettati da ferma | Accettati sul vuoto |
| --- | --- | --- | --- |
| 0 ms | 39/39 | 16/16 | 0/25 |
| 30 ms | 40/40 | 16/16 | 0/24 |
| 60 ms | 37/37 | 16/16 | 0/26 |
| 100 ms | 40/40 | 16/16 | 0/25 |
| 150 ms | 37/37 | 16/16 | 0/28 |
| 250 ms | 12/40 | 16/16 | 17/26 |

Fino a 150 ms la 0.5.20 ha accettato 43/189 in movimento, 80/80 da ferma e 105/126 sul vuoto. La alpha.7 ha accettato 193/193 in movimento e 80/80 da ferma. Gli zero falsi positivi in 128 prove non bastano a dimostrare un tasso reale sotto lo 0,1%. A 250 ms la mod disattiva la compensazione. Le prime prove con chunk non attivi o cadenza non controllata sono escluse dal confronto.

Una prova separata della alpha.5 senza Perfect Hitbox sul client ha dato 16/16 da ferma, 8/20 in movimento a 0 ms e 4/22 a 150 ms su due portate, 3 e 16 blocchi. Il client usa il mirino del gioco. Non è un confronto a parità di selezione.

## Apprendimento e riavvio

Con le 19 mod installate e un amministratore di livello 4, la alpha.5 ha registrato automaticamente quattro sequenze in due passate su cinque tipi, compresa la mucca di controllo. La alpha.7 ha ricaricato le stesse quattro sequenze su un nuovo server. Le prove con un giocatore ordinario e ritardo aggiunto di 0 e 150 ms comprendono solo questi quattro tipi moddati.

| Tipo | Portata | Accettati in movimento | Accettati da fermo | Accettati sul vuoto |
| --- | --- | --- | --- | --- |
| Bluegill | 3 | 2/2 | 2/2 | 0/31 |
| Modern Remnant | 12 | 3/3 | nessun invio | 3/26 |
| Hippocampus | 16 | 10/12 | 6/6 | 0/18 |
| Ignited Berserker | 20 | 16/19 | 8/8 | 0/14 |

Totali di 31/36 in movimento, 16/16 da fermi e 3/89 sul vuoto. Il test non certifica gli altri tipi, le transizioni in combattimento o un generico server pubblico.

## Griglie dedicate e singleplayer

Per i 239 tipi delle 19 mod, la griglia confronta sei pose da 121 raggi con i dati client di riferimento. Dei 233 tipi selezionabili, lo Sculptor non fornisce una misura valida. I sei tipi non selezionabili non contano come successi. Sui 232 misurabili la griglia dedicata registra 205 falsi positivi e 117 falsi negativi su 168.432 raggi, pari al 99,81% di accordo. Raggiungono la soglia per tipo 224 su 232.

| Tipo sotto il 99% | Accordo |
| --- | --- |
| Sea Serpent | 87,88% |
| Naga | 91,32% |
| Flare | 92,29% |
| Wadjet | 96,97% |
| Thrasher | 98,21% |
| The Harbinger | 98,48% |
| Bard | 98,48% |
| Tapir | 98,90% |

Il controllo separato sui 91 tipi storici ha mantenuto le stesse maschere di raggi e gli stessi esiti di attacco del riferimento archiviato `68643330e807`. Le griglie verificano il calcolo sul server, senza simulare la rete.

Nella prova dedicata sui 232 tipi, tutti gli attacchi al corpo hanno raggiunto l'evento di attacco e 223 hanno tolto punti vita. Uno dei 232 attacchi sul vuoto ha inflitto danno, sul Sea Serpent. I suoi 88 errori su 726 raggi sono il contributo maggiore agli errori geometrici.

Nel server integrato i 200 casi vanilla comprendono 100 attacchi in movimento accettati, 70 da fermo accettati e 30 casi senza attacco. Nei 232 casi moddati sono arrivati 216 attacchi su 216 proposti, con perdita di punti vita in 210 casi. Gli altri 16 non hanno prodotto un attacco. Questi conteggi coincidono con la 0.5.20 per la serie moddata.

## Controlli ed esclusioni

Sono riusciti i 14 controlli del server dedicato e i 25 controlli obbligatori della [prova con ricevuta e pacchetto trattenuti](../lab/multiplayer/GUARD.md). In questa seconda prova nessuna ricevuta ritardata è risultata idonea per correggere la posizione. Per questo la prova con correzione attiva è conteggiata separatamente.

I 101 test del modulo core sono passati. La prova TCP con movimento ha superato nove controlli in cui la mira mancava il corpo corrente ma raggiungeva quello ricostruito prima della modifica di sicurezza. La validazione su distribuzione dedicata è distinta da un collaudo con più giocatori simultanei, connessioni Internet reali e modifiche ai pacchetti da parte di altre mod. Rimangono da certificare Charybdis e Cobblemon nella matrice multiplayer e le animazioni di attacco.

## Condizioni delle prove di prestazione

Due sessioni per configurazione in ordine inverso, con e senza la mod, su client e server separati sulla stessa macchina. Ciascuna scena usa 4 secondi di riscaldamento e 8 secondi misurati. Il bersaglio si trova a circa 6 blocchi, con portata 16 e quattro tentativi al secondo. Tutti i mob della scena si muovono. F3+B e VSync sono disattivati. I millisecondi per tick includono le attività di rete in coda e sottraggono l'attesa intenzionale del banco. I TPS restano vincolati alla cadenza impostata quando la macchina conclude il lavoro in meno di 50 ms.

Le medie danno lo stesso peso alle due sessioni. La variazione è il rapporto tra le medie con e senza mod, meno uno. Il confronto non misura il costo della prima generazione dei profili. L'archivio contiene anche le misure precedenti della alpha.4 per distinguerle da questa versione.

| Mob | FPS senza mod | FPS con mod | Variazione FPS | ms/tick senza mod | ms/tick con mod | Variazione ms/tick |
| --- | --- | --- | --- | --- | --- | --- |
| 32 | 1404,6 | 1379,0 | -1,82% | 2,574 | 2,749 | 6,80% |
| 100 | 654,9 | 674,8 | 3,03% | 1,644 | 1,745 | 6,16% |
| 300 | 261,3 | 258,3 | -1,18% | 2,093 | 2,246 | 7,28% |

Le due sessioni hanno confermato tutti i 192 attacchi inviati con la mod. Il primo confronto ha superato il 5% di perdita FPS con 32 e 300 mob. La variabilità fra le sessioni richiede cautela nell'interpretare le medie.
