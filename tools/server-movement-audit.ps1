param(
    [ValidateSet("Status", "Events", "Tools", "Clear", "Probe", "VehicleProbe", "Suite", "VehicleSuite")]
    [string]$Action = "Status",
    [int]$Port = 8768,
    [string]$Token = $env:HUX_AUDIT_TOKEN
)

$ErrorActionPreference = "Stop"
$baseUrl = "http://127.0.0.1:$Port"

switch ($Action) {
    "Status" {
        Invoke-RestMethod -Uri "$baseUrl/status" -Method Get
    }
    "Events" {
        Invoke-RestMethod -Uri "$baseUrl/events" -Method Get
    }
    "Tools" {
        Invoke-RestMethod -Uri "$baseUrl/tools" -Method Get
    }
    "Clear" {
        if ([string]::IsNullOrWhiteSpace($Token)) {
            throw "Set HUX_AUDIT_TOKEN or pass -Token."
        }
        Invoke-RestMethod -Uri "$baseUrl/clear" -Method Post -Headers @{ "X-Audit-Token" = $Token }
    }
    "Probe" {
        if ([string]::IsNullOrWhiteSpace($Token)) {
            throw "Set HUX_AUDIT_TOKEN or pass -Token."
        }
        Invoke-RestMethod -Uri "$baseUrl/probe/vertical" -Method Post -Headers @{ "X-Audit-Token" = $Token }
    }
    "VehicleProbe" {
        if ([string]::IsNullOrWhiteSpace($Token)) {
            throw "Set HUX_AUDIT_TOKEN or pass -Token."
        }
        Invoke-RestMethod -Uri "$baseUrl/probe/vehicle-vertical" -Method Post -Headers @{ "X-Audit-Token" = $Token }
    }
    "Suite" {
        if ([string]::IsNullOrWhiteSpace($Token)) {
            throw "Set HUX_AUDIT_TOKEN or pass -Token."
        }
        Invoke-RestMethod -Uri "$baseUrl/probe/suite" -Method Post -Headers @{ "X-Audit-Token" = $Token }
    }
    "VehicleSuite" {
        if ([string]::IsNullOrWhiteSpace($Token)) {
            throw "Set HUX_AUDIT_TOKEN or pass -Token."
        }
        Invoke-RestMethod -Uri "$baseUrl/probe/vehicle-suite" -Method Post -Headers @{ "X-Audit-Token" = $Token }
    }
}
