<#
.SYNOPSIS
    MCT-Kotlin-Rebuild 自动化构建、自动签名与安全校验系统 (P1.1 安全收口版)

.DESCRIPTION
    支持 Debug、P18 双实验包 (HCE + Reader)、Release 生产签名及 TestSign 独立签名链路验证。
    默认采用安全开发模式 (-Target P18)，不默认解锁 Release 签名私钥。
    正式 Release 签名要求显式指定，并实施分支白名单、Manifest 实验组件过滤与包名版本强校验。
    构建产物与发布产物严格分目录存储，保护根目录 v1.0.0 正式包与 SHA256SUMS.txt 不可变。

.PARAMETER Target
    构建目标: P18 (默认安全开发目标), Debug, Release, Reader, All, TestSign, VerifyOnly

.PARAMETER SkipTests
    跳过构建前的单元测试运行 (默认运行)

.PARAMETER Clean
    在构建前执行 gradlew clean

.PARAMETER AllowExperimentalRelease
    [危险] 强制允许从非主干实验分支构建 Release 包 (默认严格拦截)
#>

[CmdletBinding()]
param(
    [ValidateSet("P18", "Debug", "Release", "Reader", "All", "TestSign", "VerifyOnly")]
    [string]$Target = "P18",

    [switch]$SkipTests,
    [switch]$Clean,
    [switch]$AllowExperimentalRelease
)

$ErrorActionPreference = "Stop"

# 从 app/build.gradle 读取 versionName，保证产物名与版本号单一来源
function Get-ReleaseVersionName {
    $gradleFile = Join-Path (Join-Path $PSScriptRoot "Mifare Classic Tool") "app\build.gradle"
    $m = Select-String -Path $gradleFile -Pattern "versionName\s+['`"]([^'`"]+)['`"]" | Select-Object -First 1
    if (-not $m) { throw "无法从 app/build.gradle 解析 versionName" }
    return $m.Matches[0].Groups[1].Value
}

$rootDir = $PSScriptRoot
$mctDir = Join-Path $rootDir "Mifare Classic Tool"
$distDir = Join-Path $rootDir "dist"

$distReleaseDir = Join-Path $distDir "release"
$distExpDir     = Join-Path $distDir "experimental"
$distDebugDir   = Join-Path $distDir "debug"
$distTestSignDir = Join-Path $distDir "test-sign"

$keystorePath = "G:\Environments\Signing\MCT-Kotlin-release.p12"
$keyAlias = "mct-kotlin"
$expectedCertSha256 = "1B5DA72B57859771A75175E64D825472075FC6016AE6C18F1BA5CEDEA4769104"
$secretFile = Join-Path $env:LOCALAPPDATA "MCT-Signing\keystore_secret.dat"

# 1. 检测环境工具与路径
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

foreach ($d in @($distDir, $distReleaseDir, $distExpDir, $distDebugDir, $distTestSignDir)) {
    if (-not (Test-Path $d)) { New-Item -ItemType Directory -Path $d -Force | Out-Null }
}

Write-Host "================================================================================" -ForegroundColor Cyan
Write-Host "  MCT-Kotlin-Rebuild 自动化构建与签名系统 (P1.1 安全收口版)" -ForegroundColor Cyan
Write-Host "================================================================================" -ForegroundColor Cyan
Write-Host "构建目标 (Target): $Target"
Write-Host "Android SDK:       $androidHome"
Write-Host "apksigner:         $apksigner"
Write-Host ""

# 2. 如果仅执行签名指纹独立校验 (VerifyOnly)
if ($Target -eq "VerifyOnly") {
    Write-Host ">>> 执行已有 APK 签名与证书指纹全面校验..." -ForegroundColor Yellow
    $allApks = Get-ChildItem -Path $distDir -Filter "*.apk" -Recurse -File -ErrorAction SilentlyContinue
    $rootApks = Get-ChildItem -Path $rootDir -Filter "*.apk" -File -ErrorAction SilentlyContinue
    $candidateApks = @($allApks) + @($rootApks) | Sort-Object FullName -Unique

    if ($candidateApks.Count -eq 0) {
        Write-Warning "未找到任何待校验的 APK 文件。"
        exit 0
    }

    foreach ($apk in $candidateApks) {
        Write-Host "--------------------------------------------------------------------------------"
        Write-Host "校验文件: $($apk.Name) ($($apk.Length) 字节)" -ForegroundColor Cyan
        Write-Host "文件路径: $($apk.FullName)"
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
                Write-Host "签名状态:   [MATCH] 官方发布密钥严格匹配！" -ForegroundColor Green
            } else {
                Write-Host "签名状态:   [DEBUG] 调试开发签名 (非正式版)" -ForegroundColor Yellow
            }
        } else {
            Write-Host "签名状态:   [UNSIGNED/ERROR] 未检测到签名或验证异常" -ForegroundColor Red
        }
    }
    exit 0
}

# 3. 正式 Release 生产安全检查 (针对 Release 与 All)
if ($Target -in @("Release", "All")) {
    $currentBranch = (git rev-parse --abbrev-ref HEAD 2>$null).Trim()
    $isReleaseBranch = ($currentBranch -eq "master") -or ($currentBranch -like "release/*") -or ($currentBranch -like "hotfix/*")

    if (-not $isReleaseBranch -and -not $AllowExperimentalRelease) {
        Write-Host ""
        Write-Host "********************************************************************************" -ForegroundColor Red
        Write-Host " [安全拦截] 严禁从研发/实验分支 ($currentBranch) 签发生产 Release 包！" -ForegroundColor Red
        Write-Host " 正式 Release 签名仅允许在经过全面代码审计的主干/发布基线 (master 或 release/*) 上执行。" -ForegroundColor Red
        Write-Host " 当前分支包含实验性代码 (P18 HCE 实验室 / Reader 测试端)。" -ForegroundColor Red
        Write-Host " 如需验证自动签名流水线，请使用测试验证目标:" -ForegroundColor Yellow
        Write-Host "     .\build_all.ps1 -Target TestSign" -ForegroundColor Yellow
        Write-Host "********************************************************************************" -ForegroundColor Red
        Write-Host ""
        exit 1
    }

    # 检查实验性组件是否混入 Release Manifest
    $manifestPath = Join-Path $mctDir "app\src\main\AndroidManifest.xml"
    $releaseManifestPath = Join-Path $mctDir "app\src\release\AndroidManifest.xml"
    if (Test-Path $manifestPath) {
        $manifestText = Get-Content $manifestPath -Raw
        $releaseOverlay = if (Test-Path $releaseManifestPath) { Get-Content $releaseManifestPath -Raw } else { "" }
        $overlayRemovesHce = ($releaseOverlay -match "HceEmulationService") -and ($releaseOverlay -match 'tools:node="remove"') -and ($releaseOverlay -match "HceActivity")
        if ($manifestText -match "HceEmulationService" -and -not $overlayRemovesHce -and -not $AllowExperimentalRelease) {
            Write-Host ""
            Write-Host "********************************************************************************" -ForegroundColor Red
            Write-Host " [安全拦截] 检测到主应用 Manifest 中存在实验组件声明 (HceEmulationService)！" -ForegroundColor Red
            Write-Host " 生产 Release 包绝对不允许包含未正式收口的 HCE 实验服务。" -ForegroundColor Red
            Write-Host " 如需验证自动签名，请使用测试目标: .\build_all.ps1 -Target TestSign" -ForegroundColor Yellow
            Write-Host "********************************************************************************" -ForegroundColor Red
            Write-Host ""
            exit 1
        }
    }
}

# 4. 获取签名凭据 (仅在需要私钥的 Target: Release, All, TestSign 时读取)
$releasePassword = $null
if ($Target -in @("Release", "All", "TestSign")) {
    # Windows PowerShell 5.1 默认不加载该程序集，pwsh 7 无需但重复加载无害
    Add-Type -AssemblyName System.Security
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
            Write-Host "[凭据] 已通过 Windows DPAPI 安全载入本地签名凭据。" -ForegroundColor Green
        } catch {
            Write-Error "DPAPI 解密本地凭据失败: $_"
            exit 1
        }
    } elseif ($env:MCT_KEYSTORE_PASSWORD) {
        $releasePassword = $env:MCT_KEYSTORE_PASSWORD
        Write-Host "[凭据] 使用当前会话临时环境变量 MCT_KEYSTORE_PASSWORD。" -ForegroundColor Green
    } else {
        Write-Host ""
        Write-Host "********************************************************************************" -ForegroundColor Red
        Write-Host " [错误] 未检测到本地签名凭据！" -ForegroundColor Red
        Write-Host " 缺少签名私钥凭据时，系统严禁静默回退到 Debug 签名发布。" -ForegroundColor Red
        Write-Host " 请在本地终端运行安全录入工具完成首次初始化：" -ForegroundColor Yellow
        Write-Host "     .\setup_signing_credentials.ps1" -ForegroundColor Yellow
        Write-Host "********************************************************************************" -ForegroundColor Red
        Write-Host ""
        exit 1
    }

    if (-not (Test-Path $keystorePath)) {
        Write-Error "签名 Keystore 文件不存在: $keystorePath"
        exit 1
    }
}

# 5. 执行测试与编译构建
Push-Location $mctDir
try {
    if ($Clean) {
        Write-Host ">>> 执行 Gradle 工程清理 (clean)..." -ForegroundColor Yellow
        & $gradlew clean
    }

    if (-not $SkipTests) {
        Write-Host ">>> 运行全工程自动化单元测试套件..." -ForegroundColor Yellow
        & $gradlew testDebugUnitTest
        if ($LASTEXITCODE -ne 0) {
            Write-Error "单元测试失败！构建中断。"
            exit 1
        }
        Write-Host "全量单元测试通过！" -ForegroundColor Green
    }

    $builtArtifacts = @()

    # -------------------------------------------------------------------------
    # 5.1 生产 Release 正式包构建与签名 (受分支安全门禁保护)
    # -------------------------------------------------------------------------
    if ($Target -in @("Release", "All")) {
        Write-Host ">>> 构建正式版 Release APK 并自动签名 (使用 --no-daemon)..." -ForegroundColor Yellow
        $env:MCT_KEYSTORE_PATH = $keystorePath
        $env:MCT_KEYSTORE_PASSWORD = $releasePassword
        $env:MCT_KEY_ALIAS = $keyAlias
        $env:MCT_REQUIRE_SIGNING = "true"

        try {
            & $gradlew :app:assembleRelease --no-daemon
            if ($LASTEXITCODE -ne 0) {
                Write-Error ":app:assembleRelease 构建失败！"
                exit 1
            }
        } finally {
            Remove-Item env:MCT_KEYSTORE_PASSWORD -ErrorAction SilentlyContinue
            Remove-Item env:MCT_REQUIRE_SIGNING -ErrorAction SilentlyContinue
            [System.Environment]::SetEnvironmentVariable("MCT_KEYSTORE_PASSWORD", $null, "Process")
            [System.Environment]::SetEnvironmentVariable("MCT_REQUIRE_SIGNING", $null, "Process")
            & $gradlew --stop | Out-Null
        }

        # 合并清单校验：正式包必须已剔除 HCE 实验组件（app/src/release 覆盖生效）
        $mergedCandidates = Get-ChildItem -Path (Join-Path $mctDir "app\build\intermediates") -Recurse -Filter "AndroidManifest.xml" -ErrorAction SilentlyContinue |
            Where-Object { $_.FullName -match "merged_manifest" -and $_.FullName -match "release" } |
            Sort-Object LastWriteTime -Descending
        if (-not $mergedCandidates) {
            Write-Error "未能定位 Release 合并清单，无法校验实验组件是否已剔除，构建终止。"
            exit 1
        }
        $mergedText = Get-Content $mergedCandidates[0].FullName -Raw
        # 注释会被清单合并器原样复制到产物，先剥离 XML 注释再匹配真实组件声明
        $mergedText = [regex]::Replace($mergedText, '<!--.*?-->', '', [System.Text.RegularExpressions.RegexOptions]::Singleline)
        if ($mergedText -match "HOST_APDU_SERVICE" -or $mergedText -match "HceEmulationService") {
            Write-Error "合并清单仍包含 HCE 实验组件 ($($mergedCandidates[0].FullName))，已终止发布。"
            exit 1
        }
        Write-Host ">>> 合并清单校验通过：无 HOST_APDU_SERVICE / HceEmulationService" -ForegroundColor Green

        $gradleReleaseApk = Join-Path $mctDir "app\build\outputs\apk\release\app-release.apk"
        $releaseVersion = Get-ReleaseVersionName
        $targetReleaseApk = Join-Path $distReleaseDir "MCT-Kotlin-v$releaseVersion.apk"

        if (-not (Test-Path $gradleReleaseApk)) {
            Write-Error "未能找到 Gradle 产出的 Release APK (app-release.apk)！"
            exit 1
        }

        Copy-Item $gradleReleaseApk -Destination $targetReleaseApk -Force

        # 严格校验证书指纹
        Write-Host ">>> 严格核验证书指纹 (apksigner verify)..." -ForegroundColor Yellow
        $verifyOut = & $apksigner verify --verbose --print-certs "$targetReleaseApk" 2>&1
        $matchFp = [regex]::Match($verifyOut -join "`n", "Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)")
        if (-not $matchFp.Success -or $matchFp.Groups[1].Value.Trim().ToUpper() -ne $expectedCertSha256) {
            Remove-Item $targetReleaseApk -Force -ErrorAction SilentlyContinue
            Write-Error "证书指纹校验失败！预期: $expectedCertSha256。已销毁不安全产物！"
            exit 1
        }
        Write-Host "Release 官方证书指纹验证严格通过！" -ForegroundColor Green

        $builtArtifacts += [PSCustomObject]@{
            Name = "MCT-Kotlin-v$releaseVersion.apk"
            Path = $targetReleaseApk
            Type = "Official Release (PKCS12 Signed)"
            TargetDir = $distReleaseDir
        }
    }

    # -------------------------------------------------------------------------
    # 5.2 TestSign: 独立验证自动签名完整链路 (使用独立轻量验证模块 :verifier)
    # -------------------------------------------------------------------------
    if ($Target -eq "TestSign") {
        Write-Host ">>> 构建独立签名验证产物 (:verifier, 严禁触碰生产包名与实验代码)..." -ForegroundColor Yellow
        
        try {
            & $gradlew :verifier:assembleRelease --no-daemon
            if ($LASTEXITCODE -ne 0) {
                Write-Error ":verifier:assembleRelease 编译失败！"
                exit 1
            }
        } finally {
            & $gradlew --stop | Out-Null
        }

        $unsignedVerifierApk = Join-Path $mctDir "verifier\build\outputs\apk\release\verifier-release-unsigned.apk"
        $verificationApk = Join-Path $distTestSignDir "MCT-Signing-Verification.apk"

        if (-not (Test-Path $unsignedVerifierApk)) {
            Write-Error "未能找到 verifier 产出的待签名验证包！"
            exit 1
        }

        Write-Host ">>> 使用 Release 密钥执行独立验证包 V1+V2 签名 (apksigner)..." -ForegroundColor Yellow
        $env:MCT_SIGNING_PASS = $releasePassword
        try {
            & $apksigner sign --ks "$keystorePath" --ks-type "PKCS12" --ks-key-alias "$keyAlias" --ks-pass env:MCT_SIGNING_PASS --in "$unsignedVerifierApk" --out "$verificationApk" --v1-signing-enabled true --v2-signing-enabled true
            if ($LASTEXITCODE -ne 0) {
                Write-Error "apksigner 独立签名失败！"
                exit 1
            }
        } finally {
            Remove-Item env:MCT_SIGNING_PASS -ErrorAction SilentlyContinue
            [System.Environment]::SetEnvironmentVariable("MCT_SIGNING_PASS", $null, "Process")
        }

        # 严格验证 apksigner 指纹
        Write-Host ">>> 调用 apksigner 严格校验独立验证包证书指纹..." -ForegroundColor Yellow
        $verifyOut = & $apksigner verify --verbose --print-certs "$verificationApk" 2>&1
        $matchFp = [regex]::Match($verifyOut -join "`n", "Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]+)")
        if (-not $matchFp.Success -or $matchFp.Groups[1].Value.Trim().ToUpper() -ne $expectedCertSha256) {
            Remove-Item $verificationApk -Force -ErrorAction SilentlyContinue
            Write-Error "TestSign 签名指纹不匹配！预期: $expectedCertSha256"
            exit 1
        }
        Write-Host "[验证成功] 独立验证包 (de.syss.mct.signing.verifier) 成功完成 DPAPI 解锁、Release 签名与指纹比对！" -ForegroundColor Green

        $builtArtifacts += [PSCustomObject]@{
            Name = "MCT-Signing-Verification.apk"
            Path = $verificationApk
            Type = "Signing Verification (PKCS12 Signed - Isolated de.syss.mct.signing.verifier)"
            TargetDir = $distTestSignDir
        }
    }

    # -------------------------------------------------------------------------
    # 5.3 构建主应用 Debug 变体 APK
    # -------------------------------------------------------------------------
    if ($Target -in @("Debug", "All")) {
        Write-Host ">>> 构建主应用 Debug 变体 APK (开发测试专用)..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            Write-Error ":app:assembleDebug 构建失败！"
            exit 1
        }
        $appDebugApk = Join-Path $mctDir "app\build\outputs\apk\debug\app-debug.apk"
        $targetDebugApk = Join-Path $distDebugDir "MCT-Kotlin-debug.apk"
        Copy-Item $appDebugApk -Destination $targetDebugApk -Force

        $builtArtifacts += [PSCustomObject]@{
            Name = "MCT-Kotlin-debug.apk"
            Path = $targetDebugApk
            Type = "Debug Variant (Android Debug Key)"
            TargetDir = $distDebugDir
        }
    }

    # -------------------------------------------------------------------------
    # 5.4 构建 P18 HCE 模拟端与 Reader 读卡端双实验 APK (默认安全目标)
    # -------------------------------------------------------------------------
    if ($Target -in @("P18", "All")) {
        Write-Host ">>> 构建 P18 HCE 模拟端与 Reader 读卡端双实验 APK..." -ForegroundColor Yellow
        & $gradlew :app:assembleDebug :reader:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            Write-Error "P18 双 APK 构建失败！"
            exit 1
        }

        $hceDebugApk = Join-Path $mctDir "app\build\outputs\apk\debug\app-debug.apk"
        $readerDebugApk = Join-Path $mctDir "reader\build\outputs\apk\debug\reader-debug.apk"

        $targetHceApk = Join-Path $distExpDir "MCT-HCE-P18.3-debug.apk"
        $targetReaderApk = Join-Path $distExpDir "MCT-HCE-Reader-P18.3-debug.apk"

        Copy-Item $hceDebugApk -Destination $targetHceApk -Force
        Copy-Item $readerDebugApk -Destination $targetReaderApk -Force

        # 同时同步至根目录供便捷获取
        Copy-Item $targetHceApk -Destination (Join-Path $rootDir "MCT-HCE-P18.3-debug.apk") -Force
        Copy-Item $targetReaderApk -Destination (Join-Path $rootDir "MCT-HCE-Reader-P18.3-debug.apk") -Force

        $builtArtifacts += [PSCustomObject]@{
            Name = "MCT-HCE-P18.3-debug.apk"
            Path = $targetHceApk
            Type = "HCE Emulator (Android Debug Key)"
            TargetDir = $distExpDir
        }
        $builtArtifacts += [PSCustomObject]@{
            Name = "MCT-HCE-Reader-P18.3-debug.apk"
            Path = $targetReaderApk
            Type = "HCE Reader (Android Debug Key)"
            TargetDir = $distExpDir
        }
    }

    # -------------------------------------------------------------------------
    # 5.5 仅构建 Reader 读卡端
    # -------------------------------------------------------------------------
    if ($Target -eq "Reader") {
        Write-Host ">>> 仅构建 Reader 读卡端实验 APK..." -ForegroundColor Yellow
        & $gradlew :reader:assembleDebug
        if ($LASTEXITCODE -ne 0) {
            Write-Error ":reader:assembleDebug 构建失败！"
            exit 1
        }
        $readerDebugApk = Join-Path $mctDir "reader\build\outputs\apk\debug\reader-debug.apk"
        $targetReaderApk = Join-Path $distExpDir "MCT-HCE-Reader-P18.3-debug.apk"

        Copy-Item $readerDebugApk -Destination $targetReaderApk -Force
        Copy-Item $targetReaderApk -Destination (Join-Path $rootDir "MCT-HCE-Reader-P18.3-debug.apk") -Force

        $builtArtifacts += [PSCustomObject]@{
            Name = "MCT-HCE-Reader-P18.3-debug.apk"
            Path = $targetReaderApk
            Type = "HCE Reader (Android Debug Key)"
            TargetDir = $distExpDir
        }
    }

} finally {
    Pop-Location
    $releasePassword = $null
}

# 6. 生成分目录 SHA256 校验清单 (绝不覆盖根目录发布基线 SHA256SUMS.txt)
Write-Host ">>> 更新构建产物分目录 SHA256SUMS.txt..." -ForegroundColor Yellow

# 分目录汇总
$grouped = $builtArtifacts | Group-Object TargetDir
foreach ($grp in $grouped) {
    $dirPath = $grp.Name
    if (-not $dirPath) {
        Write-Warning "跳过无法解析产物目录的分组 (空 TargetDir)。"
        continue
    }
    if (-not (Test-Path $dirPath)) {
        New-Item -ItemType Directory -Path $dirPath -Force | Out-Null
    }
    $dirSumsFile = Join-Path $dirPath "SHA256SUMS.txt"
    $lines = @()
    $lines += "# MCT-Kotlin-Rebuild Artifacts Checksums"
    $lines += "# Directory: $dirPath"
    $lines += "# Generated: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss K')"
    $lines += ""
    foreach ($item in $grp.Group) {
        $fHash = (Get-FileHash -Path $item.Path -Algorithm SHA256).Hash.ToUpper()
        $lines += "$fHash  $($item.Name)"
    }
    Set-Content -Path $dirSumsFile -Value ($lines -join "`n") -Encoding UTF8
}

# 7. 打印最终构建汇总表格
$summaryRows = @()
foreach ($art in $builtArtifacts) {
    $fItem = Get-Item $art.Path
    $fHash = (Get-FileHash -Path $art.Path -Algorithm SHA256).Hash.ToUpper()
    $summaryRows += [PSCustomObject]@{
        Name     = $art.Name
        Size     = "$([math]::Round($fItem.Length / 1MB, 2)) MB ($($fItem.Length) B)"
        SHA256   = $fHash
        Type     = $art.Type
        Location = $art.Path.Replace($rootDir, ".")
    }
}

Write-Host ""
Write-Host "================================================================================" -ForegroundColor Green
Write-Host "  MCT 构建与签名完成汇总 (Target: $Target)" -ForegroundColor Green
Write-Host "================================================================================" -ForegroundColor Green
$summaryRows | Format-Table -AutoSize
Write-Host "产物与校验文件已保存至分目录中 (根目录发布基线 SHA256SUMS.txt 保持不变)。" -ForegroundColor Green
Write-Host "================================================================================" -ForegroundColor Green
