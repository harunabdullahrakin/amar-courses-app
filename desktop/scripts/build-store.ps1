param(
  [Parameter(Mandatory)][ValidatePattern('^[A-Za-z0-9.-]{3,50}$')][string]$IdentityName,
  [Parameter(Mandatory)][ValidatePattern('^CN=.+$')][string]$Publisher,
  [Parameter(Mandatory)][ValidateNotNullOrEmpty()][string]$PublisherDisplayName,
  [Parameter(Mandatory)][ValidatePattern('^\d{1,5}\.\d{1,5}\.\d{1,5}$')][string]$PackageVersion
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$output = Join-Path $root 'dist-store'
Push-Location $root
try {
  if (($PackageVersion.Split('.') | Where-Object { [int]$_ -gt 65535 }).Count) {
    throw 'Store package version components must not exceed 65535.'
  }
  if ($Publisher.Contains("'") -or $Publisher -match '[<>&]' -or $PublisherDisplayName -match '[<>&]') {
    throw 'The Store publisher fields contain characters that this Electron manifest generator cannot safely represent.'
  }
  node scripts/write-oauth-config.cjs
  if ($LASTEXITCODE -ne 0) { throw 'The desktop OAuth configuration is unavailable.' }
  npm.cmd run build
  if ($LASTEXITCODE -ne 0) { throw 'The desktop build failed.' }
  $builder = Join-Path $root 'node_modules/.bin/electron-builder.cmd'
  & $builder --win appx --x64 --publish never  `
    "--config.directories.output=$output" "--config.extraMetadata.version=$PackageVersion" `
    "--config.appx.identityName=$IdentityName" "--config.appx.publisher=$Publisher" `
    "--config.appx.publisherDisplayName=$PublisherDisplayName" "--config.appx.applicationId=AmarStudy" `
    "--config.appx.artifactName=AmarStudy-$PackageVersion-x64.appx"
  if ($LASTEXITCODE -ne 0) { throw 'Microsoft Store packaging failed.' }

  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $packagePath = Join-Path $output "AmarStudy-$PackageVersion-x64.appx"
  $zip = [IO.Compression.ZipFile]::OpenRead($packagePath)
  try {
    $reader = [IO.StreamReader]::new($zip.GetEntry('AppxManifest.xml').Open())
    try { [xml]$manifest = $reader.ReadToEnd() } finally { $reader.Dispose() }
    $identity = $manifest.Package.Identity
    if ($identity.Name -cne $IdentityName -or $identity.Publisher -cne $Publisher -or
        $identity.Version -ne "$PackageVersion.0" -or $identity.ProcessorArchitecture -ne 'x64') {
      throw 'The package manifest does not match the supplied Partner Center identity, version, or architecture.'
    }
    foreach ($asset in @('app/AmarStudy.exe','app/resources/amar-oauth.json','assets/StoreLogo.png')) {
      if (!$zip.GetEntry($asset)) { throw "Missing package file $asset" }
    }
  } finally { $zip.Dispose() }
  Get-FileHash -LiteralPath $packagePath -Algorithm SHA256
} finally { Pop-Location }
