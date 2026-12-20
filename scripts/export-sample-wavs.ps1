[CmdletBinding()]
param(
    [string]$OutDir = 'dist/sample-wavs'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$RepoRoot = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'env.ps1')

$ExpectedFiles = @(
    'sf_ev_turbine.wav',
    'sf_hyper_ion.wav',
    'sf_cyber_pulse.wav',
    'sf_orbital_warp.wav',
    'sf_mecha_servo.wav',
    'sf_stealth_glide.wav',
    'sf_heavy_glider.wav'
)

$ExpectedHeaderBytes = 44
$ExpectedDataBytes = 3360000
$ExpectedTotalBytes = $ExpectedHeaderBytes + $ExpectedDataBytes
$ExpectedRiffSize = 36 + $ExpectedDataBytes
$ExpectedSampleRate = 48000
$ExpectedChannels = 1
$ExpectedBitsPerSample = 16
$ExpectedByteRate = $ExpectedSampleRate * $ExpectedChannels * ($ExpectedBitsPerSample / 8)
$ExpectedBlockAlign = $ExpectedChannels * ($ExpectedBitsPerSample / 8)

function Test-WavFile {
    param(
        [Parameter(Mandatory = $true)]
        [string]$FilePath
    )

    $errors = New-Object 'System.Collections.Generic.List[string]'

    if (-not (Test-Path -LiteralPath $FilePath -PathType Leaf)) {
        $errors.Add("Missing WAV file: $FilePath")
        return @($errors)
    }

    $fileInfo = Get-Item -LiteralPath $FilePath
    if ($fileInfo.Length -ne $ExpectedTotalBytes) {
        $errors.Add("Expected exact size $ExpectedTotalBytes bytes, got $($fileInfo.Length) bytes")
    }

    if ($fileInfo.Length -lt $ExpectedHeaderBytes) {
        return @($errors)
    }

    $header = New-Object byte[] $ExpectedHeaderBytes
    $stream = [System.IO.File]::OpenRead($FilePath)
    try {
        $readBytes = $stream.Read($header, 0, $ExpectedHeaderBytes)
    } finally {
        $stream.Dispose()
    }

    if ($readBytes -ne $ExpectedHeaderBytes) {
        $errors.Add("Unable to read 44-byte header (read $readBytes bytes)")
        return @($errors)
    }

    $riffTag = [System.Text.Encoding]::ASCII.GetString($header, 0, 4)
    $riffSize = [System.BitConverter]::ToUInt32($header, 4)
    $waveTag = [System.Text.Encoding]::ASCII.GetString($header, 8, 4)
    $fmtTag = [System.Text.Encoding]::ASCII.GetString($header, 12, 4)
    $fmtSize = [System.BitConverter]::ToUInt32($header, 16)
    $audioFormat = [System.BitConverter]::ToUInt16($header, 20)
    $channels = [System.BitConverter]::ToUInt16($header, 22)
    $sampleRate = [System.BitConverter]::ToUInt32($header, 24)
    $byteRate = [System.BitConverter]::ToUInt32($header, 28)
    $blockAlign = [System.BitConverter]::ToUInt16($header, 32)
    $bitsPerSample = [System.BitConverter]::ToUInt16($header, 34)
    $dataTag = [System.Text.Encoding]::ASCII.GetString($header, 36, 4)
    $dataSize = [System.BitConverter]::ToUInt32($header, 40)

    if ($riffTag -ne 'RIFF') { $errors.Add("Invalid RIFF tag: '$riffTag'") }
    if ($riffSize -ne $ExpectedRiffSize) { $errors.Add("Invalid RIFF size: $riffSize (expected $ExpectedRiffSize)") }
    if ($waveTag -ne 'WAVE') { $errors.Add("Invalid WAVE tag: '$waveTag'") }
    if ($fmtTag -ne 'fmt ') { $errors.Add("Invalid fmt tag: '$fmtTag'") }
    if ($fmtSize -ne 16) { $errors.Add("Invalid fmt chunk size: $fmtSize (expected 16)") }
    if ($audioFormat -ne 1) { $errors.Add("Invalid PCM audioFormat: $audioFormat (expected 1)") }
    if ($channels -ne $ExpectedChannels) { $errors.Add("Invalid channels: $channels (expected $ExpectedChannels)") }
    if ($sampleRate -ne $ExpectedSampleRate) { $errors.Add("Invalid sampleRate: $sampleRate (expected $ExpectedSampleRate)") }
    if ($byteRate -ne $ExpectedByteRate) { $errors.Add("Invalid byteRate: $byteRate (expected $ExpectedByteRate)") }
    if ($blockAlign -ne $ExpectedBlockAlign) { $errors.Add("Invalid blockAlign: $blockAlign (expected $ExpectedBlockAlign)") }
    if ($bitsPerSample -ne $ExpectedBitsPerSample) { $errors.Add("Invalid bitsPerSample: $bitsPerSample (expected $ExpectedBitsPerSample)") }
    if ($dataTag -ne 'data') { $errors.Add("Invalid data tag: '$dataTag'") }
    if ($dataSize -ne $ExpectedDataBytes) { $errors.Add("Invalid data size: $dataSize (expected $ExpectedDataBytes)") }

    return @($errors)
}

$resolvedOutDir = if ([System.IO.Path]::IsPathRooted($OutDir)) {
    $OutDir
} else {
    Join-Path $RepoRoot $OutDir
}

$gradlew = Join-Path $RepoRoot 'gradlew.bat'
if (-not (Test-Path -LiteralPath $gradlew -PathType Leaf)) {
    [Console]::Error.WriteLine("[export-sample-wavs] ERROR: gradlew.bat not found at $gradlew")
    exit 1
}

Push-Location $RepoRoot
try {
    $prevPref = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $gradlew --no-daemon -PcoreOnly=true :core:renderSampleWavs "-PoutDir=$resolvedOutDir"
        $gradleExit = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
} finally {
    Pop-Location
}

if ($gradleExit -ne 0) {
    [Console]::Error.WriteLine("[export-sample-wavs] ERROR: Gradle :core:renderSampleWavs failed with exit code $gradleExit.")
    exit 1
}

$totalFailures = 0
foreach ($fileName in $ExpectedFiles) {
    $wavPath = Join-Path $resolvedOutDir $fileName
    $fileErrors = @(Test-WavFile -FilePath $wavPath)
    if ($fileErrors.Count -gt 0) {
        $totalFailures += $fileErrors.Count
        foreach ($err in $fileErrors) {
            [Console]::Error.WriteLine("[export-sample-wavs] FAIL ($fileName): $err")
        }
    } else {
        $sha = (Get-FileHash -LiteralPath $wavPath -Algorithm SHA256).Hash
        Write-Output "[export-sample-wavs] OK $fileName | bytes=$ExpectedTotalBytes | RIFF/WAVE PCM16 mono 48000Hz data=$ExpectedDataBytes | SHA256=$sha"
    }
}

if ($totalFailures -gt 0) {
    [Console]::Error.WriteLine("[export-sample-wavs] FAILED with $totalFailures verification error(s).")
    exit 1
}

Write-Output "[export-sample-wavs] PASS: All $($ExpectedFiles.Count) sample WAVs verified in $resolvedOutDir."
exit 0
