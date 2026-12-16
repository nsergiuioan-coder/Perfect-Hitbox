$ErrorActionPreference = 'Stop'
Push-Location (Resolve-Path "$PSScriptRoot/..")
try {
    $cp = (Get-Content ../../work/neo/launch.json -Raw | ConvertFrom-Json).compile
    $dir = 'build/preload-smoke'
    New-Item -ItemType Directory -Force $dir | Out-Null
    $argsPath = "$dir/classpath.args"
    $jar = 'mod/build/libs/perfecthitbox-0.3.4.jar'
    $line = '-cp "' + $jar + ';' + $dir + ';' + $cp.Replace('\','/') + '"'
    [IO.File]::WriteAllText((Join-Path (Get-Location) $argsPath), $line)
    javac -proc:none "@$argsPath" -d $dir lab/fixture/PreloadSmoke.java lab/fixture/ReuseSmoke.java lab/fixture/FilterSmoke.java lab/fixture/AttackSmoke.java
    if ($LASTEXITCODE) { throw 'Fixture compile failed' }
    java "@$argsPath" perfecthitbox.client.AttackSmoke
    if ($LASTEXITCODE) { throw "Attack smoke failed" }
    java "@$argsPath" perfecthitbox.client.FilterSmoke
    if ($LASTEXITCODE) { throw "Filter smoke failed" }
    foreach ($case in 'repeat','allocate') {
        java "@$argsPath" perfecthitbox.client.ReuseSmoke $case
        if ($LASTEXITCODE) { throw "Reuse smoke failed for $case" }
    }
    foreach ($value in 'true','false') {
        java "-Dperfecthitbox.preload=$value" "@$argsPath" perfecthitbox.client.PreloadSmoke $value
        if ($LASTEXITCODE) { throw "Preload smoke failed for $value" }
    }
} finally { Pop-Location }
