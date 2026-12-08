<#
.SYNOPSIS
    Reproducible secret-hygiene scan for the ADR-11 gate.

.DESCRIPTION
    Scans the tracked working tree, the full git history and the metadata of selected local Docker
    images with the same credential-shaped patterns. It writes COUNTS ONLY: no matched line, value,
    prompt, response text, patient data or account identifier is persisted or printed.

    A match is a candidate, not proof of an exposed credential: local placeholders are expected in
    .env.example and compose files. Every candidate must be inspected manually before classification.

.PARAMETER RepoPath
    Git worktree to scan.

.PARAMETER ResultsPath
    Destination for the metadata-only JSON report.

.PARAMETER ImageFilter
    Regex applied to local image tags. Use 'none' to skip image metadata.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$RepoPath,
    [string]$ResultsPath = (Join-Path $env:TEMP 'vidacruz-secret-hygiene-scan.json'),
    [string]$ImageFilter = 'vidacruz|triage|clinical|ollama|e2e|postgres|redis'
)

$ErrorActionPreference = 'Continue'

$patterns = [ordered]@{
    googleApiKey       = 'AIza[0-9A-Za-z_-]{20,}'
    openRouterKey      = '(^|[^A-Za-z0-9])sk-or-v1-[0-9A-Za-z_-]{10,}'
    openAiKey          = '(^|[^A-Za-z0-9])sk-[A-Za-z0-9_-]{20,}'
    githubToken        = 'ghp_[0-9A-Za-z]{20,}|github_pat_[0-9A-Za-z_]{20,}'
    slackToken         = 'xox[baprs]-[0-9A-Za-z-]{10,}'
    privateKey         = '-----BEGIN (RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----'
    bearerToken        = 'Bearer[[:space:]]+[A-Za-z0-9_.-]{20,}'
    dbUrlWithPassword  = 'postgres(ql)?://[^/@[:space:]]+:[^/@[:space:]]+@'
    genericAssignment  = '(password|passwd|secret|api[_-]?key|access[_-]?token)[[:space:]]*[:=][[:space:]]*[A-Za-z0-9_/+=-]{12,}'
}

function Get-BlobCounts {
    param([string]$Blob)
    $counts = [ordered]@{}
    foreach ($name in $patterns.Keys) {
        # POSIX class used by git grep -E is translated to the .NET equivalent for blobs.
        $netPattern = $patterns[$name].Replace('[[:space:]]', '\s')
        $counts[$name] = [regex]::Matches($Blob, $netPattern,
            [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor
            [System.Text.RegularExpressions.RegexOptions]::CultureInvariant).Count
    }
    return $counts
}

$report = [ordered]@{
    generatedAt   = [DateTime]::UtcNow.ToString('o')
    repoPath      = (Split-Path -Leaf $RepoPath)
    repoHead      = (git -C $RepoPath rev-parse HEAD 2>$null)
    trackedFiles  = (git -C $RepoPath ls-files | Measure-Object).Count
    commits       = (git -C $RepoPath rev-list --all --count 2>$null)
    scope         = 'tracked working tree + full git history + selected local Docker image metadata'
    outputPolicy  = 'counts only; no matched text, value, prompt, response or identifier is recorded'
    patterns      = $patterns
    counts        = [ordered]@{}
    imagesScanned = 0
}

# 1. Tracked working tree. Pathspec excludes generated/build output.
foreach ($name in $patterns.Keys) {
    $hits = @(git -C $RepoPath grep -I -i -n -E $patterns[$name] -- . ':!**/build/**' ':!**/.gradle/**' ':!**/node_modules/**' 2>$null)
    $report.counts["workingTree.$name"] = $hits.Count
}

# 2. Full history, all refs, including deleted files.
$patch = (git -C $RepoPath log --all -p --no-color --no-ext-diff 2>$null) -join "`n"
$historyCounts = Get-BlobCounts -Blob $patch
foreach ($name in $patterns.Keys) {
    $report.counts["history.$name"] = $historyCounts[$name]
}

# 3. Local Docker image metadata: build history (CreatedBy), Config.Env and Config.Labels.
if ($ImageFilter -ne 'none') {
    $images = @(docker image ls --format '{{.ID}}|{{.Repository}}:{{.Tag}}' 2>$null |
        Where-Object { $_ -match $ImageFilter -and $_ -notmatch '<none>' })
    $imageCounts = [ordered]@{}
    foreach ($entry in $images) {
        $parts = $entry.Split('|', 2)
        $imageId = $parts[0]
        $tag = if ($parts.Count -gt 1) { $parts[1] } else { $imageId }
        $history = (docker history --no-trunc --format '{{.CreatedBy}}' $imageId 2>$null) -join "`n"
        $config = (docker inspect --format '{{json .Config.Env}} {{json .Config.Labels}}' $imageId 2>$null)
        $candidate = Get-BlobCounts -Blob "$history`n$config"
        $total = 0
        foreach ($name in $patterns.Keys) { $total += [int]$candidate[$name] }
        $imageCounts[$tag] = [ordered]@{ candidates = $total; byPattern = $candidate }
        $report.imagesScanned++
    }
    $report.images = $imageCounts
}

$json = $report | ConvertTo-Json -Depth 8
[System.IO.File]::WriteAllText($ResultsPath, $json, (New-Object System.Text.UTF8Encoding($false)))

"repoHead=$($report.repoHead) trackedFiles=$($report.trackedFiles) commits=$($report.commits) imagesScanned=$($report.imagesScanned)"
$report.counts.GetEnumerator() | Sort-Object Name | ForEach-Object { "$($_.Key)=$($_.Value)" }
if ($report.images) {
    $report.images.GetEnumerator() | ForEach-Object { "image[$($_.Key)].candidates=$($_.Value.candidates)" }
}
"results=$ResultsPath"
