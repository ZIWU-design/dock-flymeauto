$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$proj = Split-Path -Parent $here
$src  = Join-Path $proj 'source'

$ws = 'C:\Users\ZIWU\AppData\Local\Doubao\User Data\Default\.doubao\agent_mode\workspace\.sessions\38459272820608514\agents\m_0cwGypclLgS'
$jdk = "$ws\tools\jdk\jdk-17.0.21.1+2"
$bt  = "$ws\tools\buildtools\android-13"
$plat = "$ws\tools\platform\android-13\android.jar"

$stage = "$ws\stage"
$out = "$ws\stage\out"
if (Test-Path $stage) { Remove-Item -LiteralPath $stage -Recurse -Force }
New-Item -ItemType Directory -Force -Path $stage, $out, "$out\classes", "$out\dex" | Out-Null

Copy-Item -LiteralPath "$src\AndroidManifest.xml" -Destination $stage
Copy-Item -LiteralPath "$src\res" -Destination $stage -Recurse
Copy-Item -LiteralPath "$src\src" -Destination $stage -Recurse

$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"

Write-Output '[1/6] aapt2 compile'
& "$bt\aapt2.exe" compile --dir "$stage\res" -o "$out\res.zip"
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Output '[2/6] aapt2 link'
& "$bt\aapt2.exe" link -o "$out\base.apk" -I "$plat" --manifest "$stage\AndroidManifest.xml" -R "$out\res.zip" --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Output '[3/6] javac'
$javaFiles = Get-ChildItem "$stage\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& "$jdk\bin\javac.exe" -source 8 -target 8 -encoding UTF-8 -nowarn -cp "$plat" -d "$out\classes" $javaFiles
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Output '[4/6] d8'
$classFiles = Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& "$jdk\bin\java.exe" -Xmx1024M -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --lib "$plat" --min-api 28 --output "$out\dex" $classFiles
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Output '[5/6] assemble + zipalign'
& python "$here\assemble.py" "$out\base.apk" "$out\dex\classes.dex" (Join-Path $proj 'assets') "$out\unsigned.apk"
if ($LASTEXITCODE -ne 0) { throw 'assemble failed' }
& "$bt\zipalign.exe" -f -p 4 "$out\unsigned.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Output '[6/6] apksigner'
$ks = Join-Path $here 'dock.keystore'
if (-not (Test-Path $ks)) {
    & "$jdk\bin\keytool.exe" -genkeypair -keystore $ks -alias dock -keyalg RSA -keysize 2048 `
        -validity 10000 -storepass dock123456 -keypass dock123456 `
        -dname 'CN=DOCK, O=DOCK, C=CN'
}
& "$jdk\bin\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks $ks --ks-pass pass:dock123456 --key-pass pass:dock123456 `
    --min-sdk-version 28 --v1-signing-enabled true --v2-signing-enabled true `
    --out "$out\signed.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

& "$jdk\bin\java.exe" -jar "$bt\lib\apksigner.jar" verify --print-certs "$out\signed.apk"

$finalName = Join-Path $proj 'DOCK底栏美化_v1.2.2.apk'
Copy-Item -LiteralPath "$out\signed.apk" -Destination $finalName -Force
'OK -> {0} ({1:N2} MB)' -f $finalName, ((Get-Item $finalName).Length / 1MB)
