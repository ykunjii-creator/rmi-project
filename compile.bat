@echo off
setlocal
pushd "%~dp0" || exit /b 1

where javac.exe >nul 2>&1
if errorlevel 1 (
    echo JDK required. Add the JDK bin directory to PATH. 1>&2
    popd
    exit /b 1
)

for %%C in (Data Server Client) do (
    echo Compiling %%C...
    if not exist "%%C\bin" mkdir "%%C\bin"
    javac -encoding UTF-8 -d "%%C\bin" %%C\src\*.java
    if errorlevel 1 (
        popd
        exit /b 1
    )
)

echo Compilation completed.
popd
exit /b 0
