# Run after gradlew -PwithRust build, on a Windows x64 AVX2 host.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root = Resolve-Path "$PSScriptRoot/../.."
$jar = "$root/mod/build/libs/perfecthitbox-0.3.3.jar"
$checks = "$root/core/build/native-check"
New-Item -ItemType Directory -Force -Path $checks | Out-Null
Get-FileHash $jar | Format-List

function Test-GeometryBackend([string]$Path, [string]$Expected, [string[]]$Options = @()) {
    & "$env:JAVA_HOME/bin/java.exe" -Xcheck:jni @Options -cp $Path "$PSScriptRoot/GeometryCheck.java" $Expected
    if ($LASTEXITCODE -ne 0) { throw "Geometry check failed for $Expected" }
}
Test-GeometryBackend "$root/core/build/libs/core.jar" 'java-only'
Test-GeometryBackend $jar 'rust-avx2'
Test-GeometryBackend $jar 'disabled' @('-Dperfecthitbox.rust=false')
Test-GeometryBackend $jar 'unsupported-platform' @('-Dos.arch=aarch64')

foreach ($state in 'missing-library','integrity-failure') {
    $copy = "$checks/$state.jar"
    Copy-Item -LiteralPath $jar -Destination $copy -Force
    $archive = [System.IO.Compression.ZipFile]::Open($copy, 'Update')
    try {
        $path = 'perfecthitbox/perfecthitbox.dll'
        $entry = $archive.GetEntry($path)
        if ($state -eq 'missing-library') {
            $entry.Delete()
        } else {
            $stream = $entry.Open()
            try { $stream.WriteByte(0) } finally { $stream.Dispose() }
        }
    } finally { $archive.Dispose() }
    Test-GeometryBackend $copy $state
}
