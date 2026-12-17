# Perfect Hitbox 0.6.0-alpha.21

Correzione della sincronizzazione su Minecraft 1.21.1 e NeoForge 21.1.268. Build sperimentale, con criteri di completamento ancora aperti.

SHA-256 del JAR `4da20d76347ee777140b1e8fed423ca742c127a01655e8f4cdb3717730bc84e4`.

## Due cause misurate

In una prova diagnostica di alpha.20 sulla mucca, la conferma di attacco è arrivata al tick 1085 e l'attacco al 1086. Il server aveva scartato la cronologia per quel singolo cambio di tick e la differenza orizzontale era di 0,672 blocchi. In un'altra prova diagnostica sui mob moddati, il conteggio delle conferme coincideva con il tick client in 149 casi su 149. Tuttavia, se la prima conferma era arrivata un tick dopo l'inizio del tracciamento, il server usava una stima diversa in 39 casi. In uno di questi, Ignited Berserker, il server ha rifiutato il colpo al tick 10 e la stessa verifica al tick 11 lo avrebbe accettato.

Il server ora consente al messaggio successivo di attraversare un solo confine di tick, entro 50 ms dal messaggio di preparazione e 95 ms dalla conferma originale. La richiesta resta monouso. Le verifiche di latenza, portata, ostacoli e cronologia restano attive. Il primo messaggio può seguire di un tick l'inizio del tracciamento. Il conteggio può correggere la stima del server al massimo di un tick. Non si aggiungono messaggi, coordinate o dati di geometria al protocollo.

## Verifica su TCP

Le due JVM usano connessioni locali con 0 o 150 ms di ritardo aggiunto. I 320 profili e le quattro transizioni sono quelli di alpha.20, identici byte per byte. L'evento server viene annullato dopo la verifica per mantenere lo stesso bersaglio. Le celle positive riportano gli attacchi accettati sul totale inviato. L'ultima colonna conta gli errori sui colpi inviati deliberatamente a vuoto.

| Bersaglio | RTT aggiunto | Movimento | Fermo | A vuoto accettati |
|---|---:|---:|---:|---:|
| Mucca | 0 ms | 40/40 | 16/16 | 0/24 |
| Mucca | 150 ms | 37/37 | 16/16 | 0/29 |
| Moddati | 0 ms | 18/18 | 8/8 | 0/50 |
| Moddati | 150 ms | 21/21 | 8/8 | 1/50 |

Per i mob moddati il server ha accettato 55 colpi validi su 55 e un colpo a vuoto su 100. Il falso positivo riguarda Ignited Berserker a 20 blocchi con 150 ms aggiunti. Il client non ha inviato colpi positivi su Modern Remnant da fermo e a 0 ms in movimento. I casi senza invio non contano come successi. Il campione non dimostra il rispetto dello 0,1% di falsi positivi.

I 9 controlli antiabuso sono passati senza colpi inattesi. I 160 test del modulo core sono passati. La griglia da 320 tipi, le ripetizioni, la verifica sul server integrato e gli FPS documentati in [alpha.20](alpha20.md) si riferiscono alla build precedente. Questo aggiornamento riguarda la sincronizzazione sul dedicato. Le discrepanze geometriche di Naga, Sculptor, Wadjet e Guardian rimangono aperte.

## Riproduzione

Estrarre l'archivio di verifica e copiarvi il JAR. Dalla directory estratta eseguire `python -B audit_clock.py` con Python 3.11 o successivo. Lo script controlla l'hash del JAR se presente, verifica i file di cache e produce `clock-audit.json`.

Per nuove prove in gioco preparare il laboratorio Windows secondo `lab/multiplayer/README.md`. Dalla cartella del laboratorio impostare `$d` sulla directory estratta, `$launch` sul file locale launch.json e `$mods` sulla cartella dei JAR di terzi e delle dipendenze.

```powershell
$common = @('--hidden','--jar',"$d/perfecthitbox-0.6.0-alpha.21.jar",'--cache',"$d/poses-v12",'--launch',$launch)
python -B run.py accuracy @common --gap --static --delays 0,150 --out newCow
python -B run.py accuracy @common --gap --static --delays 0,150 --pack --mods $mods --transitions "$d/transitions-v1" --out newCombat
python -B guard.py @common --live --out newGuard
```

Le prove nascoste sono state eseguite su loopback con una sola connessione. Il numero di colpi effettivamente inviati varia con la selezione del client e i tempi dei pacchetti.
