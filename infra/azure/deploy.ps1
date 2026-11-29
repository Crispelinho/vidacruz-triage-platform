#Requires -Version 7
<#
.SYNOPSIS
    Builds both images, pushes them to the registry and deploys the platform and both services to the namespace
    vidacruz of AKS. Used by the workflow .github/workflows/deploy.yml and by hand after `az login`.

.DESCRIPTION
    Reads the outputs of infra/azure/main.bicep, so provision.ps1 must have run first: it prepares what is outside
    the namespace (cert-manager, the Gateway, the public routes), which this script is not allowed to touch. It signs
    in to the cluster with Microsoft Entra ID (kubelogin, no admin credentials) and only writes in vidacruz. The
    secrets come only from the environment and are never printed: TRIAGE_API_KEY, ASSISTANT_API_KEY,
    POSTGRES_PASSWORD, REDIS_PASSWORD, GEMINI_API_KEY and OPENCODE_API_KEY, plus the optional reviewer keys
    TRIAGE_REVIEWER_API_KEY and ASSISTANT_REVIEWER_API_KEY (left out of the Kubernetes Secrets when not set).

.EXAMPLE
    ./infra/azure/deploy.ps1 -ResourceGroup vidacruz-rg -ImageTag v1
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string] $ResourceGroup,
    [string] $ImageTag = (Get-Date -Format 'yyyyMMddHHmmss'),
    # Deploys images already pushed with this tag
    [switch] $SkipBuild
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
. (Join-Path $PSScriptRoot 'common.ps1')

$repositoryRoot = Resolve-Path (Join-Path $PSScriptRoot '../..')
$namespace = 'vidacruz'
$services = @('triage-service', 'clinical-assistant-service')

function Get-RequiredSecret([string] $Name) {
    $value = [Environment]::GetEnvironmentVariable($Name)
    if ([string]::IsNullOrWhiteSpace($value)) { throw "Set $Name in the environment." }
    return $value
}

function Set-Secret([string] $Name, [hashtable] $Values) {
    $file = New-TemporaryFile
    try {
        $Values.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" } | Set-Content -Path $file -Encoding utf8NoBOM
        $manifest = (Invoke-Kubectl create secret generic $Name --namespace $namespace `
            --from-env-file=$file --dry-run=client --output yaml) -join "`n"
        Send-Manifest $manifest | Out-Null
    } finally {
        Remove-Item -Path $file -Force
    }
}

# Optional secrets (the evaluators' reviewer keys): added to the Kubernetes Secret only when set, so a missing one
# does not fail the deployment. Removing the GitHub secret and deploying again revokes the key.
function Add-OptionalSecret([hashtable] $Values, [string] $Name) {
    $value = [Environment]::GetEnvironmentVariable($Name)
    if (-not [string]::IsNullOrWhiteSpace($value)) { $Values[$Name] = $value }
}

$secrets = @{
    TRIAGE_API_KEY    = Get-RequiredSecret 'TRIAGE_API_KEY'
    ASSISTANT_API_KEY = Get-RequiredSecret 'ASSISTANT_API_KEY'
    POSTGRES_PASSWORD = Get-RequiredSecret 'POSTGRES_PASSWORD'
    REDIS_PASSWORD    = Get-RequiredSecret 'REDIS_PASSWORD'
    GEMINI_API_KEY    = [string] $env:GEMINI_API_KEY
    OPENCODE_API_KEY  = [string] $env:OPENCODE_API_KEY
}

$outputs = Get-DeploymentOutputs $ResourceGroup
$registry = $outputs.registryLoginServer.value

# Signs in to the cluster before the build: the OIDC token of the workflow lasts minutes, and the Entra ID token of
# the cluster taken now is cached for the rest of the run
Connect-Cluster $ResourceGroup $outputs.clusterName.value
Invoke-Kubectl --namespace $namespace get configmaps --output name | Out-Null

if (-not $SkipBuild) {
    Invoke-Native az acr login --name $outputs.registryName.value
    foreach ($service in $services) {
        $image = "$registry/${service}:$ImageTag"
        $serviceRoot = Join-Path $repositoryRoot $service
        $context = Join-Path $serviceRoot $service
        $dockerfile = Join-Path $serviceRoot 'deployment/Dockerfile'
        Invoke-Native docker build --file $dockerfile --tag $image $context
        Invoke-Native docker push $image
    }
}

$tokens = @{
    REGISTRY  = $registry
    IMAGE_TAG = $ImageTag
    DB_HOST   = $outputs.postgresHost.value
}
# The secrets first, so they exist before the pods that read them
Set-Secret 'redis-auth' @{ REDIS_PASSWORD = $secrets.REDIS_PASSWORD }
$triageSecrets = @{
    TRIAGE_API_KEY             = $secrets.TRIAGE_API_KEY
    TRIAGE_DB_PASSWORD         = $secrets.POSTGRES_PASSWORD
    SPRING_DATASOURCE_PASSWORD = $secrets.POSTGRES_PASSWORD
    SPRING_R2DBC_PASSWORD      = $secrets.POSTGRES_PASSWORD
}
$assistantSecrets = @{
    ASSISTANT_API_KEY          = $secrets.ASSISTANT_API_KEY
    ASSISTANT_DB_PASSWORD      = $secrets.POSTGRES_PASSWORD
    SPRING_DATASOURCE_PASSWORD = $secrets.POSTGRES_PASSWORD
    SPRING_R2DBC_PASSWORD      = $secrets.POSTGRES_PASSWORD
    GEMINI_API_KEY             = $secrets.GEMINI_API_KEY
    OPENCODE_API_KEY           = $secrets.OPENCODE_API_KEY
}
Add-OptionalSecret $triageSecrets 'TRIAGE_REVIEWER_API_KEY'
Add-OptionalSecret $assistantSecrets 'ASSISTANT_REVIEWER_API_KEY'
Set-Secret 'triage-service-secrets' $triageSecrets
Set-Secret 'clinical-assistant-service-secrets' $assistantSecrets

Send-Manifest (Get-RenderedManifests (Join-Path $repositoryRoot 'infra/k8s') $tokens)
# The topic must exist before the services' init containers can finish
Invoke-Kubectl --namespace $namespace wait --for=condition=complete job/kafka-topic-init --timeout=300s
foreach ($workload in @('statefulset/kafka', 'statefulset/redis', 'deployment/triage-service',
        'deployment/clinical-assistant-service', 'deployment/jaeger')) {
    Invoke-Kubectl --namespace $namespace rollout status $workload --timeout=600s
}

$publicHost = $outputs.publicHost.value
Write-Host "Deployed $ImageTag."
Write-Host "  Triage:     https://$publicHost/triage/pacientes   (Swagger: https://$publicHost/docs/triage/swagger-ui.html)"
Write-Host "  Assistant:  https://$publicHost/asistente/consulta (Swagger: https://$publicHost/docs/asistente/swagger-ui.html)"
Write-Host "  Health:     https://$publicHost/ops/triage/health  https://$publicHost/ops/asistente/health"
Write-Host "  Metrics:    https://$publicHost/ops/triage/prometheus  https://$publicHost/ops/asistente/prometheus (X-API-Key)"
