$ErrorActionPreference = "Stop"
$Keytool = Get-Command keytool -ErrorAction SilentlyContinue
if (-not $Keytool) { throw "keytool پیدا نشد؛ JDK را نصب و PATH را تنظیم کنید." }
$Directory = Join-Path $env:USERPROFILE ".android"
New-Item -ItemType Directory -Force -Path $Directory | Out-Null
$Keystore = Join-Path $Directory "android-log-release.jks"
if (Test-Path $Keystore) { throw "Keystore از قبل وجود دارد. برای حفظ امکان آپدیت، آن را بازنویسی نکنید: $Keystore" }
& keytool -genkeypair -v -keystore $Keystore -alias android-log -keyalg RSA -keysize 3072 -validity 10000
if ($LASTEXITCODE -ne 0) { throw "ساخت کلید ناموفق بود." }
Write-Host "Keystore created: $Keystore"
Write-Host "از فایل و رمزها دو نسخه پشتیبان امن تهیه کنید؛ فایل را در Git قرار ندهید."
