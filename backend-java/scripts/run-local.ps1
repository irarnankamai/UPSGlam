
# =========================================================
# UPSGlam - Ejecucion local del backend Java
# =========================================================

param(
    [ValidateSet("run", "test", "compile", "package")]
    [string]$Action = "run"
)

$ErrorActionPreference = "Stop"

$ProjectRoot = Split-Path -Parent $PSScriptRoot
$EnvFile = Join-Path $ProjectRoot ".env"

if (-not (Test-Path -LiteralPath $EnvFile)) {
    throw "No se encontro el archivo .env"
}

$AllowedVariables = @(
    "SERVER_PORT",
    "SUPABASE_URL",
    "SUPABASE_PUBLISHABLE_KEY",
    "SUPABASE_SECRET_KEY",
    "GPU_SERVICE_URL",
    "GPU_INTERNAL_API_KEY",
    "MAX_CONCURRENT_REQUESTS"
)

$RequiredVariables = @(
    "SUPABASE_URL",
    "SUPABASE_PUBLISHABLE_KEY",
    "SUPABASE_SECRET_KEY",
    "GPU_SERVICE_URL",
    "GPU_INTERNAL_API_KEY"
)

$PreviousValues = @{}
$LoadedVariables = @{}
$ExitCode = 1

try {

    foreach ($Line in Get-Content -LiteralPath $EnvFile) {

        $Line = $Line.Trim()

        if (
            [string]::IsNullOrWhiteSpace($Line) -or
            $Line.StartsWith("#")
        ) {
            continue
        }

        if ($Line -notmatch '^([A-Z_][A-Z0-9_]*)=(.*)$') {
            throw "Formato de variable no valido en .env"
        }

        $Name = $Matches[1]
        $Value = $Matches[2].Trim()

        if ($Name -notin $AllowedVariables) {
            continue
        }

        if ($LoadedVariables.ContainsKey($Name)) {
            throw "Variable duplicada: $Name"
        }

        $PreviousValues[$Name] = `
            [Environment]::GetEnvironmentVariable(
                $Name,
                "Process"
            )

        [Environment]::SetEnvironmentVariable(
            $Name,
            $Value,
            "Process"
        )

        $LoadedVariables[$Name] = $true
    }

    foreach ($Name in $RequiredVariables) {

        if (
            -not $LoadedVariables.ContainsKey($Name) -or
            [string]::IsNullOrWhiteSpace(
                [Environment]::GetEnvironmentVariable(
                    $Name,
                    "Process"
                )
            )
        ) {
            throw "Variable obligatoria no configurada: $Name"
        }
    }

    Write-Host "============================================="
    Write-Host "UPSGlam - Backend Java"
    Write-Host "Variables de entorno cargadas correctamente"
    Write-Host "Credenciales protegidas"
    Write-Host "Accion: $Action"
    Write-Host "============================================="

    Push-Location $ProjectRoot

    try {

        switch ($Action) {

            "run" {
                & mvn spring-boot:run
            }

            "test" {
                & mvn clean test
            }

            "compile" {
                & mvn clean compile
            }

            "package" {
                & mvn clean package
            }
        }

        $ExitCode = $LASTEXITCODE

    } finally {

        Pop-Location
    }

} finally {

    foreach ($Name in $PreviousValues.Keys) {

        [Environment]::SetEnvironmentVariable(
            $Name,
            $PreviousValues[$Name],
            "Process"
        )
    }
}

exit $ExitCode
