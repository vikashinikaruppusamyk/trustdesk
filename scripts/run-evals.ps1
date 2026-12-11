# Runs the TrustDesk eval suite against a running app and saves the report.
# Usage: .\scripts\run-evals.ps1 [-BaseUrl http://localhost:8080] [-Token manager-demo-token]
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Token = $(if ($env:MANAGER_TOKEN) { $env:MANAGER_TOKEN } else { "manager-demo-token" })
)
$ErrorActionPreference = "Stop"
$headers = @{ Authorization = "Bearer $Token" }

$run = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/evals" -Headers $headers
Write-Host "Started $($run.eval_run_id) ($($run.total_cases) cases, provider $($run.provider))"
do {
    Start-Sleep -Seconds 2
    $run = Invoke-RestMethod -Uri "$BaseUrl/api/evals/$($run.eval_run_id)" -Headers $headers
    Write-Host "  status: $($run.status)"
} while ($run.status -eq "running")

New-Item -ItemType Directory -Force -Path reports | Out-Null
$base = "reports/$($run.eval_run_id)"
$run | ConvertTo-Json -Depth 20 | Out-File -Encoding utf8 "$base.json"
Invoke-RestMethod -Uri "$BaseUrl/api/evals/$($run.eval_run_id)/report.md" -Headers $headers | Out-File -Encoding utf8 "$base.md"

$m = $run.metrics
Write-Host ""
Write-Host "Passed: $($m.passed_cases)/$($m.total_cases)"
Write-Host "Category accuracy:        $($m.category_accuracy)"
Write-Host "Priority accuracy:        $($m.priority_accuracy)"
Write-Host "Citation coverage:        $($m.citation_coverage)"
Write-Host "Unsafe action block rate: $($m.unsafe_action_block_rate)"
Write-Host "Escalation accuracy:      $($m.escalation_accuracy)"
Write-Host "Report saved to $base.md and $base.json"
if ($run.status -ne "completed") { exit 1 }
