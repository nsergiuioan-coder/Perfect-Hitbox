# Perfect Hitbox 0.1.0 · Compatibilità diagnostica

Minecraft Java 1.21.1 · NeoForge 21.1.268 · Java 21 · 16 dicembre 2026

**P1 parziale. Il boss supera la prova geometrica a posa nota. La mucca scende al 98,03% di precisione nella griglia tangente.** P2 resta sospeso. La posa corrente arriva dopo la selezione e la perdita mediana di FPS sul boss è del 34,37%. Il JAR diagnostico mantiene inalterati bersaglio, portata, pacchetti, danni e collisioni. Non abilita il combattimento di precisione.

Per ogni famiglia e movimento servono precisione e copertura dei colpi almeno al 99%, p99 dell'errore di distanza fino a 0,01 blocchi e zero violazioni di portata o occlusione. P2 richiede anche perdita mediana di FPS sotto il 5% e aumento mediano del p99 del tempo per fotogramma entro il 10%.

## Geometria a posa nota

Il banco ha bloccato 40 pose nel renderer originale nello stesso fotogramma, con collisione personalizzata disattivata nella sola copia. Per ogni posa ha registrato 10.328 triangoli e confrontato i vertici col modello esterno. Ha poi interrogato le superfici registrate da sei viste fisse con 81 × 41 raggi ciascuna. Il confronto supplementare con il calcolo esaustivo su una griglia per vista (19.926 raggi) concorda entro 10⁻⁸ blocchi. Le viste sono simulazioni geometriche offline, senza occlusione del mondo o maschera alfa. Il riferimento indipendente legge la mesh compressa, proietta i triangoli e interseca i piani. Il prodotto ignora il modello di prova.

| Scena | Raggi per algoritmo | VP | FP | FN | VN | p99 errore in blocchi |
|---|---:|---:|---:|---:|---:|---:|
| Boss, 40 pose × 6 viste | 797.040 | 103.301 | 0 | 0 | 693.739 | 0,00000644 |
| Mucca, griglia iniziale | 3.321 | 997 | 20 | 1 | 2.303 | <0,00000004 |
| Mucca, mezza cella di scarto | 3.321 | 1.004 | 0 | 0 | 2.317 | <0,00000004 |
| Scheletro | 3.321 | 801 | 0 | 0 | 2.520 | 0,00001837 |
| Portata e parete sintetica | 12 | 4 | 0 | 0 | 8 | 0 |

La scansione diretta con controllo dei limiti e la BVH aggiornata concordano. Entrambe superano le soglie su ciascuna delle 240 griglie del boss. La precisione e la copertura dei colpi sono al 100% sul campione. Per la mucca iniziale la copertura dei colpi è del 99,90%. Il p99 considera i soli veri positivi. Nessun ripiego sulle griglie. L'ostacolo analitico esclude anche la parità con il muro e include l'estremo della portata. È una prova del nucleo matematico.

I controlli usano modelli adulti fermi. Un secondo modello ottenuto con `bakeLayer` fornisce cubi e trasformazioni tramite `ModelPart.visit`. Il banco trasforma ogni raggio nello spazio dei singoli cubi e interseca le tre coppie di piani. Per lo scheletro include la dilatazione dello strato esterno della testa. Sulla mucca tutte le 21 divergenze sono nelle colonne 20 e 60 contando da zero, dove i raggi sfiorano gli spigoli. Cambiando la coordinata orizzontale di 0,01125 blocchi sul piano di mira spariscono. La seconda griglia esplora la sensibilità numerica e non sostituisce la prima. Resta da distinguere il contributo degli arrotondamenti del riferimento da quello dei vertici e delle intersezioni del prodotto.

La regressione P0 ha riprodotto i tre campioni storici a 64 blocchi. Il sistema completo storico dà 970 VP e 2.351 VN. I due controlli col riquadro centrale danno ciascuno 313 VP, 35 FP, 631 FN e 2.342 VN.

## Quando arriva la posa

Due entità distinte a scale diverse, sei cambi controllati, una richiesta reale per fotogramma e 693 raggi offline per entità e caso. Il banco ha verificato entrambe le origini misurate rispetto alle posizioni imposte. La richiesta reale ha portata 5, le griglie dinamiche 110. Dopo il disegno la scansione diretta concorda col riferimento sui 12 confronti reali e su tutti gli 8.316 raggi delle griglie, con p99 per caso sotto 0,000011 blocchi. I singoli confronti senza positivi non certificano la precisione.

**Alla selezione la posa corrente manca in tutti i 12 casi.** Le superfici arrivano da 1,78 a 4,77 ms dopo la richiesta. Per il primo boss, la posa precedente ha un fotogramma di ritardo e i seguenti errori sui 693 raggi per caso.

| Movimento | FP | FN | p99 in blocchi |
|---|---:|---:|---:|
| Interpolazione dell'ala | 22 | 66 | 21,07 |
| Morso | 2 | 2 | 0,73 |
| Rotolamento | 82 | 75 | 23,87 |

La previsione manca anche un colpo reale sull'ala. Per scala, teletrasporto e ricarica delle risorse il prototipo scarta la posa obsoleta. La disponibilità al momento della selezione resta zero anche nelle misure FPS. Cinque coppie sul boss e una per gruppo di 32, 100 e 300 animali indicano perdite rispettive di 34,37%, 15,98%, 22,24% e 20,59%. I tre confronti singoli sono preliminari e descrittivi. [Protocollo, costi e dispersione](performance.md).

## Inventario dei renderer

Un client con NeoForge, prodotto e solo banco ha enumerato 130 tipi nel namespace Minecraft. Il banco ha creato 82 istanze di `Mob`, 47 altre entità e nessuna istanza per il giocatore. Per ogni mob ha invocato una volta il dispatcher con stato predefinito e senza generazione naturale. Su 71 mob il prodotto ha restituito una superficie senza segnalare ambiguità. Su 11 ha segnalato passaggi ambigui. Nessun errore di esecuzione. La mucca espone anche 9 cubi in 6 parti nel modello appena caricato.

Le eccezioni sono Allay, Breeze, Drowned, Mooshroom, Piglin, Piglin Brute, Shulker, Slime, Snow Golem, Vex e Zombified Piglin. Le facce eventualmente raccolte per questi tipi sono parziali o incerte. La tabella per tipo è in `vanilla.csv`. Il conteggio misura l'acquisizione, senza garantire correttezza, copertura di varianti, equipaggiamento, animazioni o comportamento multipart.

In un secondo profilo il modello riservato Megalodon di Tensura con GeckoLib ha emesso 7.296 vertici e il prodotto ha registrato 3.528 triangoli senza ambiguità. Gli hash di JAR, modello e animazione corrispondono a quelli prefissati. Compatibilità esplorativa su un singolo stato, senza riferimento indipendente.

Il nucleo Java richiede solo `java.base` e ha eseguito entrambe le ricerche senza Minecraft. La verifica offline non avvia un server dedicato. Per tutte e tre le famiglie manca una posa server verificata. Fonti e limiti sono in `server-support.csv`. La prova multiplayer resta in P3.

## Riproduzione e dati

Il prodotto si compila con il wrapper Gradle e JDK 21. Il banco locale richiede inoltre Windows con desktop privato, Python 3.12, NumPy e il materiale esterno descritto in [inputs.json](../lab/inputs.json). I percorsi sono relativi a `lab/`. L'archivio storico e il checkout originale si trovano accanto al repository. La directory `../../../work` contiene la copia di compilazione `neo`, le mod di prova, `mods/control.jar`, `neo/launch.json` e `ninfo.log`. I comandi di avvio, le cache Gradle e gli asset nel profilo di sviluppo contengono percorsi assoluti locali da rigenerare altrove. Il banco verifica hash e checkout. Questi input non servono per installare il JAR.

I comandi seguenti presuppongono le [tracce di prestazione](performance.md) in `build/evidence/bench`. Gli avvii sono sequenziali, temporanei e senza audio. L'opzione `--report` al posto di `--hidden` nell'ultimo comando di acquisizione riusa le mappe già salvate.

```powershell
$env:OPENBLAS_NUM_THREADS = "1"
.\gradlew.bat clean build
python lab/server_probe.py --offline
python lab/motion.py --hidden --acceptance
python lab/inventory.py --hidden
python lab/acceptance.py --hidden --poses 40 --views 6 --grid 81x41
python -m unittest discover -s lab
```

In `build/evidence/acceptance`, `results.json` separa algoritmi, viste, pose, controlli, movimenti, disponibilità e costi. `maps.txt` mostra le sagome. `maps.npz` indicizza posa, vista, riga dal basso e colonna. Ogni raggio contiene origine xyz, direzione unitaria xyz, portata e distanza dalla parete. Le distanze infinite indicano assenza di intersezione o parete. Coordinate locali all'entità, camera a 100 blocchi da (0, 5, −5), portata offline 160 per inquadrare tutto il modello. `poses/` conserva pose e triangoli. In `motion/` le coordinate sono nel mondo e il primo raggio di ogni file NPZ è quello reale. I controlli statici usano portata 5, tranne il test sintetico con portata da 1,999 a 3.

Il banco misura l'impronta SHA-256 del JAR copiato in ciascun profilo prima e dopo l'avvio. La registra in `vanilla.json`, `holdout.json`, `poses/capture.json` e `motion/capture.json`. Gli ultimi due file elencano anche le impronte delle singole registrazioni. Il replay usa il JAR del prodotto. Il rapporto rifiuta input senza queste verifiche, catture parziali o versioni diverse da quella delle prove FPS.

`maps.json` collega le mappe alle impronte SHA-256 del JAR, della mesh, dei metadati e dei triangoli di ogni posa. `--report` verifica anche l'impronta di `maps.npz` prima di riutilizzare i dati. Un fotogramma condiviso da più pose da solo non identifica una registrazione.

SHA-256 del JAR `23e6835494a6fcec94b41f42b992f5309790e79a9b972500314a0e324cf0bb5c`.
