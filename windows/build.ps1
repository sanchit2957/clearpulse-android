$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$vswhere = Join-Path ([Environment]::GetFolderPath("ProgramFilesX86")) 'Microsoft Visual Studio\Installer\vswhere.exe'
$compiler = & $vswhere -latest -products * -find 'MSBuild\Current\Bin\Roslyn\csc.exe' | Select-Object -First 1
if (!$compiler) { throw 'Run in a Visual Studio Developer PowerShell with .NET desktop development installed.' }
$common = @('/nologo','/optimize+','/platform:x64','/langversion:latest','/reference:System.Windows.Forms.dll','/reference:System.Drawing.dll','/reference:System.Core.dll','/reference:System.dll')
New-Item -ItemType Directory -Path out -Force | Out-Null
& $compiler @common '/out:out\Checks.exe' src\Engine.cs src\SystemInfo.cs tests\Checks.cs
if ($LASTEXITCODE) {throw 'Test compilation failed'}
& .\out\Checks.exe
if ($LASTEXITCODE) {throw 'Cleanup test failure'}
$sourceFiles = (Get-ChildItem -Path src -Filter '*.cs').FullName
& $compiler @common '/target:winexe' '/win32icon:pulse.ico' '/win32manifest:app.manifest' '/out:out\ClearPulse-Windows-x64.exe' @sourceFiles
if ($LASTEXITCODE) {throw 'Build failed'}
Get-FileHash .\out\ClearPulse-Windows-x64.exe
