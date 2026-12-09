# SPDX-License-Identifier: MIT
[CmdletBinding()]
param(
    [ValidateSet('debug', 'release')][string]$Profile = 'release',
    [string]$VerifyApk,
    [switch]$KeepPatches
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $PSScriptRoot
$env:ANDROID_HOME = 'C:\Users\v838m\AppData\Local\Android\Sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_NDK_HOME = Join-Path $env:ANDROID_HOME 'ndk\28.2.13676358'
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21.0.9.10-hotspot'
$env:CARGO_TARGET_DIR = 'E:\kt'
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS = '-C link-arg=-Wl,-z,max-page-size=16384'
$toolchain = Join-Path $env:ANDROID_NDK_HOME 'toolchains\llvm\prebuilt\windows-x86_64'
$env:Path = "$env:ANDROID_HOME\platform-tools;$toolchain\bin;$env:ANDROID_HOME\cmake\3.31.6\bin;$env:USERPROFILE\.cargo\bin;$env:JAVA_HOME\bin;$env:Path"
$readelf = Join-Path $toolchain 'bin\llvm-readelf.exe'
$jniDir = Join-Path $RepoRoot 'app\src\main\jniLibs'
$abiDir = Join-Path $jniDir 'arm64-v8a'

function Get-Needed([string]$File) {
    $lines = & $readelf -dW $File
    if ($LASTEXITCODE -ne 0) { throw "readelf -dW failed: $File" }
    foreach ($line in $lines) {
        if ($line -match '\(NEEDED\)\s+Shared library: \[([^\]]+)\]') {
            $name = $Matches[1]
            if ($name -match '[/\\:]') { throw "Non-portable DT_NEEDED in ${File}: $name" }
            $name
        }
    }
}

function Test-LoadSegments([string]$File, [string]$Label) {
    $lines = & $readelf -lW $File
    if ($LASTEXITCODE -ne 0) { throw "readelf -lW failed: $Label" }
    $loads = 0
    foreach ($line in $lines) {
        if ($line -notmatch '^\s*LOAD\s') { continue }
        $fields = $line.Trim() -split '\s+'
        $offset = [Convert]::ToUInt64($fields[1], 16)
        $vaddr  = [Convert]::ToUInt64($fields[2], 16)
        $align  = [Convert]::ToUInt64($fields[-1], 16)
        if ($align -lt 0x4000 -or ($vaddr % 0x4000) -ne ($offset % 0x4000)) {
            throw "Invalid 16 KB LOAD in ${Label}: $line"
        }
        $loads++
    }
    if ($loads -eq 0) { throw "No LOAD segments in $Label" }
    Write-Host "${Label}: $loads LOAD segments passed 16 KB checks"
}

if ($VerifyApk) {
    $apk = (Resolve-Path -LiteralPath $VerifyApk).Path
    $alignment = & "$env:ANDROID_HOME\build-tools\36.0.0\zipalign.exe" -c -P 16 -v 4 $apk
    if ($LASTEXITCODE -ne 0) { throw "zipalign -c -P 16 failed: $apk" }
    if ($alignment -match 'lib/[^ ]+\.so \(OK - compressed\)') { throw "APK has compressed native libraries: $apk" }

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($apk)
    try {
        $libs = @($zip.Entries | Where-Object FullName -Match '^lib/[^/]+/[^/]+\.so$')
        foreach ($required in 'libgame_launcher.so', 'libkeydroid_jni.so') {
            if ($libs.FullName -cnotcontains "lib/arm64-v8a/$required") { throw "Missing $required in APK" }
        }
        $tempFile = [IO.Path]::GetTempFileName()
        try {
            foreach ($entry in $libs) {
                if ($entry.FullName -cnotlike 'lib/arm64-v8a/*') { throw "Unexpected ABI: $($entry.FullName)" }
                [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $tempFile, $true)
                $needed = @(Get-Needed $tempFile)
                if ($entry.Name -ceq 'libkeydroid_jni.so' -and $needed -cnotcontains 'libgame_launcher.so') {
                    throw 'JNI bridge is missing DT_NEEDED libgame_launcher.so'
                }
                if ($needed -ccontains 'libc++_shared.so' -and $libs.Name -cnotcontains 'libc++_shared.so') {
                    throw "Missing libc++_shared.so required by $($entry.Name)"
                }
                Test-LoadSegments $tempFile $entry.FullName
            }
        } finally { Remove-Item -LiteralPath $tempFile }
    } finally { $zip.Dispose() }
    Write-Host "APK ZIP and ELF alignment verified: $apk"
    return
}

$patchDir = Join-Path $RepoRoot 'patches'
$appliedPatches = [System.Collections.Generic.List[string]]::new()
Push-Location -LiteralPath (Join-Path $RepoRoot 'third_party\siglus_rs')
try {
    if (Test-Path -LiteralPath $patchDir -PathType Container) {
        $patches = @(Get-ChildItem -LiteralPath $patchDir -Filter '*.patch' -File | Sort-Object Name)
        foreach ($patch in $patches) {
            & git apply --check $patch.FullName *> $null
            if ($LASTEXITCODE -eq 0) {
                Write-Host "Applying patch: $($patch.Name)"
                & git apply $patch.FullName
                if ($LASTEXITCODE -ne 0) { throw "Failed to apply patch: $($patch.Name)" }
                $appliedPatches.Add($patch.FullName)
            } else {
                & git apply --reverse --check $patch.FullName *> $null
                if ($LASTEXITCODE -eq 0) {
                    Write-Host "Patch already applied: $($patch.Name)"
                } else {
                    throw "Patch does not apply cleanly: $($patch.Name)"
                }
            }
        }
    }
    $cargoArgs = @('ndk', '-t', 'arm64-v8a', '--platform', '34', '-o', $jniDir, 'build', '--locked')
    if ($Profile -eq 'release') { $cargoArgs += '--release' }
    & cargo @cargoArgs -p game_launcher
    if ($LASTEXITCODE -ne 0) { throw "cargo ndk failed (exit $LASTEXITCODE)" }
} finally {
    if (-not $KeepPatches -and $appliedPatches.Count -gt 0) {
        for ($i = $appliedPatches.Count - 1; $i -ge 0; $i--) {
            $patchFile = $appliedPatches[$i]
            Write-Host "Reverting patch after build: $(Split-Path -Leaf $patchFile)"
            & git apply --reverse $patchFile
            if ($LASTEXITCODE -ne 0) {
                Write-Warning "Failed to revert patch cleanly: $patchFile"
            }
        }
    }
    Pop-Location
}

$launcher = Join-Path $abiDir 'libgame_launcher.so'
if (-not (Test-Path -LiteralPath $launcher -PathType Leaf)) { throw "Missing $launcher" }
$keepSet = [System.Collections.Generic.HashSet[string]]::new([System.StringComparer]::Ordinal)
$queue = [System.Collections.Generic.Queue[string]]::new()
[void]$keepSet.Add('libgame_launcher.so')
$queue.Enqueue('libgame_launcher.so')
$needsRuntime = $false
while ($queue.Count -gt 0) {
    $currentName = $queue.Dequeue()
    $currentFile = Join-Path $abiDir $currentName
    if (-not (Test-Path -LiteralPath $currentFile -PathType Leaf)) { continue }
    $needed = @(Get-Needed $currentFile)
    Write-Host "$currentName DT_NEEDED: $($needed -join ', ')"
    if ($needed -ccontains 'libc++_shared.so') { $needsRuntime = $true }
    foreach ($dep in $needed) {
        if ($keepSet.Add($dep) -and (Test-Path -LiteralPath (Join-Path $abiDir $dep) -PathType Leaf)) {
            $queue.Enqueue($dep)
        }
    }
}
foreach ($lib in (Get-ChildItem -LiteralPath $abiDir -Filter '*.so' -File)) {
    if ($lib.Name -ceq 'libc++_shared.so') { continue }
    if (-not $keepSet.Contains($lib.Name)) {
        Write-Host "Pruning unused workspace cdylib: $($lib.Name)"
        Remove-Item -LiteralPath $lib.FullName -Force
    }
}
$runtime = Join-Path $abiDir 'libc++_shared.so'
if ($needsRuntime) {
    Copy-Item -LiteralPath "$toolchain\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so" -Destination $runtime -Force
    Write-Host "libc++_shared.so DT_NEEDED: $(@(Get-Needed $runtime) -join ', ')"
} elseif (Test-Path -LiteralPath $runtime) {
    Remove-Item -LiteralPath $runtime
}
foreach ($lib in (Get-ChildItem -LiteralPath $abiDir -Filter '*.so' -File)) {
    Test-LoadSegments $lib.FullName $lib.Name
}
