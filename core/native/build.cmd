@echo off
setlocal
if not defined VSCMD_VER (
    for /f "usebackq tokens=*" %%v in (`"%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do call "%%v\VC\Auxiliary\Build\vcvars64.bat"
)
if errorlevel 1 exit /b 1
set "PATH=%PATH%;%USERPROFILE%\.cargo\bin"
set "src=%~dp0"
cd /d "%~1" || exit /b 1
rustc -Vv || exit /b 1
set "flags=--edition=2024 --target x86_64-pc-windows-msvc -C opt-level=3 -C target-feature=+crt-static"
rustc %flags% --test "%src%geometry.rs" -o tests.exe || exit /b 1
tests.exe || exit /b 1
rustc %flags% --crate-type staticlib -C panic=abort --print native-static-libs "%src%geometry.rs" -o geometry.lib || exit /b 1
cl /nologo /O2 /MT /LD /std:c11 /I"%JAVA_HOME%\include" /I"%JAVA_HOME%\include\win32" "%src%bridge.c" geometry.lib kernel32.lib ntdll.lib userenv.lib ws2_32.lib dbghelp.lib /link /Brepro /OUT:perfecthitbox.dll || exit /b 1
dumpbin /dependents perfecthitbox.dll
