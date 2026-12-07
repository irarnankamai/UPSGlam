
param()

$ErrorActionPreference = "Stop"

$Root = (Resolve-Path (Join-Path $PSScriptRoot "../../..")).Path

$EnvFile = Join-Path $Root "supabase/.env"

$TemplateFile = Join-Path $Root `
    "tests/jmeter/data/performance.example.properties"

$OutputFile = Join-Path $Root `
    "tests/jmeter/data/performance.local.properties"

$ImageFile = Join-Path $Root `
    "gpu-service/assets/input/original.jpg"

$ReferenceFile = Join-Path $Root `
    "gpu-service/assets/output/04_gaussian.png"

Write-Host "================================================"
Write-Host "UPSGlam - Preparacion de Apache JMeter"
Write-Host "================================================"

foreach ($File in @(
    $EnvFile,
    $TemplateFile,
    $ImageFile,
    $ReferenceFile
)) {
    if (-not (Test-Path -LiteralPath $File -PathType Leaf)) {
        throw "Archivo requerido no encontrado: $File"
    }
}

# Leer variables sin imprimir sus valores
$EnvValues = @{}

foreach ($Line in Get-Content -LiteralPath $EnvFile) {

    $Line = $Line.Trim()

    if (
        [string]::IsNullOrWhiteSpace($Line) -or
        $Line.StartsWith("#")
    ) {
        continue
    }

    if ($Line -match '^([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {

        $Name = $Matches[1]
        $Value = $Matches[2].Trim()

        if (
            $Value.Length -ge 2 -and
            (
                ($Value.StartsWith('"') -and
                 $Value.EndsWith('"')) -or
                ($Value.StartsWith("'") -and
                 $Value.EndsWith("'"))
            )
        ) {
            $Value = $Value.Substring(
                1,
                $Value.Length - 2
            )
        }

        $EnvValues[$Name] = $Value
    }
}

$Required = @(
    "SUPABASE_URL",
    "SUPABASE_PUBLISHABLE_KEY",
    "TEST_USER_A_EMAIL",
    "TEST_USER_A_PASSWORD",
    "TEST_USER_B_EMAIL",
    "TEST_USER_B_PASSWORD"
)

foreach ($Name in $Required) {

    if (
        -not $EnvValues.ContainsKey($Name) -or
        [string]::IsNullOrWhiteSpace($EnvValues[$Name])
    ) {
        throw "Variable requerida ausente: $Name"
    }

    Write-Host "[OK] Variable disponible: $Name"
}

if (
    $EnvValues["TEST_USER_A_EMAIL"] -eq
    $EnvValues["TEST_USER_B_EMAIL"]
) {
    throw "Los usuarios de prueba deben ser diferentes."
}

$SupabaseUri = [Uri]$EnvValues["SUPABASE_URL"]

if (
    -not $SupabaseUri.IsAbsoluteUri -or
    $SupabaseUri.Scheme -ne "https"
) {
    throw "SUPABASE_URL debe utilizar HTTPS."
}

# Validar imagen original
$InputHash = (
    Get-FileHash -LiteralPath $ImageFile -Algorithm SHA256
).Hash.ToLowerInvariant()

$ExpectedInputHash = `
    "b2954cd7209c7a43ebf7197ad7badcece64d5711b45fcc3072c4236af843ff5c"

if ($InputHash -ne $ExpectedInputHash) {
    throw "SHA256 de la imagen original incorrecto."
}

if ((Get-Item -LiteralPath $ImageFile).Length -ne 47481) {
    throw "Tamano de la imagen original incorrecto."
}

Write-Host "[OK] Imagen original verificada"

# Validar imagen de referencia
$OutputHash = (
    Get-FileHash -LiteralPath $ReferenceFile -Algorithm SHA256
).Hash.ToLowerInvariant()

$ExpectedOutputHash = `
    "80ff02d6f2d3d09d5cda7ba82d081b53d3b5a62abe6d90b027935a81e24ee296"

if ($OutputHash -ne $ExpectedOutputHash) {
    throw "SHA256 del resultado de referencia incorrecto."
}

if ((Get-Item -LiteralPath $ReferenceFile).Length -ne 416007) {
    throw "Tamano del resultado de referencia incorrecto."
}

Write-Host "[OK] Resultado gaussiano verificado"

# Comprobar que el archivo privado esta protegido por Git
Push-Location $Root

try {
    & git check-ignore -q -- `
        "tests/jmeter/data/performance.local.properties"

    if ($LASTEXITCODE -ne 0) {
        throw "El archivo privado no esta protegido por .gitignore."
    }
}
finally {
    Pop-Location
}

Write-Host "[OK] Configuracion privada excluida de Git"

# Escapar valores para Java Properties
function ConvertTo-PropertyValue {
    param([string]$Value)

    $Builder = New-Object System.Text.StringBuilder

    foreach ($Character in $Value.ToCharArray()) {

        $Number = [int]$Character

        if ($Number -eq 92) {
            [void]$Builder.Append('\\')
        }
        elseif ($Number -eq 9) {
            [void]$Builder.Append('\t')
        }
        elseif ($Number -eq 10) {
            [void]$Builder.Append('\n')
        }
        elseif ($Number -eq 13) {
            [void]$Builder.Append('\r')
        }
        elseif ($Number -eq 32) {
            [void]$Builder.Append('\ ')
        }
        elseif ($Number -lt 32 -or $Number -gt 126) {
            [void]$Builder.Append(
                ('\u{0:X4}' -f $Number)
            )
        }
        else {
            [void]$Builder.Append($Character)
        }
    }

    return $Builder.ToString()
}

# No se utiliza SUPABASE_SECRET_KEY
$Values = @{
    "supabase.url" = $EnvValues["SUPABASE_URL"].TrimEnd("/")
    "supabase.publishable.key" = $EnvValues["SUPABASE_PUBLISHABLE_KEY"]
    "user.a.email" = $EnvValues["TEST_USER_A_EMAIL"]
    "user.a.password" = $EnvValues["TEST_USER_A_PASSWORD"]
    "user.b.email" = $EnvValues["TEST_USER_B_EMAIL"]
    "user.b.password" = $EnvValues["TEST_USER_B_PASSWORD"]
    "image.path" = $ImageFile.Replace('\', '/')
}

$Result = foreach ($Line in Get-Content -LiteralPath $TemplateFile) {

    if ($Line -match '^([^#=]+)=(.*)$') {

        $PropertyName = $Matches[1].Trim()

        if ($Values.ContainsKey($PropertyName)) {

            $SafeValue = ConvertTo-PropertyValue `
                -Value $Values[$PropertyName]

            "$PropertyName=$SafeValue"
            continue
        }
    }

    $Line
}

[System.IO.File]::WriteAllLines(
    $OutputFile,
    [string[]]$Result,
    [System.Text.Encoding]::ASCII
)

Write-Host "[OK] Configuracion privada generada"
Write-Host "[OK] Clave administrativa no incluida"
Write-Host "[OK] Credenciales no mostradas"
Write-Host "================================================"
Write-Host "PREPARACION COMPLETADA"
Write-Host "================================================"
