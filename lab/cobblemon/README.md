# Cobblemon 1.8.4 · test di Perfect Hitbox 0.5.5

Minecraft 1.21.1, NeoForge 21.1.268, Java 21. La cartella mods conteneva 38 JAR fra mod, dipendenze e Perfect Hitbox, più il banco di prova fixture.jar. Il manifest mods.json contiene gli hash SHA-256. I riferimenti diretti alle API Cobblemon servono solo al banco per creare gli esemplari e verificarne l’identità. Il codice della mod ricava le chiavi dai dati sincronizzati e non contiene elenchi di specie.

## Verifica delle misure

I [CSV originali](https://github.com/nsergiuioan-coder/Perfect-Hitbox/tree/v1.0.0/lab/cobblemon) sono nel tag `v1.0.0`. Esegui i comandi seguenti nella [copia di quel tag](../README.md#riprodurre-le-verifiche-della-versione-100).

Dalla radice del progetto eseguire `python lab/cobblemon/verify.py` con Python 3, senza dipendenze. Lo script ricalcola le percentuali e confronta le griglie del server integrato e di quello dedicato. Per ogni versione il riferimento è il modello del relativo esemplare. Ogni griglia ha 11 × 11 raggi frontali a 5 blocchi, con portata massima di 20 blocchi. Una specie supera il 99% con al massimo un errore su 121.

| Prova | Specie ≥ 99% | Accordo | Falsi positivi | Falsi negativi |
|---|---:|---:|---:|---:|
| Integrato 0.5.3 | 1/905 | 67,19% | 16.333 | 19.601 |
| Client 0.5.5 | 905/905 | 100% | 0 | 0 |
| Integrato 0.5.5 | 306/905 | 94,05% | 4.111 | 2.404 |
| Dedicato 0.5.5 in gruppo | 306/905 | 94,05% | 4.111 | 2.404 |
| Dedicato 0.5.5 isolato | 306/905 | 94,07% | 4.115 | 2.378 |

Il primo giro di osservazione ha riutilizzato i profili base della 0.5.3, partendo senza varianti. Il proprietario ha osservato gruppi da cinque mob. La mod ha salvato 893 file di variante nel mondo di prova. Il primo giro serve solo a popolare la cache. Una griglia di riferimento di quel giro era vuota. Nessuna griglia di riferimento vuota è inclusa nei risultati sopra.

Dopo il riavvio sono stati generati altri 905 esemplari. Per 896 erano cambiate le dimensioni. Il server ha usato una variante per 889 esemplari e la riserva per 16. La colonna profile in fresh.csv indica la disponibilità della variante, mentre nel primo giro indica il profilo base del tipo. Il dedicato ha ricaricato la cache congelata dopo il primo giro e gli esemplari salvati nella seconda sessione. In gruppo le maschere coincidono per tutti i 905 esemplari. Isolando i bersagli cambia solo Walking Wake, su 30 raggi. Il confronto misura la selezione del bersaglio, che può risentire degli altri mob presenti.

I file di laboratorio sono estratti del banco locale e documentano la procedura. La verifica offline funziona con i CSV pubblicati. Ricreare il gioco richiede l’ambiente NeoForge, le mod elencate e l’infrastruttura di avvio locale. I mondi, i profili acquisiti e le mod esterne non sono distribuiti. Le prove non coprono tutte le animazioni, la trasparenza delle texture, i danni ai Pokémon o gli FPS. I 14 controlli di combattimento in server-controls.txt sono una suite separata. Il file previous-19-mods.csv riguarda solo la 0.5.3.

SHA-256 del JAR di prova `80fb8f221cbabc496a9f0e79a9d1df5ea59ce30dd1033760bca10431222ac118`.
