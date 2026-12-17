# Verifica in singleplayer

Il client genera un mondo piatto temporaneo con seed 424242 e attacca i mob tramite il server integrato. Ogni modalità usa un mondo separato su un desktop Windows privato. Se il desktop non è disponibile il test si ferma.

## Preparazione

Seguire le [istruzioni del laboratorio](README.md) per preparare Windows, Python 3.11 o successivo, JDK 21, NeoForge 21.1.268 e il file locale `launch.json`. Serve il JAR di Perfect Hitbox per Minecraft 1.21.1 con la cache completa `poses-v14` di 320 file `.ph`. Per `pack` e `probes`, mettere in una cartella separata i 29 JAR elencati con i relativi SHA-256 in [mods.json](integrated/mods.json). Il runner verifica nomi e hash prima di avviare il gioco.

Da questa directory in PowerShell si può provare prima la compilazione e poi avviare le tre serie. Scegliere una cartella di output nuova per ogni esecuzione.

```powershell
$common = @('--hidden', '--jar', '../inputs/perfecthitbox.jar', '--launch', '../inputs/runtime/launch.json', '--cache', '../inputs/poses-v14', '--mods', '../inputs/mods')
python -B integrated.py probes vanilla pack @common --check
python -B integrated.py probes vanilla pack @common --out ../results/integrated
```

Con `--check` il runner prepara le cartelle temporanee e compila la fixture senza avviare Minecraft. Se necessario, aggiungere `--runtime-log ../inputs/runtime/ninfo.log` per ricostruire il classpath. Si può scegliere una sola modalità. Per `vanilla` i JAR aggiuntivi sono facoltativi e vengono esclusi dalla partita.

## Cosa misurano le tre serie

- **vanilla** prova dieci tipi di mob a portata 3, con 100 tentativi da fermi e 100 in movimento.
- **pack** prova una volta ciascuno dei [232 mob moddati](integrated/pack.txt) da fermo a portata 12.
- **probes** prova quattro mob vanilla e quattro moddati a portata 12. Per ciascuno mira al corpo e a uno spazio vuoto interno alla scatola di selezione vanilla. Le [coordinate fisse](integrated/probes.json) riprendono la prima posa della griglia client 11 × 11. Per il vuoto la fixture invia comunque la proposta di attacco al server, anche se il client ha mancato il bersaglio. Il controllo richiede una misura client valida, la selezione vanilla e un veto del server senza danni. Per il corpo richiede selezione, attacco accettato e danni positivi.

Ogni sottocartella contiene `link.csv`, `summary.json`, `client.log` e gli hash dei JAR. In `summary.json`, `total` conta i tentativi, `sent` le proposte inviate, `allowed` gli eventi di attacco ricevuti senza cancellazione e `damage` i bersagli che hanno perso salute. Solo `probes` ha un esito atteso per ogni raggio e riporta gli errori in `failures`. Nelle altre serie un tentativo può terminare senza selezione. Un mob può anche ricevere un attacco e non perdere salute. Il conteggio dei danni da solo non misura la precisione della geometria.
