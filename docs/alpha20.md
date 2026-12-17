# Perfect Hitbox 0.6.0-alpha.20

Build di verifica per Minecraft 1.21.1 e NeoForge 21.1.268. Usare la stessa versione su entrambi i lati. Il server dedicato ha ancora discrepanze nella ricostruzione delle animazioni e nella validazione dei colpi.

SHA-256 del JAR `d867e603ed509750eeda6e32b5d93ca90edd66ac5243547e281a565f4d478967`.

## Come funziona

Il client dell'amministratore può registrare la forma base e fino a sei alternative su esemplari isolati. Il registratore rileva le dimensioni associate alle varianti di registro, la postura combinata con il modello e le combinazioni di età e stato dell'IA. La scelta avviene sul server con lo stato effettivo del mob. Il limite complessivo è di 210.077 byte per tipo, consegnati in non più di sette segmenti ordinati tramite il protocollo 7. Rimane il controllo del permesso e della richiesta per connessione. La cache corrente è `poses-v12`. Le generazioni da 5 a 11 restano disponibili durante l'aggiornamento.

La ricostruzione usa una precisione maggiore per le superfici statiche quando rientrano nello spazio disponibile. Due rotazioni opposte su esemplari isolati identificano le parti che conservano la propria direzione mentre il corpo ruota. Se una faccia scompare durante il movimento si tenta di conservarne la posizione nella sequenza prima di cambiare il tick iniziale. La registrazione mantiene i campioni misurati prima di ripetere un ciclo. Il client esclude gli oggetti impugnati anche quando un livello di rendering personalizzato richiama il disegno di un oggetto. L'oggetto rimane visibile al giocatore.

Per le transizioni osservate da un amministratore, un secondo campionamento misura l'effetto della camminata quando il tempo e lo spazio disponibili lo permettono. Il server ricava la fase del passo dalla storia dei movimenti e dalle conferme dei messaggi che ha emesso. La registrazione base rimane utilizzabile quando mancano campioni validi. I nuovi file `v2-*.ph` in `transitions-v1` hanno precedenza sui precedenti. Nessun giocatore ordinario può fornire al server le coordinate della superficie da colpire.

## Prove geometriche

Il laboratorio ha generato automaticamente 320 profili per un totale di 5.953.048 byte. Il server dedicato li ha caricati tutti. Il confronto usa due JVM collegate via TCP su loopback. Il client disegna la stessa entità identificata sul server, con IA ferma, per i primi 42 tick simulati. Ogni sette tick misura 121 raggi, per 726 raggi complessivi distribuiti su sei pose e portate di 12, 16 e 20 blocchi. La soglia individuale del 99% permette fino a 7 errori. La prova principale si è svolta a X −10.705.644,5 e Z −3.125.845,5.

| Gruppo | Valutabili | Almeno 99% | Falsi positivi | Falsi negativi | Accordo sui raggi |
|---|---:|---:|---:|---:|---:|
| Mob delle 19 mod | 230/239 | 229 | 58 | 74 | 99,921% |
| Vanilla | 80/81 | 80 | 9 | 16 | 99,957% |
| Totale | 310/320 | 309 | 67 | 90 | 99,930% |

Naga ha 65 errori. In alpha.19 passavano 299 tipi su 311. Il denominatore cambia perché in questa prova lo Strider aveva un ostacolo. Altri tre tipi hanno raggi ostruiti e sei non sono selezionabili. L'elenco completo è in `continuous320/evaluated.json`. Su 157 confronti con gli stessi esemplari, abilitare le alternative riduce gli errori da 921 a 48 rispetto alla sola forma di base. Il confronto separato con i 91 tipi storici coincide in tutte le 637 righe salvo i tempi.

### Ripetizioni

I primi 63 esemplari di `repeat` seguono la stessa lista di alpha.19. Tutti superano il 99%, contro 39 su 63 in precedenza. Le nove prove per tipo totalizzano un solo errore su 45.738 raggi, su un Pike. Gobs, Drunk Gobs, Deer, Tropical Fish, Dread Thrall e Hoglin non hanno discrepanze in questa serie.

La stessa sessione contiene 20 esemplari aggiuntivi. Tre Strider su cinque sono misurabili e non hanno errori. Gli altri due sono ostruiti. In totale passano 73 degli 81 esemplari misurabili. Un'altra sessione con 53 esemplari a X e Z pari a 0,5 ne vede passare 46. I campioni comprendono tipi ripetuti e non si sommano ai 310 della griglia principale.

| Tipo | Errori nella griglia | Errori nelle ripetizioni lontane | Errori vicino all'origine |
|---|---:|---|---|
| Naga | 65 | 63, 65, 63 | 16 |
| Sculptor | 6 | 6, 6, 6 | 10 |
| Wadjet | 6 | 14, 14, 14 | 6 |
| Guardian | 6 | 11, 11, 4 | 11, 6, 12, 13, 3, 6, 1, 10, 10 |

Per Naga i client di due sessioni differiscono su 63 raggi mentre la previsione server coincide. Una risposta identica alle due prove sbaglia necessariamente almeno 32 raggi in una delle due. Per Guardian la differenza massima osservata è 15 e il minimo analogo è 8. Queste differenze superano i 7 errori permessi. I dati indicano che servono informazioni aggiuntive per prevedere le parti animate. La posizione assoluta, la fisica locale e l'inizializzazione casuale delle animazioni possono cambiare la superficie vista dal client. Non si può attribuire tutta la differenza alla sola distanza.

### Importazione e protezioni

Il server di laboratorio aveva 315 profili. Un amministratore locale temporaneo con la mod ha consentito la ricostruzione dei cinque mancanti. I file sono identici byte per byte alla generazione iniziale. Nell'ordine Pillager, Netherite Monstrosity, Splashtail, Drunk Gobs e Piglin hanno richiesto da uno a cinque segmenti. Il recupero ha richiesto circa 119 secondi dall’accesso fino alla revoca dei privilegi, mentre erano attive altre prove di laboratorio. Dopo la revoca dei privilegi i cinque tipi superano il 99% con un falso positivo e un falso negativo su 3.630 raggi. Non è stato misurato un primo accesso con la cache completamente vuota. I 9 controlli antiabuso sono passati. I 158 test del modulo core sono passati senza esclusioni.

## Combattimento

Il client seleziona il bersaglio prima di proporre il colpo. Nella prova negativa invia appositamente un attacco quando non lo seleziona. Il laboratorio conta gli eventi di attacco accettati sul server dedicato, poi li annulla per conservare i bersagli. Il ritardo indicato è quello aggiunto sul percorso di andata e ritorno. I risultati si riferiscono agli attacchi inviati. L'ultima colonna misura gli errori.

| Bersaglio | RTT aggiunto | Movimento | Fermo | A vuoto accettati |
|---|---:|---:|---:|---:|
| Mucca | 0 ms | 35/35 | 16/16 | 2/29 |
| Mucca | 150 ms | 39/40 | 16/16 | 0/24 |
| Moddati | 0 ms | 12/13 | 8/8 | 0/51 |
| Moddati | 150 ms | 19/19 | 7/8 | 0/43 |

Il server ha ricaricato le quattro transizioni appena osservate. Due registrazioni includono il contributo del passo. Il client non ha inviato colpi in movimento per Bluegill e Modern Remnant a 0 ms, né da fermo per Modern Remnant in entrambe le sessioni. I rifiuti riguardano Ignited Berserker in movimento a 0 ms e Bluegill fermo a 150 ms. Sulla mucca ci sono due accettazioni errate a 20 blocchi e un rifiuto. Rimangono da raggiungere il 99% dei positivi e il massimo dello 0,1% dei negativi accettati. Anche con zero errori su 94 negativi moddati la numerosità non consente di garantire un tasso così basso.

Nel server integrato il client ha inviato 170 attacchi in 200 scene vanilla e 216 attacchi in 232 scene moddate statiche. Sono arrivati tutti al server. Le altre scene non hanno generato un colpo. La salute è diminuita in 170 e 210 casi rispettivamente. Restano sei bersagli senza danno misurato, elencati in `audit.json`. La ricezione del colpo e il danno sono misure separate.

## Prestazioni

Due coppie a ordine invertito, con client e server dedicato su JVM distinte nella stessa macchina. Le scene hanno mob vanilla in movimento, cache già caricata, portata 16 blocchi, F3+B e VSync disattivati. Ogni scena ha 4 secondi di riscaldamento e 8 di misura. La variazione media usa il rapporto fra le medie degli FPS con e senza mod.

| Mob | FPS senza | FPS con | Prima senza | Prima con | Variazione media | ms/tick senza → con |
|---|---:|---:|---:|---:|---:|---:|
| 32 | 1.426,46 | 1.442,31 | +0,46% | +1,69% | +1,11% | 2,936 → 3,055 |
| 100 | 736,93 | 742,92 | −2,04% | +3,88% | +0,81% | 1,754 → 1,840 |
| 300 | 273,58 | 285,79 | +5,83% | +3,19% | +4,46% | 2,173 → 2,315 |

Nessuna delle sei misure ha perso più del 5% degli FPS. Le due coppie non bastano per attribuire alla mod l'aumento osservato. I risultati riguardano il carico vanilla su Intel Graphics e non misurano il primo accesso dell'amministratore. Il server ha mantenuto circa 20 TPS. Con 300 mob il tempo di lavoro per tick è aumentato del 6,55%, oltre l'obiettivo del 5%.

## Come ripetere le verifiche

Estrarre l'archivio di verifica e copiarvi il JAR. Dalla directory estratta, con Python 3.11 e Java 21 disponibili nel PATH, confrontare l'hash del JAR con quello in apertura e ricalcolare i risultati.

```powershell
Get-FileHash perfecthitbox-0.6.0-alpha.20.jar -Algorithm SHA256
python -B audit_release.py
python -B replay.py continuous320 poses-v12 manifest.csv perfecthitbox-0.6.0-alpha.20.jar
```

Il primo script legge le maschere originali, controlla le identità e le coordinate, verifica le impronte delle cache e confronta i tempi dei frame. Salva i risultati in `audit.json` e nelle directory di ciascun gruppo. Il secondo esegue il codice di collisione del JAR sui raggi dei tipi sotto soglia e segnala eventuali divergenze dalle maschere effettive del server. I casi esclusi non vengono promossi. Una verifica riuscita indica coerenza dei dati, anche quando i criteri di precisione non sono raggiunti.

Per una nuova esecuzione in gioco, preparare su Windows i file di avvio e i JAR di terzi descritti in `lab/multiplayer/README.md` nei sorgenti. Dalla directory del laboratorio, impostare `$d` sulla cartella di verifica estratta, `$launch` sul file locale launch.json e `$mods` sulla cartella delle mod con dipendenze. I comandi per l'importazione e la registrazione richiedono un ambiente di laboratorio isolato. Concedono per la prova privilegi di operatore al giocatore locale.

```powershell
$common = @('--hidden','--jar',"$d/perfecthitbox-0.6.0-alpha.20.jar",'--cache',"$d/poses-v12",'--launch',$launch)
$grid = @('--continuous','--control','--mods',$mods)
python -B synced.py @common @grid --manifest "$d/all.txt" --out ./new320
python -B synced.py @common @grid --manifest "$d/repeat.txt" --out ./newRepeat
python -B synced.py @common @grid --near-origin --manifest "$d/near20.txt" --out ./newNear
python -B synced.py @common @grid --manifest "$d/import5.txt" --import-list "$d/omit.txt" --out ./newImport
python -B evaluate.py new320 newRepeat newNear newImport
python -B guard.py @common --live --out ./newGuard
python -B run.py calibrate @common --pack --mods $mods --out ./newTraining
python -B run.py accuracy @common --delays 0,150 --gap --static --out ./newCow
python -B run.py accuracy @common --delays 0,150 --gap --static --pack --mods $mods --transitions ./newTraining/cache --out ./newCombat
python -B run.py perf @common --warm 4 --seconds 8 --order off,on --out ./newAB
python -B run.py perf @common --warm 4 --seconds 8 --order on,off --out ./newBA
```

Le coordinate del GameTest, gli esemplari, le animazioni locali e i tempi di rete variano tra sessioni. I pacchetti distribuiti non contengono i JAR di Minecraft, le mod di terzi o le loro risorse. Le maschere, i profili esportati e gli elenchi di prova rimangono separati dalla mod.
