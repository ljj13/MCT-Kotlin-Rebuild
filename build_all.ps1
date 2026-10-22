<#
.SYNOPSIS
    MCT-Kotlin-Rebuild 统一一键构建、自动签名与校验入口脚本

.DESCRIPTION
    支持 Debug、Release 以及 P18 HCE/Reader 双实验包的一键自动化构建与证书指纹严格校验。
    Release 构建通过 Windows 11 DPAPI 自动安全读取加密凭据，绝不泄露密码，绝不修改 Git Tag。

.PARAMETER Target
    构建目标: All (默认), Release, Debug, P18, Reader, VerifyOnly

.PARAMETER SkipTests
    跳过构建前的单元测试运行 (默认运行)

.PARAMETER Clean
    在构建前执行 gradlew clean
#>

[CmdletBinding()]
param(
    [ValidateSet("All", "Release", "Debug", "P18", "Reader", "VerifyOnly")]
    [string]$Target = "All",

    [switch]$SkipTests,
    [switch]$Clean
)

$ErrorActionPreference = "Stop"

$rootDir = $PSScriptRoot
$mctDir = Join-Path $rootDir "Mifare Classic Tool"
$distDir = Join-Path $rootDir "dist"
$keystorePath = "G:\Environments\Signing\MCT-Kotlin-release.p12"
$keyAlias = "mct-kotlin"
$expectedCertSha256 = "1B5DA72B57859771A75175E64D825472075FC6016AE6C18F1BA5CEDEA4769104"
$secretFile = Join-Path $env:LOCALAPPDATA "MCT-Signing\keystore_secret.dat"

# 1. 检测环境工具
$androidHome = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "G:\Environments\Android\SDK" }
if (-not (Test-Path $androidHome)) {
    Write-Error "未找到 Android SDK 路径，请配置 ANDROID_HOME 环境变量！"
    exit 1
}

$apksigner = Get-ChildItem -Path (Join-Path $androidHome "build-tools") -Filter "apksigner.bat" -Recurse | Select-Object -First 1 -ExpandProperty FullName
if (-not $apksigner -or -not (Test-Path $apksigner)) {
    Write-Error "在 Android SDK 中未找到 apksigner.bat！"
    exit 1
}

$gradlew = Join-Path $mctDir "gradlew.bat"
if (-not (Test-Path $gradlew)) {
    Write-Error "未找到 gradlew.bat: $gradlew"
    exit 1
}

if (-not (Test-Path $distDir)) {
    New-Item -ItemType Directory -Path $distDir -Force | Out-Null
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  MCT-Kotlin-Rebuild 自动化构建与签名系统" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "构建目标 (Target): $Target"
Write-Host "Android SDK:       $androidHome"
Write-Host "apksigner:         $apksigner"
Write-Host ""

# 2. 如果仅执行校验 (VerifyOnly)
if ($Target -eq "VerifyOnly") {
    Write-Host ">>> 执行既有 APK 签名与指纹独立校验..." -ForegroundColor Yellow
    $apks = Get-ChildItem -Path $rootDir -Filter "*.apk" -File
    if ($apks.Count -eq 0) {
        $apks = Get-ChildItem -Path $distDir -Filter "*.apk" -File -ErrorAction SilentlyContinue
    }
    if ($apks.Count -eq 0) {
        Write-Warning "未找到任何待校验的 APK 文件。"
        exit 0
    }

    foreach ($apk in $apks) {
        Write-Host "------------------------------------------------------------"
        Write-Host "校验文件: $($apk.Name) ($($apk.Length) 字节)" -ForegroundColor Cyan
        $hash = (Get-FileHash -Path $apk.FullName -Algorithm SHA256).Hash.ToUpper()
        Write-Host "SHA-256:  $hash"
        $verify = & $apksigner verify --verbose --print-certs "$($apk.FullName)" 2>&1
        $signerMatch = [regex]::Match($verify -join "`n", "Signer #1 certificate DN:\s*(.+)")
        $fpMatch = [regex]::Match($verify -join "`n", "Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)")
        if ($signerMatch.Success) {
            Write-Host "证书所有者: $($signerMatch.Groups[1].Value.Trim())"
        }
        if ($fpMatch.Success) {
            $fp = $fpMatch.Groups[1].Value.Trim().ToUpper()
            Write-Host "证书指纹:   $fp"
            if ($fp -eq $expectedCertSha256) {
                Write-Host "签名状态:   [MATCH] 官方正式签名严格匹配！" -ForegroundColor Green
            } else {
                Write-Host "签名状态:   [DEBUG] 调试开发签名 (非正式版)" -ForegroundColor Yellow
            }
        } else {
            Write-Host "签名状态:   未检测到签名或验证异常" -ForegroundColor Red
        }
    }
    exit 0
}

# 3. 凭据获取 (针对 Release 与 All)
$releasePassword = $null
if ($Target -in @("All", "Release")) {
    if (Test-Path $secretFile) {
        try {
            $encBytes = [System.IO.File]::ReadAllBytes($secretFile)
            $decBytes = [System.Security.Cryptography.ProtectedData]::Unprotect(
                $encBytes,
                $null,
                [System.Security.Cryptography.DataProtectionScope]::CurrentUser
            )
            $releasePassword = [System.Text.Encoding]::UTF8.GetString($decBytes)
            [Array]::Clear($decBytes, 0, $decBytes.Length)
            Write-Host "[凭据] 已通过 Windows DPAPI 自动解锁本地 Release 签名凭据。" -ForegroundColor Green
        } catch {
            Write-Error "读取或解密 DPAPI 凭据失败: $_"
            exit 1
        }
    } elseif ($env:MCT_KEYSTORE_PASSWORD) {
        $releasePassword = $env:MCT_KEYSTORE_PASSWORD
        Write-Host "[凭据] 使用当前环境变量中的 MCT_KEYSTORE_PASSWORD。" -ForegroundColor Green
    } else {
        Write-Host ""
        Write-Host "************************************************************" -ForegroundColor Red
        Write-Host " [错误] 未检测到本地 Release 签名凭据！" -ForegroundColor Red
        Write-Host " 为保障正式发布安全，缺少凭据时严禁回退到 Debug 签名发布。" -ForegroundColor Red
        Write-Host " 请在本地终端先执行一次安全初始化：" -ForegroundColor Yellow
        Write-Host "     .\setup_signing_credentials.ps1" -ForegroundColor Yellow
        Write-Host " 完成后重新运行本构建脚本即可全自动签名。" -ForegroundColor Yellow
        Write-Host "************************************************************" -ForegroundColor Red
        Write-Host ""
        exit 1
    }

    if (-not (Test-Path $keystorePath)) {
        Write-Error "Release Keystore 文件不存在: $keystorePath"
        exit 1
    }
}

# 4. 执行测试与清理
Push-Location $mctDir
try {
    if ($Clean) {
        Write-Host ">>> 执行工程清理 (clean)..." -ForegroundColor Yellow
        & $gradlew clean
    }

    if (-not $SkipTests) {
        Write-Host ">>> 运行全工程自动化单元测试套件..." -ForegroundColor Yellow
        & $gradlew testDebugUnitTest
        if ($LASTEXITCODE -ne 0) {
            Write-Error "单元测试失败！构建中断。"
            exit 1
        }
        Write-Host "单元测试全部 PASS！" -ForegroundColor Green
    }

    # 5. 执行具体构建任务
    $builtArtifacts = @()

    # 5.1 构建并签名 Release 正式版 APK
    if ($Target -in @("All", "Release")) {
        Write-Host ">>> 构建正式版 Release APK 并自动签名..." -ForegroundColor Yellow
        $env:MCT_KEYSTORE_PATH = $keystorePath
        $env:MCT_KEYSTORE_PASSWORD = $releasePassword
        $env:MCT_KEY_ALIAS = $keyAlias

        try {
            & $gradlew :app:assembleRelease
            if ($LASTEXITCODE -ne 0) {
                Write-Error ":app:assembleRelease 构建失败！"
                exit 1
            }
        } finally {
            # 立即清理环境变量，不在内存或子进程中驻留
            Remove-Item env:MCT_KEYSTORE_PASSWORD -ErrorAction SilentlyContinue
            $releasePassword = $null
        }

        # 检查生成物与签名
        $gradleReleaseApk = Join-Path $mctDir "app\build\outputs\apk\release\app-release.apk"
        $gradleUnsignedApk = Join-Path $mctDir "app\build\outputs\apk\release\app-release-unsigned.apk"
        $targetReleaseApk = Join-Path $rootDir "MCT-Kotlin-v1.0.0.apk"
        $targetDistReleaseApk = Join-Path $distDir "MCT-Kotlin-v1.0.0.apk"

        if (Test-Path $gradleReleaseApk) {
            Copy-Item $gradleReleaseApk -Destination $targetReleaseApk -Force
            Copy-Item $gradleReleaseApk -Destination $targetDistReleaseApk -Force
        } elseif (Test-Path $gradleUnsignedApk) {
            Write-Host ">>> 检测到未签名 Release 包，使用 apksigner 执行 V1+V2 独立签名..." -ForegroundColor Yellow
            $env:MCT_KEYSTORE_PASS = $releasePassword
            try {
                & $apksigner sign --ks "$keystorePath" --ks-type "PKCS12" --ks-key-alias "$keyAlias" --ks-pass env:MCT_KEYSTORE_PASS --in "$gradleUnsignedApk" --out "$targetReleaseApk" --v1-signing-enabled true --v2-signing-enabled true
                if ($LASTEXITCODE -ne 0) {
                    Write-Error "apksigner 独立签名失败！"
                    exit 1
                }
                Copy-Item $targetReleaseApk -Destination $targetDistReleaseApk -Force
            } finally {
                Remove-Item env:MCT_KEYSTORE_PASS -ErrorAction SilentlyContinue
            }
        } else {
            Write-Error "未能找到 Gradle 产出的 Release APK (app-release.apk 或 app-release-unsigned.apk)！"
            exit 1
        }

        # 强制调用 apksigner 独立验证证书指纹
        Write-Host ">>> 调用 apksigner 严格校验 Release APK 签名与证书指纹..." -ForegroundColor Yellow
        $verifyOut = & $apksigner verify --verbose --print-certs "$targetReleaseApk" 2>&1
        $matchFp = [regex]::Match($verifyOut -join "`n", "Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)")
        if (-not $matchFp.Success) {
            Remove-Item $targetReleaseApk -Force -ErrorAction SilentlyContinue
            Remove-Item $targetDistReleaseApk -Force -ErrorAction SilentlyContinue
            Write-Error "apksigner 校验失败！APK 未包含有效签名。"
            exit 1
        }

        $actualFp = $matchFp.Groups[1].Value.Trim().ToUpper()
        if ($actualFp -ne $expectedCertSha256) {
            Remove-Item $targetReleaseApk -Force -ErrorAction SilentlyContinue
            Remove-Item $targetDistReleaseApk -Force -ErrorAction SilentlyContinue
            Write-Error "签名证书指纹不匹配！预期: $expectedCertSha256, 实际: $actualFp。已销毁不安全产物！"
            exit 1
        }
        Write-Host "Release 签名与证书指纹验证严格通过！" -ForegroundColor Green

        $builtArtifacts += @{
            Name = "MCT-Kotlin-v1.0.0.apk"
            Path = $targetReleaseApk
            Type = "Official Release (PKCS12 Signed)"
            Cert = "1B:5D:A7:2B:57:85:97:71:A7:51:75:E6:4D:82:54:72:07:5F:C6:01:6A:E6:C1:8F:1B:A5:CE:DE:A4:76:91:04"
        }
    }

    # 5.2 构建 Debug 变体 APK
    if ($Target -in @("All", "Debug")) {
        Write-Host ">>> 构建主应用 Debug 变体 APK..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            Write-Error ":app:assembleDebug 构建失败！"
            exit 1
        }
        $appDebugApk = Join-Path $mctDir "app\build\outputs\apk\debug\app-debug.apk"
        $targetDebugApk = Join-Path $distDir "MCT-Kotlin-debug.apk"
        Copy-Item $appDebugApk -Destination $targetDebugApk -Force

        $builtArtifacts += @{
            Name = "MCT-Kotlin-debug.apk"
            Path = $targetDebugApk
            Type = "Debug Variant (Android Debug Key)"
            Cert = "404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772"
        }
    }

    # 5.3 构建 P18 HCE 模拟端与 Reader 读卡端双 APK
    if ($Target -in @("All", "P18")) {
        Write-Host ">>> 构建 P18 HCE 模拟端与 Reader 读卡端双实验 APK..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug :reader:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            Write-Error "P18 双 APK 构建失败！"
            exit 1
        }

        $hceDebugApk = Join-Path $mctDir "app\build\outputs\apk\debug\app-debug.apk"
        $readerDebugApk = Join-Path $mctDir "reader\build\outputs\apk\debug\reader-debug.apk"

        $targetHceApk = Join-Path $rootDir "MCT-HCE-P18.3-debug.apk"
        $targetDistHceApk = Join-Path $distDir "MCT-HCE-P18.3-debug.apk"
        $targetReaderApk = Join-Path $rootDir "MCT-HCE-Reader-P18.3-debug.apk"
        $targetDistReaderApk = Join-Path $distDir "MCT-HCE-Reader-P18.3-debug.apk"

        Copy-Item $hceDebugApk -Destination $targetHceApk -Force
        Copy-Item $hceDebugApk -Destination $targetDistHceApk -Force
        Copy-Item $readerDebugApk -Destination $targetReaderApk -Force
        Copy-Item $readerDebugApk -Destination $targetDistReaderApk -Force

        $builtArtifacts += @{
            Name = "MCT-HCE-P18.3-debug.apk"
            Path = $targetHceApk
            Type = "HCE Emulator (Android Debug Key)"
            Cert = "404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772"
        }
        $builtArtifacts += @{
            Name = "MCT-HCE-Reader-P18.3-debug.apk"
            Path = $targetReaderApk
            Type = "HCE Reader (Android Debug Key)"
            Cert = "404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772"
        }
    }

    # 5.4 仅构建 Reader 读卡端
    if ($Target -eq "Reader") {
        Write-Host ">>> 仅构建 Reader 读卡端实验 APK..." -ForegroundColor Yellow
        & $gradlew :reader:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            Write-Error ":reader:assembleDebug 构建失败！"
            exit 1
        }
        $readerDebugApk = Join-Path $mctDir "reader\build\outputs\apk\debug\reader-debug.apk"
        $targetReaderApk = Join-Path $rootDir "MCT-HCE-Reader-P18.3-debug.apk"
        $targetDistReaderApk = Join-Path $distDir "MCT-HCE-Reader-P18.3-debug.apk"

        Copy-Item $readerDebugApk -Destination $targetReaderApk -Force
        Copy-Item $readerDebugApk -Destination $targetDistReaderApk -Force

        $builtArtifacts += @{
            Name = "MCT-HCE-Reader-P18.3-debug.apk"
            Path = $targetReaderApk
            Type = "HCE Reader (Android Debug Key)"
            Cert = "404ed14700fcba044f43e0b561fb5f0b54960a925b38d2dfb802a8506b1e5772"
        }
    }

} finally {
    Pop-Location
}

# 6. 生成 SHA256 校验和清单
Write-Host ">>> 生成并更新 SHA256SUMS.txt..." -ForegroundColor Yellow
$sumsLines = @()
$sumsLines += "# MCT-Kotlin-Rebuild Checksums Manifest"
$sumsLines += "# Generated: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss K')"
$sumsLines += ""

$summaryRows = @()

foreach ($art in $builtArtifacts) {
    $fItem = Get-Item $art.Path
    $fHash = (Get-FileHash -Path $art.Path -Algorithm SHA256).Hash.ToUpper()
    $sumsLines += "$fHash  $($art.Name)"
    $summaryRows += [PSCustomObject]@{
        Name     = $art.Name
        Size     = "$([math]::Round($fItem.Length / 1MB, 2)) MB ($($fItem.Length) B)"
        SHA256   = $fHash
        Type     = $art.Type
    }
}

$sumsContent = $sumsLines -join "`n"
Set-Content -Path (Join-Path $rootDir "SHA256SUMS.txt") -Value $sumsContent -Encoding UTF8
Set-Content -Path (Join-Path $distDir "SHA256SUMS.txt") -Value $sumsContent -Encoding UTF8

# 7. 打印最终构建汇总表格
Write-Host ""
Write-Host "==========================================================================================" -ForegroundColor Green
Write-Host "  MCT 构建与签名完成汇总 (Target: $Target)" -ForegroundColor Green
Write-Host "==========================================================================================" -ForegroundColor Green
$summaryRows | Format-Table -AutoSize
Write-Host "校验和文件已更新: SHA256SUMS.txt" -ForegroundColor Green
Write-Host "所有构建产物保存在工程根目录及 dist/ 目录下。" -ForegroundColor Green
Write-Host "==========================================================================================" -ForegroundColor Green
