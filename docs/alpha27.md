# Perfect Hitbox 0.6.0-alpha.27

Build sperimentale per Minecraft 1.21.1, NeoForge 21.1.268 e Java 21. Lo sviluppo è in pausa. Il [JAR](../artifacts/0.6.0-alpha.27/perfecthitbox-0.6.0-alpha.27.jar) corrisponde allo [SHA-256](../artifacts/0.6.0-alpha.27/SHA256.txt) delle prove raccolte qui.

## Cambiamenti

La generazione automatica registra anche la posa seduta e la mano dominante quando producono forme diverse. Il server tiene conto dell'orientamento della cavalcatura. Le tabelle angolari identiche condividono memoria. La cache corrente è `poses-v15`. Il server può leggere le cache precedenti in attesa di aggiornarle tramite proprietario o amministratore.

La correzione visiva gestisce anche modelli che cambiano texture e poi riprendono a disegnare sulla prima. È facoltativa e disattivata per impostazione predefinita. Per provarla installare questa versione sui due lati e aggiungere `-Dperfecthitbox.visualSync=true` agli argomenti JVM del client e del server dedicato. La correzione può spostare visibilmente alcune parti del modello. Nel campione generale lo spostamento massimo dei vertici è stato di circa due blocchi.

## Stato delle verifiche

- **Griglia sul dedicato**. 311 tipi misurabili su 320, di cui 81 vanilla e 230 delle 19 mod. Tutti i 311 hanno raggiunto il 99% con la sincronizzazione attiva. Rispetto alle pose originali passano 307 tipi. La griglia contiene sei pose e 726 raggi per esemplare. Sei varianti Umvuthana non erano selezionabili. Elokosa Howler, Deepling Angler e Drowned Host erano ostruiti. I risultati separati in isolamento non entrano nel totale.
- **Sculptor**. Nella verifica mirata sei esemplari hanno registrato un errore ciascuno su 726 raggi con la correzione. Rispetto all'animazione originale gli errori complessivi erano 45 anziché 6.
- **Importazione**. Con più prove simultanee 10 profili su 12 sono arrivati entro i due minuti del laboratorio. La ripetizione separata ha importato tutti i 12 profili e superato la soglia su 30 esemplari. La nuova verifica dopo riavvio è ancora da eseguire.
- **Regressioni e sicurezza**. 185 test del core superati. Le 637 righe sui 91 tipi storici coincidono con il riferimento, esclusi i tempi. Il primo controllo remoto in parallelo non ha osservato la compensazione richiesta. Ripetuto da solo ha superato i nove scenari.
- **Singleplayer**. Gli otto colpi sul corpo hanno causato danni e gli otto nel vuoto sono stati respinti. Dei 200 tentativi vanilla, 170 sono stati inviati e hanno inflitto danni. Dei 232 tentativi moddati, 216 sono stati inviati e accettati, 210 hanno prodotto danni.

## Attacchi sul Guardian

Le celle riportano gli attacchi accettati sul totale inviato, sommando le portate di 3, 12, 16 e 20 blocchi. Nel vuoto il valore desiderato è zero.

| RTT aggiunto | Movimento | Fermo | Vuoto |
| --- | ---: | ---: | ---: |
| 0 ms | 37/38 | 16/16 | 0/27 |
| 30 ms | 37/37 | 16/16 | 0/28 |
| 60 ms | 36/36 | 16/16 | 0/28 |
| 100 ms | 37/37 | 16/16 | 0/28 |
| 150 ms | 34/35 | 16/16 | 1/26 |
| 250 ms | 11/37 | 16/16 | 14/26 |

Il falso positivo a 150 ms e il calo a 250 ms restano aperti. Il risultato della griglia geometrica non garantisce la stessa precisione nei colpi in movimento.

## Prestazioni

Con 100 Guardian in movimento, F3+B spento e sincronizzazione visiva attiva, la perdita di FPS è stata dell'11,33% e dell'11,75% invertendo l'ordine delle prove. Il server è rimasto vicino a 20 TPS. Con 32 Guardian la prima prova ha misurato una perdita del 25,38% e la seconda un guadagno del 10,09%. La variabilità impedisce una stima stabile su questa scena. L'obiettivo del 5% rimane aperto.

I [risultati salvati](../lab/multiplayer/results/alpha27/) includono le griglie, i riepiloghi e le misure di combattimento e prestazioni. Per eseguire il laboratorio consultare le [istruzioni](../lab/multiplayer/README.md). Lo script `audit_states.py` è in preparazione e presuppone un archivio completo, inclusa la prova di riavvio. I dati pubblicati qui sono parziali. I risultati precedenti sono nel [rapporto della alpha.26](alpha26.md).
