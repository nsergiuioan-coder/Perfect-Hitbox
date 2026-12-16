# Perfect Hitbox · Proposta tecnica

**16 dicembre 2026 · Da approvare · Prima piattaforma proposta: Minecraft Java 1.21.1, NeoForge 21.1.268, Java 21**

## La prova che decide il progetto

Un giocatore installa Perfect Hitbox. Un boss di un’altra mod apre l’ala oltre il corpo centrale. Il mirino riconosce l’ala, lascia passare il tiro nello spazio vuoto e rispetta un muro davanti al bersaglio. Nessun file di collisione scritto a mano, nessuna modifica richiesta all’autore del boss.

Il primo esame usa il tuo Charybdis con il renderer originale e la collisione personalizzata disattivata nella sola copia di prova. **Il codice distribuito deve ignorare perfino il nome Charybdis.** Ha accesso esclusivamente ai dati generici del gioco e del rendering. Solo il banco di prova può leggere il modello originale per giudicare le risposte.

L’obiettivo finale resta l’installazione automatica su entità vanilla e moddate, comprese quelle con renderer insoliti. Pubblicheremo le combinazioni effettivamente verificate e renderemo visibili le eccezioni. Un renderer che espone solo dati GPU potrebbe richiedere un percorso dedicato.

## Cosa sappiamo già

| Prova già eseguita | Risultato | Come lo usiamo |
|---|---|---|
| Boss originale, una posa e una vista | 970 colpi corretti su 970 raggi a segno, 2.351 miss corretti | Controllo di regressione geometrica |
| Modello con solo riquadro centrale, con e senza Countered’s | Identici su 3.321 raggi, 631 colpi persi e 35 falsi positivi in un’altra posa | Caso in cui la selezione automatica deve migliorare |
| Due sessioni per configurazione, singolo boss | 899,78 FPS con riquadro centrale, 672,58 con il sistema completo | Costo storico del 25,25%, circa 0,375 ms per fotogramma |
| Scena con 32 animali | Controlli separati per loader | Confrontare solo prove abbinate nello stesso ambiente |

Dati locali nei [risultati CSV](../../../../Benchmark%20results.csv) e nell’[archivio delle prove](../../../../Benchmark%20evidence.zip). Il 100% riguarda il campione indicato. Un raggio selezionabile sul client non garantisce che il server accetti il danno. Il limite effettivo di 64 blocchi vale soltanto per la prova estesa.

## Alternative e scelta proposta

| Percorso | Punti forti | Problema da misurare |
|---|---|---|
| Cubi e trasformazioni dei singoli pezzi | Economico sui mob rigidi. Si trasforma il raggio nello spazio locale del pezzo | Non descrive bene una pinna che si deforma senza ossa |
| Vertici emessi dal renderer e intersezioni CPU | Può catturare anche superfici deformabili sconosciute | Copia dei vertici, filtri per effetti e ritardo della posa |
| Selezione tramite GPU | Può riconoscere il pixel frontale e la trasparenza | Lettura asincrona, occlusioni, shader e assenza di GPU sul server |

**Scelta proposta: partire dalla cattura dei vertici sulla CPU**, confrontando subito il calcolo diretto con una struttura BVH, un albero di volumi che permette di escludere gruppi di triangoli. Aggiungere i cubi come percorso rapido solo se producono gli stessi risultati sul modello testato. La GPU resta un esperimento con un costo massimo da misurare. Il progetto non dipenderà da una marca di scheda video.

### Il vincolo del fotogramma

Nel sorgente locale di Minecraft 1.21.1, `GameRenderer.renderLevel` chiama `pick` prima del rendering del mondo. La prima versione calcola in parallelo logico al gioco un risultato diagnostico **dopo** il disegno, senza cambiare bersaglio né infliggere danni. Misura separatamente la previsione disponibile **prima** del disegno. Un risultato esatto ottenuto troppo tardi non supera la verifica per il combattimento.

Confrontare tre strategie sulla stessa registrazione temporale. Usare l’ultima posa come controllo, aggiornare i pezzi rigidi con le trasformazioni correnti quando disponibili, provare una valutazione anticipata limitata ai candidati con dati riproducibili. Evitare una seconda chiamata indiscriminata al renderer, che può avere effetti collaterali. Se mancano dati affidabili, mantenere il comportamento nativo e segnalare il motivo.

### Il percorso di un colpo

1. **Acquisire.** Delimitare ogni entità per mondo, UUID, fotogramma e passaggio. Intercettare senza alterare il flusso di vertici. Ricostruire triangoli e quadrilateri, eliminare triangoli degeneri. Conservare precisione relativa alla camera. Separare geometria del corpo, decorazioni ed effetti. Nell’esperimento iniziale usare la superficie geometrica, senza maschera alfa.
2. **Ridurre il lavoro.** Calcolare i limiti dell’intera sagoma. Un’ala esterna deve restare candidata anche se il raggio manca il centro. Condividere topologia verificata, mai la posa mutabile fra entità. Invalidare dati su cambio modello, risorse, dimensione o scomparsa.
3. **Intersecare.** Cercare il punto più vicino su entrambe le facce, senza attraversare blocchi o bersagli anteriori. Confrontare albero aggiornato e scansione diretta. Misurare acquisizione, aggiornamento e ricerca insieme.
4. **Decidere.** In modalità diagnostica registrare anche le divergenze. Nella versione giocabile sostituire la selezione nativa solo per i modelli con posa valida e percorso server verificato. Conservare le regole del gioco per alleati, immunità, distanza e invulnerabilità.
5. **Confermare sul server.** Separare dati di gioco, rappresentazione geometrica e classi client. Il server ricostruisce autonomamente una posa attendibile quando possibile. Un pacchetto del client non basta a concedere danno, aumentare la portata o stabilire che il bersaglio è visibile. Su modelli solo grafici conservare la logica originale fino a prova contraria.

## Traguardi e criteri per procedere

| Fase | Risultato utilizzabile | Condizione per procedere |
|---|---|---|
| P0 · Banco di prova | Confronto riproducibile con dati indipendenti | Riproduce esattamente i tre campioni storici, inclusi i limiti di portata |
| P1 · Primo prototipo | JAR diagnostico client con acquisizione automatica, mappa di puntamento e report dei costi | Riconosce il boss senza dati dedicati, supera le soglie geometriche a posa nota e documenta il ritardo reale |
| P2 · Selezione in tempo reale | Mirino sperimentale, con percorso rapido per modelli rigidi | Supera le stesse soglie al momento effettivo del puntamento, compresi movimenti rapidi, più il budget FPS. In caso contrario resta diagnostico |
| P3 · Combattimento | Singolo giocatore e server dedicato su profili verificati | Due client, 0/50/150 ms di latenza simulata, mira normale e proiettili, nessun colpo oltre muro o portata, un solo danno per attacco, un solo proprietario per area |
| P4 · Compatibilità e beta | JAR autonomo, diagnostica F3+B, configurazione facoltativa, elenco di compatibilità e istruzioni di rimozione | Test vanilla, GeckoLib, renderer personalizzati, animazioni sostitutive, mod di combattimento e server senza librerie grafiche. Nessun crash nei casi dichiarati, report esplicito dei casi esclusi |
| P5 · Esperimenti separati | Trasparenza, GPU, collisione continua e superfici calpestabili | Per ogni funzione dimostrare un vantaggio misurabile sulla stessa scena e assenza di regressioni. Fisica e movimento restano opzionali |

**Prova anticipata di fattibilità server durante P1.** Eseguire il nucleo matematico in assenza dei moduli client. Per un animale vanilla, un modello a ossa e il boss deformabile, inventariare geometria, tempo, animazioni e trasformazioni ricostruibili indipendentemente. Se solo il client conosce la posa, dichiarare subito quella classe sperimentale. La pubblicazione multiplayer dipende da P3.

### Tre decisioni proposte per la prima versione

1. **Cosa si può colpire.** Contano la superficie fisica continua del corpo, le ali, i denti, le corna e la lana visibile. Per ora restano fuori armatura aggiuntiva, oggetti impugnati, ombre, testi, bagliori duplicati, fasci di luce e particelle. L’armatura mantiene gli effetti già previsti dal gioco. Un passaggio misto che non si riesce a classificare rende il modello sperimentale. Il riferimento del test annota le parti indipendentemente dal filtro del prodotto.
2. **Cosa blocca la pubblicazione.** P2 richiede il boss personalizzato sul client. Una beta di combattimento può essere limitata alle famiglie che superano P3 anche se il boss non è riproducibile sul server. In quel caso non dichiarare compatibilità universale o supporto al combattimento per il boss. Nel profilo normale mantenere le hitbox native delle entità multipart già funzionanti.
3. **Cosa significa riprodurre i risultati.** P0 ricalcola i tre casi dalle registrazioni e dal modello, senza avviare il gioco. P1 esegue nuovi avvii. Il banco di prova può bloccare la posa e leggere le risorse del boss, il prodotto non può. Per ogni prova salvare posa effettiva, coordinate, direzione, portata e fotogramma.

### Come misuriamo il successo

- **Esattezza.** Precisione = veri positivi / colpi registrati. Copertura dei colpi = veri positivi / raggi che intersecano davvero la superficie entro portata. Obiettivo proposto ≥99% per entrambe, per famiglia di modello e tipo di movimento. Errore al 99° percentile della distanza del primo impatto ≤0,01 blocchi sui veri positivi. Nessun denominatore vuoto può certificare una prova.
- **Copertura automatica.** Tutte le scene obbligatorie devono generare dati completi. Escludere un’entità o ricadere sul riquadro nativo va registrato come mancato supporto. Zero colpi oltre un ostacolo o la portata. Nessun doppio danno. Mai aumentare la portata in partita.
- **Campione obbligatorio per P1.** Regressione storica più 40 pose, sei viste fisse, 81 × 41 raggi per vista per un totale di 797.040 raggi sul boss. Test separati per interpolazione, morso, rotolamento, scala, cambio brusco di posizione e occlusione. Controlli su mucca, scheletro e due entità con pose diverse. Un modello mai usato per la taratura resta riservato alla verifica finale.
- **Prestazioni.** Obiettivo proposto per P2: perdita mediana di FPS inferiore al 5% e peggioramento mediano del p99 del tempo per fotogramma ≤10% in ogni scena ordinaria. P1 misura anche i fallimenti. Confrontare il prototipo con lo stesso renderer senza collisione aggiuntiva. Nessun guadagno ottenuto saltando i modelli difficili conta per la soglia.
- **Protocollo.** Cinque coppie di avvii per scena, ordine alternato A/B e B/A, stesso seed, camera e configurazione. Riscaldamento di 15 s dopo la stabilizzazione, 60 s di acquisizione, nessuna scansione massiva o sovrimpressione durante i tempi. Separare 1 boss, 32 e 100 mob. Usare 300 mob come stress test informativo. Registrare tempi CPU, allocazioni, memoria, frame p50/p95/p99, tick del server, TPS e frequenza dei ripieghi. Eseguire in un desktop nascosto. I valori assoluti non predicono gli FPS sul monitor.
- **Decisione.** Se il calo è vicino al 5% e le coppie cadono da entrambi i lati della soglia, estendere a dieci coppie e pubblicare la dispersione. Se resta ambiguo, esito inconcludente. Se la cattura è troppo costosa, ridurre copie e lavoro per fotogramma prima di cambiare algoritmo. Se manca geometria, risolvere la cattura prima di ottimizzare.

## Limiti della prima consegna

Il primo JAR non modifica danni, navigazione, collisioni fisiche o mondo salvato. Vietate dipendenze obbligatorie da Tensura o GeckoLib nel prodotto. I relativi JAR sono ammessi nei profili di prova. Non alterare le mod originali o l’installazione di gioco dell’utente. Il nome proposto del modulo è `perfecthitbox`. Sono scelte tecniche da confermare la prima piattaforma, le soglie e l’ordine delle fasi. Restano all’implementatore il layout interno dei buffer, la dimensione delle foglie BVH e il meccanismo di intercettazione, purché misurati e sostituibili.

[Apri il piano esecutivo P0–P1](../plans/2026-12-16-perfect-hitbox.md)
