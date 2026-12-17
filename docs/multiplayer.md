# Perfect Hitbox 0.6.0 · Obiettivo multiplayer

Lo sviluppo parte dalla 0.5.20 (b9d9102). Il server dedicato decide se l'attacco è valido usando lo stato del mondo, il tracciamento del giocatore e i profili locali. I giocatori ordinari non inviano geometria, momenti del colpo o dati di danno. I profili mancanti vengono richiesti a un amministratore autorizzato, verificati e salvati. Il funzionamento solo server deve restare disponibile anche senza amministratore con i limiti dei profili disponibili.

## Criteri di completamento

- Almeno il 99% di accordo geometrico per tipo nella griglia misurabile. Documentare separatamente dati mancanti, entità non selezionabili e modelli non validi.
- Almeno il 99% degli attacchi legittimi confermati fino a 150 ms RTT per condizioni verificate. Al massimo lo 0,1% di falsi positivi sui casi negativi e tutti i controlli antiabuso superati.
- Client e server con costo aggiuntivo sotto il 5% sui carichi concordati, 20 TPS. Confrontare gli stessi carichi in ordine inverso e tenere distinti FPS, tempi dei tick e ritardi di rete.
- Nessun adattatore per singolo mob. Conservare precisione, F3+B e prestazioni della 0.5.20 in singleplayer.

## Prove previste

Client nascosti e server separati, accesso con e senza Perfect Hitbox, importazione automatica e riavvio con cache, latenza di andata e ritorno aggiunta di 0, 30, 60, 100, 150 e 250 ms, portate 3, 12, 16 e 20 blocchi. Provare mob fermi, in movimento e in attacco, vanilla, 19 mod, i 91 tipi precedenti, Charybdis e Cobblemon. Controllare anche gli spazi vuoti, la precedenza di altri bersagli, muri, teletrasporti, pacchetti duplicati e interruzioni del tracciamento.

I dati di una scena non certificano le altre. Conservare il JAR verificato, i sorgenti e le misure grezze per le build di prova.

## Funzionamento della alpha.7

Il server misura il tempo di andata e ritorno con i ping del gioco. Usa almeno tre risposte coerenti, scarta le misure scadute e disattiva la compensazione a partire da 200 ms. Con entrambi i lati aggiornati il server invia codici casuali dopo gli aggiornamenti degli oggetti tracciati. Il client restituisce una ricevuta alla fine del tick e, prima dell'attacco, indica l'ultima ricevuta. I codici permettono al server di riprodurre le interpolazioni avvenute tra due messaggi di movimento. Una ricevuta conferma la consegna di un codice e non può dimostrare cosa sia comparso sul monitor.

La stima di rete ha un limite di tre tick. Si controllano separatamente l'arrivo della conferma e l'uso per il clic, entro 95 ms dalla conferma e nello stesso tick server del messaggio che prepara l'attacco. Il codice in uso al clic può quindi risalire al massimo a cinque tick prima. Il server verifica la portata e la linea di vista del punto ricostruito e di quello traslato sul corpo attuale. Se la conferma non è utilizzabile resta la verifica ordinaria sullo stato corrente. Il server scarta un secondo tentativo nello stesso tick e rifiuta i bersagli che il giocatore con la mod non sta più tracciando.

La compensazione ordinaria copre 0,9 blocchi. La [alpha.23](alpha23.md) distingue anche il ritardo di interpolazione dallo spostamento fisico per le connessioni con una cronologia completa di ricevute. Per corpi larghi più di 1,5 blocchi è possibile raggiungere il 62,5% della larghezza, con un tetto di 1,25 blocchi e solo su traiettorie continue entro 0,25 blocchi per tick. In questo caso si controllano anche il percorso tra i due punti di contatto e le entità sul segmento di mira attuale. Passeggeri e corpi multipart mantengono la validazione corrente. L'eventuale compensazione del proprietario in singleplayer rimane separata in memoria.

## Apprendimento delle transizioni

Un amministratore con livello 4, client aggiornato e profilo animato di base già disponibile può ricevere una richiesta quando inizia a vedere un mob. Il client osserva un solo mob per volta e raccoglie i primi 49 tick consecutivi, con testa e corpo allineati e stato fisico stabile. La compressione avviene in background. Il server verifica permessi, richiesta, identità, stato, tempi, formato e limiti di memoria, poi conserva la registrazione in `config/perfecthitbox/transitions-v1`. I profili di base restano in `poses-v6`. L'amministratore è una fonte fidata per i modelli, i normali giocatori non possono installare profili.

La sequenza osservata si applica ai primi 49 tick compatibili. Il codice verifica la posa, le condizioni fisiche correnti e la variante riconosciuta. Non copre ancora tutte le transizioni durante il combattimento, i cambi di stato intermedi, gli angoli diversi dalla posa neutra o le animazioni casuali. Un mob che cambia topologia, viene perso di vista o supera il tempo massimo di campionamento può restare senza registrazione. Il server mantiene i profili esistenti in questi casi.

## Interpretazione delle misure

Il [laboratorio](../lab/multiplayer/README.md) avvia una distribuzione dedicata NeoForge GameTestServer e un client in due JVM su desktop privati Windows. Le prove di rete usano TCP su loopback con ritardo aggiunto. Le scene misurano il passaggio dell'attacco fino ad AttackEntityEvent e poi annullano il danno. I controlli separati sui punti vita verificano il danno. I campioni con zero proposte non hanno un tasso di successo. I casi `gap` inviano deliberatamente una proposta anche se il client non ha selezionato il bersaglio. Un evento accettato conta come falso positivo. La frequenza in gioco può essere diversa, soprattutto su server di produzione con altri giocatori e su Internet.
