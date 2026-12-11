# Offline end-user entry point. Never overwrites JAVA_HOME or downloads software.
param([Parameter(Mandatory=$true)][ValidateSet('17','21','25')][string]$Jdk,[Parameter(ValueFromRemainingArguments=$true)][string[]]$CliArgs)
$ErrorActionPreference = 'Stop'
$JdkHome = Join-Path $PSScriptRoot "jdks/$Jdk"
if (Test-Path (Join-Path $JdkHome 'Contents/Home/bin/java')) { $JdkHome = Join-Path $JdkHome 'Contents/Home' }
$Executable = Join-Path $JdkHome 'bin/java.exe'
if (-not (Test-Path $Executable)) { $Executable = Join-Path $JdkHome 'bin/java' }
$Jar = Join-Path $PSScriptRoot 'java-skill.jar'
$References = Join-Path $PSScriptRoot 'references'
if (-not (Test-Path $Executable -PathType Leaf) -or -not (Test-Path $Jar -PathType Leaf) -or -not (Test-Path (Join-Path $References 'ontology.json'))) {
  throw 'Offline bundle is incomplete or the requested JDK is unavailable'
}
& $Executable -cp $Jar jp.automation.javaskill.Cli --knowledge-root $References @CliArgs
exit $LASTEXITCODE
