# Perfect Hitbox 0.6.0-alpha.18

Minecraft 1.21.1, NeoForge 21.1.268. Prove nascoste del 17 dicembre 2026. SHA-256 del JAR di sviluppo `af931f6299e86ff25e0e0aa4f6d94859668ad4b2938cd64c5a0efcda12427d8c`.

## Cambiamenti

La registrazione ora può rilevare l'equipaggiamento predefinito. Il client autorizzato chiama il metodo di equipaggiamento su un prototipo isolato e controlla la forma su una seconda copia. Non esegue il ciclo di vita del mob né la procedura di spawn. I metodi aggiunti da altre mod possono avere effetti collaterali. Per le pose successive riutilizza solo gli oggetti di registro, senza copiare nomi o dati personalizzati. Il server confronta la firma del proprio equipaggiamento, degli slot, dell'età adulta o infantile e della mano principale. La firma serve a scegliere la geometria e non concede privilegi. Non copre tutte le combinazioni casuali, gli oggetti assegnati esclusivamente durante lo spawn o gli aspetti dipendenti dai componenti dello stack.

Il registratore prova anche il primo bit dei campi sincronizzati di tipo byte e misura le differenze di stato con la testa ruotata. Resta il limite di una sola alternativa per tipo. Due sequenze su prototipi isolati identificano modelli che mantengono gli angoli della prima posa anche dopo una rotazione. Il server usa l'orientamento iniziale del tracciamento finché il mob mantiene lo stato fisico osservato. La cache è `poses-v10`, con lettura delle generazioni 5–9. Usare la stessa versione su entrambi i lati.

## Confronto su TCP

Il laboratorio ha generato 320 profili e il server li ha ricaricati prima dell'ingresso del giocatore ordinario. La simulazione mantiene ferma l'IA e disegna ogni tick da 1 a 42. A intervalli di sette tick misura 121 raggi su sei pose per tipo con portate di 12, 16 e 20 blocchi. Il controllo ripete gli stessi raggi sulla stessa entità disabilitando soltanto la seconda forma. Le varianti casuali possono differire tra sessioni.

| Gruppo | Valutabili | Almeno 99% | Falsi positivi | Falsi negativi | Accordo |
|---|---:|---:|---:|---:|---:|
| Mob delle 19 mod | 230/239 | 217 | 221 | 319 | 99,68% |
| Vanilla | 81/81 | 76 | 113 | 104 | 99,63% |

Sei tipi non selezionabili e tre casi con ostacoli sono esclusi. Le identità sono in `continuous320/evaluated-modded.json`. Tra i 228 tipi moddati valutabili in entrambe le versioni si passa da 211 a 215 successi. Great Thrasher, Guardian e Tropical Fish scendono sotto soglia e richiedono altre prove. I falsi positivi sui mob moddati salgono da 140 a 221 tra le due prove complete. La percentuale sui raggi riguarda la griglia del modello e non equivale alla percentuale di attacchi confermati.

Fra 136 coppie di profili confrontate a parità di mob, gli errori scendono da 1.135 a 147. Deepling Priest, Deepling Warlock e Koboleton passano da 25, 45 e 19 errori a zero. Dread Lich passa da 111 a 2. Il pipistrello scende da 30 a zero. L'axolotl passa da 161 nella alpha.17 a zero in questa versione grazie al trattamento della posa iniziale. Il controllo non isola quest'ultimo cambiamento perché entrambe le forme usano la nuova logica. Per Pillager è stata scelta la variante di stato e il profilo non copre la postura con la balestra. I 18 casi sotto soglia si riproducono esattamente nel replay offline.

## Ripetere i controlli

Seguire `lab/multiplayer/README.md`. Usare `synced.py` con `--hidden --continuous --control --manifest all.txt`, la cartella di cache `poses-v10` e le mod identificate dagli hash nella cartella della prova. Per ricalcolare i risultati dai campioni registrati, eseguire dalla cartella estratta con Java 21 e Python 3.10+.

```text
python evaluate.py continuous320
python controls.py continuous320
python replay.py continuous320 poses-v10 manifest.csv perfecthitbox-0.6.0-alpha.18.jar
```

138 test automatici superati. Resta da verificare su questa build la cadenza distanziata, l'importazione automatica su cache vuota, la regressione sui 91 tipi storici, il combattimento reale con latenza, i controlli antiabuso, il server integrato e gli FPS. La soglia del 99% per tipo resta aperta.
