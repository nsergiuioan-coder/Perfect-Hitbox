# Perfect Hitbox 0.6.0-alpha.26

Minecraft Java 1.21.1, NeoForge 21.1.268 e Java 21. JAR con SHA-256 `36391d6fb6e87f86c0054830b867d1ccc2e954caf71a0788c7997a46b869798e`.

**La mod funziona in singleplayer e su server dedicato.** Restano errori sulle varianti, soprattutto in presenza di equipaggiamento diverso. Non è dimostrato il rispetto del 5% di perdita massima negli scenari misurati.

## Installazione e funzionamento

Mettere il JAR nella cartella `mods` del client e del server dedicato. Per riprodurre le prove con sincronizzazione visiva abilitare `-Dperfecthitbox.visualSync=true` come argomento JVM **su entrambi**. La funzione è sperimentale, normalmente spenta ed esclusa per le connessioni in memoria. Può cambiare visibilmente la posa, con spostamenti di vertici fino a circa due blocchi nel campione mirato. Il server mantiene la decisione sul colpo.

La compensazione usa il tick di ricezione del riscontro sul server per distinguere il ritardo di rete dall'attesa prima del clic. Restano i limiti fisici e temporali sulla correzione. Il client può riutilizzare rotazioni locali di parti rigide dopo le verifiche di struttura e orientamento. Per creare i profili, il client dell'amministratore adegua il lavoro al tempo disponibile tra i frame. I renderer che interrogano il timer vedono una frazione di tick costante durante il disegno dei prototipi isolati. La registrazione non cambia l'orologio del mondo.

## Server dedicato

La prova `all26` usa 121 raggi per ciascuna di sei pose, per un massimo di sette errori ammessi a esemplare. La cache è composta da 309 profili automatici preesistenti e 11 rigenerati in gioco. La verifica riguarda questi esemplari e queste pose.

| Campione | Richiesti | Misurabili | Almeno 99% con sincronizzazione | Errori |
| --- | ---: | ---: | ---: | ---: |
| Vanilla | 81 | 81 | 81 | 15 su 58.806 |
| 19 mod | 239 | 229 | 229 | 57 su 166.254 |
| Totale | 320 | 310 | 310 | 72 su 225.060 |

La media è 99,968% con 31 falsi positivi e 41 falsi negativi. Rispetto alle pose originali sullo stesso server passano **307 su 310**, con 158 errori. La sincronizzazione riduce gli errori di Naga da 60 a 2, di Wadjet da 10 a 1 e di Elder Guardian da 9 a 1. Il confronto storico sui 91 tipi riproduce le 637 righe della alpha.7 a meno dei tempi, usando gli stessi raggi e la cache storica.

Sei varianti Umvuthana non erano selezionabili. Quattro bersagli erano ostruiti. In `isolated26` il laboratorio ha temporaneamente nascosto gli altri mob per il solo calcolo della griglia server vicino all'origine. Elokosa Howler, Deepling Angler e Drowned Host hanno registrato rispettivamente 4, 0 e 6 errori. **Fallen Knight con arco e casco ha registrato 135 errori su 726**, pari all'81,40% di accordo. Anche Sculptor, presente come controllo, è sceso al 98,90% con 8 errori. Nessuno dei risultati isolati è sommato alla tabella.

## Prima importazione e riavvio

Sul collegamento locale il laboratorio autorizza temporaneamente il giocatore come amministratore e revoca i privilegi dopo la generazione. I profili sono richiesti dal server. La prova verifica la rigenerazione di undici file mancanti, non il popolamento di tutta la cache da zero.

| Prova | Sopra soglia con sincronizzazione | Sopra soglia rispetto all'originale | Errori con sincronizzazione |
| --- | ---: | ---: | ---: |
| Importazione prima della correzione del timer, `adaptive26` | 8/11 | 7/11 | 58 |
| Importazione aggiornata, `clock26` | 11/11 | 10/11 | 17 |
| Riavvio a parità di impostazioni, `same26` | 11/11 | 7/11 | 15 |
| Riavvio con controllo del renderer, `restart26` | 10/11 | 7/11 | 55 |

Naga, Wadjet e Sculptor passano nelle tre prove aggiornate. Nel riavvio con controllo del renderer il Pillager aveva uno stendardo sulla testa. Ha registrato 41 errori su 726, pari al 94,35% di accordo. I due riavvii usano gli stessi file verificati tramite hash. L'equipaggiamento può cambiare alla creazione del mob. Le immagini del renderer non sono confrontabili in tutte le passate, come indicano le misure `displayedVsClick` pari a -1.

## Colpi reali

Sul server dedicato sono passati tutti i nove controlli di sicurezza remoti e i 181 test del core sono riusciti. La prova `combat26` usa Guardian, una transizione appresa, spostamento laterale 1,65 volte quello standard e portate 3, 12, 16 e 20. Si contano gli attacchi accettati sul totale inviato. Per il vuoto il valore desiderato è zero.

| Ritardo | Movimento | Fermo | Vuoto |
| --- | ---: | ---: | ---: |
| 0 ms | 38/38 | 16/16 | 0/28 |
| 150 ms | 35/35 | 16/16 | 0/29 |

La serie si è parzialmente sovrapposta alla prova isolata. I numeri non bastano a dimostrare un tasso di falsi positivi inferiore allo 0,1%. Nella build intermedia `final26` passavano 54/54 e 52/52, con 0/56 nel vuoto.

In singleplayer tutti gli 8 colpi mirati al corpo hanno causato danni e gli 8 nel vuoto sono stati respinti. Dei 200 tentativi vanilla, 100 in movimento e 70 da fermo sono stati inviati, accettati e hanno inflitto danni. Gli altri 30 non hanno selezionato il bersaglio. Sui 232 tentativi moddati sono stati inviati e accettati 216 attacchi. Di questi, 210 hanno causato danni. Kobolediator, The Leviathan, Wadjet, Mob Skull, Ferrous Wroughtnaut e Grottol non hanno perso salute. Il conteggio dei danni da solo non identifica la causa. I 16 tentativi senza selezione sono elencati in `integrated26/pack/link.csv` con `client=false`.

## Prestazioni

Sono stati misurati Guardian in moto continuo, senza F3+B, con portata 16, 5 secondi di riscaldamento e 8 secondi di misura per scena. La prova con la mod abilita la sincronizzazione visiva. Gli FPS derivano dai tempi di tutti i frame.

| Build e ordine | Guardian sincronizzati | FPS senza | FPS con | Perdita | TPS con |
| --- | ---: | ---: | ---: | ---: | ---: |
| Intermedia, con e senza | 32/32 | 650,7 | 800,8 | -23,06% | 20,00 |
| Intermedia, con e senza | 100/100 | 590,7 | 363,7 | 38,43% | 20,01 |
| Intermedia, senza e con | 32/32 | 1578,7 | 1830,6 | -15,96% | 20,01 |
| Intermedia, senza e con | 100/100 | 913,8 | 858,3 | 6,07% | 20,00 |
| Consegnata, senza e con | 32/32 | 1602,8 | 926,9 | 42,17% | 20,01 |
| Consegnata, senza e con | 99/100 | 886,4 | 496,3 | 44,01% | 20,04 |
| Consegnata, con e senza | 32/32 | 1637,5 | 1527,7 | 6,71% | 20,00 |
| Consegnata, con e senza | 100/100 | 878,9 | 772,5 | 12,11% | 20,01 |

Le prime due coppie, `rotation26` e `reverse26`, precedono la correzione del timer e usano il JAR intermedio con hash iniziale `fd46cc0ad9c6`, lo stesso di `adaptive26` e `final26`. Le ultime due coppie riguardano il JAR consegnato. In `fps26` solo 99 Guardian su 100 avevano la sincronizzazione attiva. La tabella riporta la misura per trasparenza e il verificatore la contrassegna come incompleta. Nella replica `confirm26` si sono attivate tutte le sessioni. La forte variabilità anche senza mod impedisce di attribuire i guadagni osservati a una singola ottimizzazione.

## Riproduzione

Estrarre lo ZIP di verifica, copiare il JAR nella cartella estratta ed eseguire `python -B audit_receipts.py` con Python 3.11 o successivo. Lo script controlla gli hash degli input, ricalcola le maschere, i totali dei colpi e gli FPS e confronta i 91 tipi storici. Controllare i risultati stampati anche se lo script termina senza errori.

Per le prove in gioco usare i prerequisiti di `lab/multiplayer/README.md`, sempre con `--hidden` e una cartella nuova. Per i comandi che richiedono le mod aggiuntive, usare gli hash in `lab/multiplayer/integrated/mods.json`.

1. Con `poses-v14` eseguire `synced.py --continuous --control --visual-sync --visual-noise --manifest import26.txt --import-list missing26.txt`. Sovrascrivere in una copia della cache gli undici file con quelli generati in `imported`.
2. Con la copia eseguire lo stesso comando senza `--import-list missing26.txt` per `same26`, aggiungere `--dispatcher` per `restart26`. Per `all26` usare `continuous32020.txt` senza dispatcher. Per `isolated26` usare `isolated25.txt` con `--dispatcher --near-origin --solo`.
3. Con la cache originale seguire `lab/multiplayer/INTEGRATED.md` per il singleplayer e `GUARD.md` per `guard.py --live`. Per il combattimento usare `run.py accuracy --visual-sync --type minecraft:guardian --delays 0,150 --reaches 3,12,16,20 --gap --static --travel 1.65 --audit-visual --transitions <transitions-v1>`.
4. Per gli FPS usare `run.py perf --visual-sync --guardians --scenes 32,100 --warm 5 --seconds 8 --reach 16 --order off,on` senza altri giochi in esecuzione. Ripetere con `--order on,off` per la replica.

Per le misure precedenti consultare il [rapporto della alpha.25](alpha25.md).
