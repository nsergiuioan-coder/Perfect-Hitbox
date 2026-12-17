# Perfect Hitbox 0.6.0-alpha.19

Minecraft 1.21.1 con NeoForge 21.1.268. Build sperimentale. Restano errori sul server dedicato, anche con profili già caricati. Usare la stessa versione su entrambi i lati.

SHA-256 del JAR `6e3e297181a4021d55798b5d9ca566c10b4ec499de8819c8b5bd689273e0b46b`.

## Ricostruzione delle pose

Il registratore prova stati alternativi su esemplari isolati, usando anche campi sincronizzati e nomi dei modelli disponibili nelle risorse. Conserva una forma base e fino a tre alternative. Il server decide quale usare in base allo stato dell'entità. Non combina più alternative contemporaneamente. Il protocollo 6 trasferisce un profilo in un massimo di quattro segmenti ordinati entro 100 tick. Il server verifica la richiesta e il mittente. La cache corrente è `poses-v11`, con lettura delle generazioni 5–10.

Il laboratorio ha preparato 320 profili prima della connessione e il dedicato li ha caricati tutti. Dei 320 profili, 171 contengono solo la base, 42 una variante, 61 due e 46 tre. Il prodotto non contiene i profili di prova.

## Griglia su server dedicato

Due JVM su TCP locale osservano la stessa entità con IA ferma. Il client disegna tutti i tick dal primo al quarantaduesimo. Ogni sette tick si confrontano 121 raggi con la selezione del server, per sei pose e portate di 12, 16 e 20 blocchi. Ogni esemplare può avere al massimo 7 errori su 726 raggi per superare la soglia del 99%. Questa prova non misura la latenza durante il combattimento.

| Gruppo | Valutabili | Almeno 99% | Falsi positivi | Falsi negativi | Accordo sui raggi |
|---|---:|---:|---:|---:|---:|
| Mob delle 19 mod | 230/239 | 221 | 91 | 221 | 99,81% |
| Vanilla | 81/81 | 78 | 35 | 24 | 99,90% |
| Totale | 311/320 | 299 | 126 | 245 | 99,84% |

La griglia passa da 293 tipi sopra soglia in alpha.18 a 299. Le varianti casuali possono cambiare tra avvii. Nel controllo con gli stessi esemplari e gli stessi raggi, i 145 confronti disponibili passano da 1.164 errori con il solo profilo base a 99 con le alternative attive. I sei tipi non selezionabili e i tre con raggi ostruiti sono elencati in `continuous320/evaluated-modded.json` ed esclusi dal calcolo.

Restano sotto soglia Naga (53 errori), Sculptor (8), The Harbinger (11), Wadjet (8), Dread Thrall (65), Pike (49), Tapir (8), Bard (8), Decoy Entity (12), Guardian (13), Snow Golem (9) e Hoglin (13). Wadjet aveva 7 errori nella sessione precedente. La griglia storica separata di 91 tipi riproduce le 637 righe di alpha.7 a meno dei tempi.

Abbiamo ripetuto nove generazioni per ciascuno di sette tipi scelti per le loro varianti. Superano la soglia 39 esemplari su 63, con un accordo sui raggi del 97,54%. Gobs, Deer e Tropical Fish passano 9 volte su 9, Drunk Gobs 7, Dread Thrall 4, Pike 1 e Hoglin 0. Due Drunk Gobs dormienti mostrano 187 e 185 errori, anche se il primo esemplare della griglia principale aveva superato la soglia.

## Attacchi, importazione e controlli

Il proxy applica metà del ritardo aggiunto per direzione. La prova conta gli eventi di attacco accettati sul dedicato, poi li annulla per conservare il bersaglio. Un colpo a vuoto viene inviato appositamente quando il raggio client manca il bersaglio. La tabella riporta gli eventi accettati sui pacchetti inviati. Nell'ultima colonna l'obiettivo è zero.

| Bersaglio | RTT aggiunto | In movimento | Fermo | A vuoto accettati |
|---|---:|---:|---:|---:|
| Mucca | 0 ms | 37/37 | 16/16 | 0/25 |
| Mucca | 150 ms | 38/39 | 16/16 | 0/26 |
| Moddati | 0 ms | 17/17 | 8/8 | 2/48 |
| Moddati | 150 ms | 15/17 | 8/8 | 2/47 |

Per i quattro tipi moddati il server usa anche la cache delle transizioni già apprese. Mancano attacchi positivi in movimento per Bluegill e a 150 ms per Modern Remnant, che manca anche nelle prove da fermo. Restano due rifiuti in movimento a 150 ms su Hippocampus e Ignited Berserker. I quattro falsi positivi riguardano Modern Remnant e Hippocampus. I risultati non raggiungono il 99% dei positivi e il massimo dello 0,1% dei negativi accettati.

Sul server integrato, 170 attacchi vanilla su 200 scene e 216 attacchi moddati su 232 scene arrivano tutti al server. Gli altri casi non inviano attacchi. La salute cala in 170 e 210 casi rispettivamente. I sei casi senza calo di salute restano distinti nel rapporto. Le scene moddate sono statiche.

I 9 controlli antiabuso sono passati. Per provare l'importazione automatica il server di laboratorio aveva già 316 profili. Al collegamento di un operatore temporaneo ha recuperato Pillager, Netherite Monstrosity, Gobs e Piglin rispettivamente in uno, due, tre e quattro segmenti. I quattro file hanno hash identici a quelli generati in precedenza. Dopo la revoca dei privilegi i quattro tipi superano il 99% con due errori su 2.904 raggi. Resta da verificare un'intera cache vuota.

## Prestazioni

Due ordini di avvio opposti, client e server dedicato locali, cache preriscaldata, mob vanilla in movimento, portata 16 blocchi, F3+B disattivato. Per scena, 4 secondi di riscaldamento e 8 secondi misurati. Le percentuali rappresentano variazioni di FPS rispetto alla mod disattivata. Il totale usa il rapporto fra le medie.

| Mob | FPS senza | FPS con | Prima senza | Prima con | Variazione media | ms/tick senza → con |
|---|---:|---:|---:|---:|---:|---:|
| 32 | 1.265,51 | 1.375,42 | +2,86% | +14,79% | +8,68% | 2,89 → 3,08 |
| 100 | 638,55 | 667,96 | +7,56% | +1,65% | +4,61% | 1,70 → 1,83 |
| 300 | 254,31 | 250,63 | −7,11% | +4,14% | −1,45% | 2,15 → 2,42 |

Le medie restano entro il limite di perdita del 5%. Una misura su 300 mob supera il limite. Con sole due coppie, la variabilità non consente di garantire la soglia né di attribuire i guadagni alla mod. Il server ha mantenuto circa 20 TPS. Le misure non coprono un gruppo di 300 mob moddati.

## Riproduzione

Estrarre l'archivio di verifica e copiare il JAR nella directory estratta. Con Python 3.11 e JDK 21 eseguire dalla stessa directory i comandi seguenti.

```powershell
Get-FileHash perfecthitbox-0.6.0-alpha.19.jar -Algorithm SHA256
python -B audit_release.py
python -B replay.py continuous320 poses-v11 manifest.csv perfecthitbox-0.6.0-alpha.19.jar
```

Confrontare l'hash con quello indicato sopra. Il primo script ricalcola i confronti e gli FPS, verifica le cache e scrive `audit.json` e i risultati per gruppo. Il secondo riproduce le maschere del server sui 12 casi sotto soglia. Un controllo dei dati riuscito indica che i dati sono coerenti. I criteri di precisione restano separati. I 143 test automatici del modulo core sono passati senza esclusioni.

Per rigenerare le griglie in gioco seguire `lab/multiplayer/README.md` nei sorgenti. Dalla directory del laboratorio indicare i percorsi locali della configurazione, del pacchetto di mod e dei dati estratti. Usare un server di prova isolato per l'importazione. Il laboratorio assegna temporaneamente il livello 4 a DevPlayer.

```powershell
$common = @('--hidden','--continuous','--control','--jar',"$d/perfecthitbox-0.6.0-alpha.19.jar",'--cache',"$d/poses-v11",'--launch',$launch,'--mods',$mods)
python -B synced.py @common --manifest "$d/all.txt" --out ./new320
python -B synced.py @common --manifest "$d/repeat.txt" --out ./newRepeat
python -B synced.py @common --manifest "$d/import4.txt" --import-list "$d/omit.txt" --out ./newImport
```

Impostare `$d` sulla cartella estratta, `$launch` sul file launch.json e `$mods` sulla directory delle mod con dipendenze. I JAR di terzi e gli asset di gioco non sono inclusi.
