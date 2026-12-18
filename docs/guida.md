# Perfect Hitbox 1.0.0

[Scarica la mod](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/tag/v1.0.0)

## Installazione

Metti una sola copia di `perfecthitbox-1.0.0.jar` nella cartella `mods` e rimuovi le versioni precedenti di Perfect Hitbox e l’eventuale vecchio adattatore Midnight di Perfect Hitbox. L’addon `midnight-charybdis-1.0.0.jar` aggiunge il boss e può restare installato. In singleplayer basta installare la mod nel client. Per la compensazione del movimento in multiplayer usa la stessa versione su client e server.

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

[Rapporto completo](https://github.com/nsergiuioan-coder/Perfect-Hitbox/blob/v1.0.0/docs/alpha29.md) · [Misure e verifiche](https://github.com/nsergiuioan-coder/Perfect-Hitbox/tree/v1.0.0/lab/multiplayer/results/alpha29) · [Ripetere le prove](../lab/multiplayer/README.md)

## Cosa calcola il programma

Il client dell'amministratore crea entità temporanee e campiona il renderer su più orientamenti. Quando il modello cambia nel tempo salva fino a 49 campioni per orientamento. Per gli elementi statici dipendenti dall'osservatore può campionare angoli di vista differenti. La registrazione è distribuita fra i fotogrammi. La compressione delle traiettorie avviene in un processo di lavoro della JVM. Durante il gioco normale il client interroga il renderer al clic. La diagnostica continua è facoltativa.

Il server usa le proprie coordinate, la direzione accettata, le rotazioni del mob, le dimensioni, la portata e il tempo di osservazione. Ricostruisce la superficie quando serve e riutilizza la posa se le condizioni coincidono. Le traiettorie riconosciute come cicliche vengono ripetute. Una sequenza non ciclica si ferma all'ultimo campione. Per i multipart vengono verificate le parti effettive esposte dal server. Il primo blocco e il primo bersaglio hanno precedenza. Un secondo tentativo su un mob nello stesso tick viene rifiutato.

L'ID dell'attacco è una proposta. La mod ricalcola l'intersezione sul server e lascia che Minecraft e le altre mod gestiscano danno, annullamenti e immunità. La sincronizzazione controlla privilegi e richiesta pendente per ID, limiti di dati, dimensioni e indici. Solo i profili mancanti o della generazione precedente possono essere importati. Un amministratore autorizzato può comunque fornire geometria inesatta. Usare account di fiducia e un profilo client con le risorse previste.

## Ambito degli attacchi

Il 99% è un obiettivo di prova per tipo, non una garanzia per qualunque movimento o modpack. L'animazione sul client può dipendere da fase locale, varianti, camminata, stato di attacco, transizioni, ping o effetti grafici. La rappresentazione non interpreta la trasparenza delle texture. Quando il generatore non riesce a produrre un profilo valido, restano disponibili i profili di riserva o la scatola nativa. La prima generazione ha un costo temporaneo. Il tempo di selezione cresce con le entità caricate.

Il controllo copre l'attacco corpo a corpo vanilla del giocatore ai mob. Restano esclusi PvP, proiettili, pacchetti di abilità, danni ad area e collisioni di movimento.
