# Perfect Hitbox 0.2.0 · Compilazione sperimentale

Il JAR è diagnostico e usa lo stesso identificativo della versione 0.1.0. Installare una sola versione per profilo. La selezione, i pacchetti, il danno e le collisioni rimangono invariati. Il calcolo nativo usa la superficie già acquisita e non anticipa la disponibilità della posa.

## Compilazione e prova

Per ricreare il JAR con la DLL servono Windows x64, JDK 21 con `JAVA_HOME` impostato, rustc stabile per `x86_64-pc-windows-msvc` e Visual Studio Build Tools con C++ x64 e Windows SDK. Sul banco sono stati usati rustc 1.99.1 e MSVC 14.44.35207. I comandi partono dalla radice del progetto in PowerShell. Aggiungere `--offline` a Gradle se tutte le dipendenze sono già nella cache.

```powershell
.\gradlew.bat -PwithRust build
.\core\native\verify.ps1
Get-FileHash mod/build/libs/perfecthitbox-0.2.0.jar
```

La compilazione esegue anche i test Rust. La verifica separata richiede AVX2 e avvia sei JVM con `-Xcheck:jni`. Confronta faccia e distanza con `Direct.first` su 5.000 raggi casuali riproducibili, inclusi casi con vertici residui dopo la riduzione vettoriale. Controlla inoltre parità di faccia, estremi di portata, parete e soglie dimensionali. Prova il nucleo Java isolato, il prodotto, la disattivazione esplicita, un’architettura simulata e due copie del prodotto con DLL assente o alterata.

Senza `-PwithRust`, Gradle produce un JAR solo Java con lo stesso nome. `core/build/libs/core.jar` resta sempre solo Java.

## Impronte dei JAR con DLL

Il JAR corretto dopo la revisione (`b5b656d`) ha SHA-256 `84194405acd2ef4d864750c1375e4c4a34173997d79245e65704da5f7176eeb0`. Il ponte JNI ora inizializza a zero i sei valori di uscita prima di passare il buffer a Rust.

Le prove FPS indipendenti con portate di 5, 12, 16 e 20 blocchi hanno usato il JAR precedente (`d18ae40`), con SHA-256 `43d9f6e5d6d4599044e0874998dd85b8b086e29e612b27fff7ce47dd4925adb8`. Solo per questo JAR è stata verificata la riproducibilità mediante due compilazioni da directory diverse sulla stessa macchina.

## Esecuzione

Il JAR contiene una DLL collegata staticamente a Rust e al runtime C. In fase di gioco non scarica codice. Verifica l’impronta SHA-256 inclusa nel JAR prima e dopo l’estrazione in una directory temporanea univoca. L’impronta presuppone che il JAR sia affidabile. Windows può trattenere la copia temporanea di 106 KiB in `%TEMP%\perfecthitbox-*` anche dopo la chiusura del processo.

Su Windows x64 con AVX2, `SurfaceIndex.Target` usa Rust per costruire i limiti e trovare il triangolo più vicino dopo il controllo dei limiti in Java. Il percorso nativo riguarda da 512 a 16.384 triangoli e fino a 65.536 vertici. Questi massimi limitano il lavoro mentre JNI mantiene fermi i buffer. I punti e gli indici di `Surface` devono restare immutabili. La DLL verifica il supporto AVX2 prima di usare istruzioni vettoriali. Altre piattaforme, CPU senza AVX2, errori di caricamento e superfici fuori intervallo usano Java.

Per disattivare Rust all’avvio aggiungere `-Dperfecthitbox.rust=false` agli argomenti della JVM. `perfecthitbox.NativeGeometry.status()` restituisce `rust-avx2` quando la DLL è attiva. `available()`, `boundsCalls()` e `nearestCalls()` indicano la disponibilità e le chiamate native completate, incluse le ricerche senza intersezioni. Le letture dei contatori appartengono alla singola istanza della classe caricata nella JVM.
