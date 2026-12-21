[CmdletBinding()]
param(
    [string]$ApkPath = 'app/build/outputs/apk/debug/app-debug.apk',
    [switch]$SelfTest
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$RepoRoot = Split-Path -Parent $PSScriptRoot

$RequiredPermissions = @(
    'android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK',
    'android.permission.FOREGROUND_SERVICE_LOCATION', 'android.permission.ACCESS_FINE_LOCATION',
    'android.permission.ACCESS_COARSE_LOCATION', 'android.permission.POST_NOTIFICATIONS',
    'android.permission.WAKE_LOCK', 'android.permission.BLUETOOTH_SCAN',
    'android.permission.BLUETOOTH_CONNECT', 'android.permission.BLUETOOTH',
    'android.permission.BLUETOOTH_ADMIN'
)
$AllowedPermissions = $RequiredPermissions + @('com.evexhaust.android.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION')
$ForbiddenPermissions = @(
    'android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE',
    'android.permission.RECORD_AUDIO', 'android.permission.ACCESS_BACKGROUND_LOCATION',
    'android.permission.READ_PHONE_STATE', 'android.permission.SYSTEM_ALERT_WINDOW',
    'android.permission.RECEIVE_BOOT_COMPLETED', 'android.permission.FOREGROUND_SERVICE_SPECIAL_USE',
    'android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE', 'android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION',
    'android.permission.CAMERA'
)

function Resolve-Aapt2Path {
    $candidates = New-Object 'System.Collections.Generic.List[string]'
    if (-not [string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) {
        $candidates.Add((Join-Path $env:ANDROID_HOME 'build-tools\37.0.0\aapt2.exe'))
    }
    $candidates.Add('C:\Users\USER\AppData\Local\Android\Sdk\build-tools\37.0.0\aapt2.exe')
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
    }
    $cmd = Get-Command 'aapt2.exe' -ErrorAction SilentlyContinue
    if ($null -ne $cmd -and (Test-Path -LiteralPath $cmd.Source -PathType Leaf)) { return $cmd.Source }
    return $null
}

function Test-PermissionsDump([string[]]$Lines) {
    $violations = New-Object 'System.Collections.Generic.List[string]'
    $found = New-Object 'System.Collections.Generic.HashSet[string]' ([System.StringComparer]::Ordinal)

    foreach ($line in $Lines) {
        if ($line -match "uses-permission:\s+name=['""]([^'""]+)['""]") { [void]$found.Add($Matches[1]) }
        elseif ($line -match "^\s*permission:\s+([^\s'""]+)") { [void]$found.Add($Matches[1]) }
    }
    foreach ($perm in $found) {
        if ($ForbiddenPermissions -contains $perm) { $violations.Add("FORBIDDEN_PERMISSION: $perm") }
        elseif ($AllowedPermissions -notcontains $perm) { $violations.Add("NON_ALLOWLISTED_PERMISSION: $perm") }
    }
    foreach ($req in $RequiredPermissions) {
        if (-not $found.Contains($req)) { $violations.Add("MISSING_REQUIRED_PERMISSION: $req") }
    }
    return [PSCustomObject]@{ Found = @($found | Sort-Object); Violations = @($violations) }
}

function Test-XmlTreeDump([string]$XmlTreeText) {
    $violations = New-Object 'System.Collections.Generic.List[string]'
    if ($XmlTreeText -match 'android\.accessibilityservice\.AccessibilityService|BIND_ACCESSIBILITY_SERVICE|AccessibilityService') {
        $violations.Add('XMLTREE_FORBIDDEN_ACCESSIBILITY_SERVICE')
    }

    $foundApp = $false
    $foundFgs = $false
    $foundBluetoothScan = $false
    foreach ($block in ([regex]::Split($XmlTreeText, '(?m)(?=^\s*E:\s+)'))) {
        if ($block -match '^\s*E:\s+uses-permission\b' -and $block -match 'android\.permission\.BLUETOOTH_SCAN') {
            $foundBluetoothScan = $true
            if ($block -notmatch 'usesPermissionFlags\([^\)]*\)=(\(type 0x11\))?0x0*10000\b|neverForLocation\b') {
                $violations.Add('XMLTREE_BLUETOOTH_SCAN_MISSING_NEVER_FOR_LOCATION')
            }
        } elseif ($block -match '^\s*E:\s+application\b') {
            $foundApp = $true
            if ($block -notmatch 'allowBackup\([^\)]*\)=(\(type 0x12\)0x0\b|false\b)') {
                $violations.Add('XMLTREE_ALLOW_BACKUP_NOT_FALSE')
            }
        } elseif ($block -match '^\s*E:\s+service\b' -and $block -match 'com\.evexhaust\.android\.service\.EvExhaustForegroundService') {
            $foundFgs = $true
            if ($block -notmatch 'exported\([^\)]*\)=(\(type 0x12\)0x0\b|false\b)') {
                $violations.Add('XMLTREE_FGS_NOT_EXPORTED_FALSE')
            }
            # location (0x08) | mediaPlayback (0x02) == 0x0a
            if ($block -notmatch 'foregroundServiceType\([^\)]*\)=(\(type 0x11\))?0x0*[aA]\b') {
                $violations.Add('XMLTREE_FGS_TYPE_NOT_LOCATION_MEDIA_PLAYBACK')
            }
        }
    }
    if (-not $foundBluetoothScan) { $violations.Add('XMLTREE_MISSING_BLUETOOTH_SCAN') }
    if (-not $foundApp) { $violations.Add('XMLTREE_MISSING_APPLICATION') }
    if (-not $foundFgs) { $violations.Add('XMLTREE_MISSING_FGS') }
    return @($violations)
}

function Invoke-AuditEvaluation([string[]]$PermissionLines, [string]$XmlTreeText) {
    $permResult = Test-PermissionsDump -Lines $PermissionLines
    $xmlViolations = @(Test-XmlTreeDump -XmlTreeText $XmlTreeText)
    return [PSCustomObject]@{
        FoundPermissions = @($permResult.Found)
        Violations       = @($permResult.Violations) + @($xmlViolations)
    }
}

function Invoke-SelfTest {
    $cleanPerms = @(
        'package: com.evexhaust.android',
        "uses-permission: name='android.permission.FOREGROUND_SERVICE'",
        "uses-permission: name='android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK'",
        "uses-permission: name='android.permission.FOREGROUND_SERVICE_LOCATION'",
        "uses-permission: name='android.permission.ACCESS_FINE_LOCATION'",
        "uses-permission: name='android.permission.ACCESS_COARSE_LOCATION'",
        "uses-permission: name='android.permission.POST_NOTIFICATIONS'",
        "uses-permission: name='android.permission.WAKE_LOCK'",
        "uses-permission: name='android.permission.BLUETOOTH_SCAN'",
        "uses-permission: name='android.permission.BLUETOOTH_CONNECT'",
        "uses-permission: name='android.permission.BLUETOOTH' maxSdkVersion='30'",
        "uses-permission: name='android.permission.BLUETOOTH_ADMIN' maxSdkVersion='30'",
        'permission: com.evexhaust.android.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
        "uses-permission: name='com.evexhaust.android.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'"
    )
    $cleanXml = @"
      E: uses-permission (line=12)
        A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.permission.BLUETOOTH_SCAN"
        A: http://schemas.android.com/apk/res/android:usesPermissionFlags(0x01010644)=(type 0x11)0x10000
      E: application (line=25)
        A: http://schemas.android.com/apk/res/android:allowBackup(0x01010280)=false
          E: service (line=46)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.evexhaust.android.service.EvExhaustForegroundService"
            A: http://schemas.android.com/apk/res/android:exported(0x01010010)=false
            A: http://schemas.android.com/apk/res/android:foregroundServiceType(0x01010599)=0x0000000a
"@

    $failures = New-Object 'System.Collections.Generic.List[string]'
    $cleanEval = Invoke-AuditEvaluation -PermissionLines $cleanPerms -XmlTreeText $cleanXml
    if ($cleanEval.Violations.Count -ne 0) {
        $failures.Add("Clean baseline failed: $($cleanEval.Violations -join ', ')")
    }

    $dirtyPerms = @($cleanPerms | Where-Object { $_ -notmatch 'WAKE_LOCK' }) + @(
        "uses-permission: name='android.permission.INTERNET'",
        "uses-permission: name='android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE'",
        "uses-permission: name='android.permission.CAMERA'",
        "uses-permission: name='android.permission.NFC'"
    )
    $dirtyXml = @"
      E: uses-permission (line=12)
        A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.permission.BLUETOOTH_SCAN"
      E: application (line=25)
        A: http://schemas.android.com/apk/res/android:allowBackup(0x01010280)=true
          E: service (line=46)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="com.evexhaust.android.service.EvExhaustForegroundService"
            A: http://schemas.android.com/apk/res/android:exported(0x01010010)=true
            A: http://schemas.android.com/apk/res/android:foregroundServiceType(0x01010599)=0x00000008
          E: service (line=60)
            A: http://schemas.android.com/apk/res/android:name(0x01010003)="android.accessibilityservice.AccessibilityService"
"@

    $dirtyEval = Invoke-AuditEvaluation -PermissionLines $dirtyPerms -XmlTreeText $dirtyXml
    $expected = @(
        'FORBIDDEN_PERMISSION: android.permission.INTERNET',
        'FORBIDDEN_PERMISSION: android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE',
        'FORBIDDEN_PERMISSION: android.permission.CAMERA',
        'NON_ALLOWLISTED_PERMISSION: android.permission.NFC',
        'MISSING_REQUIRED_PERMISSION: android.permission.WAKE_LOCK',
        'XMLTREE_BLUETOOTH_SCAN_MISSING_NEVER_FOR_LOCATION',
        'XMLTREE_ALLOW_BACKUP_NOT_FALSE',
        'XMLTREE_FORBIDDEN_ACCESSIBILITY_SERVICE',
        'XMLTREE_FGS_NOT_EXPORTED_FALSE',
        'XMLTREE_FGS_TYPE_NOT_LOCATION_MEDIA_PLAYBACK'
    )
    foreach ($token in $expected) {
        if ($dirtyEval.Violations -notcontains $token) { $failures.Add("Missed expected violation: $token") }
    }
    if ($failures.Count -gt 0) {
        foreach ($f in $failures) { [Console]::Error.WriteLine("[audit-apk -SelfTest] FAIL: $f") }
        return 1
    }
    [Console]::Out.WriteLine("[audit-apk -SelfTest] PASS: clean baseline=0 violations; caught all $($expected.Count) injected violations.")
    return 0
}

function Invoke-NativeCapture([string]$FilePath, [string[]]$Arguments) {
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $output = & $FilePath @Arguments 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    return [PSCustomObject]@{ ExitCode = $code; Lines = @($output | ForEach-Object { "$_" }) }
}

$aapt2Path = Resolve-Aapt2Path
if ([string]::IsNullOrWhiteSpace($aapt2Path)) {
    [Console]::Error.WriteLine('[audit-apk] ERROR: aapt2.exe not found in ANDROID_HOME, default SDK build-tools 37.0.0, or PATH.')
    exit 1
}
if ($SelfTest) { exit (Invoke-SelfTest) }

$resolvedApk = if ([System.IO.Path]::IsPathRooted($ApkPath)) { $ApkPath } else { Join-Path $RepoRoot $ApkPath }
if (-not (Test-Path -LiteralPath $resolvedApk -PathType Leaf)) {
    [Console]::Error.WriteLine("[audit-apk] ERROR: APK file not found: $resolvedApk")
    exit 1
}

$permDump = Invoke-NativeCapture -FilePath $aapt2Path -Arguments @('dump', 'permissions', $resolvedApk)
if ($permDump.ExitCode -ne 0) {
    [Console]::Error.WriteLine("[audit-apk] ERROR: aapt2 dump permissions failed (exit $($permDump.ExitCode)).")
    exit 1
}
$xmlDump = Invoke-NativeCapture -FilePath $aapt2Path -Arguments @('dump', 'xmltree', $resolvedApk, '--file', 'AndroidManifest.xml')
if ($xmlDump.ExitCode -ne 0) {
    [Console]::Error.WriteLine("[audit-apk] ERROR: aapt2 dump xmltree failed (exit $($xmlDump.ExitCode)).")
    exit 1
}

$result = Invoke-AuditEvaluation -PermissionLines $permDump.Lines -XmlTreeText ($xmlDump.Lines -join "`n")
Write-Output "[audit-apk] APK: $resolvedApk"
Write-Output "[audit-apk] aapt2: $aapt2Path"
Write-Output "[audit-apk] Permissions found ($($result.FoundPermissions.Count)):"
foreach ($p in $result.FoundPermissions) { Write-Output "  - $p" }
Write-Output '[audit-apk] Manifest checks: BLUETOOTH_SCAN(usesPermissionFlags=neverForLocation/0x10000), allowBackup=false, EvExhaustForegroundService(exported=false, foregroundServiceType=location|mediaPlayback/0x0a), AccessibilityService=0'
Write-Output "[audit-apk] Violations: $($result.Violations.Count)"

if ($result.Violations.Count -gt 0) {
    foreach ($v in $result.Violations) { [Console]::Error.WriteLine("[audit-apk] VIOLATION: $v") }
    exit 1
}
Write-Output '[audit-apk] PASS: APK permissions and manifest satisfy all EV Exhaust MVP rules.'
exit 0
