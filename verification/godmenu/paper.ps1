param([string]$PaperHome = 'D:\downloads\__')
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$work = New-Item -ItemType Directory -Force "$root/build/altarLab"
$paper = [IO.Compression.ZipFile]::OpenRead("$PaperHome/paper-26.3-277.jar")
try {
    $reader = [IO.StreamReader]::new($paper.GetEntry("META-INF/libraries.list").Open())
    $libs = $reader.ReadToEnd().Trim().Split("`n") | ForEach-Object {
        "$PaperHome/libraries/" + $_.Trim().Split("`t")[-1]
    }
} finally { $paper.Dispose() }
$cp = @("$PaperHome/versions/26.3/paper-26.3.jar") + $libs + @("$root/build/libs/acore-1.9.0.jar")
Push-Location $work.FullName
try {
    ('-cp "' + ($cp -join ';').Replace('\','/') + '"') | Set-Content cp.args -Encoding utf8NoBOM
    java '@cp.args' "$PSScriptRoot/Lab.java"
    if ($LASTEXITCODE -ne 0) { throw 'Paper container test failed' }
    Get-Content probe.txt
} finally { Pop-Location }
