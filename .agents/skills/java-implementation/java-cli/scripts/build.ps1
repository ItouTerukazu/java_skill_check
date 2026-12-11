# No Maven, Gradle, Node.js, or network access is necessary for building the CLI.
param([string]$JdkHome)
$ErrorActionPreference = 'Stop'
$Root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if (-not $JdkHome) { $JdkHome = if ($env:JDK_HOME) { $env:JDK_HOME } else { $env:JAVA_HOME } }
if (-not $JdkHome) { throw 'Specify -JdkHome or JDK_HOME/JAVA_HOME; do not guess the target project JDK.' }
$Java = Join-Path $JdkHome 'bin/java.exe'
$Javac = Join-Path $JdkHome 'bin/javac.exe'
$Jar = Join-Path $JdkHome 'bin/jar.exe'
foreach ($Program in @($Java, $Javac, $Jar)) { if (-not (Test-Path $Program -PathType Leaf)) { throw "Missing JDK tool: $Program" } }
$ClassDir = Join-Path $Root 'build/classes'
$TestDir = Join-Path $Root 'build/test-classes'
$JarFile = Join-Path $Root 'build/java-skill.jar'
# Keep unrelated build-directory contents, but never package classes from removed sources.
foreach ($OwnedOutput in @($ClassDir, $TestDir, $JarFile, (Join-Path $Root 'build/runtime-version.txt'))) {
    if (Test-Path -LiteralPath $OwnedOutput) { Remove-Item -LiteralPath $OwnedOutput -Recurse -Force }
}
New-Item -ItemType Directory -Force $ClassDir,$TestDir | Out-Null
$Sources = @(Get-ChildItem (Join-Path $Root 'src/main/java') -Filter '*.java' -Recurse -File | Sort-Object FullName | Select-Object -ExpandProperty FullName)
$Tests = @(Get-ChildItem (Join-Path $Root 'src/test/java') -Filter '*.java' -Recurse -File | Sort-Object FullName | Select-Object -ExpandProperty FullName)
& $Javac --release 17 -encoding UTF-8 -Xlint:all -Werror -d $ClassDir @Sources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
# Compile and run tests against the candidate JAR; do not publish it until all succeed.
$Stage = Join-Path (Join-Path $Root 'build') ('.jar-stage.' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $Stage | Out-Null
try {
    $CandidateJar = Join-Path $Stage 'java-skill.jar'
    & $Jar --create --file $CandidateJar --main-class jp.automation.javaskill.Cli -C $ClassDir .
    if ($LASTEXITCODE -ne 0) { throw 'JAR assembly failed' }
    $RuntimeClassPath = "$CandidateJar;$TestDir"
    & $Javac --release 17 -encoding UTF-8 -Xlint:all -Werror -cp $CandidateJar -d $TestDir @Tests
    if ($LASTEXITCODE -ne 0) { throw 'Test compilation failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.CliTest (Join-Path $Root '../references')
    if ($LASTEXITCODE -ne 0) { throw 'CLI regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.SolidArchitectureTest
    if ($LASTEXITCODE -ne 0) { throw 'Architecture regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.ApplicabilityScopeTest
    if ($LASTEXITCODE -ne 0) { throw 'Applicability regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.ScopedSelectionTest
    if ($LASTEXITCODE -ne 0) { throw 'Scoped selection regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.ContextDiscoveryTest
    if ($LASTEXITCODE -ne 0) { throw 'Context discovery regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.FileKnowledgeRepositoryTest
    if ($LASTEXITCODE -ne 0) { throw 'File knowledge repository regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.KnowledgeIndexValidatorTest
    if ($LASTEXITCODE -ne 0) { throw 'Knowledge index regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.RuleHistoryValidatorTest
    if ($LASTEXITCODE -ne 0) { throw 'Rule history regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.PolicyConflictTest
    if ($LASTEXITCODE -ne 0) { throw 'Policy conflict regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.RuleShowTest
    if ($LASTEXITCODE -ne 0) { throw 'Rule show regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.ComparisonEvidenceContractTest
    if ($LASTEXITCODE -ne 0) { throw 'Comparison and evidence contract regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.LocalJsonInputTest
    if ($LASTEXITCODE -ne 0) { throw 'JSON input byte-bound regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.RuleContentHistoryTest
    if ($LASTEXITCODE -ne 0) { throw 'Rule content history regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.InputContractTest
    if ($LASTEXITCODE -ne 0) { throw 'Input contract regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.OntologyContentIntegrationTest
    if ($LASTEXITCODE -ne 0) { throw 'Ontology content integration regression failed' }
    & $Java -cp "$RuntimeClassPath" jp.automation.javaskill.EvidenceReadBudgetTest
    if ($LASTEXITCODE -ne 0) { throw 'Evidence read budget regression failed' }
    & $Java -version
    if ($LASTEXITCODE -ne 0) { throw 'Java version query failed' }
    & $Javac -version
    if ($LASTEXITCODE -ne 0) { throw 'Javac version query failed' }
    Move-Item -LiteralPath $CandidateJar -Destination $JarFile
    Write-Output 'PASS: Offline Java 17-compatible CLI compilation and regressions'
} finally {
    if (Test-Path -LiteralPath $Stage) { Remove-Item -LiteralPath $Stage -Recurse -Force }
}
