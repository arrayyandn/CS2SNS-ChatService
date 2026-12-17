# Windows only. Keep the password available just while the supplied commands run.
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [scriptblock] $Command,
    [switch] $Generate
)

$ErrorActionPreference = 'Stop'
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'This script requires Windows Data Protection (DPAPI).'
}

$certs = Join-Path (Split-Path -Parent $PSScriptRoot) 'certs'
$file = Join-Path $certs 'keystore-password.dpapi'
if ($Generate) {
    if (Test-Path -LiteralPath (Join-Path $certs 'server.p12')) {
        throw 'A keystore already exists. Use its original password.'
    }
    [void][IO.Directory]::CreateDirectory($certs)
    $bytes = New-Object byte[] 32
    $secret = $null
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
        $secret = ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
        ConvertFrom-SecureString $secret | Out-File -LiteralPath $file -Encoding Ascii -NoClobber
    } finally {
        $rng.Dispose()
        [Array]::Clear($bytes, 0, $bytes.Length)
        if ($secret) { $secret.Dispose() }
    }
}

if (!(Test-Path -LiteralPath $file)) {
    throw 'No saved password. Use -Generate only when setting up a new keystore.'
}
$saved = ConvertTo-SecureString (Get-Content -LiteralPath $file)
$previous = $env:CHAT_KEYSTORE_PASSWORD
try {
    $env:CHAT_KEYSTORE_PASSWORD = [Net.NetworkCredential]::new('', $saved).Password
    & $Command
} finally {
    $env:CHAT_KEYSTORE_PASSWORD = $previous
    $saved.Dispose()
}
