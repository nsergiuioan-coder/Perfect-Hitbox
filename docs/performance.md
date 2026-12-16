# Costo di acquisizione e ricerca • 16 dicembre 2026

**Il prototipo resta diagnostico.** Su cinque coppie col boss la perdita mediana è del 34,37% contro un obiettivo inferiore al 5%. La posa del fotogramma corrente non è ancora pronta quando il gioco seleziona il bersaglio.

## Scelta della ricerca

Ho scelto la scansione diretta dopo un controllo sui limiti dell'intera superficie catturata. La BVH divide i triangoli lungo l'asse maggiore, fino a 12 per foglia. Riusa la struttura e aggiorna i volumi dal basso se gli indici coincidono. In caso contrario la ricostruisce. Le due ricerche concordano con la scansione senza filtri su 6.784 confronti misurati. Il test JUnit separato confronta altri 10.000 raggi con seed 424242.

| Replay offline | Raggi | Colpi | Assemblaggio µs | Aggiornamento µs diretta / BVH | Ricerca µs diretta / BVH | Totale µs diretta / BVH |
|---|---:|---:|---:|---:|---:|---:|
| Boss, camera storica | 2.560 | 0 | 207,52 | 47,46 / 256,76 | 0,26 / 0,29 | 255,25 / 464,57 |
| Due boss in movimento | 1.536 | 576 | 207,32 | 46,61 / 263,01 | 41,57 / 1,66 | 295,50 / 471,98 |
| Mucca e scheletro | 128 | 128 | 7,97 | 0,35 / 1,46 | 0,75 / 0,41 | 9,08 / 9,85 |
| Boss, portata estesa solo offline | 2.560 | 1.462 | 208,20 | 46,94 / 255,09 | 105,96 / 3,98 | 361,10 / 467,27 |

Tempi medi per superficie e singolo raggio, inclusa la prima costruzione a caldo dopo 24 cicli di riscaldamento. Ogni registrazione viene ripetuta 64 volte, alternando l'ordine degli algoritmi. Il replay usa le 40 pose T3, le 24 superfici T4 con i raggi registrati e due controlli. Riapplica i vertici già trasformati, ricrea il quarto vertice duplicato del boss e alimenta i controlli come triangoli. Non riproduce il renderer né i confini dei passaggi originali. I raggi ordinari hanno portata 5, quelli estesi 64 con pareti sintetiche su un quarto delle iterazioni. I 4.224 casi ordinari richiedono in media 0,262 ms con la scansione diretta e 0,453 ms con la BVH. Il tempo risparmiato sulla ricerca è inferiore al costo di aggiornamento dell'albero.

Per il replay offline storico, la versione del JAR alle acquisizioni T3 e T4 resta **non verificata**. Il banco ha conservato le impronte dei triangoli ma all'epoca non registrava quella del prodotto copiato nel profilo. Le prove FPS e le nuove acquisizioni di [compatibilità](compatibility.md) hanno verifiche separate.

## Avvii abbinati

Minecraft 1.21.1 NeoForge 21.1.268, Java 21.0.13.1, Intel Graphics 32.0.101.8132, 1280 × 720, grafica veloce, VSync disattivato, limite a 260 (illimitato), distanze di rendering e simulazione 6 e 5. Ogni processo usa quattro CPU logiche, heap 512–2.500 MiB, profilo temporaneo, desktop privato e audio nullo. Altre applicazioni del PC possono introdurre variabilità. Le misure fuori schermo non prevedono gli FPS sul monitor.

Ogni avvio crea un mondo piatto con seed 424242 e ora fissa. Il controllo A conserva il renderer originale e disabilita la collisione personalizzata nella sola copia. B aggiunge il JAR diagnostico. Entrambi usano la stessa strumentazione esterna. Un'unica richiesta ordinaria per fotogramma produce i controlli al momento della selezione, sulla posa precedente e a fine disegno. La misura inizia dopo 150 tick e altri 15 secondi di riscaldamento e dura 60 secondi. Nessuna griglia o sovrimpressione. Il banco verifica camera, visibilità dell'interfaccia, identità e posizioni delle entità a ogni fotogramma. Una comparsa inattesa prima della misura a 32 animali ha invalidato il tentativo, ripetuto da capo.

La camera storica del boss è a (−43, 103, 34), direzione circa (0,7544, −0,2740, −0,5965). Il boss a (0, 83, 0) è fuori dalla portata nativa di 5 blocchi. Qui si misura soprattutto l'acquisizione. Nelle altre scene mucche, maiali, pecore e polli sono in numero uguale. La camera a (0,5, −55, −5) punta in direzione (0, −0,2557, 0,9668) verso una mucca a (0,5, −55, −1). La distanza di visualizzazione delle entità è impostata a 5× per includere anche i modelli piccoli. Il banco controlla un colpo diagnostico a fine disegno, senza cambiare la selezione nativa.

Il protocollo abbreviato approvato in corso di prova mantiene cinque coppie alternate AB/BA per il boss e una sola coppia AB per ciascun gruppo di animali. I tre confronti singoli sono preliminari e descrittivi. Il test con 300 animali è uno stress test. I valori per il boss sono mediane per colonna. Le variazioni sono calcolate prima in ciascuna coppia e poi aggregate.

| Scena | Coppie | FPS A / B | Perdita FPS | p99 ms A / B | Variazione p99 | Frame B | Colpi finali |
|---|---:|---:|---:|---:|---:|---:|---:|
| boss | 5 | 835,13 / 562,97 | 34,37% | 8,46 / 9,09 | 5,31% | 166272 | 0 |
| 32 | 1 | 1059,41 / 890,08 | 15,98% | 8,53 / 8,60 | 0,76% | 53405 | 53405 |
| 100 | 1 | 517,69 / 402,56 | 22,24% | 10,27 / 10,37 | 0,97% | 24154 | 24154 |
| 300 | 1 | 200,97 / 159,60 | 20,59% | 16,11 / 15,13 | -6,08% | 9576 | 9576 |

Le perdite FPS nelle cinque coppie del boss sono state 21,96%, 34,37%, 41,29%, 36,51% e 26,54%. Le variazioni del p99 sono state +4,72%, +18,33%, +13,62%, +5,31% e +1,76%. Tutte le perdite FPS superano il budget. Il p99 mediano resta entro il limite del 10%. I totali dei fotogrammi e dei colpi sommano tutte le coppie della scena.

| Scena | CPU render ms A / B | Allocazione KiB/frame A / B | Render e acquisizione B µs | Aggiornamento B µs | Selezione e fine B µs | TPS A / B |
|---|---:|---:|---:|---:|---:|---:|
| boss | 1,178 / 1,748 | 75,8 / 1168,5 | 1081,8 | 59,3 | 1,4 + 1,5 | 20,00 / 20,00 |
| 32 | 0,916 / 1,097 | 184,4 / 534,0 | 457,0 | 14,5 | 9,2 + 11,6 | 20,00 / 20,00 |
| 100 | 1,886 / 2,415 | 436,6 / 1534,3 | 1395,6 | 47,0 | 23,8 + 33,3 | 20,00 / 20,00 |
| 300 | 4,873 / 6,122 | 1278,0 / 3925,7 | 3905,7 | 124,3 | 68,5 + 110,8 | 20,00 / 20,00 |

Nessuna entità attesa è stata esclusa dal controllo finale. La posa corrente era assente al momento della selezione per tutte le entità. Il controllo storico non era disponibile per un fotogramma per avvio. Il rapporto aggregato registra i conteggi distinti e separa le indisponibilità dai raggi che mancano geometricamente la superficie.

## Interpretazione e replica

L'assemblaggio stabile riserva una sola nuova coppia di array per la superficie finale. La cache conserva soltanto le dimensioni di al massimo 32 passaggi per 512 UUID. Se cambiano le dimensioni, ogni passaggio può crescere separatamente ed essere ricompattato. Nessuna posa pubblicata viene sovrascritta. La superficie del boss occupa 1.115.424 byte di coordinate e indici. Il replay ne misura circa 1.116.000 per operazione incluse le strutture accessorie. Il confronto binario con T3 sulle 40 pose e sui controlli deterministici non ha trovato differenze.

La colonna di rendering e acquisizione comprende anche il lavoro del renderer originale. Il costo incrementale si valuta sulle coppie. I limiti sull'intera superficie riducono la ricerca, ma si conoscono solo dopo l'acquisizione. Usare il riquadro centrale in anticipo farebbe perdere le ali. Trasformare soltanto il raggio nello spazio dei pezzi rigidi è un possibile esperimento separato per i modelli che espongono trasformazioni verificabili. Non ricostruisce da solo la deformazione del boss. Prima di un uso in gioco vanno affrontati sia il ritardo della posa sia il costo di cattura.

Per ripetere da zero dopo la compilazione del JAR e la generazione delle registrazioni T3 e T4, con gli input locali del banco e Java 21, usare i comandi seguenti.

```powershell
python lab/bench.py --replay --seed 424242
python lab/bench.py --hidden --scenes boss --pairs 5 --warmup 15 --seconds 60
python lab/bench.py --hidden --scenes 32,100,300 --pairs 1 --warmup 15 --seconds 60
python lab/bench_summary.py
```

`--pairs` fissa il numero di coppie valide per scena. Anche quando i risultati cadono su entrambi i lati della soglia del 5%, il banco si arresta al numero richiesto. Per ripetere le misure usare una directory di lavoro nuova, così i dati storici restano separati.

Le tracce originali provengono dal commit `a4816f0`. La versione di allora permetteva di estendere automaticamente una serie incerta. In questa prova la condizione non si è mai verificata. Il riepilogo verifica l'hash del programma di acquisizione registrato nei manifest confrontandolo con la copia storica `lab/archive/a4816f0/bench.py.txt` oppure con il programma attuale per una nuova esecuzione. La stessa cartella conserva le versioni originali di `hidden.py` e `capture.py`.

Per l'esecuzione originale, la scena con 32 animali era già partita prima dell'abbreviazione. Il controller si è fermato dopo la prima coppia valida. Il riepilogo grezzo conserva la dicitura di serie incompleta rispetto all'obiettivo iniziale di cinque. `python lab/bench_summary.py` verifica le tracce e produce `build/evidence/bench/summary.json` per il protocollo rivisto. I dati originali sono in `full/boss`, `full/32`, `pilot-1-15-60/100` e `pilot-1-15-60/300`. I test da quattro secondi sono esclusi. Le directory di prova conservano frame, tick, impostazioni, log, immagini del riscaldamento, manifest e hash. I prelievi su thread di rendering usano i contatori JVM. Il tempo CPU del processo include anche il server integrato.

JAR SHA-256 `23e6835494a6fcec94b41f42b992f5309790e79a9b972500314a0e324cf0bb5c`. Modello SHA-256 `327ed5be4528d3303b7ba76e324224871923cf831cc16c8971d1b7cd85e8473d`.
