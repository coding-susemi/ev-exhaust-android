[CmdletBinding()]
param(
    [switch]$CheckOnly
)

$localAppData = if ([string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
    'C:\Users\USER\AppData\Local'
} else {
    $env:LOCALAPPDATA
}

$defaultJavaHome = Join-Path $localAppData 'Android\jdk-21'
$defaultAndroidHome = Join-Path $localAppData 'Android\Sdk'

if ($CheckOnly) {
    if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        $env:JAVA_HOME = $defaultJavaHome
    }
} else {
    $env:JAVA_HOME = $defaultJavaHome
}

if ([string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) {
    $env:ANDROID_HOME = $defaultAndroidHome
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$prependDirs = @(
    (Join-Path $env:JAVA_HOME 'bin'),
    (Join-Path $env:ANDROID_HOME 'platform-tools'),
    (Join-Path $env:ANDROID_HOME 'build-tools\37.0.0')
)

$existingEntries = @()
if (-not [string]::IsNullOrWhiteSpace($env:Path)) {
    $existingEntries = $env:Path -split ';' | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
}

$prependSet = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::OrdinalIgnoreCase)
foreach ($d in $prependDirs) {
    [void]$prependSet.Add($d.TrimEnd('\', '/'))
}

$filteredExisting = $existingEntries | Where-Object {
    -not $prependSet.Contains($_.TrimEnd('\', '/'))
}

$env:Path = (@($prependDirs) + @($filteredExisting)) -join ';'

if ($CheckOnly) {
    $missing = New-Object 'System.Collections.Generic.List[string]'

    if (-not (Test-Path -LiteralPath $env:JAVA_HOME -PathType Container)) {
        $missing.Add("JAVA_HOME directory missing: $($env:JAVA_HOME)")
    }
    if (-not (Test-Path -LiteralPath $env:ANDROID_HOME -PathType Container)) {
        $missing.Add("ANDROID_HOME directory missing: $($env:ANDROID_HOME)")
    }

    $javaExe = Join-Path $env:JAVA_HOME 'bin\java.exe'
    $requiredTools = @(
        @{ Name = 'java';  Path = $javaExe },
        @{ Name = 'adb';   Path = (Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe') },
        @{ Name = 'aapt2'; Path = (Join-Path $env:ANDROID_HOME 'build-tools\37.0.0\aapt2.exe') }
    )

    foreach ($tool in $requiredTools) {
        if (-not (Test-Path -LiteralPath $tool.Path -PathType Leaf)) {
            $missing.Add("Required tool '$($tool.Name)' not found at: $($tool.Path)")
        }
    }

    if (Test-Path -LiteralPath $javaExe -PathType Leaf) {
        $psi = New-Object 'System.Diagnostics.ProcessStartInfo'
        $psi.FileName = $javaExe
        $psi.Arguments = '-version'
        $psi.UseShellExecute = $false
        $psi.RedirectStandardOutput = $true
        $psi.RedirectStandardError = $true
        $psi.CreateNoWindow = $true

        $proc = [System.Diagnostics.Process]::Start($psi)
        $stdOut = $proc.StandardOutput.ReadToEnd()
        $stdErr = $proc.StandardError.ReadToEnd()
        $proc.WaitForExit(10000) | Out-Null

        $versionOutput = "$stdOut`n$stdErr"
        if ($versionOutput -match 'version\s+"(\d+)(?:\.(\d+))?') {
            $major = [int]$Matches[1]
            if ($major -lt 21) {
                $missing.Add("JDK 21+ required, found Java major version $major at $javaExe")
            }
        } else {
            $missing.Add("Unable to parse Java version from $javaExe")
        }
    }

    if ($missing.Count -gt 0) {
        foreach ($msg in $missing) {
            [Console]::Error.WriteLine("[env.ps1 -CheckOnly] ERROR: $msg")
        }
        exit 1
    }
}
