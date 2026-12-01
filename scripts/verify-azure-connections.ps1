<#
.SYNOPSIS
Counts PostgreSQL sessions from inside an existing triage-service pod.

Metadata only: aggregate counts and setting values. No credentials, prompts,
answers, traces, patient identifiers or patient data are read or printed.
No Kubernetes object is created, changed or deleted. The script reuses a
running triage-service pod and writes temporary files only in that pod's /tmp;
those files are removed in a finally block.
#>
param(
    [string]$Kubeconfig = 'C:\Users\HP\AppData\Local\Temp\vidacruz-readonly.kubeconfig',
    [string]$Namespace = 'vidacruz',
    [string]$LabelSelector = 'app.kubernetes.io/name=triage-service',
    [string]$Container = 'triage-service',
    [string]$ReportPath = (Join-Path $env:TEMP 'azure-connections-counts.txt')
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$env:PATH = 'C:\Users\HP\.azure-kubectl;C:\Program Files\Microsoft SDKs\Azure\CLI2\wbin;' + $env:PATH

$javaSource = @'
import java.sql.*;

public class VerifyConnections {
    public static void main(String[] args) {
        try {
            String url = System.getenv("SPRING_DATASOURCE_URL");
            String user = System.getenv("SPRING_DATASOURCE_USERNAME");
            String pass = System.getenv("SPRING_DATASOURCE_PASSWORD");
            String sql =
                "SELECT (SELECT setting FROM pg_settings WHERE name = 'max_connections') AS mc, " +
                "(SELECT setting FROM pg_settings WHERE name = 'superuser_reserved_connections') AS src, " +
                "count(*) AS total_sessions, " +
                "count(*) FILTER (WHERE backend_type = 'client backend') AS client_backends, " +
                "count(*) FILTER (WHERE state = 'active') AS active, " +
                "count(*) FILTER (WHERE state = 'idle') AS idle " +
                "FROM pg_stat_activity";
            try (Connection c = DriverManager.getConnection(url, user, pass);
                    Statement s = c.createStatement();
                    ResultSet rs = s.executeQuery(sql)) {
                rs.next();
                System.out.println("max_connections=" + rs.getInt("mc"));
                System.out.println("superuser_reserved_connections=" + rs.getInt("src"));
                System.out.println("total_sessions=" + rs.getInt("total_sessions"));
                System.out.println("client_backends=" + rs.getInt("client_backends"));
                System.out.println("active=" + rs.getInt("active"));
                System.out.println("idle=" + rs.getInt("idle"));
            }
        } catch (Exception e) {
            System.out.println("QUERY_FAILED=" + e.getClass().getName());
        }
    }
}
'@

$tmpDir = Join-Path $env:TEMP 'vidacruz-connections'
$srcPath = Join-Path $tmpDir 'VerifyConnections.java'
$classPath = Join-Path $tmpDir 'VerifyConnections.class'
$reportLines = New-Object System.Collections.ArrayList
$pod = $null
$result = ''

try {
    New-Item -ItemType Directory -Force -Path $tmpDir | Out-Null
    [System.IO.File]::WriteAllText($srcPath, $javaSource, (New-Object System.Text.UTF8Encoding($false)))

    $javac = ''
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME 'bin\javac.exe'
        if (Test-Path $candidate) { $javac = $candidate }
    }
    if (-not $javac) { $javac = (Get-Command javac -ErrorAction Stop).Source }

    $compile = & $javac -d $tmpDir $srcPath 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $classPath)) {
        throw "javac failed: $compile"
    }

    $pods = (& kubectl --kubeconfig $Kubeconfig --request-timeout=90s -n $Namespace get pods `
            -l $LabelSelector --field-selector=status.phase=Running -o json | ConvertFrom-Json)
    if ($pods.items.Count -eq 0) { throw 'No running pod matched the label selector' }
    $pod = $pods.items[0].metadata.name

    $jar = (& kubectl --kubeconfig $Kubeconfig --request-timeout=90s -n $Namespace exec $pod -c $Container -- `
            sh -c "unzip -l /app/app.jar | grep -oE 'BOOT-INF/lib/postgresql-[0-9.]+\.jar' | head -1" 2>&1 | Out-String).Trim()
    if (-not $jar) { throw 'PostgreSQL JDBC driver not found inside /app/app.jar' }

    $b64 = [Convert]::ToBase64String([System.IO.File]::ReadAllBytes($classPath))
    # The class travels on stdin: passing ~4 KB of base64 as a command argument was truncated by PowerShell quoting,
    # which made java report "could not find or load main class". The exit code is checked so that cannot pass silently.
    # tr keeps only base64 characters: PowerShell piping can add CR/LF or a BOM that busybox base64 rejects.
    $setup = "unzip -p /app/app.jar $jar > /tmp/pg.jar && tr -cd 'A-Za-z0-9+/=' | base64 -d > /tmp/VerifyConnections.class && wc -c /tmp/pg.jar /tmp/VerifyConnections.class"
    $setupOut = $b64 | & kubectl --kubeconfig $Kubeconfig --request-timeout=90s -n $Namespace exec -i $pod -c $Container -- sh -c $setup 2>&1 | Out-String
    if ($LASTEXITCODE -ne 0) { throw "transfer of the probe class failed: $setupOut" }

    $result = & kubectl --kubeconfig $Kubeconfig --request-timeout=180s -n $Namespace exec $pod -c $Container -- `
            java -cp /tmp/pg.jar:/tmp VerifyConnections 2>&1 | Out-String
} catch {
    [void]$reportLines.Add("ERROR: $($_.Exception.Message)")
} finally {
    if ($pod) {
        & kubectl --kubeconfig $Kubeconfig --request-timeout=90s -n $Namespace exec $pod -c $Container -- `
                sh -c 'rm -f /tmp/pg.jar /tmp/VerifyConnections.class' 2>&1 | Out-Null
    }
    Remove-Item -Recurse -Force $tmpDir -ErrorAction SilentlyContinue
}

[void]$reportLines.Add("=== Azure PostgreSQL connection counts $(Get-Date -Format o) ===")
[void]$reportLines.Add("pod=$pod namespace=$Namespace; existing pod reused, no Kubernetes object created or deleted.")
[void]$reportLines.Add('Metadata only: counts and setting values. The measurement session is included in client_backends; background workers report state NULL.')
foreach ($line in ($result -split "`n")) {
    $t = $line.Trim()
    if ($t) { [void]$reportLines.Add($t) }
}

$reportLines | Out-File -FilePath $ReportPath -Encoding utf8
$reportLines | ForEach-Object { Write-Output $_ }
Write-Output "Report: $ReportPath"
if ($reportLines -match '^ERROR:|^QUERY_FAILED=') { exit 1 }
