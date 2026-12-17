# Perfect Hitbox 0.6.0-alpha.25

Build sperimentale per Minecraft 1.21.1, NeoForge 21.1.268 e Java 21. SHA-256 del JAR `0d59175cd7d97d3f22506cf8d9042ad8a6cbebe6645c6c40ebfe85b0cfaa881c`.

## Cosa ha superato la soglia

Con la sincronizzazione visiva abilitata su entrambe le installazioni, ognuno dei 311 tipi misurabili nella griglia ordinaria ha raggiunto il 99%. La griglia comprende 121 raggi per ciascuna di 6 pose. La soglia richiede al massimo 7 errori per esemplare. Questa prova misura la geometria a posa controllata. Per i colpi reali in movimento vedere la sezione sul combattimento.

| Campione | Tipi provati | Misurabili | Almeno 99% | Errori sui raggi |
| --- | ---: | ---: | ---: | ---: |
| 19 mod | 239 | 230 | 230 | 59 su 166.980 |
| Vanilla | 81 | 81 | 81 | 16 su 58.806 |
| Totale | 320 | 311 | 311 | 75 su 225.786 |

La media Ã¨ 99,967%, con 33 falsi positivi e 42 falsi negativi. Nel confronto con l'animazione originale degli stessi esemplari passano 307 tipi. La correzione visiva porta Naga da 57 a 4 errori, Wadjet da 15 a 0, Thrasher da 18 a 2 e Great Thrasher da 10 a 2. Questa misura della geometria originale usa il medesimo server, compresa la nuova interpolazione del movimento.

- Le sei varianti Umvuthana non selezionabili sono escluse. Gli identificativi completi sono in `all25/evaluated.json`.
- Elokosa Howler, Deepling Angler e Drowned Host avevano altri mob sulla traiettoria. Nella prova separata vicino all'origine il laboratorio ha temporaneamente nascosto gli altri mob sul server durante il calcolo della griglia. I tre modelli hanno registrato rispettivamente 4, 0 e 6 errori in isolamento. I risultati isolati non entrano nella tabella e non dimostrano che sia possibile colpire attraverso altri mob.
- La regressione sui 91 tipi storici coincide in tutte le 637 righe con la alpha.7, tempi esclusi. La prova riutilizza la cache delle pose e i raggi del riferimento.
- Nella prova mirata tutti gli otto Naga hanno avuto 4 errori su 726 e tutti gli otto Wadjet zero. Le sei pose per esemplare hanno dato scarto zero tra disegno e modello del clic, confrontando separatamente entrambe le passate di Wadjet. Gli esemplari possono condividere la stessa sequenza di animazione. Il campione non garantisce tutte le fasi di combattimento o varianti.

## Funzionamento

La sincronizzazione visiva Ã¨ sperimentale e disattivata per impostazione predefinita. Con questa versione installata su entrambe le parti, aggiungere `-Dperfecthitbox.visualSync=true` agli argomenti JVM del client e del server dedicato per abilitarla. Il canale visual4 trasmette riferimenti solo dal server. La connessione in memoria Ã¨ esclusa. La cache resta v14, il protocollo di importazione v9. La mod riconosce le parti mobili dalla sequenza delle pose, senza elenchi di mob. Il server interpola il movimento delle articolazioni con escursione asimmetrica usando le dimensioni fisiche del modello. Il client puÃ² avvicinare gli elementi oscillanti alla posa di riferimento. Le superfici piatte possono variare di lunghezza. Lo spostamento dei vertici ha raggiunto circa due blocchi nella prova mirata e puÃ² essere visibile. Per i profili con una singola variante booleana compatibile, il client sospende la correzione della forma base se la variante Ã¨ attiva.

## Combattimento

Quando il server ricostruisce una posizione a partire da ricevute valide ma questa supera il limite consentito, ora respinge l'attacco a quel bersaglio. Se manca una cronologia utilizzabile, rimane possibile una valutazione sulla posizione attuale. Le prove hanno usato Guardian in movimento laterale a 1,65 volte lo spostamento standard, una transizione appresa dall'amministratore e portate di 3, 12, 16 e 20 blocchi. Le celle indicano attacchi accettati sul totale inviato. Per il vuoto il valore desiderato Ã¨ zero.

| Serie | Ritardo aggiunto | Movimento | Fermo | Vuoto |
| --- | ---: | ---: | ---: | ---: |
| Durante altre prove | 0 ms | 39/39 | 16/16 | 0/28 |
| Durante altre prove | 150 ms | 31/35 | 16/16 | 4/28 |
| Senza altre prove | 0 ms | 36/37 | 16/16 | 0/28 |
| Senza altre prove | 150 ms | 33/36 | 16/16 | 0/28 |

A 150 ms le due serie sommate danno 96 colpi validi accettati su 103 e 4 tentativi nel vuoto accettati su 56. La seconda serie da sola non esclude falsi positivi. Il diverso carico Ã¨ una possibile causa della variabilitÃ , ma queste due misure non stabiliscono un nesso causale.

I 177 test del core e i 9 scenari di controllo degli attacchi remoti sono passati. Il primo avvio del controllo di sicurezza Ã¨ stato invalidato da una conversione di tipo obsoleta nella diagnostica. Dopo aver aggiornato il laboratorio, il controllo completo Ã¨ stato eseguito sul medesimo JAR. Le prove sui colpi mostrano che la validazione remota richiede ancora lavoro.

## Prestazioni

Una coppia di prove su Guardian in movimento, prima con mod e poi senza. Sincronizzazione attiva su entrambi i lati nella prima prova, F3+B disattivato, portata 16, 5 secondi di riscaldamento e 8 di misura. La prova non include Naga o Wadjet.

| Guardian | FPS senza | FPS con | Perdita | MSPT senza | MSPT con |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 32 | 1219,9 | 1091,6 | 10,52% | 3,17 | 3,85 |
| 100 | 738,4 | 611,0 | 17,25% | 1,92 | 2,01 |

La perdita supera il 5% in entrambe le scene. Il server è rimasto a circa 20 TPS. L'ordine delle prove è inverso rispetto alla alpha.24 e i valori senza mod sono cambiati. Una singola coppia per versione non permette di attribuire la differenza di prestazioni a una specifica modifica del codice.

## Riproduzione

Estrarre lo ZIP di verifica, copiare il JAR nella cartella estratta ed eseguire `python -B audit_dynamics.py` con Python 3.11 o successivo. Lo script controlla gli hash, le maschere di ogni posa, le sequenze di attacchi e il confronto storico. Ricalcola gli FPS dai tempi dei frame. Per ripetere le prove in gioco usare i prerequisiti e i percorsi descritti in `lab/multiplayer/README.md`, con `--hidden`, la cache v14 e una directory di output nuova per ogni prova.

- Per la griglia normale usare `synced.py --continuous --control --visual-sync --visual-noise --manifest continuous32020.txt` con la directory delle mod.
- Per la prova mirata usare lo stesso comando con `dynamic25.txt` e `--dispatcher`. Per quella isolata usare `isolated25.txt` e aggiungere `--dispatcher --near-origin --solo`.
- Per il combattimento usare `run.py accuracy --visual-sync --type minecraft:guardian --delays 0,150 --reaches 3,12,16,20 --gap --static --travel 1.65 --audit-visual --transitions <transitions-v1>`. Le due transizioni derivano dalla calibrazione della alpha.22.
- Per le prestazioni usare `run.py perf --visual-sync --guardians --scenes 32,100 --warm 5 --seconds 8 --reach 16 --order on,off`.
- Per i controlli di sicurezza usare `guard.py --live` seguendo GUARD.md.

Questa serie non verifica nuovamente il server integrato o l’intero ciclo di prima importazione. I risultati storici sulle prestazioni si trovano nel [rapporto della alpha.24](alpha24.md).
