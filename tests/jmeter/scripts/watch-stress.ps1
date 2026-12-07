
param([int]$ControlPort=4445)

$ErrorActionPreference='Stop'
$Root=(Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
Set-Location $Root

$Log=Join-Path $Root 'evidencias/rendimiento/logs/E4_STRESS_watchdog.txt'
$Jtl=Join-Path $Root 'evidencias/rendimiento/jtl/E4_STRESS.jtl'
$Summary=Join-Path $Root 'evidencias/rendimiento/metricas/E4_STRESS_summary.json'
$Gpu=Join-Path $Root 'evidencias/rendimiento/metricas/E4_STRESS_gpu.csv'

if ((Test-Path $Log) -or (Test-Path $Jtl) -or (Test-Path $Summary)) {
    throw 'Existing E4 evidence; do not overwrite'
}

function Record([string]$Message) {
    $Line=[DateTime]::UtcNow.ToString('o')+' '+$Message
    Add-Content -Path $Log -Value $Line -Encoding UTF8
    Write-Host $Line
}

function Stop-Test([string]$Reason) {
    Record "STOP_REQUESTED $Reason"

    $Client=New-Object System.Net.Sockets.UdpClient

    try {
        $Bytes=[Text.Encoding]::ASCII.GetBytes('StopTestNow')
        [void]$Client.Send(
            $Bytes,
            $Bytes.Length,
            '127.0.0.1',
            $ControlPort
        )
    }
    finally {
        $Client.Close()
    }

    Record 'StopTestNow sent; verify termination in JMeter log'
}

Record 'ARMED: waiting for E4 JTL (120 seconds maximum)'

$Wait=[Diagnostics.Stopwatch]::StartNew()

while (-not (Test-Path $Jtl)) {
    if ($Wait.Elapsed.TotalSeconds -ge 120) {
        Record 'START_TIMEOUT'
        exit 1
    }

    Start-Sleep -Milliseconds 500
}

$Clock=[Diagnostics.Stopwatch]::StartNew()

Record 'E4 JTL detected'

while ($true) {

    if (Test-Path $Summary) {
        Record 'RUNNER_SUMMARY_CREATED'
        exit 0
    }

    $Reason=$null

    if ($Clock.Elapsed.TotalSeconds -ge 180) {
        $Reason='TIME_LIMIT_180S'
    }

    try {

        if (-not $Reason) {

            if (-not (Test-Path $Gpu)) {
                $Reason='GPU_MONITOR_MISSING'
            }
            else {

                $Last=Import-Csv $Gpu | Select-Object -Last 1

                if (-not $Last) {
                    $Reason='GPU_MONITOR_EMPTY'
                }
                else {

                    $Culture=[Globalization.CultureInfo]::InvariantCulture

                    $Temp=[double]::Parse(
                        $Last.temperature_c,$Culture
                    )

                    $Used=[double]::Parse(
                        $Last.memory_used_mib,$Culture
                    )

                    $Total=[double]::Parse(
                        $Last.memory_total_mib,$Culture
                    )

                    if ($Total -le 0) {
                        throw 'Invalid GPU memory total'
                    }

                    $Age=(
                        [DateTime]::UtcNow-
                        [DateTimeOffset]::Parse(
                            $Last.timestamp_utc
                        ).UtcDateTime
                    ).TotalSeconds

                    $Vram=100*$Used/$Total

                    if ($Age -gt 15) {
                        $Reason='GPU_MONITOR_STALE'
                    }
                    elseif ($Temp -ge 85) {
                        $Reason='GPU_TEMPERATURE_LIMIT'
                    }
                    elseif ($Vram -ge 95) {
                        $Reason='GPU_VRAM_LIMIT'
                    }

                    Record (
                        'CHECK elapsed={0:F1}s temp={1:F1}C vram={2:F2}% sample_age={3:F1}s' -f
                        $Clock.Elapsed.TotalSeconds,
                        $Temp,
                        $Vram,
                        $Age
                    )
                }
            }
        }

        if (-not $Reason) {

            $Health=Invoke-RestMethod `
                'http://127.0.0.1:8080/actuator/health' `
                -TimeoutSec 3

            if ($Health.status -ne 'UP') {
                $Reason='BACKEND_NOT_UP'
            }

            $State=& docker inspect `
                --format '{{.State.Health.Status}}' `
                upsglam-compose-gpu 2>$null

            if ($LASTEXITCODE -ne 0 -or $State -ne 'healthy') {
                $Reason='GPU_NOT_HEALTHY'
            }
        }
    }
    catch {
        $Reason='SUPERVISION_CHECK_FAILED'
    }

    if ($Reason) {
        Stop-Test $Reason
        exit 2
    }

    Start-Sleep -Seconds 1
}
