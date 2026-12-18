# Perfect Hitbox

Hitbox per gli attacchi corpo a corpo che seguono la forma dei mob vanilla e moddati. Il server verifica ogni colpo. Premi **F3+B** per visualizzare le superfici usate per la mira.

**Minecraft Java 1.21.1 · NeoForge 21.1.268 · Java 21**

[Scarica Perfect Hitbox 1.0.0](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/download/v1.0.0/perfecthitbox-1.0.0.jar) · [SHA-256](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/download/v1.0.0/SHA256.txt) · [Note di rilascio](https://github.com/nsergiuioan-coder/Perfect-Hitbox/releases/tag/v1.0.0)

## Installazione

1. Metti il JAR nella cartella `mods` e rimuovi eventuali versioni precedenti di Perfect Hitbox e l’eventuale vecchio adattatore Midnight di Perfect Hitbox. L’addon `midnight-charybdis-1.0.0.jar` aggiunge il boss e può restare installato.
2. In singleplayer entra nel mondo. I profili vengono generati automaticamente.
3. In multiplayer installa la stessa versione su client e server per compensare il movimento. Un amministratore di livello 4 con la mod può fornire al server i profili mancanti al primo accesso.

La sincronizzazione visiva delle parti animate è facoltativa. Per abilitarla aggiungi `-Dperfecthitbox.visualSync=true` agli argomenti JVM di entrambi i lati.

## Compatibilità

La mod riguarda gli attacchi corpo a corpo dei giocatori contro i mob. PvP, proiettili e collisioni di movimento restano invariati. Alcune animazioni possono differire tra client e server. A latenza elevata possono verificarsi colpi mancati o accettati nel vuoto.

[Configurazione e limiti](docs/guida.md) · [Risultati dei test](docs/guida.md#risultati-e-limiti)

## Compilazione

Con JDK 21, esegui `./gradlew :core:test :mod:jar` dalla radice del progetto. Su Windows usa `.\gradlew.bat :core:test :mod:jar`. Trovi il JAR in `mod/build/libs/`.

[Strumenti di test](lab/README.md) · [Archivio delle prove della 1.0.0](https://github.com/nsergiuioan-coder/Perfect-Hitbox/tree/v1.0.0/lab)

## Licenza

[All Rights Reserved (ARR)](LICENSE) · © 2026 blockaggio. I componenti di terzi mantengono le rispettive licenze.
