# Perfect Hitbox 0.6.0-alpha.23

Build sperimentale per Minecraft 1.21.1 e NeoForge 21.1.268. SHA-256 del JAR `bb6c6efce225bd550becdb7d48c3c8c09817a907b9b22d0710bc14fe83fa17a9`.

## Cosa cambia

La sincronizzazione visiva resta facoltativa. Per provarla, aggiungere `-Dperfecthitbox.visualSync=true` agli argomenti JVM del client e del server dedicato con questa versione della mod. Il canale visual2 è unidirezionale. La connessione in memoria è esclusa. Le prove riguardano il server dedicato.

Una calibrazione iniziale può fallire se più parti si estendono casualmente a ogni tick. Ora la mod confronta pose consecutive e cerca gruppi di componenti rigide che invertono simultaneamente il movimento, con spostamenti di pari ampiezza in direzioni opposte. Almeno un quinto degli angoli dei triangoli deve rimanere stabile. Questo percorso applica solo traslazioni, non richiede una lista di mob e lascia intatte le altre parti. Le traslazioni possono cambiare visibilmente quanto sporgono le parti interessate. Il sistema può richiedere diversi tick per riconoscere il movimento. L'allineamento rigido della alpha.22 rimane disponibile per gli altri casi.

Quando è disponibile una transizione neutra compatibile, il server può inviare anche quel riferimento dalla cache dell'amministratore. Il tetto per collegamento rimane di 32 riferimenti da 30.000 byte al massimo. Nessun giocatore normale può proporre la geometria di un colpo. Sulle gerarchie di cubi riconosciute, dopo aver verificato struttura e orientamento, il renderer applica la traslazione direttamente alle matrici delle parti e le ripristina subito. Se una mod cambia l'ordine durante un disegno già iniziato il percorso rapido viene disabilitato per quelli successivi.

Per gli attacchi remoti con ricevute valide il server distingue lo spostamento fisico dal ritardo di interpolazione del gioco. Il limite complessivo resta di 1,25 blocchi. Anche corpi piccoli possono superare i consueti 0,9 solo con 12 ricevute, almeno 10 tick di storia, movimento continuo entro 0,25 blocchi per tick, ritardo osservato compatibile, spostamento di rete entro 0,9 e interpolazione entro 0,7. L'eventuale movimento dopo la registrazione nel tick corrente rimane limitato a 0,25 ed entra nel totale. Restano i controlli di portata nei due punti di contatto, ostacoli e bersagli interposti. Le prove di sicurezza standard non coprono ogni combinazione di queste condizioni.

## Combattimento su TCP

Guardian con transizione appresa automaticamente, spostamento laterale aumentato del 65%, portate 3, 12, 16 e 20 blocchi. Le celle indicano accettazioni su attacchi inviati. Le righe di confronto usano build intermedie. Le sessioni indipendenti possono avere pose iniziali e tempi di rete differenti. Il banco invia attacchi di gioco e annulla l'evento dopo la convalida per riutilizzare il bersaglio.

| Serie | RTT aggiunto | Movimento | Fermo | A vuoto accettati |
|---|---:|---:|---:|---:|
| sweep23 | 0 ms | 37/37 | 16/16 | 2/29 |
| sweep23 | 150 ms | 24/37 | 16/16 | 9/28 |
| guarded23 | 0 ms | 36/36 | 16/16 | 0/28 |
| guarded23 | 150 ms | 31/37 | 16/16 | 2/28 |
| final23 | 0 ms | 35/36 | 16/16 | 0/28 |
| final23 | 150 ms | 34/36 | 16/16 | 1/25 |

Nel JAR allegato rimangono tre rifiuti in movimento su 72 e un colpo a vuoto accettato su 53. L'obiettivo del 99% sui colpi resta aperto. Un esito positivo nella griglia geometrica non garantisce il risultato di ogni attacco.

## FPS

Coppie separate di prove nascoste su Intel Graphics a 1280 × 720, F3+B spento, 5 secondi di riscaldamento e 8 di misura. La prova iniziale è stata eseguita prima senza mod e poi con mod, la successiva in ordine inverso. Le build intermedie sono identificate dagli hash nei file setup.json. La seconda ha lo stesso codice di rendering del JAR allegato e precede l'ultimo ritocco alla compensazione sul server.

| Prova | Guardian | FPS senza mod | FPS con mod | Perdita |
|---|---:|---:|---:|---:|
| Prima dell'ottimizzazione | 32 | 1.983 | 1.280 | 35,43% |
| Prima dell'ottimizzazione | 100 | 911 | 518 | 43,10% |
| Matrici dirette | 32 | 1.442 | 1.369 | 5,10% |
| Matrici dirette | 100 | 849 | 701 | 17,47% |

Tutti gli attori avevano riconosciuto il movimento a fine scena. Il server è rimasto a circa 20 TPS. Le misure iniziali sono variabili e una coppia per build non quantifica con precisione il vantaggio causale. Il costo rimane oltre il 5%. La sincronizzazione resta disattivata per impostazione predefinita.

Sono passati 171 test automatici del core e 9 controlli di combattimento remoto su 9, senza casi esclusi in questa serie di sicurezza.

## Riproduzione

Per ricalcolare i dati estrarre lo ZIP di verifica, copiare il JAR nella cartella estratta ed eseguire `python -B audit_pulse.py` con Python 3.11 o successivo. Lo script controlla hash, attacchi, tempi dei frame, attivazione e controlli di sicurezza. Per rigenerare le prove seguire i prerequisiti in `lab/multiplayer/README.md`. Usare `run.py` con `--hidden --visual-sync` e i percorsi indicati nel laboratorio. La cache base v13 proviene dalla alpha.22. Le due transizioni sono state registrate da un amministratore temporaneo sul server locale. Sono allegate per la ripetibilità.

- La calibrazione usa `calibrate --calibration-types minecraft:guardian,minecraft:elder_guardian --passes 2 --settle 60`.
- Il combattimento usa `accuracy --type minecraft:guardian --delays 0,150 --reaches 3,12,16,20 --gap --static --travel 1.65 --audit-visual --transitions <transitions-v1>`.
- Gli FPS usano `perf --guardians --scenes 32,100 --warm 5 --seconds 8 --reach 16 --order on,off`.
- Per i controlli di sicurezza eseguire `guard.py --live` seguendo GUARD.md.

Questa verifica mirata non aggiorna i risultati sui 239 tipi moddati, sui 91 precedenti o sul server integrato. Rimangono da riprovare anche i casi sotto soglia e le esclusioni della alpha.22.
