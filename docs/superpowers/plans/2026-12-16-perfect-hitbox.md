# Perfect Hitbox · Piano di implementazione P0–P1

> **Per chi esegue il piano.** Usare `superpowers:executing-plans` per l’esecuzione diretta o `superpowers:subagent-driven-development` per attività delegate. Le caselle indicano lavoro futuro. Documento del 16 dicembre 2026, in attesa di approvazione.

**Obiettivo.** Consegnare un primo JAR diagnostico capace di riconoscere automaticamente un’entità animata che non conosce, misurarne la geometria e confrontare due metodi di ricerca del primo impatto.

**Architettura.** Un modulo Java puro interseca raggi e superfici. Un modulo client raccoglie i vertici e registra risultati diagnostici. Un banco esterno conosce il modello di prova e controlla indipendentemente precisione, tempi e compatibilità.

**Strumenti.** Java 21, NeoForge 21.1.268, Minecraft Java 1.21.1, Gradle 9.2.1, ModDevGradle 2.0.149. JUnit 5 per i test, Python 3.12 e NumPy per la verifica. Le versioni della piattaforma riprendono la compilazione locale già riuscita.

**Specifica.** [Progetto tecnico e fasi P0–P5](../specs/2026-12-16-perfect-hitbox-design.md). Questa prima iterazione decide se procedere a P2. Le fasi successive avranno ciascuna un piano operativo basato sui risultati della precedente.

## Vincoli globali

- Progetto autonomo `perfecthitbox` in un nuovo repository locale. Percorsi relativi alla sua radice. Tenere preservato il checkout di Tensura-Charybdis, commit `f2a0e4f`.
- Niente nomi, asset, classi o configurazioni di Charybdis nel prodotto. Nessuna dipendenza obbligatoria da Tensura o GeckoLib. Il banco esterno è l’unica eccezione.
- P1 lascia invariati bersaglio, pacchetti, danni, navigazione e collisioni del gioco. Nessuna telemetria di rete. Avvii automatici soltanto in profili temporanei, senza finestre o audio sul desktop attivo.
- Standard di P1 a posa nota: precisione e copertura ≥99% ciascuna per famiglia e movimento, p99 dell’errore di distanza ≤0,01 blocchi, nessuna violazione di portata o occlusione. Budget P2: perdita mediana FPS <5%, aumento mediano del p99 del tempo per fotogramma ≤10%.
- Mantenere separati i risultati per loader e scena. Un risultato mancante non equivale a zero. Gli esperimenti di confronto vanno eseguiti in sequenza sullo stesso hardware.

## Cinque casi che possono falsare il risultato

| Rischio | Risposta attesa | Verifica |
|---|---|---|
| Ala fuori dal riquadro centrale | Il raggio può colpirla e si ferma al primo ostacolo | T2, T5 |
| Pick prima del rendering, teletrasporto o cambio mondo | Nessuna posa obsoleta usata come corrente | T4, T5 |
| Quarto vertice duplicato, fascio o oggetto impugnato | Si conserva una sola superficie fisica | T3 |
| Entità dello stesso tipo con scala o posa diversa | Dati separati anche dopo la ricarica delle risorse | T4 |
| Server privo del renderer o entità che non espone geometria | Caricamento sicuro, comportamento nativo e motivo osservabile | T6 |

## Struttura prevista

| Percorso | Responsabilità |
|---|---|
| `settings.gradle`, `build.gradle`, `gradle/wrapper/`, `gradlew`, `gradlew.bat` | Compilazione riproducibile, moduli `core` e `mod` |
| `core/src/main/java/perfecthitbox/` | Geometria pura, archiviazione delle pose e ricerca. Abbreviato **C** |
| `core/src/test/java/perfecthitbox/` | Test JUnit corrispondenti. Abbreviato **T** |
| `mod/src/main/java/perfecthitbox/` | Ingresso NeoForge e componenti client. Abbreviato **M** |
| `mod/src/main/resources/` | Metadati e configurazione delle intercettazioni. Abbreviato **R** |
| `lab/` | Verifiche indipendenti, profili isolati, esecuzione e rapporti. Escluso dal JAR |
| `build/evidence/` | Dati generati localmente e manifest delle prove. Escluso da Git |

### T1 · Bloccare il riferimento storico — P0

**Creare** `lab/reference.py`, `lab/test_reference.py`, `lab/inputs.json`, `.gitignore`. Dati di partenza: [archivio locale](../../../../Benchmark%20evidence.zip) e [renderer di riferimento](../../../../Tensura-Charybdis/src/main/java/local/midnight/client/MidnightRenderer.java).

**Interfaccia.** `replay(mesh: Path, rays: bytes, reach: float) -> Metrics`. Campi di Metrics: tp, fp, fn, tn, p99_error, max_error. Unità in blocchi. Importare i file tramite percorsi locali configurabili. Non distribuire dipendenze di terzi.

- [ ] Scrivere `test_original_pose`, `test_box_and_countered` e `test_limit`. Verificare rispettivamente le tuple `(970,0,0,2351)`, `(313,35,631,2342)` per entrambi i controlli e il rifiuto di un’intersezione a 64,01 su portata 64.
- [ ] Eseguire `python -m unittest discover -s lab -p test_reference.py`. Atteso inizialmente errore di importazione del modulo mancante.
- [ ] Implementare il calcolo da `.rays` e `midnight.mesh.gz` con intersezione piano più tre semispazi. Usare i CSV già verificati solo come confronto finale. Salvare hash degli ingressi, posa, portata e conteggio. Usare `MISSING` se manca un input.
- [ ] Ripetere il comando. Attesi tre test verdi, errore massimo del campione originale <0,002 blocchi. Verificare che un cambio deliberato di un raggio sia rilevato.
- [ ] Registrare il commit locale `test: reproduce the three historical targeting scans` limitato ai file T1.

**Uscita.** Riferimento ripetibile a gioco chiuso. Fermare il confronto se i numeri non coincidono.

### T2 · Motore geometrico di controllo — P1

**Creare** i file Gradle della tabella, `core/build.gradle`, `C/Vec.java`, `C/Ray.java`, `C/Surface.java`, `C/Hit.java`, `C/Direct.java`, `T/DirectTest.java`. Inizialmente attivare solo `core`.

**Interfacce.** `Vec(double x, double y, double z)`, `Ray(Vec origin, Vec unitDirection, double reach)`, `Surface(double[] xyz, int[] indices)`, `Hit(int face, double distance)`. `Direct.first(Ray ray, Surface mesh, double wallDistance)` restituisce `Optional<Hit>`. Indici per vertice, spazio in blocchi, origine relativa comune, direzione normalizzata, distanza del muro infinita se assente.

- [ ] Scrivere i test su triangoli sintetici. Usare due facce parallele a 2 e 4 blocchi in ordine inverso e un raggio rivolto verso entrambe. Includere il seguente contratto con fixture `ray` e `mesh`.

```java
assertEquals(2.0, Direct.first(ray, mesh, 5).orElseThrow().distance(), 1e-8);
assertTrue(Direct.first(ray, mesh, 1.99).isEmpty());
assertTrue(Direct.first(ray, mesh, 2.0).isEmpty());
```

- [ ] Eseguire `.\gradlew.bat :core:test --tests "*DirectTest"`. Atteso errore per classi mancanti.
- [ ] Implementare l’intersezione a due facce. Limitare al segmento consentito. Sul pareggio con un blocco vince il blocco. Scartare facce degeneri, nessun colpo automatico se l’origine è nel volume di ricerca.
- [ ] Ripetere il test aggiungendo `backFace`, `sharedEdge`, `emptyCorner`, `outsideParent`, `beyondReach` e `largeCoordinates`. Verificare anche la stessa distanza spostando origine e modello di un milione di blocchi.
- [ ] Fissare nel manifest un modello di terzi con animazione a ossa e il suo hash, da tenere fuori dai dati di taratura fino a T6.
- [ ] Registrare `feat: add a deterministic two-sided ray reference`.

**Uscita.** Un motore semplice per controllare tutte le ottimizzazioni successive, indipendente dal codice di Minecraft.

### T3 · Cattura automatica in sola lettura

**Creare** `mod/build.gradle`, `M/PerfectHitbox.java`, `M/client/Capture.java`, `M/client/VertexTap.java`, `M/client/EntityRenderMixin.java`, `R/META-INF/neoforge.mods.toml`, `R/perfecthitbox.mixins.json`, `C/Assembler.java`, `T/AssemblerTest.java`, `lab/capture.py`, `lab/hidden.py`, `lab/fixture/Scene.java`. Attivare `mod` in `settings.gradle` e includere `core` nel JAR autonomo.

**Interfacce.** `Assembler.accept(double x, double y, double z)`, `Assembler.finish() -> Surface`. Il costruttore riceve la modalità triangoli o quadrilateri. `Capture.begin(UUID id, long frame)` e `Capture.end() -> Optional<Surface>` delimitano una singola entità. Un errore invalida la superficie e restituisce il controllo al gioco.

- [ ] Scrivere `quadHasTwoFaces`, `abcCHasOneFace`, `partialPrimitiveRejected`, `noBeamOrHeldItem`. Aspettarsi sei indici per un quadrato, tre per A-B-C-C, nessuna superficie pubblicata da un flusso troncato. L’ultimo test usa una registrazione di passaggi nel banco di prova.
- [ ] Eseguire `.\gradlew.bat :core:test --tests "*AssemblerTest"`. Atteso errore prima dell’implementazione.
- [ ] Collegare il raccoglitore al rendering delle entità sul solo client. Inoltrare integralmente i dati originali. Separare passaggi e formati, invertire la trasformazione della camera una volta sola. Ignorare effetti e copie luminose. Segnalare i passaggi ambigui.
- [ ] Nel banco costruire una copia di controllo da `f2a0e4f` usando `measurement-source/BossMixin.java` dell’archivio. Usare il renderer originale. Disattivare solo la collisione personalizzata e controllare che rimanga selezionabile il genitore. Proteggere gli originali con verifica degli hash.
- [ ] Adattare `measurement-source/scanrun.py` e `measurement-source/Bench.java` in `lab/hidden.py` e `lab/fixture/Scene.java`. Risolvere i percorsi dal manifest. Se manca il desktop isolato, interrompere prima di avviare Java. Verificare che un errore chiuda il solo processo di prova.
- [ ] Ripetere il test e avviare `python lab/capture.py --scene boss --pose 27 --hidden`. Attesi 10.328 triangoli non degeneri con bocca a riposo e nessun fascio, nessun calo nel numero dei vertici inoltrati. Confrontare anche il multinsieme dei triangoli, con tolleranza 0,001 blocchi per coordinata. Una sola corrispondenza numerica nel conteggio non basta.
- [ ] Verificare su mucca e scheletro con e senza oggetto impugnato che il renderer originale resti invariato. Registrare `feat: observe entity geometry without changing targeting`.

**Uscita.** Prima prova discriminante. Se il flusso non espone quei vertici, localizzare il punto di perdita e dichiarare il percorso incompleto. Nessun lettore del formato del boss nel prodotto.

### T4 · Tempo della posa e identità dell’entità

**Creare** `C/PoseKey.java`, `C/PoseStore.java`, `T/PoseStoreTest.java`, `M/client/ShadowPick.java`, `M/client/PickMixin.java`, `lab/motion.py`. Modificare `M/client/Capture.java`, `R/perfecthitbox.mixins.json` e `lab/reference.py`.

**Interfacce.** `PoseKey(long worldEpoch, UUID entity, long frame, long resourceEpoch)`. `PoseStore.put(PoseKey key, Surface mesh)`, `PoseStore.current(PoseKey key) -> Optional<Surface>`, `PoseStore.clear()`. `ShadowPick.observe(Ray ray, long frame, double wallDistance)` registra una richiesta senza sostituire il risultato nativo.

- [ ] Scrivere `otherEntityIsolated`, `previousFrameIsStale`, `teleportInvalidates`, `reloadInvalidates`, `newWorldSameId`. Verificare che la stessa chiave recuperi la posa, tutte le chiavi invalidate restituiscano vuoto e due animali identici possano avere scale diverse.
- [ ] Eseguire `.\gradlew.bat :core:test --tests "*PoseStoreTest"`. Atteso errore iniziale.
- [ ] Implementare doppio buffer con limiti espliciti, smaltimento su uscita dal mondo, ricarica e rimozione entità. Registrare separatamente previsione precedente, controllo a fine frame e dato assente. Mai pubblicare una superficie parziale.
- [ ] Estendere il riferimento Python oltre le pose ferme. Leggere i flag dei vertici, applicare interpolazione, cerniera mandibola, correzione longitudinale, rollio, rotazione e scala nell’ordine del renderer. Confrontare con vertici campione esportati dal solo banco.
- [ ] Ripetere i test ed eseguire `python lab/motion.py --hidden --cases wing,bite,roll,scale,teleport,reload`. Salvare tempi di acquisizione, fotogramma richiesto e disponibile, falsi positivi e negativi per ciascuna strategia. Atteso zero riuso dopo invalidazione. Se manca la posa corrente, P2 resta aperta.
- [ ] Registrare `feat: measure pose freshness and invalidate stale geometry`.

### T5 · Ridurre il costo senza perdere colpi

**Creare** `C/SurfaceIndex.java`, `C/Bvh.java`, `T/BvhTest.java`, `lab/bench.py`. Modificare `M/client/ShadowPick.java`. Il banco di prova riusa i criteri di misura del file `method.md` nell’archivio, con le nuove durate della specifica.

**Interfacce.** `Bvh.build(Surface mesh) -> Bvh`, `Bvh.refit(Surface mesh)`, `Bvh.first(Ray ray, double wallDistance) -> Optional<Hit>`. `SurfaceIndex.first(Ray ray, double wallDistance) -> Optional<TargetHit>`, con `TargetHit(UUID entity, Hit hit)` definito nel medesimo file.

- [ ] Scrivere `identicalToDirect` su 10.000 raggi con seed 424242. Controllare identità di hit/miss e distanza entro 0,000001 blocchi. Aggiungere `wingMissesParent`, `nearestEntityWins`, `topologyChanges`, `wallBeforeWing`.
- [ ] Eseguire `.\gradlew.bat :core:test --tests "*BvhTest"`. Atteso errore iniziale.
- [ ] Costruire limiti conservativi sull’intera superficie. Aggiornare dal basso i limiti a topologia invariata. Ricostruire se cambiano gli indici. Visitare prima il ramo vicino e scartare intervalli oltre il miglior colpo. Riutilizzare i buffer senza condividere coordinate mutabili.
- [ ] Ripetere i test. Confrontare `direct` e `bvh` sulla stessa registrazione con `python lab/bench.py --replay --seed 424242`. Attese zero divergenze. Confrontare il costo complessivo, incluso l’aggiornamento della struttura.
- [ ] Eseguire `python lab/bench.py --hidden --scenes boss,32,100 --pairs 5 --warmup 15 --seconds 60` per il candidato più economico a pari esattezza. Misurare il lavoro di una richiesta ordinaria per frame, senza griglie massive. Aggiungere lo stress test `--scenes 300`. Salvare i dati grezzi. Una prova incompleta, un overlay o un cambio della scena invalida la coppia.
- [ ] Registrare `perf: compare direct scans and a refittable spatial index` con il rapporto dei costi.

**Regola di scelta.** Tenere la scansione semplice se l’albero non migliora i tempi complessivi. Se la cattura domina, indagare copie, limitazione ai candidati e trasformazioni dei pezzi rigidi. Nessuna pretesa di efficienza basata sul solo costo della ricerca.

### T6 · Certificare il prototipo e decidere P2

**Creare** `lab/acceptance.py`, `lab/test_acceptance.py`, `lab/server_probe.py`, `docs/compatibility.md`. Aggiungere i dati necessari al rapporto in `lab/bench.py`.

**Interfacce.** `evaluate(rows: list[dict]) -> dict` con esito per scena, metrica e motivo. `lab/server_probe.py` produce `server-support.csv` con famiglia, fonte della geometria, fonte della posa, riproducibilità e motivo dell’eventuale ripiego.

- [ ] Scrivere `test_fallback_is_not_success`, `test_missing_frame_fails`, `test_empty_denominator`, `test_duplicate_owner` e `test_no_client_dependency`. Cento prove saltate devono impedire la certificazione anche se le altre hanno precisione perfetta.
- [ ] Eseguire `python -m unittest discover -s lab`. Atteso fallimento delle nuove verifiche.
- [ ] Implementare il rapporto con veri positivi, falsi positivi, falsi negativi, veri negativi, p99 dell’errore di distanza, copertura automatica, età delle pose e costi per scena. Separare il risultato al momento della selezione dal risultato dopo il disegno.
- [ ] Eseguire `.\gradlew.bat clean build` e `python lab/server_probe.py --offline`. Attesi nucleo eseguibile senza librerie client, nessuna dipendenza runtime da Tensura, GeckoLib o banco nel prodotto. Documentare separatamente i dati disponibili per il server. La verifica del server dedicato con giocatori è in P3.
- [ ] Eseguire `python lab/acceptance.py --hidden --poses 40 --views 6 --grid 81x41`. Viste frontale, posteriore, laterali destra e sinistra, dall’alto e dal basso. Inquadrare il modello completo e registrare la portata effettiva. Attese 797.040 decisioni con riferimento per ogni algoritmo valutato. Misurare separatamente i casi dinamici, gli ostacoli e i mob di controllo.
- [ ] Provare un modello a ossa di terzi mai usato per la taratura, scelto e fissato tramite hash prima di T3. Mantenere il banco separato. Se il riferimento indipendente manca, indicare compatibilità esplorativa, senza percentuali di accuratezza. Ripetere `python -m unittest discover -s lab`, con tutti i test verdi.
- [ ] Registrare `test: publish the diagnostic compatibility and performance report`. Consegnare JAR diagnostico, sorgenti, profilo delle dipendenze, mappe dei raggi e prove grezze. Nessuna pubblicazione esterna automatica.

## Come decidere alla fine

| Esito | Decisione |
|---|---|
| Geometria errata o parti mancanti | Tornare a T3. Evitare di ottimizzare una rappresentazione incompleta |
| Posa esatta solo a fine fotogramma | P2 comincia dalla sincronizzazione. Nessuna sostituzione del mirino |
| Geometria corretta ma costo elevato | P2 comincia dal componente dominante misurato in T5 |
| Entrambi i problemi | Risolvere prima il tempo della posa, poi misurare nuovamente il costo |
| Soglie rispettate e percorso server plausibile | Pianificare il mirino sperimentale di P2 e successivamente il combattimento di P3 |
| Server incapace di ricostruire la posa | Mantenere la famiglia in modalità diagnostica e circoscrivere la futura beta alle famiglie verificabili |

Il primo punto di riesame per il proprietario del progetto è **dopo T3**. Mostrare una sovrapposizione della superficie ricavata automaticamente, il confronto con i 10.328 triangoli del renderer e un caso di tiro attraverso lo spazio vuoto. Se questa prova fallisce, documentare cosa manca prima di impegnare il resto del lavoro.
