<#
  Assemble a fully offline Java Implementation Skill bundle for one OS/CPU.
  This is a *release-time* tool, not an end-user first-run installer.
  No network operation is performed: upstream archives must be fetched by a
  separately authorized release process and match pinned SHA-256 values.

  Example (staging for legal review; not a releasable archive):
    pwsh ./packaging/assemble.ps1 -Platform linux -Architecture x64 \
      -ArchivesDir ./artifacts -OutputDir ./build/review -StagingOnly
#>
param(
    [Parameter(Mandatory=$true)][ValidateSet('linux','windows','macos')][string]$Platform,
    [Parameter(Mandatory=$true)][ValidateSet('x64','aarch64')][string]$Architecture,
    [Parameter(Mandatory=$true)][string]$ArchivesDir,
    [Parameter(Mandatory=$true)][string]$OutputDir,
    [switch]$StagingOnly,
    [string]$LicenseApprovalFile
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$CliRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$SkillRoot = (Resolve-Path (Join-Path $CliRoot '..')).Path
$LockFile = Join-Path $PSScriptRoot '../distribution/temurin-artifacts.lock.json'
$Lock = Get-Content $LockFile -Raw -Encoding UTF8 | ConvertFrom-Json -AsHashtable
$LockSha256 = (Get-FileHash -Path $LockFile -Algorithm SHA256).Hash.ToLowerInvariant()
$ApprovalSha256 = $null
$Target = "$Platform-$Architecture"
if ($Target -eq 'windows-aarch64') { throw 'Not pinned: windows-aarch64. Add and verify official full JDK archives first.' }
if ($Lock.schema_version -ne 1 -or $Lock.release_requires_approval -ne $true) { throw 'Unsupported or unsafe lock contract' }
if (@($Lock.targets) -notcontains $Target) { throw "Unsupported distribution target: $Target" }
$Archives = (Resolve-Path $ArchivesDir).Path
$Output = [IO.Path]::GetFullPath($OutputDir)
$Root = Join-Path $Output "java-implementation-$Target"
$Temp = Join-Path $Output ('.extract-temurin-' + [Guid]::NewGuid().ToString('N'))
$PackagedJar = Join-Path $Root 'java-skill.jar'

function Test-PinnedHash([string]$Path,[string]$Expected,[string]$Label) {
    if (-not (Test-Path $Path -PathType Leaf)) { throw "Missing pinned $Label at $Path" }
    $Actual = (Get-FileHash -Path $Path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($Actual -cne $Expected.ToLowerInvariant()) { throw "SHA-256 mismatch for $Label" }
}
function Get-InstalledJdkHome([string]$Directory) {
    $Mac = Join-Path $Directory 'Contents/Home'
    if (Test-Path (Join-Path $Mac 'bin/javac') -PathType Leaf) { return $Mac }
    return $Directory
}
function Get-JdkTool([string]$JdkHome,[string]$Name) {
    $Base = Join-Path $JdkHome "bin/$Name"
    if (Test-Path "$Base.exe" -PathType Leaf) { return "$Base.exe" }
    if (Test-Path $Base -PathType Leaf) { return $Base }
    throw "Full JDK tool $Name is missing under $JdkHome"
}
function Invoke-Checked([string]$Executable,[string[]]$Arguments,[string]$Label) {
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE" }
}

# Bind the exact copied source/knowledge files to the regression artifact.
# The staged source subset excludes upstream JDK/source archives, which already
# have their own locked hashes. It is not a Git signature or revision attestation.
function Get-SourceSnapshot([string]$Directory,[string[]]$RelativePaths) {
    $Rows = @(foreach ($Relative in $RelativePaths) {
        $Entry = Get-Item -LiteralPath (Join-Path $Directory $Relative) -Force
        $Items = if ($Entry.PSIsContainer) {
            @($Entry) + @(Get-ChildItem -LiteralPath $Entry.FullName -Force -Recurse)
        } else { @($Entry) }
        foreach ($File in $Items) {
            if (($File.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
                throw "Unexpected link in staged skill sources: $($File.FullName)"
            }
            if ($File.PSIsContainer) { continue }
            $Path = [IO.Path]::GetRelativePath($Directory, $File.FullName).Replace('\','/')
            [ordered]@{path=$Path; bytes=$File.Length; sha256=(Get-FileHash -LiteralPath $File.FullName -Algorithm SHA256).Hash.ToLowerInvariant()}
        }
    })
    if ($Rows.Count -eq 0) { throw 'Missing source snapshot inputs' }
    $Sorted = @($Rows | Sort-Object -Property { $_.path } -CaseSensitive)
    if (@($Sorted.path | Sort-Object -Unique -CaseSensitive).Count -ne $Sorted.Count) {
        throw 'Duplicate source snapshot path'
    }
    return $Sorted
}
function Convert-SourceSnapshot([object[]]$Rows) {
    return ConvertTo-Json -InputObject $Rows -Depth 4 -Compress
}
$SourcePaths = @('SKILL.md','references','assets','agents','java-cli/SOLID_ARCHITECTURE.md',
    'java-cli/src','java-cli/scripts','java-cli/packaging','java-cli/distribution')
$StagedAliases = @('run-offline.sh','run-offline.ps1','temurin-artifacts.lock.json')

# Verify *all* inputs before changing the staging folder.
$Selected = @($Lock.assets | Where-Object { $_.platform -eq $Platform -and $_.arch -eq $Architecture } | Sort-Object jdk_major)
if ($Selected.Count -ne 3) { throw "Expected exactly 3 full JDKs for $Target" }
foreach ($Version in @(17,21,25)) {
    $Item = @($Selected | Where-Object { $_.jdk_major -eq $Version })
    if ($Item.Count -ne 1) { throw "Missing or duplicate JDK $Version for $Target" }
    if ($Item[0].image_type -cne 'jdk') { throw "Not a full JDK: $Version" }
    Test-PinnedHash (Join-Path $Archives $Item[0].file) $Item[0].sha256 "JDK $Version"
}
foreach ($Item in $Lock.source_archives) {
    Test-PinnedHash (Join-Path $Archives $Item.file) $Item.sha256 "JDK source $($Item.jdk_major)"
}

if (-not $StagingOnly) {
    if (-not $LicenseApprovalFile) { throw 'Release prohibited: provide an explicit approved license-review record' }
    $Review = Get-Content $LicenseApprovalFile -Raw -Encoding UTF8 | ConvertFrom-Json -AsHashtable
    if ($Review.status -cne 'approved' -or $Review.target -cne $Target -or $Review.release_tags.Count -ne 3) {
        throw 'Release prohibited: license review does not cover this exact target and 3 versions'
    }
    if (-not $Review.ContainsKey('lock_sha256') -or $Review.lock_sha256 -cne $LockSha256) {
        throw 'Release prohibited: approval must bind the exact lock file and its binary/source hashes'
    }
    foreach ($Field in @('reviewer','review_date','evidence')) {
        if (-not $Review.ContainsKey($Field)) { throw "Release prohibited: missing approval field $Field" }
    }
    if ([string]::IsNullOrWhiteSpace([string]$Review.reviewer) -or $Review.reviewer -match '^TBD' -or
        [string]$Review.review_date -notmatch '^\d{4}-\d{2}-\d{2}$' -or
        @($Review.evidence).Count -lt 3 -or
        @($Review.evidence | Where-Object { [string]::IsNullOrWhiteSpace([string]$_) -or $_ -match '^TBD' }).Count -gt 0) {
        throw 'Release prohibited: independent reviewer, review date and substantive evidence are required'
    }
    $ApprovalSha256 = (Get-FileHash -Path $LicenseApprovalFile -Algorithm SHA256).Hash.ToLowerInvariant()
    foreach ($Item in $Selected) {
        if (@($Review.release_tags) -notcontains $Item.release_tag) {
            throw "Release prohibited: $($Item.release_tag) not approved"
        }
    }
}

if (Test-Path $Root) { throw "Refuse to overwrite prior staged bundle: $Root" }
New-Item -ItemType Directory -Force $Root, $Temp, (Join-Path $Root 'jdks'),(Join-Path $Root 'sources') | Out-Null
$Provenance = [Collections.Generic.List[object]]::new()
foreach ($Item in $Selected) {
    $Source = Join-Path $Archives $Item.file
    $ExtractTo = Join-Path $Temp "$($Item.jdk_major)"
    New-Item -ItemType Directory -Force $ExtractTo | Out-Null
    if ($Item.file.EndsWith('.zip')) {
        Expand-Archive -Path $Source -DestinationPath $ExtractTo -ErrorAction Stop
    } else {
        & tar -xzf $Source -C $ExtractTo
        if ($LASTEXITCODE -ne 0) { throw "Cannot extract pinned JDK $($Item.jdk_major)" }
    }
    $Top = @(Get-ChildItem $ExtractTo -Directory)
    if ($Top.Count -ne 1) { throw "JDK archive must extract to exactly one root directory: $Source" }
    $JdkDirectory = Join-Path $Root "jdks/$($Item.jdk_major)"
    Move-Item -LiteralPath $Top[0].FullName -Destination $JdkDirectory
    $JdkHome = Get-InstalledJdkHome $JdkDirectory
    $Java = Get-JdkTool $JdkHome 'java'
    $Javac = Get-JdkTool $JdkHome 'javac'
    $null = Get-JdkTool $JdkHome 'jar'
    $Legal = Join-Path $JdkHome 'legal'
    if (-not (Test-Path $Legal -PathType Container)) { throw "Missing legal files for JDK $($Item.jdk_major)" }
    $Licenses = @(Get-ChildItem $Legal -File -Recurse | Where-Object { $_.Name -match 'LICENSE|ASSEMBLY|NOTICE' })
    if ($Licenses.Count -eq 0) { throw "No license or notice material under $Legal" }
    $Release = Join-Path $JdkHome 'release'
    if (-not (Test-Path $Release -PathType Leaf)) { throw "Missing release metadata for JDK $($Item.jdk_major)" }
    Invoke-Checked $Java @('-version') "Bundled Java $($Item.jdk_major)"
    Invoke-Checked $Javac @('-version') "Bundled javac $($Item.jdk_major)"
    $Provenance.Add(@{ version=$Item.jdk_version; major=$Item.jdk_major; source=$Item.url;
        sha256=$Item.sha256; compressed_bytes=$Item.compressed_bytes;
        legal_files=@($Licenses | ForEach-Object { $_.FullName.Substring($Root.Length+1) }) })
}
foreach ($Item in $Lock.source_archives) { Copy-Item -LiteralPath (Join-Path $Archives $Item.file) -Destination (Join-Path $Root 'sources') }
# Retain the standalone skill entry and all referenced assets, not just a CLI jar.
$OriginalSource = @(Get-SourceSnapshot $SkillRoot $SourcePaths)
$OriginalSourceJson = Convert-SourceSnapshot $OriginalSource
foreach ($Name in @('SKILL.md','references','assets','agents')) {
    Copy-Item -LiteralPath (Join-Path $SkillRoot $Name) -Destination (Join-Path $Root $Name) -Recurse
}
$PackagedCli = Join-Path $Root 'java-cli'
New-Item -ItemType Directory -Path $PackagedCli | Out-Null
foreach ($Name in @('SOLID_ARCHITECTURE.md','src','scripts','packaging','distribution')) {
    Copy-Item -LiteralPath (Join-Path $CliRoot $Name) -Destination (Join-Path $PackagedCli $Name) -Recurse
}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'run-offline.sh') -Destination $Root
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'run-offline.ps1') -Destination $Root
Copy-Item -LiteralPath $LockFile -Destination $Root

# Compare the actual copied bytes against the pre-copy inputs before compilation.
$CopiedSource = @(Get-SourceSnapshot $Root $SourcePaths)
if ((Convert-SourceSnapshot $CopiedSource) -cne $OriginalSourceJson) {
    throw 'Staged skill inputs differ from the source snapshot'
}
foreach ($Alias in @('run-offline.sh','run-offline.ps1')) {
    $Expected = ($OriginalSource | Where-Object { $_.path -ceq "java-cli/packaging/$Alias" }).sha256
    Test-PinnedHash (Join-Path $Root $Alias) $Expected "staged $Alias"
}
Test-PinnedHash (Join-Path $Root 'temurin-artifacts.lock.json') $LockSha256 'staged lock'
$StagedPaths = $SourcePaths + $StagedAliases
$StagedSource = @(Get-SourceSnapshot $Root $StagedPaths)
$StagedSourceJson = Convert-SourceSnapshot $StagedSource
$RegressionJarHash = $null

# Build from the staged sources and test the exact JAR that will be distributed.
$MainFiles = @(Get-ChildItem (Join-Path $PackagedCli 'src/main/java') -Filter '*.java' -File -Recurse | Sort-Object FullName | Select-Object -ExpandProperty FullName)
$TestFiles = @(Get-ChildItem (Join-Path $PackagedCli 'src/test/java') -Filter '*.java' -File -Recurse | Sort-Object FullName | Select-Object -ExpandProperty FullName)
if ($MainFiles.Count -eq 0 -or $TestFiles.Count -eq 0) { throw 'Missing staged Java sources or tests' }
foreach ($Item in $Selected) {
    $JdkHome = Get-InstalledJdkHome (Join-Path $Root "jdks/$($Item.jdk_major)")
    $Java = Get-JdkTool $JdkHome 'java'
    $Javac = Get-JdkTool $JdkHome 'javac'
    $TestRoot = Join-Path $Temp "tests-$($Item.jdk_major)"
    $MainClasses = Join-Path $TestRoot 'main'
    $TestClasses = Join-Path $TestRoot 'test'
    New-Item -ItemType Directory -Force $MainClasses, $TestClasses | Out-Null
    Invoke-Checked $Javac (@('--release','17','-encoding','UTF-8','-Xlint:all','-Werror','-d',$MainClasses)+$MainFiles) "Compile with JDK $($Item.jdk_major)"
    if ($Item.jdk_major -eq 17) {
        $JarTool = Get-JdkTool $JdkHome 'jar'
        Invoke-Checked $JarTool @('--create','--file',$PackagedJar,'--main-class','jp.automation.javaskill.Cli','-C',$MainClasses,'.') 'Assemble staged sources with bundled JDK 17'
        $RegressionJarHash = (Get-FileHash -LiteralPath $PackagedJar -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    if (-not $RegressionJarHash -or -not (Test-Path -LiteralPath $PackagedJar -PathType Leaf)) { throw 'Packaged JAR was not built by bundled JDK 17' }
    Test-PinnedHash $PackagedJar $RegressionJarHash "regression JAR before JDK $($Item.jdk_major)"
    $Separator = if ($Platform -eq 'windows') { ';' } else { ':' }
    $RuntimeClassPath = "$PackagedJar$Separator$TestClasses"
    Invoke-Checked $Javac (@('--release','17','-encoding','UTF-8','-Xlint:all','-Werror','-cp',$PackagedJar,'-d',$TestClasses)+$TestFiles) "Tests compile against packaged JAR with JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.CliTest',(Join-Path $Root 'references')) "Contract and real knowledge regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.SolidArchitectureTest') "SOLID regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.ApplicabilityScopeTest') "Applicability regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.ScopedSelectionTest') "Scoped selection regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.ContextDiscoveryTest') "Context discovery regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.FileKnowledgeRepositoryTest') "File knowledge repository regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.KnowledgeIndexValidatorTest') "Knowledge index regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.RuleHistoryValidatorTest') "Rule history regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.PolicyConflictTest') "Policy conflict regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.RuleShowTest') "Rule detail regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.ComparisonEvidenceContractTest') "Comparison and evidence contract regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.LocalJsonInputTest') "JSON input byte-bound regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.RuleContentHistoryTest') "Rule content history regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.InputContractTest') "Input contract regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.OntologyContentIntegrationTest') "Ontology content integration regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-cp',$RuntimeClassPath,'jp.automation.javaskill.EvidenceReadBudgetTest') "Evidence read budget regressions JDK $($Item.jdk_major)"
    Invoke-Checked $Java @('-jar',$PackagedJar,
        '--knowledge-root',(Join-Path $Root 'references'),'validate') "Offline ontology validation JDK $($Item.jdk_major)"
    Test-PinnedHash $PackagedJar $RegressionJarHash "regression JAR after JDK $($Item.jdk_major)"
}
# Fail before provenance/archive creation if any copied input changed during tests.
if ((Convert-SourceSnapshot @(Get-SourceSnapshot $Root $StagedPaths)) -cne $StagedSourceJson) {
    throw 'Staged skill inputs changed during compilation or regression tests'
}
if ((Convert-SourceSnapshot @(Get-SourceSnapshot $SkillRoot $SourcePaths)) -cne $OriginalSourceJson) {
    throw 'Original skill inputs changed during assembly; use a fixed source snapshot'
}
$SourceManifestFile = Join-Path $Root 'staged-source-manifest.json'
$StagedSourceJson | Set-Content -LiteralPath $SourceManifestFile -Encoding utf8
$SourceManifestHash = (Get-FileHash -LiteralPath $SourceManifestFile -Algorithm SHA256).Hash.ToLowerInvariant()
$Report = @{ status='staged'; platform=$Target; manifest=$Lock.id; assembled_utc=[DateTime]::UtcNow.ToString('o');
    jar_sha256=(Get-FileHash -LiteralPath $PackagedJar -Algorithm SHA256).Hash.ToLowerInvariant(); jar_compiler_major=17;
    regression_artifact='java-skill.jar'; regression_jar_sha256=$RegressionJarHash;
    source_manifest_file='staged-source-manifest.json'; source_manifest_sha256=$SourceManifestHash;
    source_manifest_files=$StagedSource.Count;
    source_revision_verified=$false;
    license_approved=([bool](-not $StagingOnly)); lock_sha256=$LockSha256; license_approval_sha256=$ApprovalSha256;
    tests='compile-plus-contract-plus-real-knowledge-coverage-plus-SOLID-plus-applicability-plus-scoped-selection-plus-context-discovery-plus-file-repository-plus-knowledge-index-plus-rule-history-plus-policy-conflicts-plus-rule-show-plus-comparison-evidence-contract-plus-json-input-bound-plus-rule-content-history-plus-input-contract-plus-ontology-content-integration-plus-evidence-read-budget-plus-ontology-validate';
    jdks=@($Provenance); source_archives=$Lock.source_archives }
$Report | ConvertTo-Json -Depth 25 | Set-Content -Path (Join-Path $Root 'provenance.json') -Encoding UTF8
Remove-Item $Temp -Recurse -Force
if ($StagingOnly) { Write-Output "STAGING ONLY — publication forbidden pending license approval: $Root"; return }
$Bundle = "$Root.tar.gz"
& tar -czf $Bundle -C $Output (Split-Path $Root -Leaf)
if ($LASTEXITCODE -ne 0) { throw 'Release archive creation failed' }
Write-Output "Ready for external approval; no automatic GitHub release: $Bundle"
