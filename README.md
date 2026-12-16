# Perfect Hitbox 0.4.0 · Combattimento sperimentale

Per Minecraft Java 1.21.1, NeoForge 21.1.268 e Java 21. Il JAR principale funziona su entrambe le distribuzioni. Provare prima su un mondo di test.

## Installazione

- **Solo server.** Con il server spento, mettere `perfecthitbox-0.4.0.jar` nella cartella `mods` del server e riavviare. I giocatori possono entrare senza Perfect Hitbox se il resto del modpack lo consente. Il server convalida i bersagli delle richieste di attacco. Se il client vede solo aria e non invia un bersaglio, il server non inventa un attacco dal semplice gesto del braccio. F3+B rimane quello del client.
- **Server e client.** Usare lo stesso JAR anche sul client per selezionare la superficie del modello al clic, anche oltre la scatola vanilla. La selezione dipende dal canale opzionale concordato con il server o dal server integrato. Un client con Perfect Hitbox collegato a un server privo del canale conserva la selezione normale.
- **Aggiornamento.** Rimuovere le copie precedenti di Perfect Hitbox e del relativo adattatore. Il JAR principale non richiede adattatori. Il modulo Midnight della stessa versione resta opzionale e va solo sui client con il boss Midnight 1.0.0. Non installare il pacchetto ZIP o i JAR di laboratorio.

## Generare i profili dei nuovi mob

1. Su una copia locale fidata del modpack con Perfect Hitbox, aggiungere l'argomento JVM `-Dperfecthitbox.exportProfiles=true` e aprire un mondo di prova in giocatore singolo senza aprirlo in LAN.
2. Attendere il messaggio in chat con il numero di profili e gli eventuali errori. Il client esamina il registro in gruppi di quattro tipi per fotogramma, crea entità temporanee senza inserirle nel mondo e misura tre pose per tipo. Controllare `latest.log` per gli errori. Se non ci sono profili nuovi non viene scritto alcun file. Verificare sempre data e numero dei profili.
3. Rimuovere l'argomento JVM. Copiare il nuovo `perfecthitbox-export.bin.gz` dalla cartella di gioco dell'istanza in `config/perfecthitbox-extra.bin.gz` sul server spento. Riavviare e verificare in `latest.log` il messaggio `Perfect Hitbox loaded`. Per giocare in locale usare la cartella config dell'istanza e riavviare il gioco.
4. Ripetere dopo cambi di mod o modelli. Il file è un pacchetto unico che sostituisce il precedente. I 160 profili integrati hanno precedenza. I multipart usano le parti effettive. Un file illeggibile viene ignorato. Per tornare ai profili integrati rimuovere il file e riavviare.

Il server legge solo il file locale scelto dall'amministratore. Non accetta modelli dai giocatori. L'esportatore usa la variante predefinita e approssima la superficie con celle. Usare un profilo generato con le stesse versioni dei modelli, perché i nomi dei tipi non identificano la versione. Su alcuni modelli il risultato può essere peggiore della scatola nativa. Per i risultati del test vedere il rapporto allegato.

## Cosa decide il server

Sul thread del server la verifica intercetta la richiesta di attacco vanilla contro un mob o una sua parte, dopo il controllo del confine del mondo. Ricalcola origine, direzione, portata, limite del primo blocco e primo bersaglio intersecato a partire dallo stato locale. Il pacchetto propone soltanto un ID. Un secondo tentativo contro un mob nello stesso tick viene rifiutato. Non è previsto il riavvolgimento dello stato per compensare il ping.

- Per i mob multipart il server usa le parti selezionabili attuali, inclusa la loro implementazione di `clip`. Per Charybdis con Midnight questo comprende la superficie mobile del boss. Deve coincidere anche l’ID della parte.
- Per gli altri mob conosciuti il JAR contiene profili di collisione generati offline per 160 tipi, con tre orientamenti della testa. Il server adatta il profilo a posizione, scala, dimensioni e rotazione correnti. Questi volumi approssimano l’animazione. Non seguono con esattezza gli arti, le varianti o le trasformazioni introdotte da altre mod o pacchetti di risorse.
- Per i tipi nuovi senza profilo né parti il server verifica il raggio sulla scatola nativa. Il client può comunque interrogare il loro renderer. Un profilo mancante può quindi impedire di colpire una sporgenza.

Il controllo riguarda l’attacco corpo a corpo vanilla del giocatore. Proiettili, abilità con pacchetti propri, attacchi secondari ad area, PvP e collisioni di movimento restano fuori ambito. Minecraft e le altre mod continuano a decidere danni, cooldown ed eventuali immunità. La scansione delle entità al clic ha un costo proporzionale alla popolazione caricata, da valutare su server molto affollati. La versione è sperimentale.

La [nota sul client](docs/preload.md) descrive il campionamento delle pose e le limitazioni dei renderer. Il rapporto 0.4.0 documenta i test e le differenze osservate.
