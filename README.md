# Perfect Hitbox

Hitbox per gli attacchi corpo a corpo che seguono la forma dei mob vanilla e moddati. Il server verifica ogni colpo. Premi **F3+B** per visualizzare le superfici usate per la mira.

**Minecraft Java 1.21.1 · NeoForge 21.1.268 · Java 21**

[Scarica Perfect Hitbox 1.0.1](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/download/v1.0.1/perfecthitbox-1.0.1.jar) · [SHA-256](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/download/v1.0.1/SHA256.txt) · [Note di rilascio](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/tag/v1.0.1)

La versione 1.0.1 esclude le aree trasparenti delle texture PNG supportate dalla mira e dalla visualizzazione F3+B. Sul server integrato usa la posa recente del bersaglio per verificare il colpo del proprietario del mondo.

## Installazione

1. Metti il JAR nella cartella `mods` e rimuovi eventuali versioni precedenti di Perfect Hitbox e l’eventuale vecchio adattatore Midnight di Perfect Hitbox. L’addon `midnight-charybdis-1.0.0.jar` aggiunge il boss e può restare installato.
2. In singleplayer entra nel mondo. I profili vengono generati automaticamente.
3. In multiplayer installa la stessa versione su client e server per compensare il movimento. Un amministratore di livello 4 con la mod può fornire al server i profili mancanti al primo accesso.

La sincronizzazione visiva delle parti animate è facoltativa. Per abilitarla aggiungi `-Dperfecthitbox.visualSync=true` agli argomenti JVM di entrambi i lati.

## Compatibilità

La mod riguarda gli attacchi corpo a corpo dei giocatori contro i mob. PvP, proiettili e collisioni di movimento restano invariati. Alcune animazioni possono differire tra client e server. A latenza elevata possono verificarsi colpi mancati o accettati nel vuoto.

[Tutte le release](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases)

## Licenza

[All Rights Reserved (ARR)](LICENSE) · © 2026 blockaggio. I componenti di terzi mantengono le rispettive licenze.
