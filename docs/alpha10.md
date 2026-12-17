# Scala e rotazione del corpo sul server dedicato

Minecraft 1.21.1 con NeoForge 21.1.268. Build sperimentale 0.6.0-alpha.10 del 17 dicembre 2026, SHA-256 `4b25842982d1dbfb45d6ce8f2bbfa9633faedca456a47b974f1ae7edf7b0c8e5`.

La registrazione identifica una scala uniforme quando diverse istanze rendono la stessa geometria a scale diverse e un solo campo sincronizzato spiega la posizione di tutti i vertici. Il server legge il campo sul proprio mob e controlla se le dimensioni fisiche includono già il fattore. Per le superfici stabili che si deformano quando ruota il corpo, senza un effetto misurabile dell'orientamento della testa, il registratore può campionare nove rotazioni e tre inclinazioni. La ricostruzione interpola fino alla quarta armonica. Deformazioni più complesse o dipendenti dalla storia del movimento possono divergere.

## Prova mirata di ingrandimento

Due processi distinti collegati via TCP in locale. Il server genera il mob, il client ne verifica l'identificativo univoco. La prova imposta sei pose controllate e confronta le intersezioni del modello visibile con la selezione sul server su 121 raggi paralleli per posa. Portate di 12, 16 e 20 blocchi. Tre serpenti marini di dimensioni diverse e un esemplare per ciascuno degli altri sette tipi che erano sotto soglia nella griglia precedente. È un campione intenzionalmente difficile. La griglia copre l'area della hitbox fisica e i suoi bordi, senza coprire interamente le appendici più lunghe.

L'esperimento `expand1` scala uniformemente la geometria rispetto al centro del volume fisico attraverso la trasformazione inversa dell'origine del raggio e della sua lunghezza. Il controllo allo 0% riproduce esattamente i risultati originali. Il client mantiene invariata la stessa superficie di riferimento. Nessun aumento viene applicato nel prodotto.

| Aumento lineare | Falsi positivi | Falsi negativi | Accordo su 7.260 raggi |
|---|---:|---:|---:|
| 0% | 257 | 136 | 94,59% |
| 2% | 320 | 135 | 93,73% |
| 5% | 415 | 138 | 92,38% |
| 10% | 572 | 133 | 90,29% |

Il solo parallelepipedo fisico sullo stesso campione dà 66,78% senza ingrandimento e 70,83% al 10%. Questa è una misura geometrica. Non misura danni, pacchetti di attacco accettati, latenza o FPS. Un margine locale intorno a ciascuna superficie sarebbe un esperimento diverso.

Sui tre serpenti la alpha.9 registrava 204 errori su 2.178 raggi. La alpha.10 ne registra zero in entrambe le sessioni mirate. In `expand1` solo i tre serpenti superano il 99%. Flare ha 233 errori su 726. La cache è stata prodotta in un avvio accelerato del registratore per 238 tipi su 239. Sculptor ha restituito un vertice non valido. La generazione accelerata non verifica la durata di una prima importazione durante una partita.

## Ripetere la prova

L'archivio di verifica include le maschere per raggio, i riepiloghi grezzi, i nomi e gli hash delle dipendenze in `allExpand/game-mods.json`, il manifesto `cases.txt` e la cache della prova in `poses-v7`. La cache è destinata al laboratorio. Per ricalcolare i conteggi eseguire `python -B lab/multiplayer/expand.py percorso/allExpand` dalla radice dei sorgenti. I dati grezzi in `summary.json` includono anche i tipi non selezionabili. Per le misure filtrate usare `expansion.json`.

Per avviare un'altra sessione preparare Windows, JDK 21, Python e il file launch.json come descritto in [lab/multiplayer/README.md](../lab/multiplayer/README.md). Usare una cartella mods contenente le 29 dipendenze, senza JAR della mod o fixture. Esempio dalla radice dei sorgenti, con i dati estratti in verifica.

```powershell
python -B lab/multiplayer/synced.py --hidden --launch launch.json --mods mods --jar perfecthitbox-0.6.0-alpha.10.jar --cache verifica/poses-v7 --manifest verifica/cases.txt --expand --out nuova-prova
python -B lab/multiplayer/expand.py nuova-prova
```

Omettere `--manifest` per il gruppo mirato. Il seed iniziale è fisso. UUID casuali, varianti e tempi di rendering fanno variare le sessioni. Per questo la prova di ingrandimento riusa gli stessi esemplari all'interno di ciascuna sessione.

## Risultati estesi

La prima esecuzione `all239` ha 156 tipi su 227 al 99% o sopra, con 5 casi di interferenza. Nella sessione separata `allExpand` i tipi valutabili sono 228 su 239. Si escludono sei tipi non selezionabili, il modello di Sculptor con vertice non valido e quattro con un altro bersaglio sulla traiettoria nella prova di controllo. Tutti i livelli di ingrandimento riutilizzano gli stessi 165.528 raggi. Non si può confrontare direttamente il numero di successi con la griglia storica su istanze separate.

| Aumento lineare | Falsi positivi | Falsi negativi | Accordo | Tipi ≥ 99% | Tipi migliorati | Tipi peggiorati |
|---|---:|---:|---:|---:|---:|---:|
| 0% | 1.862 | 3.748 | 96,61% | 155 | — | — |
| 2% | 3.674 | 3.764 | 95,51% | 67 | 16 | 197 |
| 5% | 6.532 | 3.946 | 93,67% | 12 | 11 | 214 |
| 10% | 11.151 | 4.201 | 90,73% | 3 | 10 | 217 |

Il parallelepipedo fisico da solo raggiunge il 69,61% senza ingrandimento su questa griglia. Il dato indica quanto coincide con la superficie renderizzata. La selezione di un attacco Minecraft reale comprende ulteriori controlli. Alcuni mob, tra cui i draghi, presentano dimensioni differenti tra il modello ricevuto dal client e quello creato sul server. La prova blocca gli aggiornamenti della simulazione e imposta le pose direttamente. Non misura la probabilità di un errore in combattimento normale.
