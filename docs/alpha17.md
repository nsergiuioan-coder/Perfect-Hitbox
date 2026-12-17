# Perfect Hitbox 0.6.0-alpha.17

Minecraft 1.21.1, NeoForge 21.1.268. Prove locali del 17 dicembre 2026. SHA-256 del JAR di sviluppo `bc93acae05fd36fcc612cebce26535dfb38c5d23402d6e0cf3625073ae783bd9`.

## Generazione automatica

Il client dell'amministratore confronta due istanze neutre isolate, poi ripete ogni variazione significativa. A parità di budget può salvare una sola forma alternativa, dando priorità alle differenze confermate dalle dimensioni fisiche. Prova lo stato cucciolo e fino a 12 flag booleani inizialmente falsi, senza inserire i prototipi nel mondo. Per i mob multipart usa solo campi booleani diretti su prototipi e parti scollegati. I profili con scala dinamica e le varianti nominali restano separati. I triangoli distinti hanno precedenza sui duplicati oltre il limite di 1.024 facce per profilo.

Il server usa il proprio stato per scegliere la forma. Il protocollo v5 associa ogni richiesta alla connessione e al tipo, con al massimo due segmenti e 60.008 byte di dati complessivi. Vengono controllati i due profili e il costo cumulativo prima dell'installazione. La cache v9 recupera le precedenti generazioni 5–8 e le aggiorna all'ingresso del proprietario o di un operatore livello 4. Installare la stessa versione su entrambi i lati per importare.

## Risultati sul dedicato

Il laboratorio ha registrato 320 profili, 125 con alternativa e 31 oltre la soglia per un singolo segmento. Ogni confronto usa 6 pose e 121 raggi per posa, sullo stesso UUID fra server e client, a portate di 12, 16 e 20 blocchi. La griglia copre soprattutto la sagoma della scatola fisica. Non misura direttamente i danni in combattimento.

| Prova | Gruppo | Valutabili | Almeno 99% | Falsi positivi | Falsi negativi | Accordo |
|---|---|---:|---:|---:|---:|---:|
| Un render ogni 7 tick simulati | Mod | 228/239 | 189 | 665 | 957 | 99,02% |
| Un render ogni 7 tick simulati | Vanilla | 81/81 | 75 | 194 | 201 | 99,33% |
| Render per ogni tick simulato | Mod | 228/239 | 211 | 140 | 450 | 99,64% |
| Render per ogni tick simulato | Vanilla | 81/81 | 75 | 154 | 133 | 99,51% |

In entrambe le griglie 6 tipi non selezionabili sono esclusi. La prima esclude anche 4 interferenze e Sculptor, inizialmente privo di mesh valida. La seconda esclude 5 interferenze. Sculptor ha tre fotogrammi intermedi invalidi e 8 errori nelle sei pose misurate. L'IA è congelata, le animazioni avanzano impostando l'età sullo stesso mob. Le varianti casuali possono cambiare tra avvii. Fra i 228 tipi moddati valutabili in entrambe le versioni con rendering continuo, alpha.16 superava la soglia per 208 tipi. Con la cadenza distanziata scendono sotto soglia Drunk Gobs, Gobs e Great Thrasher, con quella continua Elder Guardian.

Nella prima griglia il controllo con la sola forma base sulla stessa entità dà 252 errori per Netherite Monstrosity, 182 per Islehopper e 173 per Plentifin. Con la selezione automatica passano tutti a zero. La prova separata import8 parte con 312 profili sul server temporaneo di laboratorio. Il client locale DevPlayer riceve temporaneamente livello 4, ricostruisce 8 profili mancanti, di cui 5 divisi in due segmenti, e perde i privilegi prima delle misure. Tutti gli 8 file sono presenti, 6 tipi superano il 99%. Hoglin e Axolotl restano sotto soglia. Resta da verificare la prima importazione a cache completamente vuota.

## Riproduzione

Usare la procedura in `lab/multiplayer/README.md` con i JAR di cui sono forniti gli hash. Per `synced.py` indicare la cartella `poses-v9` e `--manifest all.txt`. Aggiungere `--control` per la prima prova oppure `--continuous` per la seconda. Per la prova di importazione usare `--manifest import8.txt --import-list omit.txt --control --continuous` esclusivamente nel laboratorio locale temporaneo. Eseguire `evaluate.py` sulla cartella di ciascun risultato.

Per ripetere la diagnostica senza avviare Minecraft, dalla directory estratta e con il JAR nella directory corrente, usare Java 21 e Python 3.10+.

```text
python replay.py continuous320 poses-v9 manifest.csv perfecthitbox-0.6.0-alpha.17.jar
python replay.py all320 poses-v9 manifest.csv perfecthitbox-0.6.0-alpha.17.jar
```

La riproduzione confronta prima le maschere del server e scarta un tipo in caso di divergenza. I 23 e 45 casi sotto soglia sono stati riprodotti esattamente. Le otto perturbazioni servono a scartare ipotesi e non alimentano la mod. Aumentare larghezza e altezza dell'1% nella griglia continua porta gli errori sui 23 casi da 774 a 941.

133 test automatici superati. Il traguardo del 99% per tipo resta aperto. FPS, colpi reali, antiabuso e regressione sui 91 tipi storici restano da ripetere su questa build.
