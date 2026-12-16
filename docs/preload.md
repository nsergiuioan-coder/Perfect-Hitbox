# Perfect Hitbox 0.5.0 · Posa automatica al clic

Versione sperimentale di combattimento per Minecraft 1.21.1 e NeoForge 21.1.268. Installare una sola versione del mod per profilo. Il server convalida gli attacchi corpo a corpo contro i mob. Vedere [installazione e limiti](../README.md).

Il JAR con DLL verificato sul banco ha SHA-256 `b97fb0cea795cbe620921e456c8619da3ac21a061168c8c22b44f0a52e89d5d7`.

La raccolta della geometria di ogni fotogramma è disattivata nel gioco normale. Si attiva con `-Dperfecthitbox.diagnostics=true`, con un osservatore di laboratorio oppure disattivando il ricampionamento al clic. Le statistiche delle pose preparate per fotogramma descritte qui sotto riguardano il percorso diagnostico. La generazione automatica dei profili di collisione per il server è indipendente.

## Posa al clic

Il client campiona un attacco iniziale in `Minecraft.startAttack` dopo i controlli vanilla e l’eventuale annullamento di NeoForge, subito prima della lettura del tipo di bersaglio. Un clic annullato lascia invariata l’ultima misura accettata. Il mantenimento del pulsante per scavare non avvia altre misure. Su una connessione compatibile la scelta locale usa la superficie al clic e passa il bersaglio alla normale routine di Minecraft. Il mirino globale rimane invariato.

`AttackPick.latest()` restituisce l’ultima misura accettata sul thread del client. Confrontare `sequence` per riconoscere una nuova misura. Ogni risultato contiene il raggio aggiornato al tick (`partial=1`), la portata del giocatore, la distanza del primo blocco, l’eventuale UUID vanilla, il fotogramma, le letture per entità e il tempo di acquisizione. Il cambio di mondo o la ricarica delle risorse azzera il risultato. Il costo cresce con le entità caricate perché la scansione considera anche le sporgenze esterne alla scatola di Minecraft.

| Origine | Interpretazione |
|---|---|
| `CLICK` | La geometria corporea è stata campionata al clic dal renderer o da un adattatore facoltativo. |
| `CLICK_VISUAL` | La posa è corrente ma la superficie comprende passaggi visivi che potrebbero essere accessori o effetti. |
| `DISPLAYED` | Il nuovo raggio è stato applicato alla posa dell’ultimo fotogramma completato. L’animazione potrebbe essere cambiata. |
| `UNAVAILABLE` | Posa assente o non valida, entità spostata o ridimensionata, oppure raggio uscito dalla zona garantita dal filtro. |
| `INVALID` | Errore di campionamento o risposta dell’adattatore non valida. |

Per le prime tre origini un valore `hit` nullo indica che il raggio non ha colpito quella superficie entro portata e prima del blocco. Le letture sono indipendenti tra loro, anche se un’altra entità è più vicina. Sono esclusi spettatori, giocatore, telecamera, entità invisibili al giocatore e non selezionabili, con un’eccezione per i genitori dei mob multipart. La selezione propone la prima intersezione al server, che verifica indipendentemente il bersaglio.

Il percorso automatico usa ogni istanza di `Mob` ammessa senza elenchi di specie. Interroga il renderer registrato al tick corrente su uno stack privato, con la traslazione reale del modello e l’illuminazione calcolata dal dispatcher. Il buffer CPU misura direttamente ogni triangolo o quadrilatero `NEW_ENTITY`. Mantiene un’unica primitiva per passaggio, rispetta l’ordine dei buffer in caso di parità e scarta le facce degeneri. Le normali chiamate di disegno del dispatcher non ricevono queste geometrie. Il raggio è limitato dalla portata e dal primo blocco. La superficie di un’entità può sporgere oltre la sua scatola vanilla.

Il filtro degli strati esclude gli accessori già riconosciuti e i passaggi esplicitamente ignorati. Una superficie traslucida viene trattata come corpo se è il solo passaggio utile e tutti i suoi vertici provengono da cubi preparati. Per gli altri passaggi compatibili ma incerti si restituisce `CLICK_VISUAL`. La distinzione può cambiare da una posa all’altra. Formati incompatibili o assenza di facce danno `UNAVAILABLE`. Errori, vertici non finiti o primitive incomplete danno `INVALID`.

Il renderer gira una volta in più per ogni mob idoneo a ogni clic accettato. I buffer forniti non disegnano a schermo, ma il codice delle mod può emettere eventi, aggiornare animazioni, usare buffer propri o produrre altri effetti. Shader, maschere alfa, deformazioni solo GPU e repliche di modelli con stato interno non sono garantiti. Per incompatibilità usare `-Dperfecthitbox.resample=false` per tornare alla lettura della posa mostrata sui mob privi di adattatore. Il calcolo al clic con adattatore rimane disponibile.

Un adattatore facoltativo può implementare `Preload.Adapter.atClick(renderer, entity, eye)` e restituire un `Preload.Placed` con origine mondiale e posa immutabile. Deve usare lo stato corrente senza toccare lo stato grafico. Se restituisce `null`, il percorso automatico rimane disponibile. La previsione sul fotogramma precedente resta una misura separata.

## Filtro prima della copia delle matrici

Per una posa generica con un raggio già disponibile e una base di sola traslazione, si sceglie l’asse sul quale l’intero segmento di mira è più distante dall’origine del modello. Ogni pezzo iniziale del primo passaggio viene proiettato su quell’asse usando i limiti precalcolati e la matrice corrente. Un margine copre gli arrotondamenti delle trasformazioni. Se tutto il pezzo rimane dal lato opposto, si conserva il limite raggiunto senza copiare la matrice. La scatola di Minecraft non limita la geometria.

Al primo pezzo incerto o fuori ordine ricomincia l’acquisizione normale, anche per i pezzi successivi. La numerazione delle facce tiene conto delle facce omesse all’inizio. Se arrivano vertici grezzi, viene ricostruita solo la parte conservata. Se la mira successiva attraversa il limite delle parti omesse, la previsione sulla posa vecchia restituisce `MISSING`. Il nuovo fotogramma usa sempre la sua posa e il suo raggio.

Gli osservatori che richiedono l’intera superficie, le pose personalizzate e i passaggi traslucidi provvisori non usano il filtro. Per disattivare solo questo filtro avviare con `-Dperfecthitbox.filter=false`. La proprietà viene letta una volta all’inizio di ogni fotogramma. Nel laboratorio questo permette di alternare il filtro sullo stesso client.

## Riuso tra fotogrammi

Ogni posa preparata conserva l’ultimo esito, comprese le mancate intersezioni. La previsione può leggerlo soltanto per la stessa posa e con origine del modello, occhio, direzione, portata e distanza della parete uguali. I controlli di validità della posa precedono il riuso. Anche a mirino fermo la posa corrente riceve il suo calcolo. In movimento il risparmio può diminuire.

Il thread di rendering riutilizza le matrici quando la posa è uscita sia dal fotogramma corrente sia dal precedente. Rimuove i riferimenti ai modelli e conserva fino a 512 buffer, ciascuno con al massimo 128 posti. Una posa più grande funziona ancora, ma il suo buffer non viene trattenuto. Il cambio di mondo e il ricaricamento delle risorse svuotano la riserva.

## Cosa viene preparato

Per ogni `ModelPart.Cube` costruito dal client, indipendentemente dal namespace, il mod legge le facce già generate da Minecraft. Copia i vertici nell’ordine di disegno, comprese dilatazioni, specchiature e facce omesse, e prepara triangoli e limiti locali. Per GeckoLib il mod riconosce in modo facoltativo i record `GeoCube`. Legge i quadrilateri pubblici alla costruzione della singola forma. Non serve GeckoLib per avviare un profilo vanilla.

La forma resta associata all’oggetto che l’ha generata. Il sistema non conserva una tabella globale di modelli e non istanzia mob o renderer. Se una mod costruisce la geometria solo alla prima apparizione, anche la preparazione avviene allora. I modelli ricreati al ricaricamento delle risorse ricevono nuove forme. Il dispatcher scarta le pose dei fotogrammi precedenti. Si presume che il modello non riscriva i vertici dell’oggetto dopo la costruzione.

Durante il disegno il sistema conserva le matrici delle sole parti visibili dei passaggi corporei ammessi. In GeckoLib la matrice comprende la rotazione del singolo cubo. Prima di usare un renderer GeckoLib controlla una volta per classe che il metodo di emissione dei quadrilateri sia quello standard. Il flusso grafico viene inoltrato normalmente, contando i vertici e verificando che le coordinate siano finite. Per una posa interamente preparata si controllano prima i limiti trasformati. Solo per i cubi candidati si trasformano i vertici e si esegue il test sui triangoli. La portata include l’estremo e la parete lo esclude.

Se compaiono vertici privi di forma preparata, il sistema ricostruisce le parti precedenti conservate nei rispettivi flussi e prosegue con l’acquisizione completa della 0.2.0. Se i vertici grezzi arrivano per primi, tutta la chiamata segue questo percorso. I passaggi mantengono l’ordine di richiesta dei buffer, anche se il renderer scrive prima nel secondo buffer. Passaggi ambigui e conteggi incoerenti producono rispettivamente `AMBIGUOUS` e `INVALID`.

Il passaggio `entity_translucent` viene considerato corpo soltanto quando è richiesto direttamente dal renderer principale, è l’unico passaggio non escluso, usa quadrilateri nel formato `NEW_ENTITY` e tutti i suoi vertici provengono da cubi preparati. Gli altri casi restano ambigui. È un’ipotesi geometrica. Il passaggio potrebbe rappresentare un effetto visivo senza consistenza fisica. Le maschere alfa, le deformazioni via shader o le modifiche di terzi che spostano i vertici senza cambiarne il numero possono sfuggire ai controlli. Per confrontare con il flusso di vertici effettivamente inoltrato usare `-Dperfecthitbox.preload=false`.

**Il caricamento anticipa la geometria statica.** La posa corrente di un modello generico è ancora disponibile soltanto durante il disegno. La misura `atPick` può quindi mancare. Le interrogazioni `prediction` e `atEnd` restano distinte.

## Adattatori facoltativi

Un’altra mod client può chiamare `Preload.register(adapter)` una sola volta. Il metodo `prepare(renderer, entity, partial)` deve restituire `null` quando il renderer non è supportato, l’entità è invisibile o la copertura delle parti fisiche è incompleta. Altrimenti restituisce un’istantanea immutabile e leggera della posa. La variante con un quarto argomento `Matrix4f dispatch` riceve una copia privata della matrice immediatamente prima del disegno. `first(origin, ray, wallDistance)` riceve l’origine del modello e il raggio nello spazio del mondo. Deve restituire il primo `Hit` oppure `Optional.empty()`. Il metodo facoltativo `reload()` permette di invalidare dati associati alle risorse.

Se la preparazione riesce, il dispatcher esegue il renderer una sola volta con i buffer originali. Se fallisce usa la normale acquisizione. Il prodotto non contiene adattatori specifici per singoli mob. Le grandi superfici acquisite in modo tradizionale possono ancora usare il percorso Rust della 0.2.0.

## Diagnostica e riproduzione

`-Dperfecthitbox.preload=false` all’avvio disattiva la preparazione automatica e gli adattatori. `-Dperfecthitbox.rust=false` controlla separatamente la DLL inclusa. Per compilare con DLL seguire i requisiti della [versione precedente](rust-build.md). Il prodotto ora è `mod/build/libs/perfecthitbox-0.4.0.jar`.

```powershell
.\gradlew.bat -PwithRust build
.\core\native\verify.ps1
python -B lab/server_probe.py --offline
.\lab\preload-smoke.ps1
```

L’ultimo comando usa il classpath locale del banco NeoForge e due JVM indipendenti. Verifica sia la proprietà di attivazione sia l’adattatore, compreso un errore simulato. Il test invoca anche i metodi matematici direttamente con la proprietà disattivata.

Sul banco sono passati 34 test JUnit, 2 test Rust, le 6 prove della DLL e il controllo offline delle dipendenze. Il confronto con i triangoli trasformati per esteso ha restituito la stessa faccia e la stessa distanza per tutti i 2.000 raggi casuali, con 355 intersezioni. Le prove sintetiche verificano anche l’ordine dei passaggi, il caso misto, i vertici mancanti o non finiti, la copia della matrice per l’adattatore e le condizioni per promuovere i passaggi traslucidi. Questi test isolati non misurano la copertura dei renderer in gioco.

Il metodo `perfecthitbox.client.Preload.stats()` fornisce contatori cumulativi. Per un singolo disegno confrontare le letture sul thread di rendering prima e dopo il dispatcher. Un osservatore registrato tramite `Capture.observe` richiede la materializzazione completa per le verifiche e disattiva gli adattatori personalizzati durante l’osservazione.

| Contatori | Significato |
|---|---|
| `modelBaked`, `geoBaked` | Forme preparate, anche da thread di caricamento |
| `modelDraws`, `geoDraws` | Disegni corporei accettati tramite forma e matrice |
| `prepared`, `custom` | Chiamate interamente preparate e rispettivo sottoinsieme gestito dagli adattatori |
| `mixed`, `fallback` | Acquisizioni miste o interamente tradizionali |
| `materialized` | Chiamate preparate ricostruite per un osservatore |
| `translucent` | Passaggi traslucidi accettati con il criterio restrittivo descritto sopra |
| `queries` | Ricerche eseguite sulle pose preparate, incluse quelle senza intersezione |
| `reusedQueries` | Ricerche identiche evitate sulla stessa posa |
| `reusedBuffers` | Buffer di matrici recuperati dalla riserva |
| `skippedMatrices` | Matrici che il filtro ha evitato di copiare |
| `fullySkipped` | Pose preparate interrogate senza alcuna matrice residua |
| `uncovered` | Raggi per i quali il limite conservato non garantisce il risultato |
| `bakeErrors`, `reloads` | Errori di preparazione o adattamento e ricaricamenti del dispatcher |

I contatori misurano il percorso usato e vanno letti insieme agli stati di validità della singola posa. I rapporti storici delle versioni 0.1.0 e 0.2.0 si riferiscono ai rispettivi JAR.
