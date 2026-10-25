<#
.SYNOPSIS
    MCT-Kotlin-Rebuild 自动化签名系统：首次安全凭据录入工具 (Windows 11 DPAPI)

.DESCRIPTION
    将 MCT Release Keystore 访问密码通过 Windows Data Protection API (DPAPI)
    安全加密存储至当前 Windows 用户私有目录 (%LOCALAPPDATA%\MCT-Signing\keystore_secret.dat)。
    
    安全准则与客观威胁模型复核：
    1. 交互式隐式录入 (-AsSecureString)，终端不显示明文，不经过任何命令行参数或临时文件。
    2. 加密密钥由 Windows 操作系统与当前用户登录凭据绑定，能防范离线硬盘窃取、跨账户未授权访问及代码库泄密。
    3. [重要安全边界] DPAPI CurrentUser 范围提供静态防窃取与跨账户隔离，但不能防范在“当前同一 Windows 登录会话/账户”下运行的其他恶意进程调用 Unprotect 解密。本机应保持系统卫生，避免运行不可信程序。
    4. 绝不将密码写入 Git 仓库、代码源文件、普通环境变量或构建日志。
    5. 录入时自动在内存中校验密码与 G:\Environments\Signing\MCT-Kotlin-release.p12 是否匹配，防止错录。
#>

[CmdletBinding()]
param(
    [string]$KeystorePath = "G:\Environments\Signing\MCT-Kotlin-release.p12",
    [string]$ExpectedCertSha256 = "1B5DA72B57859771A75175E64D825472075FC6016AE6C18F1BA5CEDEA4769104",
    [switch]$Force
)

$ErrorActionPreference = "Stop"

$secretDir = Join-Path $env:LOCALAPPDATA "MCT-Signing"
$secretFile = Join-Path $secretDir "keystore_secret.dat"

if (-not (Test-Path $KeystorePath)) {
    Write-Error "未找到签名密钥库文件: $KeystorePath"
    exit 1
}

if ((Test-Path $secretFile) -and (-not $Force)) {
    Write-Warning "检测到已存在本地加密凭据: $secretFile"
    $choice = Read-Host "是否重新录入并覆盖现有凭据？(y/N)"
    if ($choice -ne "y" -and $choice -ne "Y") {
        Write-Output "操作取消，保留既有凭据。"
        exit 0
    }
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  MCT Release 签名凭据安全录入 (Windows 11 DPAPI)" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "Keystore 路径: $KeystorePath"
Write-Host "保护机制:      Windows ProtectedData (CurrentUser 范围)"
Write-Host "存储路径:      $secretFile"
Write-Host ""

# 1. 隐式安全录入密码
$secPass = Read-Host "请输入 Keystore 访问密码 (输入时不回显)" -AsSecureString
if ($null -eq $secPass -or $secPass.Length -eq 0) {
    Write-Error "密码不能为空！"
    exit 1
}

# 2. 转换并在内存中验证密码是否能成功解锁目标 Keystore
$bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($secPass)
$plainPass = [System.Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr)
[System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)

Write-Host "正在验证密码正确性与证书指纹..." -ForegroundColor Yellow
$certValid = $false

try {
    $certCol = New-Object System.Security.Cryptography.X509Certificates.X509Certificate2Collection
    $certCol.Import($KeystorePath, $plainPass, [System.Security.Cryptography.X509Certificates.X509KeyStorageFlags]::DefaultKeySet)
    
    if ($certCol.Count -eq 0) {
        Write-Error "Keystore 中未检索到有效的证书条目！"
        exit 1
    }

    $actualFingerprint = $certCol[0].GetCertHashString("SHA256").ToUpper()
    $cleanExpected = $ExpectedCertSha256.Replace(":", "").Replace(" ", "").ToUpper()

    if ($actualFingerprint -ne $cleanExpected) {
        Write-Error "证书指纹不匹配！预期: $cleanExpected, 实际: $actualFingerprint"
        exit 1
    }

    $certValid = $true
    Write-Host "验证成功！证书指纹匹配: $actualFingerprint" -ForegroundColor Green

} catch {
    Write-Error "无法解锁 Keystore，密码错误或文件损坏: $_"
    exit 1
}

# 3. 通过 Windows DPAPI 进行加密并持久化
try {
    # Windows PowerShell 5.1 默认不加载该程序集，pwsh 7 无需但重复加载无害
    Add-Type -AssemblyName System.Security
    if (-not (Test-Path $secretDir)) {
        New-Item -ItemType Directory -Path $secretDir -Force | Out-Null
    }

    $passBytes = [System.Text.Encoding]::UTF8.GetBytes($plainPass)
    $encrypted = [System.Security.Cryptography.ProtectedData]::Protect(
        $passBytes,
        $null,
        [System.Security.Cryptography.DataProtectionScope]::CurrentUser
    )
    [System.IO.File]::WriteAllBytes($secretFile, $encrypted)

    # 内存清零
    [Array]::Clear($passBytes, 0, $passBytes.Length)
    $plainPass = $null

    Write-Host ""
    Write-Host "================================================================================" -ForegroundColor Green
    Write-Host "  凭据安全配置完成！" -ForegroundColor Green
    Write-Host "  存储路径: $secretFile" -ForegroundColor Green
    Write-Host "  安全说明: 凭据由 Windows DPAPI 加密保护，仅限当前 Windows 登录账户解密。" -ForegroundColor Green
    Write-Host "  后续构建验证命令:" -ForegroundColor Green
    Write-Host "      .\build_all.ps1 -Target TestSign    (在当前分支验证自动签名完整链路)" -ForegroundColor Yellow
    Write-Host "      .\build_all.ps1                     (日常开发默认安全构建 P18 实验端)" -ForegroundColor Yellow
    Write-Host "================================================================================" -ForegroundColor Green
} catch {
    Write-Error "DPAPI 加密存储失败: $_"
    exit 1
}
