# Perfect Hitbox 0.3.2 · Geometria preparata al caricamento

Versione diagnostica per Minecraft 1.21.1 e NeoForge 21.1.268. Installare una sola versione del mod per profilo. Il sistema lascia inalterati la selezione effettiva, la portata, i pacchetti, il danno e le collisioni.

Il JAR con DLL verificato sul banco ha SHA-256 `e438b0b7062526c6a4af2c8cc84cefcbc01fbfc3f34d5c5d312719cca838b8e5`.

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

`-Dperfecthitbox.preload=false` all’avvio disattiva la preparazione automatica e gli adattatori. `-Dperfecthitbox.rust=false` controlla separatamente la DLL inclusa. Per compilare con DLL seguire i requisiti della [versione precedente](rust-build.md). Il prodotto ora è `mod/build/libs/perfecthitbox-0.3.2.jar`.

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
