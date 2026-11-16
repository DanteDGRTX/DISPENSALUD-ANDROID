$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $taskRoot
node --test tests/firestore/*.test.mjs
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
.\gradlew.bat testDebugUnitTest assembleDebug --console=plain
exit $LASTEXITCODE
