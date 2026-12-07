
param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[A-Za-z0-9_-]+$')]
    [string]$Scenario,

    [ValidateRange(1, 60)]
    [int]$IntervalSeconds = 1,

    [ValidateRange(10, 3600)]
    [int]$MaxDurationSeconds = 600
)

$ErrorActionPreference = "Stop"

$Root = (Resolve-Path (
    Join-Path $PSScriptRoot "../../.."
)).Path

Set-Location $Root

$MetricsDir = Join-Path $Root `
    "evidencias/rendimiento/metricas"

$RuntimeDir = Join-Path $Root `
    "tests/jmeter/data/runtime"

New-Item -ItemType Directory `
    -Path $MetricsDir -Force | Out-Null

New-Item -ItemType Directory `
    -Path $RuntimeDir -Force | Out-Null

$DockerFile = Join-Path $MetricsDir `
    "${Scenario}_docker.csv"

$GpuFile = Join-Path $MetricsDir `
    "${Scenario}_gpu.csv"

$StopFile = Join-Path $RuntimeDir `
    "${Scenario}.stop"

if (
    (Test-Path $DockerFile) -or
    (Test-Path $GpuFile)
) {
    throw "Ya existen metricas para este escenario."
}

if (Test-Path $StopFile) {
    Remove-Item $StopFile -Force
}

$DockerHeader = "timestamp_utc,scenario,container," +
    "cpu_percent,memory_usage,memory_percent," +
    "network_io,block_io,pids"

$GpuHeader = "timestamp_utc,scenario,gpu_index," +
    "gpu_name,gpu_util_percent,memory_util_percent," +
    "memory_used_mib,memory_total_mib," +
    "temperature_c,power_w"

Set-Content -Path $DockerFile `
    -Value $DockerHeader -Encoding ASCII

Set-Content -Path $GpuFile `
    -Value $GpuHeader -Encoding ASCII

$GpuQuery = "index,name,utilization.gpu," +
    "utilization.memory,memory.used,memory.total," +
    "temperature.gpu,power.draw"

$Format = '{{.Name}}|{{.CPUPerc}}|' +
    '{{.MemUsage}}|{{.MemPerc}}|' +
    '{{.NetIO}}|{{.BlockIO}}|{{.PIDs}}'

$Clock = [System.Diagnostics.Stopwatch]::StartNew()

$DockerSamples = 0
$GpuSamples = 0
$Errors = 0

Write-Host "=========================================="
Write-Host "UPSGlam - Monitoreo de recursos"
Write-Host "Escenario: $Scenario"
Write-Host "Intervalo objetivo: $IntervalSeconds s"
Write-Host "Duracion maxima: $MaxDurationSeconds s"
Write-Host "=========================================="

try {

    while (
        -not (Test-Path $StopFile) -and
        $Clock.Elapsed.TotalSeconds -lt $MaxDurationSeconds
    ) {

        $Cycle = [System.Diagnostics.Stopwatch]::StartNew()

        # Metricas de GPU
        $GpuTimestamp = [DateTime]::UtcNow.ToString("o")

        $GpuRows = @(
            & docker compose exec -T gpu-service `
                nvidia-smi `
                "--query-gpu=$GpuQuery" `
                "--format=csv,noheader,nounits" 2>$null
        )

        $GpuExit = $LASTEXITCODE

        if ($GpuExit -eq 0) {

            foreach ($Line in $GpuRows) {

                $Fields = @(
                    $Line -split ',' |
                    ForEach-Object { $_.Trim() }
                )

                if ($Fields.Count -eq 8) {

                    $Row = "$GpuTimestamp,$Scenario," +
                        ($Fields -join ',')

                    Add-Content -Path $GpuFile `
                        -Value $Row -Encoding ASCII

                    $GpuSamples++
                }
                else {
                    $Errors++
                }
            }
        }
        else {
            $Errors++
            Write-Warning "No se pudo consultar la GPU."
        }

        # Metricas de contenedores
        $DockerTimestamp = [DateTime]::UtcNow.ToString("o")

        $DockerRows = @(
            & docker stats --no-stream `
                --format $Format `
                upsglam-compose-backend `
                upsglam-compose-gpu 2>$null
        )

        $DockerExit = $LASTEXITCODE

        if ($DockerExit -eq 0) {

            foreach ($Line in $DockerRows) {

                $Fields = @($Line -split '\|')

                if ($Fields.Count -eq 7) {

                    $Fields[1] = $Fields[1].Replace('%', '')
                    $Fields[3] = $Fields[3].Replace('%', '')

                    $Row = "$DockerTimestamp,$Scenario," +
                        ($Fields -join ',')

                    Add-Content -Path $DockerFile `
                        -Value $Row -Encoding ASCII

                    $DockerSamples++
                }
                else {
                    $Errors++
                }
            }
        }
        else {
            $Errors++
            Write-Warning "No se pudo consultar Docker."
        }

        Write-Host (
            "GPU=$GpuSamples Docker=$DockerSamples " +
            "Errores=$Errors"
        )

        $Remaining = (
            $IntervalSeconds * 1000
        ) - $Cycle.ElapsedMilliseconds

        if ($Remaining -gt 0) {
            Start-Sleep -Milliseconds $Remaining
        }
    }
}
finally {

    $Clock.Stop()

    Write-Host "=========================================="
    Write-Host "MONITOREO FINALIZADO"
    Write-Host "Muestras GPU: $GpuSamples"
    Write-Host "Muestras Docker: $DockerSamples"
    Write-Host "Errores: $Errors"
    Write-Host "Archivo GPU: $GpuFile"
    Write-Host "Archivo Docker: $DockerFile"
    Write-Host "=========================================="
}

if (
    $GpuSamples -eq 0 -or
    $DockerSamples -eq 0 -or
    $Errors -gt 0
) {
    exit 1
}

exit 0
