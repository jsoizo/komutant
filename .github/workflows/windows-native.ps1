param(
    [switch]$StandardUser,
    [string]$JavaHome,
    [string]$ExpectedSid
)

$ErrorActionPreference = 'Stop'
$unicodeProject = '日本語 project'

function Invoke-Gradle {
    & $wrapper @args
    if ($LASTEXITCODE -ne 0) { throw "Gradle exited with ${LASTEXITCODE}" }
}

function Test-WindowsSample {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = [Security.Principal.WindowsPrincipal]::new($identity)
    if ($identity.User.Value -ne $ExpectedSid -or $principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
        throw "Expected the standard Windows test user, got $($identity.Name)"
    }
    Write-Output "Running as $($identity.Name) under $unicodeProject"

    $env:JAVA_HOME = $JavaHome
    $env:GRADLE_USER_HOME = Join-Path $PSScriptRoot 'gradle-home'
    $env:KONAN_DATA_DIR = Join-Path $PSScriptRoot 'konan'
    $env:TEMP = (New-Item -ItemType Directory -Path (Join-Path $PSScriptRoot 'temp') -Force).FullName
    $env:TMP = $env:TEMP
    $wrapper = Join-Path $PSScriptRoot 'gradlew.bat'
    $sample = Join-Path $PSScriptRoot "$unicodeProject/samples/kmp"
    Set-Location -LiteralPath $sample

    try {
        Invoke-Gradle mingwX64Test '-Psample.windowsProbe=true'
        $plan = Invoke-Gradle planMutant --console=plain '-Psample.windowsProbe=true' '-Pkomutant.targets=mingwX64'
        $plan
        if (-not ($plan -match '^mingwX64: [1-9][0-9]* mutants to run, [0-9]+ not reached by the baseline$')) {
            throw 'No runnable Windows mutants in the plan'
        }

        Invoke-Gradle testMutant '-Psample.windowsProbe=true' '-Pkomutant.targets=mingwX64' '-Pkomutant.timeoutSeconds=20' '-Pkomutant.failFast=true' '-Pkomutant.selectRelevantTests=true'
        $target = (Get-Content build/komutant/report.json -Raw | ConvertFrom-Json).targets.mingwX64
        if ($target.baseline.status -ne 'PASSED' -or $target.finalBaseline.status -ne 'PASSED') {
            throw 'The Windows baselines did not both pass'
        }
        foreach ($status in @('KILLED', 'SURVIVED', 'TIMEOUT')) {
            if ($status -notin $target.mutants.status) { throw "Missing Windows mutant status: $status" }
        }
        if ('ERROR' -in $target.mutants.status) { throw 'The Windows report contains an ERROR status' }
        if (-not ($target.mutants | Where-Object { $_.status -eq 'KILLED' -and $_.failedTests.Count -eq 1 })) {
            throw 'Windows fail-fast did not report a failed test'
        }
        $signal = $target.mutants | Where-Object original -eq 'bars > 2'
        if ($signal.status -ne 'KILLED' -or $signal.log -notlike '*-selected.log') {
            throw 'The mutant reached from several threads was not killed by its selected tests'
        }

        $bin = (Resolve-Path build/komutant/work/bin/mingwX64).Path
        $leftover = Get-CimInstance Win32_Process | Where-Object {
            $_.ExecutablePath -and $_.ExecutablePath.StartsWith("$bin\", [StringComparison]::OrdinalIgnoreCase)
        }
        if ($leftover) { throw "Windows test process still running: $($leftover.ExecutablePath)" }

        Write-Output 'Checking the alternate Windows test task'
        Invoke-Gradle testMutant '-Psample.windowsProbe=true' '-Psample.selectTestTask' '-Pkomutant.targets=mingwX64'
        $selected = (Get-Content build/komutant/report.json -Raw | ConvertFrom-Json).targets.mingwX64
        if ($selected.baseline.status -ne 'PASSED' -or $selected.finalBaseline.status -ne 'PASSED') {
            throw 'The alternate Windows test task baselines did not both pass'
        }
        $deadline = $selected.mutants | Where-Object original -eq 'hour < 17'
        $childFare = $selected.mutants | Where-Object original -eq 'age < 12'
        if ($deadline.status -ne 'KILLED' -or $childFare.status -ne 'NO_COVERAGE') {
            throw 'The alternate Windows test task did not select only the deadline test'
        }
    } finally {
        & $wrapper --stop
    }
}

if ($StandardUser) {
    try {
        Test-WindowsSample
        exit 0
    } catch {
        Write-Error -ErrorAction Continue $_
        exit 1
    }
}

$root = (New-Item -ItemType Directory -Path (Join-Path $env:RUNNER_TEMP 'komutant-standard-user')).FullName
$project = (New-Item -ItemType Directory -Path (Join-Path $root $unicodeProject)).FullName
$password = ConvertTo-SecureString ("A9!" + [Guid]::NewGuid()) -AsPlainText -Force
$user = New-LocalUser -Name 'komutant-ci' -Password $password
try {
    $usersGroup = 'S-1-5-32-545'
    if (-not (Get-LocalGroupMember -SID $usersGroup | Where-Object SID -eq $user.SID)) {
        Add-LocalGroupMember -SID $usersGroup -Member $user
    }
    & icacls.exe $root /grant "*$($user.SID):(OI)(CI)M" /T
    if ($LASTEXITCODE -ne 0) { throw 'Could not grant the standard user access to the test directory' }

    Copy-Item -LiteralPath $PSCommandPath -Destination $root
    Copy-Item -LiteralPath gradlew.bat -Destination $root
    New-Item -ItemType Directory -Path (Join-Path $root 'gradle') | Out-Null
    Copy-Item -LiteralPath gradle/wrapper -Destination (Join-Path $root 'gradle') -Recurse

    New-Item -ItemType Directory -Path (Join-Path $project 'samples'),(Join-Path $project 'build') | Out-Null
    Copy-Item -LiteralPath samples/kmp -Destination (Join-Path $project 'samples') -Recurse
    Copy-Item -LiteralPath gradle -Destination $project -Recurse
    Copy-Item -LiteralPath build/repo,build/compiler-repo -Destination (Join-Path $project 'build') -Recurse

    $probe = Join-Path $root (Split-Path -Leaf $PSCommandPath)
    $stdout = Join-Path $root 'stdout.log'
    $stderr = Join-Path $root 'stderr.log'
    $credential = [pscredential]::new("$env:COMPUTERNAME\$($user.Name)", $password)
    $arguments = "-NoLogo -NoProfile -NonInteractive -File `"$probe`" -StandardUser -JavaHome `"$env:JAVA_HOME`" -ExpectedSid $($user.SID)"
    $process = Start-Process -FilePath (Join-Path $PSHOME 'pwsh.exe') -ArgumentList $arguments -Credential $credential `
        -LoadUserProfile -WorkingDirectory $root -RedirectStandardOutput $stdout -RedirectStandardError $stderr -PassThru
    $process.WaitForExit()
    Get-Content -LiteralPath $stdout,$stderr
    if ($process.ExitCode -ne 0) { throw "The standard user check exited with $($process.ExitCode)" }
} finally {
    Remove-LocalUser -SID $user.SID
}
