param(
    [Parameter(Mandatory=$true)]
    [ValidateSet('E1','E2','E3','E4','E5','E6')]
    [string]$Scenario
)
$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
Set-Location $Root
$Configs = @{
 E1=@('E1_LOW',1,10); E2=@('E2_MODERATE',2,10)
 E3=@('E3_HIGH',4,10); E4=@('E4_STRESS',8,10)
 E5=@('E5_RECOVERY',1,5); E6=@('E6_REPEAT',2,10)
}
$Name,$Threads,$Loops = $Configs[$Scenario]
$Expected = $Threads * $Loops
$Evidence = Join-Path $Root 'evidencias/rendimiento'
$Runtime = Join-Path $Root 'tests/jmeter/data/runtime'
New-Item -ItemType Directory -Path $Runtime -Force | Out-Null
$Jtl = Join-Path $Evidence "jtl/$Name.jtl"
$Log = Join-Path $Evidence "logs/$Name.log"
$Execution = Join-Path $Evidence "logs/${Name}_execution.txt"
$MonitorLog = Join-Path $Evidence "logs/${Name}_monitor.txt"
$Summary = Join-Path $Evidence "metricas/${Name}_summary.json"
$StopFile = Join-Path $Runtime "$Name.stop"
$GpuMetrics = Join-Path $Evidence "metricas/${Name}_gpu.csv"
$DockerMetrics = Join-Path $Evidence "metricas/${Name}_docker.csv"
foreach ($File in @($Jtl,$Log,$Execution,$MonitorLog,$Summary,$GpuMetrics,$DockerMetrics)) {
 if (Test-Path $File) { throw "Ya existe evidencia: $File" }
}
if (Test-Path $StopFile) { Remove-Item $StopFile -Force }
$Health = Invoke-RestMethod -Uri 'http://127.0.0.1:8080/actuator/health' -TimeoutSec 10
if ($Health.status -ne 'UP') { throw 'Backend no disponible' }
$GpuHealth = & docker compose exec -T backend-java curl --fail --silent http://gpu-service:8000/health
if ($LASTEXITCODE -ne 0) { throw 'GPU no disponible' }
$GpuStatus = $GpuHealth | ConvertFrom-Json
if ($GpuStatus.status -ne 'UP' -or -not $GpuStatus.gpu_ready) { throw 'GPU no preparada' }
Write-Host "Escenario: $Name | Usuarios: $Threads | Intentos: $Expected"
$StartedUtc = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH:mm:ss.fffZ')
$MonitorScript = Join-Path $PSScriptRoot 'monitor-resources.ps1'
$Monitor = Start-Job -ScriptBlock {
 param($Script,$Name,$Output)
 & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $Script -Scenario $Name -IntervalSeconds 1 -MaxDurationSeconds 600 *> $Output
 $LASTEXITCODE
} -ArgumentList $MonitorScript,$Name,$MonitorLog
$JMeterExit = -1
$MonitorExit = -1
$MonitorState = ''
try {
 $Deadline = (Get-Date).AddSeconds(30)
 while (-not ((Test-Path $GpuMetrics) -and (Test-Path $DockerMetrics))) {
  if ((Get-Date) -gt $Deadline -or $Monitor.State -ne 'Running') { throw 'No se pudo iniciar el monitoreo' }
  Start-Sleep -Milliseconds 500
 }
 Start-Sleep -Seconds 2
 $Runner = Join-Path $PSScriptRoot 'jmeter-java17.cmd'
 # CMD handles native stderr without PowerShell treating Java warnings as errors.
 $Command = '""{0}" -n -t tests/jmeter/plans/upsglam-performance.jmx -q tests/jmeter/data/performance.local.properties -Jtest.scenario={1} -Jtest.threads={2} -Jtest.loops={3} -Jtest.rampup=1 -Jjmeterengine.nongui.port=4445 -Jjmeterengine.nongui.maxport=4445 -l "{4}" -j "{5}" > "{6}" 2>&1"' -f $Runner,$Name,$Threads,$Loops,$Jtl,$Log,$Execution
 & cmd.exe /d /s /c $Command
 $JMeterExit = $LASTEXITCODE
} finally {
 New-Item -ItemType File -Path $StopFile -Force | Out-Null
 Wait-Job $Monitor -Timeout 30 | Out-Null
 $MonitorState = $Monitor.State.ToString()
 if ($Monitor.State -eq 'Running') { Stop-Job $Monitor }
 if ($Monitor.State -eq 'Completed') { $MonitorExit = Receive-Job $Monitor }
 Remove-Job $Monitor -Force
 Remove-Item $StopFile -Force -ErrorAction SilentlyContinue
 & docker compose logs --no-color --timestamps --since $StartedUtc backend-java *> (Join-Path $Evidence "logs/${Name}_backend.txt")
 & docker compose logs --no-color --timestamps --since $StartedUtc gpu-service *> (Join-Path $Evidence "logs/${Name}_gpu.txt")
}
if (-not (Test-Path $Jtl)) { throw 'JMeter no genero JTL' }
$Rows = @(Import-Csv $Jtl)
$Auth = @($Rows | Where-Object {$_.label -eq 'AUTH_LOGIN'})
$AuthOk = @($Auth | Where-Object {$_.success -eq 'true' -and $_.outcome -eq 'AUTH_SUCCESS'})
$Flows = @($Rows | Where-Object {$_.label -eq 'PROCESS_AND_DOWNLOAD'})
$Success = @($Flows | Where-Object {$_.success -eq 'true' -and $_.outcome -eq 'SUCCESS' -and $_.integrity_ok -eq 'true' -and $_.process_status -eq '200' -and $_.download_status -eq '200' -and $_.job_id -match '^[0-9a-fA-F-]{36}$'})
$Rejected = @($Flows | Where-Object {$_.outcome -eq 'CONTROLLED_REJECTION' -and $_.responseCode -eq '429' -and $_.error_code -in @('SERVICE_BUSY','GPU_BUSY')})
$Unexpected = $Flows.Count - $Success.Count - $Rejected.Count
$UniqueJobs = @($Success | ForEach-Object {$_.job_id} | Sort-Object -Unique)
$Rate = 0.0
if ($Flows.Count -gt 0) { $Rate = 100.0 * $Rejected.Count / $Flows.Count }
$GpuRows = @(Import-Csv $GpuMetrics)
$DockerRows = @(Import-Csv $DockerMetrics)
$MonitorOk = ($MonitorState -eq 'Completed' -and $MonitorExit -eq 0 -and $GpuRows.Count -gt 0 -and $DockerRows.Count -gt 0 -and (Select-String -Path $MonitorLog -Pattern '^Errores:\s*0\s*$' -Quiet))
$Valid = ($JMeterExit -eq 0 -and $Auth.Count -eq $Threads -and $AuthOk.Count -eq $Threads -and $Flows.Count -eq $Expected -and $Unexpected -eq 0 -and $Success.Count -gt 0 -and $UniqueJobs.Count -eq $Success.Count -and $MonitorOk)
if ($Scenario -in @('E1','E2','E5','E6') -and $Rejected.Count -gt 0) { $Valid = $false }
$Result = [ordered]@{
 scenario=$Name; started_utc=$StartedUtc; finished_utc=[DateTime]::UtcNow.ToString('o')
 virtual_users=$Threads; loops=$Loops; expected_attempts=$Expected; actual_attempts=$Flows.Count
 auth_success=$AuthOk.Count; successful_flows=$Success.Count; controlled_rejections=$Rejected.Count
 unexpected_errors=$Unexpected; rejection_percent=[Math]::Round($Rate,4); unique_successful_jobs=$UniqueJobs.Count
 gpu_samples=$GpuRows.Count; docker_samples=$DockerRows.Count; monitoring_ok=[bool]$MonitorOk
 jmeter_exit_code=$JMeterExit; valid=[bool]$Valid
}
$Result | ConvertTo-Json -Depth 5 | Set-Content -Path $Summary -Encoding UTF8
$Result | ConvertTo-Json -Depth 5
if (-not $Valid) { Write-Host 'ESCENARIO REQUIERE REVISION'; exit 1 }
Write-Host 'ESCENARIO VALIDADO'
exit 0
