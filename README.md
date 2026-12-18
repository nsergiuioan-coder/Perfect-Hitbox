# Perfect Hitbox 1.0.0

Perfect Hitbox usa la forma dei modelli dei mob per la mira e gli attacchi corpo a corpo. Il server convalida i colpi e il client può mostrare le superfici con **F3+B**.

**Minecraft Java 1.21.1 · NeoForge 21.1.268 · Java 21**

[Scarica il JAR](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/download/v1.0.0/perfecthitbox-1.0.0.jar) · [SHA-256](artifacts/1.0.0/SHA256.txt) · [Note di rilascio](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/tag/v1.0.0)

## Installazione

Metti una sola copia di `perfecthitbox-1.0.0.jar` nella cartella `mods` e rimuovi le versioni precedenti di Perfect Hitbox e il vecchio componente Midnight. In singleplayer basta installare la mod nel client. Per la compensazione del movimento in multiplayer usa la stessa versione su client e server.

La sincronizzazione visiva è facoltativa. Per abilitarla aggiungi `-Dperfecthitbox.visualSync=true` agli argomenti JVM sia del client sia del server. Può cambiare la posizione visibile delle parti animate.

- **Server dedicato**. Un amministratore fidato con privilegi di livello 4, la stessa versione della mod e i modelli del modpack deve accedere una volta. Il server richiede i profili mancanti e li memorizza in `config/perfecthitbox/poses-v15`. I profili validi delle generazioni precedenti restano utilizzabili fino al primo aggiornamento autorizzato. Le varianti restano in `poses-v5/variants-v1`. Se l'amministratore si disconnette prima del termine, al prossimo accesso verranno richiesti i tipi mancanti. Il numero di profili riletti è nel log del server alla voce `Perfect Hitbox restored`.
- **Solo server**. I giocatori possono entrare senza Perfect Hitbox se il resto del modpack lo consente. Si usano i dati della cache, i profili inclusi o le hitbox native. Un server senza dati del modello e senza alcun accesso amministrativo compatibile non può generare ogni profilo. Se il client non rileva il bersaglio e non ne invia l’ID, il server non trasforma il gesto del braccio in danno. F3+B rimane locale.
- **Solo client**. Se il server non offre il canale di combattimento, rimane la selezione normale di Minecraft.
- **Aggiornamenti**. La cache identifica il tipo e la versione della mod che ne possiede il namespace. Per cambi di sole risorse, modelli ridefiniti da altre mod o profili sospetti, a server spento spostare la cartella della cache fuori da config. I profili vecchi in `config/perfecthitbox-extra.bin.gz` e quelli integrati restano disponibili come riserva. La procedura opzionale di esportazione della 0.4.0 genera solo celle statiche.

## Vedere le hitbox

Premi **F3+B**. La griglia verde menta segue la geometria della posa visibile sul client. Premi di nuovo F3+B per nasconderla. La mod usa gli stessi vertici che il gioco sta già disegnando. La distanza fra le linee dipende dalle dimensioni del mob e dalla distanza della telecamera.

La griglia sostituisce il disegno di debug standard del mob solo quando è disponibile. Minecraft mantiene la scatola usata per movimento e collisioni. Se il modello è incompatibile, se manca una superficie valida o se il limite di 65.536 segmenti per fotogramma viene raggiunto, può restare visibile la rappresentazione standard. Sono rispettate le restrizioni di debug del server. Su server remoti la visualizzazione richiede il canale di combattimento di Perfect Hitbox.

La griglia è una guida alla mira. Il server convalida ogni attacco in modo indipendente. La sua ricostruzione può divergere in particolare su modelli con animazioni o varianti. Le porzioni trasparenti delle texture possono risultare incluse nella superficie.

## Risultati e limiti

La versione 1.0.0 conserva il codice della alpha.29. Abbiamo verificato che le 194 classi compilate sono identiche e rieseguito tutti i 202 test del core con esito positivo. Le misure in gioco provengono dalla alpha.29.

- Con la sincronizzazione visiva attiva, 309 tipi su 309 misurabili hanno superato singolarmente il 99% di accordo geometrico. Altri cinque hanno superato la soglia in una scena separata. Sei tipi non selezionabili restano esclusi. Rispetto alle pose originali, prima della sincronizzazione, hanno superato la soglia 306 dei 309 tipi della scena principale.
- Fino a 150 ms di ritardo aggiunto il server ha accettato 179 colpi in movimento su 182 e zero su 139 nel vuoto. Tre colpi sono stati rifiutati a 60 ms. A 250 ms il server ha accettato 20 attacchi su 28 nel vuoto e solo 6 su 36 in movimento.
- Con 100 Guardian in movimento e F3+B disattivato, gli FPS sono diminuiti in media dell’1,58%. Il server ha mantenuto 20 TPS con un aumento del tempo per tick dell’11,60%, da 1,51 a 1,69 ms.

[Rapporto completo](docs/alpha29.md) · [Misure e verifiche](lab/multiplayer/results/alpha29/) · [Ripetere le prove](lab/multiplayer/README.md)

## Compilazione

Con JDK 21, esegui `./gradlew :core:test :mod:jar` dalla radice del progetto. Su Windows usa `.\gradlew.bat :core:test :mod:jar`. Trovi il JAR in `mod/build/libs/`.

## Cosa calcola il programma

Il client dell'amministratore crea entità temporanee e campiona il renderer su più orientamenti. Quando il modello cambia nel tempo salva fino a 49 campioni per orientamento. Per gli elementi statici dipendenti dall'osservatore può campionare angoli di vista differenti. La registrazione è distribuita fra i fotogrammi. La compressione delle traiettorie avviene in un processo di lavoro della JVM. Durante il gioco normale il client interroga il renderer al clic. La diagnostica continua è facoltativa.

Il server usa le proprie coordinate, la direzione accettata, le rotazioni del mob, le dimensioni, la portata e il tempo di osservazione. Ricostruisce la superficie quando serve e riutilizza la posa se le condizioni coincidono. Le traiettorie riconosciute come cicliche vengono ripetute. Una sequenza non ciclica si ferma all'ultimo campione. Per i multipart vengono verificate le parti effettive esposte dal server. Il primo blocco e il primo bersaglio hanno precedenza. Un secondo tentativo su un mob nello stesso tick viene rifiutato.

L'ID dell'attacco è una proposta. La mod ricalcola l'intersezione sul server e lascia che Minecraft e le altre mod gestiscano danno, annullamenti e immunità. La sincronizzazione controlla privilegi e richiesta pendente per ID, limiti di dati, dimensioni e indici. Solo i profili mancanti o della generazione precedente possono essere importati. Un amministratore autorizzato può comunque fornire geometria inesatta. Usare account di fiducia e un profilo client con le risorse previste.

## Limiti

Il 99% è un obiettivo di prova per tipo, non una garanzia per qualunque movimento o modpack. L'animazione sul client può dipendere da fase locale, varianti, camminata, stato di attacco, transizioni, ping o effetti grafici. La rappresentazione non interpreta la trasparenza delle texture. Quando il generatore non riesce a produrre un profilo valido, restano disponibili i profili di riserva o la scatola nativa. La prima generazione ha un costo temporaneo. Il tempo di selezione cresce con le entità caricate.

Il controllo copre l'attacco corpo a corpo vanilla del giocatore ai mob. Restano esclusi PvP, proiettili, pacchetti di abilità, danni ad area e collisioni di movimento. Vedere le [note sul client](docs/preload.md) e il rapporto 0.5.3 per le condizioni di misura.

<details>
<summary>Risultati delle versioni precedenti</summary>

## Prestazioni del client nella 0.5.20

Durante il rendering, Perfect Hitbox ora cambia solo il buffer necessario per il modello o lo strato che sta osservando. Minecraft continua a chiamare direttamente i renderer. La mod evita anche di registrare il passaggio di ogni entità quando la diagnostica e F3+B sono disattivati. La selezione al clic e la convalida sul server usano gli stessi calcoli della 0.5.19.

Nel test in singleplayer con 32 mob moddati, la 0.5.20 ha registrato 571,4 FPS contro 595,0 senza Perfect Hitbox. Il calo complessivo è stato del 3,97% contro il 7,88% della 0.5.19, ciascuna versione confrontata con i propri controlli. Le due coppie della 0.5.20, eseguite in ordine inverso, hanno dato cali del 2,94% e del 4,98%. Il server ha convalidato 200 attacchi su 200.

Il test usa 1280×720, grafica veloce, distanza di rendering 6, portata 16, profili precaricati, F3+B e VSync disattivati. Un bersaglio animato riceve quattro attacchi al secondo tra 31 comparse ferme. Il banco annulla il danno dopo la convalida per mantenere la scena invariata. Le misure coprono due sessioni da 25 secondi per condizione e possono variare con hardware e modpack.

Sulla griglia di 168.432 raggi per versione, entrambe le build hanno dato un solo falso positivo sullo stesso punto di Wadjet e zero falsi negativi. I 189 raggi con esito diverso tra le sessioni sono cambiati anche nella rispettiva geometria di riferimento. Sculptor è rimasto fuori dalla griglia per assenza di una misura valida. In gioco, 216 attacchi su 216 inviati nel pack e 100 su 100 sui bersagli vanilla in movimento sono stati confermati in entrambe le versioni.

## Posa al clic nella 0.5.19

Per il proprietario del server integrato, la mod confronta l'età del mob usata dal renderer con il tempo trascorso da quando il server ha iniziato a seguirlo. Per i profili animati, quando posizione, dimensioni, orientamento e tempi sono compatibili, la mod conserva il triangolo selezionato durante il clic. Il server ripete l'intersezione usando la sua mira e la sua portata, poi controlla pareti e bersagli interposti. La posa resta in memoria per un solo attacco e scade dopo 100 ms. I giocatori remoti e i server dedicati continuano a usare i profili del server.

Su 232 tipi di mob moddati con mira fissa e portata di 12 blocchi, il client ha inviato 216 attacchi. Il server integrato li ha confermati tutti in due esecuzioni. La 0.5.17 ne aveva confermati 205. In 16 casi il client non ha selezionato il bersaglio. Sei attacchi confermati non hanno ridotto la salute, come nella prova senza Perfect Hitbox. Ripetendo il test con il primo tentativo dopo otto tick, le conferme sono salite da 184 a 215 su 215 invii. Queste percentuali misurano l'accordo sugli attacchi inviati nella scena di prova.

## Attacchi in movimento nella 0.5.17

Per il proprietario di una partita in singleplayer, il server integrato tiene traccia degli aggiornamenti di posizione inviati per i mob osservati. Al clic confronta la posizione locale con il percorso ricostruito dal server. Se trova una corrispondenza entro 0,001 blocchi, usa quel solo istante per verificare il colpo. Può interpolare tra due campioni o completare lo spostamento già trasmesso. La correzione è limitata a 0,9 blocchi e si azzera dopo un teletrasporto. Portata, direzione, pareti e priorità dei bersagli restano sotto il controllo del server.

Questo confronto avviene solo in memoria. I client remoti e i server dedicati conservano la validazione sulla posizione corrente. Sono esclusi dalla compensazione i mob a più parti e i passeggeri. La correzione riguarda la posizione del mob. L'orientamento e le animazioni dei singoli elementi possono ancora differire.

La generazione automatica dei profili può anche comprimere movimenti condivisi da più vertici. Usare la stessa versione su entrambi i lati per leggere i nuovi profili.

Nel test in singleplayer su dieci tipi vanilla con traiettoria diagonale e portata di tre blocchi, la 0.5.13 ha inflitto danno per 69 attacchi inviati su 100. La 0.5.17 ha raggiunto 100 su 100 in due esecuzioni della stessa prova in movimento. Invocando invece `Minecraft.startAttack` prima del tick, 544 clic simulati hanno prodotto 200 attacchi inviati e 199 con danno. Il risultato riguarda questa traiettoria e questi profili in cache. Il server dedicato ha superato 14 verifiche separate di regressione.

## Risultati della 0.5.12

La mod stima quali superfici sono esposte osservando i modelli più grandi da più angoli. Se l'animazione completa supera il limite di 30.000 byte, il generatore prova a mantenere in movimento le superfici più visibili. I modelli statici che rientrano nello spazio disponibile conservano più cifre delle coordinate. Il campionamento ripete la prova della telecamera per distinguere un cambio di prospettiva da una variazione casuale fra esemplari. La geometria può ancora perdere dettagli o movimento.

Con una cache nuova, server dedicato e integrato hanno raggiunto il 99% per 221 tipi su 232 misurabili nelle 19 mod, usando il medesimo riferimento fisso. Con una nuova acquisizione sono 222. Altri sei tipi non erano selezionabili e un modello aveva vertici non validi. Su 232 colpi negli spazi vuoti del riferimento, uno ha inflitto danno a Sea Serpent. Il client ha registrato un errore su 168.432 raggi. I 91 tipi precedenti hanno superato il 99% in entrambe le sequenze. Queste prove sono distinte da quella con Cobblemon riportata più avanti.

## Risultati della 0.5.5

[JAR 0.5.5](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/tag/v0.5.5) · [Dati e verifica](lab/cobblemon/README.md)

La 0.5.5 distingue le varianti quando il mob espone un identificatore compatibile nei dati sincronizzati. Il server richiede il profilo al proprietario o a un amministratore che sta osservando l’entità. La forma viene salvata in coordinate relative alla taglia e riutilizzata per esemplari successivi. La prima cattura della variante è rigida e dipende dalla posa osservata. La generazione delle varianti avviene durante gli incontri. La cache è in `config/perfecthitbox/poses-v5/variants-v1`.

Su 905 specie di Cobblemon il client ha superato il 99% per tutte nella posa frontale provata. Dopo il riavvio il server ha superato il 99% per 306 specie, con un accordo medio del 94,05% in gruppo. L’obiettivo per ogni specie rimane aperto. Il costo FPS della 0.5.5 resta da verificare.

## Base della versione 0.5.3

Versione sperimentale per Minecraft Java 1.21.1, NeoForge 21.1.268 e Java 21.

La 0.5.3 confronta pose iniziali e sequenze continue, registra le differenze fra angoli e mantiene una mappa delle fasi per gli aggiornamenti distanziati. Se necessario, riduce la precisione spaziale delle coordinate prima di rinunciare al movimento. La mod distingue le animazioni che seguono l’età del mob da quelle che iniziano quando viene osservato. Per le geometrie complesse, il generatore riprova conservando gli indici dei triangoli che si appiattiscono, seleziona le facce maggiori entro il limite disponibile e può usare una posa rigida se la topologia cambia ancora. Nei modelli più elaborati può perdere dettagli o movimento. Il server mantiene i limiti di 1.024 triangoli e 30.000 byte per profilo.

La nuova cache viene generata al primo accesso autorizzato. La cartella precedente rimane intatta. Per l’importazione usare la stessa versione su amministratore e server.

</details>
