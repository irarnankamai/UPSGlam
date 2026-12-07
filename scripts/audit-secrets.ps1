param(
    [string]$Root = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = 'Stop'
Set-Location $Root

$envFiles = @(
    'backend-java/.env',
    'gpu-service/.env',
    'supabase/.env'
)

$secrets = @()

foreach ($file in $envFiles) {
    if (-not (Test-Path -LiteralPath $file)) {
        throw "Archivo requerido no encontrado: $file"
    }

    foreach ($line in Get-Content -LiteralPath $file) {
        if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
            $name = $Matches[1]
            $value = $Matches[2].Trim()

            if ($name -match '(?i)(SECRET|PASSWORD|INTERNAL_API_KEY|SERVICE_ROLE|PRIVATE_KEY|ACCESS_TOKEN)') {
                $value = $value.Trim('"').Trim("'")

                if (-not [string]::IsNullOrWhiteSpace($value)) {
                    $secrets += [PSCustomObject]@{
                        Name = $name
                        Value = $value
                    }
                }
            }
        }
    }
}

if ($secrets.Count -eq 0) {
    throw 'No se encontraron credenciales locales para comparar.'
}

$files = @(
    git ls-files --cached --others --exclude-standard |
    Sort-Object -Unique
)

if ($LASTEXITCODE -ne 0) {
    throw 'No fue posible obtener los archivos de Git.'
}

$scanned = 0
$hits = 0
$errors = 0

foreach ($file in $files) {
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) {
        continue
    }

    try {
        $bytes = [System.IO.File]::ReadAllBytes(
            (Resolve-Path -LiteralPath $file).Path
        )

        $content = [System.Text.Encoding]::UTF8.GetString($bytes)
        $scanned++

        foreach ($secret in $secrets) {
            if ($content.IndexOf(
                $secret.Value,
                [System.StringComparison]::Ordinal
            ) -ge 0) {
                Write-Host "REVISAR: $file | Variable: $($secret.Name)"
                $hits++
            }
        }
    }
    catch {
        Write-Host "ERROR DE LECTURA: $file"
        $errors++
    }
}

Write-Host ''
Write-Host '===== AUDITORIA DE CREDENCIALES ====='
Write-Host "Archivos examinados: $scanned"
Write-Host "Credenciales comparadas: $($secrets.Count)"
Write-Host "Coincidencias: $hits"
Write-Host "Errores de lectura: $errors"

if ($hits -gt 0 -or $errors -gt 0) {
    Write-Host 'RESULTADO: REQUIERE REVISION'
    exit 1
}

Write-Host 'RESULTADO: CORRECTO'
exit 0