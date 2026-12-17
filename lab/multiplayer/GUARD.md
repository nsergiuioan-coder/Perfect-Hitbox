# Controlli del combattimento remoto

`guard.py` avvia un client e un server NeoForge GameTest in due processi separati su TCP locale. Compilazione delle fixture e gioco usano desktop Windows privati. Il banco usa una mucca, portata iniziale di 3 blocchi e un giocatore in sopravvivenza.

Preparare Windows, Python 3.11 o successivo, JDK 21, `launch.json` e la cache `poses-v14` come indicato nel [README](README.md). Usare il JAR di Perfect Hitbox che si vuole verificare. Le modalità `--live` e `--hold-echo` richiedono le API di sincronizzazione dei frame. Entrambi i processi ricevono una copia dei profili.

Eseguire da questa directory in PowerShell. Ogni prova richiede una nuova directory di output. La prima riga di comando con `--check` controlla gli input senza avviare Java.

```powershell
$common = @('--hidden', '--jar', '../inputs/perfecthitbox.jar', '--launch', '../inputs/runtime/launch.json', '--cache', '../inputs/poses-v14')
python -B guard.py @common --live --check
python -B guard.py @common --live --out out/guard-live
python -B guard.py @common --hold 2 --latency-ms 100 --out out/guard-delay
python -B guard.py @common --hold 2 --hold-echo --latency-ms 100 --out out/guard-paired
```

## Interpretazione

- **Movimento in tempo reale** · `--live` lascia passare subito tutti i pacchetti. Prima di ogni controllo, il banco verifica che il raggio manchi la posizione attuale e colpisca quella ricostruita, con uno spostamento superiore a 0,1 blocchi. Una sonda nel solo JAR di laboratorio applica poi la condizione da verificare. I nove scenari comprendono due controlli positivi, muro, bersaglio più vicino, cambio di mira, invisibilità, portata ridotta, teletrasporto e pacchetto duplicato. Se manca il prerequisito, il banco concede fino a cinque tentativi totali. Un colpo inatteso su un controllo negativo interrompe i tentativi per quel caso.
- **Proposte ritardate** · `--hold` ritarda gli attacchi di 2–6 tick sul server. Il caso di scadenza aggiunge 9 tick. Con `--hold-echo` viene trattenuta anche la conferma associata al colpo. Le conferme ordinarie continuano a passare e possono invalidarla. Ci sono 25 verifiche e una sonda osservativa chiamata `sidePass`. L'opzione `--latency-ms` imposta solo il campo di latenza del listener vanilla. Il valore `rttMs` deriva dai ping della mod.

Consultare `summary.json` e `remote.csv`. Un codice di uscita diverso da zero richiede attenzione. In modalità live, `unwitnessed` identifica i casi in cui è mancata la correzione richiesta. Nei test ritardati, controllare `frameEligible` ed `estimated_shifts` prima di attribuire l'esito alla compensazione. Le fixture leggono anche campi interni della mod e possono richiedere aggiornamenti se questi cambiano.
