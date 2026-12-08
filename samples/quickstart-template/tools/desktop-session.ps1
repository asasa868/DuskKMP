param(
    [ValidateSet('Check', 'Start', 'Status', 'Stop', 'Clean', 'Inspect', 'Close')] [string]$Action = 'Check',
    [ValidateSet('Native', 'Bash')] [string]$Entry = 'Native',
    [string]$TaskName
)
$ErrorActionPreference = 'Stop'
$project = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$state = Join-Path $project '.quickstart/desktop'
$currentSession = (Get-Process -Id $PID).SessionId

function Get-AppWindow {
    Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object {
        $_.CommandLine -and $_.CommandLine.Contains($project) -and $_.CommandLine.Contains('onboarding.MainKt')
    } | ForEach-Object { Get-Process -Id $_.ProcessId -ErrorAction SilentlyContinue }
}

if ($Action -eq 'Check') {
    query user
    [pscustomobject]@{
        CurrentSession = $currentSession
        CurrentSessionInteractive = ($currentSession -ne 0 -and [Environment]::UserInteractive)
        UserInteractive = [Environment]::UserInteractive
        Note = '会话零不能显示可操作窗口；须有当前用户已登录且未锁屏的交互式桌面，再启动并核对窗口。'
    } | Format-List
    exit 0
}
if (!$TaskName -or $TaskName -notmatch '^DuskQuickstart-[A-Za-z0-9-]+$') {
    throw '请提供唯一任务名：DuskQuickstart- 加时间戳及入口；后续操作沿用同一个名称'
}
if ($Action -eq 'Inspect' -or $Action -eq 'Close') {
    $windows = @(Get-AppWindow)
    if ($Action -eq 'Close') {
        foreach ($app in $windows) {
            if (!$app.CloseMainWindow()) { throw '无法正常关闭窗口，请核对该工程的运行日志和进程' }
            if (!$app.WaitForExit(30000)) { throw '应用尚未退出，请检查未结束的请求' }
        }
    }
    @($windows | Select-Object Id, SessionId, MainWindowHandle, MainWindowTitle) |
        ConvertTo-Json -Depth 3 | Set-Content "$state/probe-$Action.json" -Encoding UTF8
    exit 0
}
function Invoke-WindowAction([string]$WindowAction) {
    $probeName = $TaskName + '-window-' + $WindowAction.ToLowerInvariant()
    if (Get-ScheduledTask -TaskName $probeName -ErrorAction SilentlyContinue) { throw '窗口检查任务已存在，请先核对归属' }
    $probePrincipal = New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().User.Value) -LogonType Interactive
    $probeAction = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument ('-NoProfile -ExecutionPolicy Bypass -File "' + $PSCommandPath + '" -Action ' + $WindowAction + ' -TaskName "' + $TaskName + '"')
    Register-ScheduledTask -TaskName $probeName -Principal $probePrincipal -Action $probeAction | Out-Null
    try {
        Start-ScheduledTask -TaskName $probeName
        Start-Sleep -Seconds 2
        $deadline = (Get-Date).AddSeconds(40)
        while ((Get-ScheduledTask -TaskName $probeName).State -eq 'Running' -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 300 }
        if ((Get-ScheduledTaskInfo -TaskName $probeName).LastTaskResult -ne 0) { throw '交互会话窗口操作失败，请核对登录状态' }
    } finally {
        if ((Get-ScheduledTask -TaskName $probeName).State -eq 'Running') { Stop-ScheduledTask -TaskName $probeName }
        Unregister-ScheduledTask -TaskName $probeName -Confirm:$false
        if (Get-ScheduledTask -TaskName $probeName -ErrorAction SilentlyContinue) { throw '窗口操作临时任务清理失败' }
    }
}
if ($Action -eq 'Status') {
    Get-ScheduledTask -TaskName $TaskName | Select-Object TaskName, State
    Get-ScheduledTaskInfo -TaskName $TaskName | Select-Object LastRunTime, LastTaskResult
    Invoke-WindowAction 'Inspect'
    if (!(Test-Path -LiteralPath "$state/probe-Inspect.json")) {
        Write-Host '尚未生成窗口探针，应用仍在构建或启动；请稍后重查；长时间无窗口请查看 .quickstart/desktop/run.log'
        exit 1
    }
    $windows = @(Get-Content "$state/probe-Inspect.json" -Raw -Encoding UTF8 | ConvertFrom-Json)
    $windows | Format-Table Id, SessionId, MainWindowHandle, MainWindowTitle
    if (!($windows | Where-Object { $_.SessionId -ne 0 -and $_.MainWindowHandle -ne 0 -and $_.MainWindowTitle -eq 'DuskQuickstart' })) {
        throw '尚无可用窗口；等待构建完成后重查，并查看 .quickstart/desktop/run.log；窗口存在仍须实际验证交互'
    }
    exit 0
}
if ($Action -eq 'Stop') {
    Invoke-WindowAction 'Close'
    $deadline = (Get-Date).AddSeconds(30)
    while ((Get-ScheduledTask -TaskName $TaskName).State -eq 'Running' -and (Get-Date) -lt $deadline) {
        Start-Sleep -Milliseconds 500
    }
    if ((Get-ScheduledTask -TaskName $TaskName).State -eq 'Running') { throw '构建尚未退出，暂不清理任务' }
    if (!(Test-Path "$state/exit.txt") -or (Get-Content "$state/exit.txt") -ne '0') { throw '运行未正常退出，请查看日志' }
    Write-Output '窗口与构建已正常退出，退出码零'
    exit 0
}
if ($Action -eq 'Clean') {
    if ((Get-ScheduledTask -TaskName $TaskName).State -eq 'Running' -or @(Get-AppWindow).Count -ne 0) {
        throw '请先执行 Stop 并确认退出，再清理任务'
    }
    Unregister-ScheduledTask -TaskName $TaskName -Confirm:$false
    if (Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue) { throw '任务清理失败' }
    Write-Output '计划任务已删除并复核；日志保留在工程 .quickstart/desktop 内'
    exit 0
}
if (Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue) { throw '任务已存在，请换唯一名称或先核对并清理' }
foreach ($name in @('JAVA_HOME', 'ANDROID_HOME', 'DUSK_REPOSITORY')) {
    if (![Environment]::GetEnvironmentVariable($name)) { throw "缺少环境变量：$name" }
}
$bashPath = ''
if ($Entry -eq 'Bash') {
    $gitPath = (Get-Command git.exe).Source
    $gitDirectory = Split-Path $gitPath
    for ($level = 0; $level -lt 5 -and $gitDirectory; $level++) {
        $candidate = Join-Path $gitDirectory 'bin/bash.exe'
        if (Test-Path $candidate) { $bashPath = $candidate; break }
        $gitDirectory = Split-Path $gitDirectory
    }
    if (!$bashPath) { throw '未找到此 Git 安装内的 bin/bash.exe，请先修正 Git for Windows 安装或命令路径' }
}
New-Item -ItemType Directory -Force $state | Out-Null
function Quote-PS([string]$value) { "'" + $value.Replace("'", "''") + "'" }
$payload = @(
    '$ErrorActionPreference = ''Stop''',
    '[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding',
    ('Set-Location ' + (Quote-PS $project))
)
foreach ($name in @('JAVA_HOME', 'ANDROID_HOME', 'DUSK_REPOSITORY', 'PATH', 'GRADLE_USER_HOME', 'JAVA_TOOL_OPTIONS')) {
    $payload += ('$env:' + $name + ' = ' + (Quote-PS ([Environment]::GetEnvironmentVariable($name))))
}
$payload += '$ErrorActionPreference = ''Continue'''
$payload += ("'' | Set-Content -Encoding UTF8 " + (Quote-PS "$state/run.log"))
$logPipe = ' 2>&1 | ForEach-Object { $_ | Out-File -Append -Encoding UTF8 -FilePath ' + (Quote-PS "$state/run.log") + ' }'
if ($Entry -eq 'Bash') {
    $payload += ('& ' + (Quote-PS $bashPath) + ' -c ''bash --version; bash gradlew "-PduskTestRepository=$DUSK_REPOSITORY" --max-workers=4 run''' + $logPipe)
} else {
    $payload += ('.\gradlew.bat "-PduskTestRepository=$env:DUSK_REPOSITORY" --max-workers=4 run' + $logPipe)
}
$payload += ('$LASTEXITCODE | Set-Content ' + (Quote-PS "$state/exit.txt"))
$payload += 'exit $LASTEXITCODE'
$payload | Set-Content "$state/launch.ps1" -Encoding UTF8
$principal = New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().User.Value) -LogonType Interactive
$taskAction = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument ('-NoProfile -ExecutionPolicy Bypass -File "' + $state + '/launch.ps1"') -WorkingDirectory $project
$settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit (New-TimeSpan -Hours 2) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
Register-ScheduledTask -TaskName $TaskName -Principal $principal -Action $taskAction -Settings $settings | Out-Null
Start-ScheduledTask -TaskName $TaskName
Write-Output "已提交交互式任务：$TaskName；请在当前用户已登录且未锁屏的桌面查看窗口，再执行 Status"
