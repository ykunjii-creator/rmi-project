@echo off
setlocal
set "RMI_LAUNCHER=%~f0"
powershell.exe -NoLogo -NoProfile -Command "$parts = (Get-Content -LiteralPath $env:RMI_LAUNCHER -Raw) -split '(?m)^:powershell\s*$', 2; & ([scriptblock]::Create($parts[1]))"
exit /b %errorlevel%

:powershell
$ErrorActionPreference = 'Stop'
$root = Split-Path -LiteralPath $env:RMI_LAUNCHER
Remove-Item Env:RMI_LAUNCHER, Env:RMI_DATA_KEY -ErrorAction SilentlyContinue
$jobs = @()
$logDirectory = $null

function Test-RegistryPort {
    $connection = New-Object System.Net.Sockets.TcpClient
    try {
        $connection.Connect('127.0.0.1', 1099)
        return $true
    } catch [System.Net.Sockets.SocketException] {
        return $false
    } finally {
        $connection.Dispose()
    }
}

function Start-Component($name, $executable, $arguments, $directory) {
    Write-Host "Starting $name..."
    Start-Process -FilePath $executable -ArgumentList $arguments -WorkingDirectory $directory `
        -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $logDirectory "$name.out") `
        -RedirectStandardError (Join-Path $logDirectory "$name.err")
}

function Wait-Ready($process, $name, $marker) {
    $timer = [System.Diagnostics.Stopwatch]::StartNew()
    $outputFile = Join-Path $logDirectory "$name.out"
    while ($timer.Elapsed.TotalSeconds -lt 30) {
        if ($process.HasExited) {
            throw "$name exited with code $($process.ExitCode) before it was ready."
        }
        if ($marker) {
            if (Select-String -LiteralPath $outputFile -Pattern $marker -SimpleMatch -Quiet) {
                Write-Host $marker
                return
            }
        } elseif (Test-RegistryPort) {
            Write-Host 'Registry is ready (port 1099).'
            return
        }
        Start-Sleep -Milliseconds 200
    }
    throw "$name did not become ready within 30 seconds."
}

try {
    Set-Location -LiteralPath $root
    $java = (Get-Command java.exe -ErrorAction Stop).Source
    $registry = (Get-Command rmiregistry.exe -ErrorAction Stop).Source
    foreach ($class in 'Data/bin/Data.class', 'Server/bin/Server.class', 'Client/bin/Client.class', 'Data/bin/AccountList.class') {
        if (-not (Test-Path -LiteralPath $class -PathType Leaf)) {
            throw 'Compiled classes are missing. Run compile.bat first.'
        }
    }
    if (Test-RegistryPort) {
        throw 'Port 1099 is already in use. Stop the existing Registry before running this script.'
    }

    $logDirectory = Join-Path ([IO.Path]::GetTempPath()) ('rmi-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $logDirectory | Out-Null
    $env:CLASSPATH = (Join-Path $root 'Data/bin') + ';' + (Join-Path $root 'Server/bin')
    $process = Start-Component 'Registry' $registry '1099' $root
    $jobs += $process
    Remove-Item Env:CLASSPATH
    Wait-Ready $process 'Registry'

    $key = & $java -cp 'Data/bin' AccountList key
    if ($LASTEXITCODE -ne 0 -or $key -cnotmatch '^[A-Za-z0-9+/]{43}=$') {
        throw 'Could not generate the Data key.'
    }
    $env:RMI_DATA_KEY = $key
    $process = Start-Component 'Data' $java '-Djava.rmi.server.hostname=127.0.0.1 -cp ../bin Data' (Join-Path $root 'Data/src')
    $jobs += $process
    Wait-Ready $process 'Data' 'Data is ready !!!'

    $process = Start-Component 'Server' $java '-Djava.rmi.server.hostname=127.0.0.1 -cp ../bin Server' (Join-Path $root 'Server/src')
    $jobs += $process
    Remove-Item Env:RMI_DATA_KEY
    Remove-Variable key
    Wait-Ready $process 'Server' 'Server is ready !!!'

    Write-Host 'Starting Client...'
    Push-Location -LiteralPath (Join-Path $root 'Client/src')
    try {
        & $java -cp '../bin' Client
        if ($LASTEXITCODE -ne 0) { throw "Client exited with code $LASTEXITCODE." }
    } finally {
        Pop-Location
    }
    exit 0
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    if ($logDirectory) {
        foreach ($name in 'Registry', 'Data', 'Server') {
            foreach ($extension in 'out', 'err') {
                $log = Join-Path $logDirectory "$name.$extension"
                if (Test-Path -LiteralPath $log) {
                    Get-Content -LiteralPath $log -Tail 12 | ForEach-Object {
                        [Console]::Error.WriteLine("[$name] $_")
                    }
                }
            }
        }
    }
    exit 1
} finally {
    for ($index = $jobs.Count - 1; $index -ge 0; $index--) {
        $process = $jobs[$index]
        try {
            if (-not $process.HasExited) {
                $process.Kill()
                [void]$process.WaitForExit(3000)
            }
        } catch {
            [Console]::Error.WriteLine("Could not stop a launcher process: $($_.Exception.Message)")
        } finally {
            $process.Dispose()
        }
    }
    if ($logDirectory) {
        Remove-Item -LiteralPath $logDirectory -Recurse -Force -ErrorAction SilentlyContinue
    }
}
