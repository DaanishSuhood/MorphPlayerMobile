# Builds MorphPlayerMobile for release:
#   .\publish.ps1   -> artifacts\MorphPlayerMobile-<version>.apk and artifacts\SHA256SUMS.txt, to publish with the release.
#
# The APK must be signed with the release key, or installed copies can't update to it: Android only installs an
# update signed with the same key as the app already there. keystore.properties (git-ignored) says where the key
# is; see "Release signing" in the README.
#
# The app's in-app updater downloads the release's .apk and refuses it unless SHA256SUMS.txt lists its hash, so
# both files go on the GitHub release.
$ErrorActionPreference = 'Stop'

$root = $PSScriptRoot
$artifacts = Join-Path $root 'artifacts'

if (-not (Test-Path (Join-Path $root 'keystore.properties'))) {
    throw 'keystore.properties is missing, so the release would be unsigned. See "Release signing" in the README.'
}

# Gradle needs a JDK: Android Studio's own will do.
if (-not $env:JAVA_HOME) {
    $studioJdk = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
    if (Test-Path $studioJdk) { $env:JAVA_HOME = $studioJdk }
}

$gradleFile = Get-Content (Join-Path $root 'app\build.gradle.kts') -Raw
if ($gradleFile -notmatch 'versionName\s*=\s*"([^"]+)"') { throw 'No versionName in app\build.gradle.kts.' }
$version = $Matches[1]

& (Join-Path $root 'gradlew.bat') -p $root clean assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'The release build failed.' }

$built = Join-Path $root 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $built)) { throw "No signed APK at $built. Is keystore.properties right?" }

New-Item -ItemType Directory -Force $artifacts | Out-Null
$apkName = "MorphPlayerMobile-$version.apk"
$apk = Join-Path $artifacts $apkName
Copy-Item $built $apk -Force

# sha256sum format, which the in-app updater reads.
$hash = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLowerInvariant()
[IO.File]::WriteAllText((Join-Path $artifacts 'SHA256SUMS.txt'), "$hash  $apkName`n")

Write-Host ''
Write-Host "Built $apk ($([math]::Round((Get-Item $apk).Length / 1MB, 1)) MB)"
Write-Host "SHA-256 $hash"
Write-Host "Publish both files in artifacts\ on a GitHub release tagged v$version."
