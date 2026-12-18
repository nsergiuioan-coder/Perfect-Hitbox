# Perfect Hitbox 0.6.0-alpha.29

Minecraft Java 1.21.1, NeoForge 21.1.268, Java 21. [JAR](../artifacts/0.6.0-alpha.29/perfecthitbox-0.6.0-alpha.29.jar) · [SHA-256](../artifacts/0.6.0-alpha.29/SHA256.txt) · [Dati e tempi](../lab/multiplayer/results/alpha29/) · [Istruzioni](../lab/multiplayer/README.md)

La build è sperimentale. La sincronizzazione visiva resta facoltativa. Per riprodurre le misure di rete occorre installare la mod su entrambi i lati e usare `-Dperfecthitbox.visualSync=true` su client e server. Può cambiare la posizione visibile delle parti instabili. Su un server senza client compatibile rimane disponibile il controllo sulla posizione attuale.

## Modifiche

Il server conserva la sequenza più recente di risposte consecutive al ping che rispettano lo scarto massimo di 40 ms. Servono ancora tre misure coerenti. Per una conferma arrivata in anticipo dopo un tick, il server può confrontare la durata misurata sul proprio orologio con il ping. Restano gli stessi limiti su cronologia, portata, ostacoli e spostamento massimo.

Il server evita di ricostruire il movimento di un ostacolo quando il segmento del colpo è interamente fuori dal volume che contiene tutte le pose ammissibili. Il volume comprende lo spostamento massimo di 1,25 blocchi. Il filtro conserva il bersaglio proposto ed esclude dal percorso rapido modelli multipart, profili scalati o sostituibili e mob privi di tracciamento. I giocatori ordinari non inviano geometrie.

Il client evita interrogazioni sullo stato della cattura durante il disegno dei cubi se il destinatario dei vertici non può registrarli. Per le raccolte immutabili di cubi e parti figlie verifica l'identità della raccolta. Per quelle modificabili controlla ancora i singoli elementi e il loro ordine.

## Prestazioni

Desktop privato Windows, Intel Graphics, 1280×720, VSync e F3+B spenti, 16 blocchi di portata. Ogni sessione comprende 14 secondi di riscaldamento e 14 secondi di misura. Tutti i Guardian erano in movimento. Con la mod installata, tutti erano sincronizzati e il controllo del disegno diretto ha rilevato zero interruzioni. Il server ha confermato 56 attacchi su 56 in ogni scena.

| Guardian | Ordine | FPS senza mod | FPS con mod | Variazione FPS | ms/tick senza mod | ms/tick con mod |
| ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 32 | Prima senza | 1.541,3 | 1.806,4 | +17,21% | 1,720 | 1,743 |
| 32 | Prima con | 2.043,1 | 1.968,5 | −3,65% | 1,666 | 1,861 |
| 100 | Prima senza | 992,5 | 981,7 | −1,09% | 1,550 | 1,684 |
| 100 | Prima con | 944,1 | 924,3 | −2,10% | 1,475 | 1,692 |

Le somme degli FPS per condizione danno **−1,58% con 100** e **+5,32% con 32**. Tutte le singole prove sono entro il limite di perdita del 5%. La variabilità del controllo a 32 mob impedisce di concludere che la mod migliori gli FPS. Non è stato usato un profiler durante le misure riportate in tabella.

Con circa 20 TPS, il tempo attivo del server è aumentato del **6,46% con 32** e dell'**11,60% con 100**. Con 100 Guardian i 448 tick senza attacco confermato hanno richiesto in media 1,52 ms senza mod e 1,63 ms con mod. I 112 tick con un attacco confermato hanno richiesto 1,50 e 1,92 ms. Questi tempi comprendono tutte le operazioni del tick. L'obiettivo del 5% sul server rimane aperto.

## Attacchi con ritardo aggiunto

Connessione TCP locale, Guardian, portate di 3, 12, 16 e 20 blocchi. Le celle indicano attacchi accettati sul numero inviato. Nel vuoto ogni accettazione è un errore. Il laboratorio annulla il danno dopo la convalida per conservare la scena.

| RTT | Movimento | Fermo | Vuoto |
| --- | ---: | ---: | ---: |
| 0 ms | 37/37 | 16/16 | 0/26 |
| 30 ms | 37/37 | 16/16 | 0/27 |
| 60 ms | 33/36 | 16/16 | 0/29 |
| 100 ms | 36/36 | 16/16 | 0/28 |
| 150 ms | 36/36 | 16/16 | 0/29 |
| 250 ms | 6/36 | 16/16 | 20/28 |

Fino a 150 ms sono passati 179 colpi in movimento su 182 (98,35%), 80 su 80 da fermo e zero su 139 nel vuoto. I tre rifiuti a 60 ms sono avvenuti a 12 blocchi. Un campione di 139 tentativi senza falsi positivi non dimostra un tasso generale inferiore allo 0,1%. A 250 ms il risultato è insufficiente anche nei vuoti. La serie sul JAR consegnato ha precedenza su una prova intermedia che aveva ottenuto 180/181 in movimento.

## Geometria

Con la cache v15 di riferimento, il server ha confrontato sei pose e 726 raggi per esemplare. Dei 320 tipi richiesti, 309 erano misurabili nella scena. Con sincronizzazione visiva attiva hanno superato individualmente il 99% tutti gli 81 tipi vanilla e 228 delle 239 richieste delle 19 mod. Totale di 29 falsi positivi e 43 falsi negativi su 224.334 raggi (99,968% di accordo). La griglia riutilizza la cache. La [prova di importazione e riavvio](alpha28.md) risale alla versione precedente.

Confrontando le stesse decisioni del server con il disegno **prima** della sincronizzazione passano 306 tipi su 309. Le eccezioni sono `mowziesmobs:naga` (26 errori), `upgrade_aquatic:great_thrasher` e `minecraft:guardian` (8 ciascuno). Il risultato sul disegno sincronizzato non garantisce di preservare la posa originale.

La [lista delle esclusioni](../lab/multiplayer/results/alpha29/all29/evaluated.json) comprende sei varianti Umvuthana non selezionabili e cinque tipi ostruiti. Le esclusioni non contribuiscono al punteggio.

In una scena separata, un mob alla volta, vicino all'origine e con il renderer del gioco, i cinque tipi ostruiti hanno superato singolarmente il 99% anche nel confronto con la posa originale. Con sincronizzazione attiva si contano 2 falsi positivi e 15 falsi negativi su 3.630 raggi (99,532%). Il risultato rimane separato dalla griglia principale per la diversa configurazione.

## Controlli

- 202 test del core superati e 9 controlli negativi su server dedicato superati, compresi ostacoli, portata, bersaglio più vicino e duplicati.
- Griglia storica di 91 tipi, 66.066 raggi e 5 discrepanze. Tutti i tipi superano il 99%. Le 637 righe coincidono con la alpha.7 escludendo il tempo della query.
- Server integrato, colpi mirati. 8 su 8 hanno inflitto danni sul corpo e 0 su 8 nei vuoti.
- Server integrato, vanilla. Su 200 tentativi sono partiti 100 attacchi in movimento e 70 da fermo. Tutti i 170 hanno inflitto danni.
- Server integrato, pacchetto di mod. Su 232 tentativi da fermo il client ne ha inviati 216, tutti autorizzati dal server. Si sono osservati danni in 210 casi. I sei senza danno e i 16 senza invio restano distinti dai colpi riusciti.
