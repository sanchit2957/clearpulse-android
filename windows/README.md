# ClearPulse for Windows

[Download the portable x64 executable](downloads/ClearPulse-Windows-x64.exe?raw=1) · [SHA-256](downloads/SHA256SUMS)

For 64-bit Windows 10 or 11 with .NET Framework 4.8. ClearPulse runs as the current user. The portable executable is unsigned. Keep Windows security checks enabled. The app has no updater, ads, network calls, scheduled jobs, or background service.

## First run

1. Close browsers, games, and any apps with unsaved work. Open ClearPulse-Windows-x64.exe.
2. Choose **Scan for junk**. Review the checked categories, and double-click a row to inspect the individual file paths. If in doubt, uncheck the entire category.
3. Choose **Clean selected**. Approving the prompt permanently removes eligible files in those categories. The dashboard shows the logical file sizes and the measured change on the Windows drive separately. Other activity can change that measurement.
4. Use **Review** on the Recycle Bin card to check for items you want to restore. **Empty bin** asks separately and covers the current user's bins on all drives.

The cleanup report lasts for the current session. Deletion bypasses the Recycle Bin and does not securely overwrite storage.

## Coverage

- Smart clean checks user Temp files older than seven days, browser caches older than two days, and selected desktop app caches older than seven days. Browser profiles include Chrome, Edge, Brave, Vivaldi and Firefox in standard locations. App cache rules cover Discord, VS Code, Slack, Spotify and classic Teams where the corresponding folders exist.
- Windows Temp, crash dumps, archived error reports and DirectX, AMD and NVIDIA shader caches are optional. These start unchecked. Temporary folders may contain recovery files. Clearing shaders can briefly affect frame times while games regenerate them.
- File explorer shows up to 500 largest files or 5,000 SHA-256 matching files from a chosen local folder. It checks files of at least 1 MiB. Identical contents do not guarantee a file is disposable. Double-click to locate a file in Windows Explorer. The tool performs no automatic deletion.
- Installed apps lists desktop uninstall registrations and reported sizes. Startup apps lists common Run registry and Startup folder entries. Use the linked Windows Settings screens to uninstall or change startup behavior. Registration dates are not a measure of last use. These lists may omit Store apps, services and scheduled tasks.
- Windows tools opens Storage Sense, Disk Cleanup, Optimize Drives, Windows Update, Game Mode, Power, Task Manager and system storage settings. Availability varies by Windows edition and local policy.

## Boundaries

Smart clean never scans personal libraries for deletion. Only files inside predefined folders qualify. Locked files, read-only items, protected paths, offline files, links and files changed after the scan may be skipped. Scans stop at 500,000 inspected entries or 120,000 candidates. Files are rechecked using an exclusive Windows handle before removal. The system does not delete registry keys, force-close programs, disable security features or promise FPS improvements.

## Build and test

Run **.\build.ps1** in Visual Studio Developer PowerShell with .NET desktop development installed. The script tests deletion in a fresh disposable directory and compiles the desktop application to **out**. No extra NuGet packages are required.

The included portable build was cross-compiled with Mono C# 6.12 using the following command from this directory.

    mcs -langversion:6 -optimize+ -platform:x64 -target:winexe -win32icon:pulse.ico -out:downloads/ClearPulse-Windows-x64.exe -r:System.Windows.Forms.dll -r:System.Drawing.dll src/*.cs

The test-only preview harness uses an example drive on non-Windows systems. It is excluded from production builds. The source is covered by the repository MIT license.
