param(
    [switch]$SkipSign
)
$ErrorActionPreference = 'Continue'
$sdk = 'D:\DeepSeekWork\_android\sdk'
$jdk = 'D:\DeepSeekWork\_android\jdk\jdk-17.0.21.1+2'
$bt = Join-Path $sdk 'build-tools\35.0.0'
$platform = Join-Path $sdk 'platforms\android-35\android.jar'
$root = 'D:\DeepSeekWork\ONRIFE-Android'
$app = Join-Path $root 'app'
$out = Join-Path $root 'out'
$keystore = Join-Path $root 'onrife-debug.keystore'

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$bt;$env:PATH"

foreach ($tool in @("$bt\aapt2.exe", "$bt\d8.bat", "$bt\zipalign.exe", "$bt\apksigner.bat", $platform)) {
    if (-not (Test-Path $tool)) { throw "missing: $tool" }
}
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force $out, "$out\gen", "$out\classes", "$out\dex" | Out-Null

Write-Host '== aapt2 compile' -ForegroundColor Cyan
& "$bt\aapt2.exe" compile --dir "$app\res" -o "$out\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '== aapt2 link' -ForegroundColor Cyan
& "$bt\aapt2.exe" link -o "$out\base.apk" -I $platform --manifest "$app\AndroidManifest.xml" `
    "$out\res.zip" --java "$out\gen" --min-sdk-version 27 --target-sdk-version 35 `
    --version-code 73 --version-name 1.0 --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '== javac' -ForegroundColor Cyan
$files = @()
$files += (Get-ChildItem -Path "$app\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$files += (Get-ChildItem -Path "$out\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$env:JAVA_TOOL_OPTIONS = "-Duser.language=en -Duser.country=US"
& "$jdk\bin\javac.exe" -encoding UTF-8 --release 8 -nowarn -classpath $platform -d "$out\classes" $files 2>&1 | ForEach-Object { Write-Host $_ }
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '== jar' -ForegroundColor Cyan
& "$jdk\bin\jar.exe" --create --file "$out\classes.jar" -C "$out\classes" . 2>&1 | Out-Null

Write-Host '== d8' -ForegroundColor Cyan
& "$bt\d8.bat" --release --min-api 27 --lib $platform --output "$out\dex" "$out\classes.jar" 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '== package' -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = "$out\base.apk"
$zip = [System.IO.Compression.ZipFile]::Open($apk, [System.IO.Compression.ZipArchiveMode]::Update)

foreach ($dex in (Get-ChildItem "$out\dex" -Filter *.dex)) {
    $entry = $zip.GetEntry($dex.Name)
    if ($entry) { $entry.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $dex.FullName, $dex.Name, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    Write-Host "  + $($dex.Name)"
}

# assets (forward slashes; .bin stored uncompressed)
$assetsRoot = Join-Path $app 'assets'
if (Test-Path $assetsRoot) {
    foreach ($asset in (Get-ChildItem $assetsRoot -Recurse -File)) {
        $rel = $asset.FullName.Substring($assetsRoot.Length + 1) -replace '\\', '/'
        $entryName = 'assets/' + $rel
        $entry = $zip.GetEntry($entryName)
        if ($entry) { $entry.Delete() }
        $level = [System.IO.Compression.CompressionLevel]::Optimal
        if ($asset.Extension -eq '.bin' -or $asset.Extension -eq '.param') { $level = [System.IO.Compression.CompressionLevel]::NoCompression }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $asset.FullName, $entryName, $level) | Out-Null
    }
    Write-Host "  + assets ($((Get-ChildItem $assetsRoot -Recurse -File).Count) files)"
} else {
    Write-Host '  ! assets folder missing' -ForegroundColor Yellow
}

# native libs
$jniRoot = Join-Path $app 'jniLibs'
if (Test-Path $jniRoot) {
    foreach ($so in (Get-ChildItem $jniRoot -Recurse -Filter *.so)) {
        $abi = Split-Path $so.DirectoryName -Leaf
        $entryName = 'lib/' + $abi + '/' + $so.Name
        $entry = $zip.GetEntry($entryName)
        if ($entry) { $entry.Delete() }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $so.FullName, $entryName, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
        Write-Host "  + $entryName"
    }
}
$zip.Dispose()

Write-Host '== zipalign' -ForegroundColor Cyan
& "$bt\zipalign.exe" -f -p 4 $apk "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

if (-not $SkipSign) {
    if (-not (Test-Path $keystore)) {
        Write-Host '== create keystore' -ForegroundColor Cyan
        & "$jdk\bin\keytool.exe" -genkeypair -keystore $keystore -alias onrife -keyalg RSA -keysize 2048 `
            -validity 10000 -storepass onrife123 -keypass onrife123 `
            -dname "CN=ONRIFE, OU=Dev, O=ONRIFE, L=CN, ST=CN, C=CN" 2>&1 | Out-Null
    }
    Write-Host '== sign' -ForegroundColor Cyan
    $final = "$out\ONRIFE-GO-1.0.apk"
    & "$bt\apksigner.bat" sign --ks $keystore --ks-key-alias onrife --ks-pass pass:onrife123 `
        --key-pass pass:onrife123 --out $final "$out\aligned.apk" 2>&1 | Out-Null
    if (-not (Test-Path $final)) { throw 'apksigner failed' }
    & "$bt\apksigner.bat" verify --print-certs $final 2>&1 | Select-Object -First 3 | ForEach-Object { Write-Host $_ }
    & "$bt\aapt2.exe" dump badging $final 2>&1 | Select-String 'package:|application-label|native-code' | ForEach-Object { Write-Host $_.Line }
    "{0:N2} MB -> {1}" -f ((Get-Item $final).Length / 1MB), $final
}
