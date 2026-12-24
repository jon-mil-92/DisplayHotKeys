# Builds the Display Hot Keys app image, which links the app into its own runtime with a class archive of every class
# in it, and injects the UAC/DPI manifest into the launcher

$ErrorActionPreference = 'Stop'
$distDir = $PSScriptRoot
$projectDir = Split-Path $distDir -Parent
$version = '5.3.1'
$jarName = "DisplayHotKeys-$version.jar"
$copyright = "Copyright $([char]0x00A9) 2024-2026 Jonathan R. Miller"
$inputDir = Join-Path $distDir 'input'
$outDir = Join-Path $distDir 'jpackage-out'
$appImage = Join-Path $outDir 'DisplayHotKeys'
$installerLicense = Join-Path $outDir 'InstallerLicense.txt'
$appExe = Join-Path $appImage 'DisplayHotKeys.exe'
$classArchiveName = 'DisplayHotKeys.jsa'
$runtimeImage = Join-Path $outDir 'runtime'
$mainModule = 'com.dhk/com.dhk.main.DhkDriver'
$flatLafDllName = 'flatlaf-windows-x86_64.dll'
$manifest = Join-Path $distDir 'DisplayHotKeys.manifest'
$icon = Join-Path $distDir 'dhk.ico'
$resourceDir = Join-Path $distDir 'jpackage-resources'
$launcherProperties = Join-Path $resourceDir 'DisplayHotKeys.properties'
$dllNames = @('DisplayEventNotifier.dll', 'DisplayInfoOverlay.dll', 'GetDisplay.dll', 'NativeInputHook.dll',
    'SetDisplay.dll', 'StableDisplayId.dll', 'SystemTrayIcon.dll', 'WindowPlacement.dll')
$startLauncherName = 'DisplayHotKeysLauncher.exe'
$startLauncher = Join-Path $distDir $startLauncherName
$uninstallScript = Join-Path $distDir 'uninstall.bat'
$messagesDir = Join-Path $projectDir 'src\main\resources\localization'
$languageSource = Join-Path $projectDir 'src\main\java\com\dhk\localization\Language.java'
$installerLanguagesDir = Join-Path $distDir 'languages'
$installerScript = Join-Path $distDir 'DisplayHotKeysInstaller.iss'

# Modules the app's module graph cannot name. The JVM binds the security providers HTTPS uses, the locale data and
# charsets, and the screen reader bridge as services at launch, and adds the flight recorder when a recording starts
$runtimeOnlyModules = @('jdk.crypto.ec', 'jdk.crypto.mscapi', 'jdk.charsets', 'jdk.localedata', 'jdk.accessibility',
    'jdk.jfr')

# The license and its additional terms live at the project root, while the readme and third-party licenses ship from
# the distribution folder
$docFiles = @(
    (Join-Path $projectDir 'LICENSE.txt'),
    (Join-Path $projectDir 'ADDITIONAL_TERMS.txt'),
    (Join-Path $distDir 'README.txt'),
    (Join-Path $distDir 'MIT_LICENSE_3RD_PARTY.txt'),
    (Join-Path $distDir 'APACHE_2.0_LICENSE_3RD_PARTY.txt')
)

# Reads the key and value of every message in a messages file, skipping comments and blank lines. An Inno Setup messages
# file is read only within the given section, while a properties file has no sections and passes an empty one
function Read-Messages([string] $messagesFile, [string] $section) {
    $messages = @{}
    $currentSection = ''

    foreach ($line in [IO.File]::ReadAllLines($messagesFile)) {
        if ($line -match '^\[(.+)\]\s*$') {
            $currentSection = $Matches[1]
        } elseif ($currentSection -eq $section -and $line -match '^\s*([^#;\s][^=]*?)\s*=(.*)$') {
            $messages[$Matches[1]] = $Matches[2]
        }
    }

    return $messages
}

# Lists every way a language's messages differ from the English ones they translate, so no language ships incomplete
function Compare-Messages([hashtable] $englishMessages, [hashtable] $messages, [string] $languageName) {
    foreach ($key in $englishMessages.Keys) {
        if (-not $messages.ContainsKey($key)) {
            "$languageName is missing $key"

            continue
        }

        # A translation must fill in exactly the placeholders the English message has
        $englishPlaceholders = ([regex]::Matches($englishMessages[$key], '\{\d+\}') | Sort-Object Value) -join ','
        $placeholders = ([regex]::Matches($messages[$key], '\{\d+\}') | Sort-Object Value) -join ','

        if ($englishPlaceholders -ne $placeholders) {
            "$languageName has different placeholders in $key"
        }

        # The message formatter treats an ASCII apostrophe as a quote, which would swallow the placeholders after it
        if ($placeholders -and $messages[$key].Contains("'")) {
            "$languageName uses an ASCII apostrophe beside a placeholder in $key"
        }
    }

    foreach ($key in $messages.Keys) {
        if (-not $englishMessages.ContainsKey($key)) {
            "$languageName has the unknown key $key"
        }
    }
}

# Lists every language one place declares and the other lacks, so each language is wired up everywhere it must be
function Compare-Languages([string[]] $languages, [string[]] $otherLanguages, [string] $source, [string] $otherSource) {
    foreach ($mismatch in Compare-Object $languages $otherLanguages) {
        $missingFrom = if ($mismatch.SideIndicator -eq '<=') { $otherSource } else { $source }
        "Language $($mismatch.InputObject) is missing from $missingFrom"
    }
}

try {
    # Resolve required tools without assuming a fixed drive or PATH layout
    $mvn = (Get-Command mvn -ErrorAction SilentlyContinue).Source

    if (-not $mvn) {
        throw 'mvn not found on PATH (install Maven or add it to PATH)'
    }

    # Resolve GNU make so the native DLLs can be rebuilt from the makefile before packaging
    $make = (Get-Command make -ErrorAction SilentlyContinue).Source

    if (-not $make) {
        throw 'make not found on PATH (install msys2/mingw make or add it to PATH)'
    }

    # Every JDK tool comes from JAVA_HOME, so the runtime, its archive, and the launcher all match one JDK
    if (-not ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe')))) {
        throw 'JAVA_HOME is not set to a valid JDK (bin\java.exe not found)'
    }

    $jdkHome = $env:JAVA_HOME
    $jpackage = Join-Path $jdkHome 'bin\jpackage.exe'
    $jlink = Join-Path $jdkHome 'bin\jlink.exe'
    $jimage = Join-Path $jdkHome 'bin\jimage.exe'

    foreach ($jdkTool in @($jpackage, $jlink, $jimage)) {
        if (-not (Test-Path $jdkTool)) {
            throw "JAVA_HOME has no $(Split-Path $jdkTool -Leaf), so it is not a full JDK: $jdkHome"
        }
    }

    # Find the newest Windows SDK mt.exe under Program Files on whatever drive Windows uses
    $mt = @("${env:ProgramFiles(x86)}\Windows Kits\10\bin", "$env:ProgramFiles\Windows Kits\10\bin") |
        Where-Object { Test-Path $_ } |
        ForEach-Object { Get-ChildItem (Join-Path $_ '*\x64\mt.exe') -ErrorAction SilentlyContinue } |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName

    if (-not $mt) {
        throw 'mt.exe not found (install the Windows 10/11 SDK)'
    }

    # The app targets release 27, so the JDK it is linked from must be a JDK 27. The release file says which version
    # it is without spawning java.exe
    $releaseFile = Join-Path $jdkHome 'release'

    if (-not (Test-Path $releaseFile)) {
        throw "Cannot verify the JDK version: no release file at $jdkHome"
    }

    $versionLine = Get-Content $releaseFile | Where-Object { $_ -like 'JAVA_VERSION=*' } | Select-Object -First 1

    if (-not $versionLine -or $versionLine -notmatch 'JAVA_VERSION="?(\d+)') {
        throw "Cannot determine the JDK feature version from $releaseFile"
    }

    $featureVersion = [int]$Matches[1]

    if ($featureVersion -ne 27) {
        throw "JAVA_HOME must be a JDK 27, but found JDK $featureVersion at $jdkHome"
    }

    Write-Host "Using the JDK at $jdkHome (JDK $featureVersion)"

    # Check every translation before the slow build, so an incomplete language never reaches a package
    Write-Host 'Checking the translations...'

    $translationProblems = @()
    $englishMessages = Read-Messages (Join-Path $messagesDir 'Messages.properties') ''
    $appLanguageTags = @('en')

    # English is the base, so its own file holds no messages and only keeps the lookup off the Windows language
    $translationFiles = Get-ChildItem (Join-Path $messagesDir 'Messages_*.properties') |
        Where-Object { $_.Name -ne 'Messages_en.properties' }

    foreach ($messagesFile in $translationFiles) {
        $languageSuffix = $messagesFile.BaseName.Substring('Messages_'.Length)
        $appLanguageTags += $languageSuffix.Replace('_', '-')

        $messages = Read-Messages $messagesFile.FullName ''
        $translationProblems += @(Compare-Messages $englishMessages $messages $messagesFile.Name)
    }

    # The app only offers the languages its Language enum lists, each by the tag its messages file is named after
    $enumLanguageTags = [regex]::Matches([IO.File]::ReadAllText($languageSource), '(?m)^\s+[A-Z_]+\("([^"]+)"') |
        ForEach-Object { $_.Groups[1].Value }

    $translationProblems += @(Compare-Languages $enumLanguageTags $appLanguageTags 'Language.java' 'the messages files')

    $englishInstallerFile = Join-Path $installerLanguagesDir 'DisplayHotKeys.English.isl'
    $englishInstallerMessages = Read-Messages $englishInstallerFile 'CustomMessages'
    $installerLanguageTags = @()
    $installerLanguageNames = @()

    foreach ($languageFile in Get-ChildItem (Join-Path $installerLanguagesDir 'DisplayHotKeys.*.isl')) {
        $installerLanguageNames += $languageFile.BaseName.Substring('DisplayHotKeys.'.Length)
        $installerMessages = Read-Messages $languageFile.FullName 'CustomMessages'
        $installerLanguageTags += $installerMessages['AppLanguageTag']
        $translationProblems += @(Compare-Messages $englishInstallerMessages $installerMessages $languageFile.Name)
    }

    # The installer only offers the languages its [Languages] section pairs with a messages file here
    $installerSource = [IO.File]::ReadAllText($installerScript)
    $registeredLanguageNames = [regex]::Matches($installerSource, 'DisplayHotKeys\.(\w+)\.isl') |
        ForEach-Object { $_.Groups[1].Value }

    $translationProblems += @(Compare-Languages $installerLanguageNames $registeredLanguageNames `
        'the installer languages folder' 'DisplayHotKeysInstaller.iss')

    # The installer can only offer a default language the app is translated into, and the reverse
    $translationProblems += @(Compare-Languages $appLanguageTags $installerLanguageTags 'the app' 'the installer')

    if ($translationProblems) {
        $translationProblems | ForEach-Object { Write-Host "  $_" -ForegroundColor Red }

        throw 'The translations are incomplete'
    }

    # Build the native DLLs from the makefile first so distribution holds fresh libraries before packaging
    Write-Host 'Building native DLLs with make...'

    # The makefile recipe shells out to unix tools (rm, cp, mkdir, g++, windres) that live in msys' bin dirs
    $msysUsrBin = Split-Path $make -Parent
    $mingwBin = Join-Path (Split-Path $msysUsrBin -Parent) 'mingw64\bin'
    $env:PATH = "$msysUsrBin;$mingwBin;$env:PATH"

    # The makefile derives its javac and JDK includes from JAVA_HOME
    & $make -C $projectDir all

    if ($LASTEXITCODE -ne 0) {
        throw 'Native DLL build (make) failed'
    }

    # Verify the remaining packaging inputs exist before building
    $dllFiles = $dllNames | ForEach-Object { Join-Path $distDir $_ }
    $requiredInputs = @($icon, $manifest, $launcherProperties, $startLauncher, $uninstallScript) + $docFiles + $dllFiles

    foreach ($required in $requiredInputs) {
        if (-not (Test-Path $required)) {
            throw "Required build input not found: $required"
        }
    }

    # Clean generated artifacts from any previous run so the build always starts from a known state
    Write-Host 'Cleaning previous build artifacts...'

    foreach ($dir in @($inputDir, $outDir)) {
        if (Test-Path $dir) {
            Remove-Item $dir -Recurse -Force
        }
    }

    # Maven packages the app module and copies its libraries beside it, and jlink links them all into the runtime, so
    # no jar ships in the app image
    Write-Host 'Building the app module and its libraries for jlink with Maven...'

    & $mvn -f (Join-Path $projectDir 'pom.xml') clean package

    if ($LASTEXITCODE -ne 0) {
        throw 'Maven build failed'
    }

    # Stage the jpackage input, which the app folder receives beside the runtime that holds the app itself
    New-Item -ItemType Directory -Path $inputDir | Out-Null

    foreach ($dll in $dllNames) {
        Copy-Item (Join-Path $distDir $dll) $inputDir
    }

    # Link the app and its libraries into their own runtime. The class archive checks that runtime's module image by
    # size alone, so no timestamp that a copy or an unzip changes can turn the archive away
    Write-Host 'Linking the runtime...'

    $appJar = Join-Path $projectDir "target\$jarName"
    $modulesDir = Join-Path $projectDir 'target\modules'
    $rootModules = (@('com.dhk') + $runtimeOnlyModules) -join ','

    # Locale data is only kept for the languages the app is translated into
    $appLocales = ($appLanguageTags | ForEach-Object { $_.Split('-')[0] } | Sort-Object -Unique) -join ','

    # The JDK ships no jmods folder, so jlink links the JDK's own modules from its runtime image
    & $jlink --module-path "$appJar;$modulesDir" --add-modules $rootModules "--include-locales=$appLocales" `
        --no-header-files --no-man-pages --output $runtimeImage

    if ($LASTEXITCODE -ne 0) {
        throw 'jlink failed'
    }

    # The archive holds every class in the runtime, so it needs no record of what the app loads. The JDK's own list goes
    # first to keep what its default archive holds, such as the pregenerated lambda forms
    Write-Host 'Building the class archive...'

    $classListLines = [Collections.Generic.List[string]]::new()
    $listedClasses = [Collections.Generic.HashSet[string]]::new()

    foreach ($line in [IO.File]::ReadAllLines((Join-Path $runtimeImage 'lib\classlist'))) {
        if ($line -and -not $line.StartsWith('#')) {
            $classListLines.Add($line)
            $null = $listedClasses.Add($line.Split(' ')[0])
        }
    }

    $imageEntries = & $jimage list (Join-Path $runtimeImage 'lib\modules')

    if ($LASTEXITCODE -ne 0) {
        throw 'jimage could not list the runtime'
    }

    foreach ($imageEntry in $imageEntries) {
        $entryName = $imageEntry.Trim()

        if ($entryName.EndsWith('.class') -and $entryName -ne 'module-info.class' -and
            -not $entryName.StartsWith('META-INF/')) {
            $className = $entryName.Substring(0, $entryName.Length - '.class'.Length)

            if ($listedClasses.Add($className)) {
                $classListLines.Add($className)
            }
        }
    }

    # The JVM reads the list line by line, so it is written with plain line feeds
    $classListFile = Join-Path $outDir 'DisplayHotKeys.classlist'
    [IO.File]::WriteAllText($classListFile, ($classListLines -join "`n") + "`n")

    # The archive only applies under the collector it was dumped with, so the launcher and the dump share these options
    $gcOptions = @('-XX:+UseZGC')
    $nativeAccessOption = '--enable-native-access=com.dhk,com.formdev.flatlaf'
    $classArchive = Join-Path $inputDir $classArchiveName
    $runtimeJava = Join-Path $runtimeImage 'bin\java.exe'

    # The dump uses the launcher's module options, so the JVM keeps its optimized module handling instead of reporting
    # a mismatch. The resolution property keeps out the full module graph, whose archived objects would add about 35 MB
    # of working set, so the JVM still reports at launch that it cannot use the archived heap data
    $dumpOutput = & $runtimeJava @gcOptions -Xshare:dump -Xlog:cds "-XX:SharedClassListFile=$classListFile" `
        "-XX:SharedArchiveFile=$classArchive" '-Djdk.module.showModuleResolution=false' $nativeAccessOption `
        -m $mainModule

    if ($LASTEXITCODE -ne 0) {
        $dumpOutput | ForEach-Object { Write-Host "  $_" -ForegroundColor Red }

        throw 'The class archive dump failed'
    }

    # The JDK leaves out the flight recorder's classes until a recording resolves jdk.jfr, and by design skips classes
    # used only while dumping or generated at runtime, so any other class it skips or cannot find is missing
    $intendedSkipReasons = @('used only when dumping CDS archive', 'dynamically generated')

    $skippedClasses = @($dumpOutput | Select-String 'Skipping (\S+): (.+)$' |
        Where-Object { $_.Matches[0].Groups[2].Value -notin $intendedSkipReasons } |
        ForEach-Object { $_.Matches[0].Groups[1].Value })

    $unfoundClasses = @($dumpOutput | Select-String 'Preload Warning: Cannot find (\S+)' |
        ForEach-Object { $_.Matches[0].Groups[1].Value })

    $missingClasses = @($skippedClasses + $unfoundClasses |
        Where-Object { -not ($_.StartsWith('jdk/jfr/') -or $_.StartsWith('jdk/internal/event/')) } |
        Sort-Object -Unique)

    if ($missingClasses) {
        $missingClasses | ForEach-Object { Write-Host "  $_" -ForegroundColor Red }

        throw 'The class archive is missing classes the runtime holds'
    }

    # The JVM writes the archive read-only, which would block the installer and a portable copy from replacing it
    Set-ItemProperty -Path $classArchive -Name IsReadOnly -Value $false
    Remove-Item $classListFile

    Write-Host "Class archive: $([math]::Round((Get-Item $classArchive).Length / 1MB, 1)) MB"

    # FlatLaf loads its native library from the app folder, instead of writing a copy to the temp folder every launch
    Write-Host 'Extracting the FlatLaf native library...'

    $flatLafJar = Get-ChildItem (Join-Path $modulesDir 'flatlaf-[0-9]*.jar') | Select-Object -First 1

    if (-not $flatLafJar) {
        throw "No FlatLaf jar found in $modulesDir"
    }

    Add-Type -AssemblyName System.IO.Compression.FileSystem

    $flatLafArchive = [IO.Compression.ZipFile]::OpenRead($flatLafJar.FullName)

    try {
        $flatLafDllEntry = $flatLafArchive.GetEntry("com/formdev/flatlaf/natives/$flatLafDllName")

        if (-not $flatLafDllEntry) {
            throw "The FlatLaf jar holds no $flatLafDllName"
        }

        [IO.Compression.ZipFileExtensions]::ExtractToFile($flatLafDllEntry, (Join-Path $inputDir $flatLafDllName))
    } finally {
        $flatLafArchive.Dispose()
    }

    # The archive is mapped where it was dumped, since moving it would make each page a private copy. FlatLaf finds its
    # native library through the library path, and the app reads the archive ahead to warm the file cache
    $javaOptions = @(
        $nativeAccessOption,
        '-Djava.library.path=$APPDIR',
        '-Dflatlaf.nativeLibraryPath=system',
        '-Xms48m',
        '-Xmx384m'
    ) + $gcOptions + @(
        '-XX:SoftMaxHeapSize=256m',
        '-XX:ZUncommitDelay=30',
        "-XX:SharedArchiveFile=`$APPDIR\$classArchiveName",
        '-XX:+UnlockDiagnosticVMOptions',
        '-XX:ArchiveRelocationMode=0',
        "-Ddhk.classArchive=`$APPDIR\$classArchiveName"
    )

    $jpackageArgs = @(
        '--type', 'app-image',
        '--name', 'DisplayHotKeys',
        '--app-version', $version,
        '--vendor', 'Jonathan R. Miller',
        '--copyright', $copyright,
        '--description', 'Display Hot Keys - Apply display settings with hot keys',
        '--icon', $icon,
        '--resource-dir', $resourceDir,
        '--input', $inputDir,
        '--module', $mainModule,
        '--runtime-image', $runtimeImage,
        '--dest', $outDir
    )

    foreach ($javaOption in $javaOptions) {
        $jpackageArgs += '--java-options', $javaOption
    }

    Write-Host 'Running jpackage...'

    & $jpackage @jpackageArgs

    if ($LASTEXITCODE -ne 0) {
        throw 'jpackage failed'
    }

    # The image holds its own copy of the runtime, so the linked one was only staging
    Remove-Item $runtimeImage -Recurse -Force

    # jpackage marks the app executable read-only, which would block the resource rewrite, so that flag is cleared first
    Set-ItemProperty -Path $appExe -Name IsReadOnly -Value $false

    # Replace the first resource with the manifest that raises the app to the rights it needs
    Write-Host "Injecting manifest with $mt ..."

    & $mt -nologo -manifest $manifest "-outputresource:$appExe;#1"

    if ($LASTEXITCODE -ne 0) {
        throw 'mt.exe manifest injection failed'
    }

    # The archive must map where it was dumped, which also catches a JDK update that drops the relocation option. It
    # must also match the launcher's module options and hold no full module graph, which catches a JDK update that
    # stops the resolution property from keeping that graph out
    Write-Host 'Checking that the class archive maps where it was dumped...'

    $imageAppDir = Join-Path $appImage 'app'
    $imageJava = Join-Path $appImage 'runtime\bin\java.exe'
    $checkOptions = @($javaOptions | ForEach-Object { $_.Replace('$APPDIR', $imageAppDir) })

    # A dry run loads the main module like the launcher without running the app, so the log is all it prints
    $mappingLog = @(& $imageJava @checkOptions -Xshare:on -Xlog:cds --dry-run -m $mainModule)

    if ($LASTEXITCODE -ne 0 -or -not ($mappingLog -match 'Mapped static +region') -or
        ($mappingLog -match 'alternative address') -or ($mappingLog -match 'Mismatched values') -or
        ($mappingLog -match 'full module graph: enabled')) {
        $mappingLog | ForEach-Object { Write-Host "  $_" -ForegroundColor Red }

        throw 'The class archive did not map where it was dumped with the launcher''s module options'
    }

    # Place the unelevated launcher beside the app executable so shortcuts start the app without a consent prompt
    Write-Host 'Copying the launcher into the app image...'

    Copy-Item $startLauncher $appImage

    # A portable copy has no uninstaller, so ship the cleanup script that removes the task it leaves behind
    Write-Host 'Copying the portable uninstall script into the app image...'

    Copy-Item $uninstallScript $appImage

    # Ship the readme and licenses beside the app so the image is the complete portable package
    Write-Host 'Copying the readme and license files into the app image...'

    foreach ($docFile in $docFiles) {
        Copy-Item $docFile $appImage
    }

    # The installer's license page shows a single file, so combine the additional terms and the license in the order
    # the app's License dialog shows them. It sits beside the app image, so only the installer uses it, and its UTF-8
    # BOM lets Inno Setup read any non-ASCII character correctly
    Write-Host 'Combining the additional terms and the license for the installer...'

    $additionalTerms = [IO.File]::ReadAllText((Join-Path $projectDir 'ADDITIONAL_TERMS.txt')).TrimEnd()
    $license = [IO.File]::ReadAllText((Join-Path $projectDir 'LICENSE.txt'))
    $utf8WithBom = New-Object System.Text.UTF8Encoding $true
    [IO.File]::WriteAllText($installerLicense, $additionalTerms + "`r`n`r`n`r`n" + $license, $utf8WithBom)

    # The input folder is only staging for jpackage, so clean it up
    Remove-Item $inputDir -Recurse -Force

    Write-Host ''
    Write-Host "Done. App image at: $appImage"
    Write-Host 'Next: Compile DisplayHotKeysInstaller.iss (Inno Setup) to build the installer.'

    $buildExitCode = 0
} catch {
    Write-Host ''
    Write-Host "BUILD FAILED: $($_.Exception.Message)" -ForegroundColor Red

    # Report the failure through the exit code so a caller chaining this script can detect it
    $buildExitCode = 1
} finally {
    # Keep a double-clicked window open so the build output stays readable. A caller with no console to press Enter in
    # skips the wait, so it gets the build's exit code instead of a failed prompt
    if (-not [Console]::IsInputRedirected -and [Environment]::GetCommandLineArgs() -notcontains '-NonInteractive') {
        Write-Host ''
        Read-Host 'Press Enter to close this window'
    }

    exit $buildExitCode
}
