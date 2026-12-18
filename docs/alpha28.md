# Perfect Hitbox 0.6.0-alpha.28

Build sperimentale per Minecraft Java 1.21.1, NeoForge 21.1.268 e Java 21. [JAR](../artifacts/0.6.0-alpha.28/perfecthitbox-0.6.0-alpha.28.jar) · [SHA-256](../artifacts/0.6.0-alpha.28/SHA256.txt) · [Dati](../lab/multiplayer/results/alpha28/) · [Ripetere le prove](../lab/multiplayer/README.md)

## Configurazione e modifiche

Le misure qui sotto usano la sincronizzazione visiva facoltativa. Per attivarla installare la mod su client e server e aggiungere `-Dperfecthitbox.visualSync=true` agli argomenti JVM di entrambi. Può cambiare la posizione visibile di alcune parti del modello. Con la sola installazione sul server resta la verifica sulla posizione corrente.

- Il server può anticipare l'invio di un aggiornamento di posizione quando tutti gli osservatori del mob hanno negoziato la sincronizzazione. Usa una cronologia più lunga per ricostruire l'interpolazione. Restano invariati i limiti di distanza, anzianità del colpo e visibilità.
- Il server misura il tempo fra l'emissione dei propri marcatori e le risposte. Quando manca la stima del ping può ricostruire l'interpolazione locale con tre risposte rapide e coerenti, senza concedere tempo di rete aggiuntivo. Durante un attraversamento rapido può respingere un colpo valido se manca la conferma del fotogramma.
- Il client riusa le trasformazioni delle parti rigide se la struttura e i limiti geometrici sono ancora validi. Quando cambia il tipo di posa, la calibrazione riparte. Il client controlla l'identità dell'entità anche se il gioco riutilizza un ID.
- Durante la creazione di un profilo, il client cerca variazioni anche su parti piccole e ricontrolla una posa iniziale apparentemente stabile. La cache resta `poses-v15`. Il nuovo rilevamento si applica ai profili generati di nuovo. I profili già in cache possono conservare il comportamento precedente.

## Attacchi sul server dedicato

Il bersaglio è un Guardian con portate di 3, 12, 16 e 20 blocchi. Il ritardo indicato è l'RTT aggiunto sulla connessione TCP locale. Ogni frazione conta gli attacchi convalidati dal server rispetto ai pacchetti effettivamente inviati. Il banco annulla il danno dopo la convalida. I tentativi che il client ha deciso di non inviare sono esclusi. La colonna del vuoto misura errori, quindi il valore desiderato è zero.

| RTT aggiunto | Movimento | Fermo | Vuoto |
| --- | ---: | ---: | ---: |
| 0 ms | 36/36 | 16/16 | 0/28 |
| 30 ms | 36/36 | 16/16 | 0/28 |
| 60 ms | 32/35 | 16/16 | 0/30 |
| 100 ms | 36/36 | 16/16 | 0/28 |
| 150 ms | 36/36 | 16/16 | 0/28 |
| 250 ms | 8/36 | 16/16 | 16/29 |

Fino a 150 ms il server ha accettato 176 colpi in movimento su 179 (98,32%), 80 su 80 da fermo e zero su 142 nel vuoto. A 60 ms ha perso due colpi a 3 blocchi e uno a 12. Il 99% richiesto è mancato sia a 60 ms sia sul totale in movimento. A 250 ms il risultato peggiora molto. Questa condizione è fuori dall'obiettivo e rimane un limite pratico. L'assenza di falsi positivi in 142 invii non dimostra un tasso sotto lo 0,1% in generale.

## Prestazioni

Desktop privato Windows, Intel Graphics, 1280×720, F3+B e VSync spenti, portata 16, 14 secondi di riscaldamento e 14 secondi di misura per scena. Ogni prova ha confermato 56 attacchi su 56. Il controllo esclude Perfect Hitbox dai due lati. Le due coppie sono eseguite in ordine opposto e hanno la stessa durata. Per il calo aggregato si confrontano le somme degli FPS con e senza mod.

| Guardian in movimento | Ordine | FPS senza mod | FPS con mod | Calo | ms/tick senza mod | ms/tick con mod |
| ---: | --- | ---: | ---: | ---: | ---: | ---: |
| 32 | Prima senza | 1.943,9 | 1.614,1 | 16,97% | 1,619 | 1,587 |
| 32 | Prima con | 1.806,2 | 1.635,2 | 9,47% | 1,545 | 1,652 |
| 100 | Prima senza | 950,9 | 832,9 | 12,42% | 1,510 | 1,580 |
| 100 | Prima con | 899,6 | 873,0 | 2,95% | 1,489 | 1,575 |

I cali aggregati sono del **13,35% con 32** e del **7,82% con 100**. Il costo medio del tick è aumentato rispettivamente del 2,36% e del 5,20%, con circa 20 TPS. Sono state registrate tutte le entità attive e zero interruzioni del percorso di disegno diretto. La variabilità fra i due ordini resta importante. La [alpha.27](alpha27.md) perdeva oltre l'11% con 100 Guardian. Il 5% rimane aperto.

## Importazione, riavvio e controlli

Il laboratorio ha eliminato 12 profili dalla copia iniziale dei 320 profili v15. L'amministratore temporaneo ha ripopolato la cache e il server ha revocato i permessi. Prima del riavvio 30 esemplari su 30 hanno superato la soglia su 726 raggi ciascuno, con 42 errori su 21.780 raggi (99,81%). Il profilo del Guardian rigenerato ha identificato 144 vertici del modello che possono variare fra due istanze.

Alla prima riapertura il server ha ripristinato i 320 profili e tutti i 30 esemplari hanno superato il 99%. Un Piglin adulto è però riapparso cucciolo, cambiando la chiave di selezione del profilo nonostante gli oggetti identici. Il laboratorio ha conservato i dati in `restart28/replay` e ha ripetuto la prova riproducendo anche l'età. Questa impostazione è limitata al banco prove.

I 196 test del core e i nove scenari di controllo remoto sono passati. Questi ultimi verificano fra l'altro ostacoli, precedenza di un bersaglio più vicino, riduzione della portata, teletrasporto e pacchetti duplicati. Con la stima del ping interrotta artificialmente e RTT aggiunto nullo, gli attacchi in movimento sono passati 37 volte su 37, quelli da fermo 16 su 16 e quelli nel vuoto zero su 28.

Il secondo riavvio, senza privilegi, ha caricato 320 profili con gli hash previsti. Età ed equipaggiamento corrispondevano su tutti i 30 esemplari. Tutti hanno superato il 99%, con 22 errori su 21.780 raggi (99,90%). Il Guardian ha ottenuto 725/726 in entrambe le sessioni. Due Fallen Knight sono ricomparsi senza cavalcatura e hanno cambiato 260 risposte del server. Per Drunk Gobs è cambiato un valore sincronizzato e sono cambiate 187 risposte, con accordo del 100% fra client e server in entrambe le sessioni. La persistenza della cache non rende deterministica la generazione dei mob.

## Griglia geometrica

Questa prova riusa la cache v15 di riferimento. La prova di rigenerazione dei 12 profili è separata. Il server ha misurato sei pose e 726 raggi per esemplare. Dei 320 tipi richiesti, 307 erano selezionabili e misurabili nella scena, di cui 79 vanilla e 228 delle 19 mod. Tutti i 307 hanno superato individualmente il 99% con la sincronizzazione attiva. In totale 30 falsi positivi e 40 falsi negativi su 222.882 raggi (99,969%). Rispetto alle pose originali, prima della correzione visiva, superano la soglia 304 tipi.

Le sei varianti Umvuthana non erano selezionabili. Sette altri bersagli erano ostruiti. Le [esclusioni](../lab/multiplayer/results/alpha28/all28/evaluated.json) restano fuori dal totale.

In isolamento, con un solo bersaglio vicino all'origine e il renderer del gioco, i sette tipi ostruiti hanno tutti superato il 99% (5.082 raggi, 0 falsi positivi e 10 falsi negativi). Questo test aggiuntivo comprende cinque tipi moddati e due vanilla. I risultati restano separati perché la scena è diversa.

Una prova diagnostica su una copia strumentata a 3 e 12 blocchi non ha riprodotto i tre errori a 60 ms (36 colpi in movimento accettati su 36). L'esito non sostituisce la serie condotta sul JAR consegnato. Il motivo dei rifiuti rimane da determinare. La prova sui 91 tipi storici e le prove singleplayer della versione precedente non sono state ripetute su questa build.

I dati salvati permettono di ricalcolare i risultati con `audit_multiplayer.py` e `audit_panels.py`. I test in gioco richiedono l'ambiente NeoForge, le dipendenze esterne e la cache descritti nelle [istruzioni del laboratorio](../lab/multiplayer/README.md).
