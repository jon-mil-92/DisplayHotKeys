#define MyAppName "Display Hot Keys"
#define MyAppVersion "5.5.1"
#define MyAppCopyright "Copyright (C) 2024-2026 Jonathan R. Miller"
#define MyAppPublisher "Jonathan R. Miller"
#define MyAppURL "https://github.com/jon-mil-92/DisplayHotKeys"
#define MyAppExeName "DisplayHotKeys.exe"
#define MyAppLauncherExeName "DisplayHotKeysLauncher.exe"
#define MySettingsDirName "DisplayHotKeys"
#define MySettingsFileName "settings.ini"
#define MyDefaultsFileName "defaults.ini"
#define MyLockFileName "DisplayHotKeys.lock"
#define MyStartupFilePath "AppData\Roaming\Microsoft\Windows\Start Menu\Programs\Startup\StartDisplayHotKeys.bat"
#define MyUpdateCheckDirPath "AppData\Local\DisplayHotKeys"
#define MyUpdateCheckFileName "update-check.properties"
#define ProfileListKey "SOFTWARE\Microsoft\Windows NT\CurrentVersion\ProfileList"
#define DistDir SourcePath

[Setup]
AppId={{8600871E-B870-4E14-807C-E37606DD0855}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppCopyright={#MyAppCopyright}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
AppUpdatesURL={#MyAppURL}
VersionInfoVersion={#MyAppVersion}
VersionInfoDescription={#MyAppName} Installer
DefaultDirName={autopf}\{#MyAppName}
DisableDirPage=yes
DisableProgramGroupPage=yes
UninstallDisplayIcon={app}\{#MyAppExeName}
LicenseFile={#DistDir}\jpackage-out\InstallerLicense.txt
WizardStyle=modern
CloseApplications=force
CloseApplicationsFilter=*.exe,*.dll
RestartApplications=no
OutputDir={#DistDir}
OutputBaseFilename=DisplayHotKeysInstaller
SetupIconFile={#DistDir}\dhk.ico
Compression=lzma
SolidCompression=yes

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl,{#DistDir}\languages\DisplayHotKeys.English.isl"
Name: "german"; MessagesFile: "compiler:Languages\German.isl,{#DistDir}\languages\DisplayHotKeys.German.isl"
Name: "spanish"; MessagesFile: "compiler:Languages\Spanish.isl,{#DistDir}\languages\DisplayHotKeys.Spanish.isl"
Name: "french"; MessagesFile: "compiler:Languages\French.isl,{#DistDir}\languages\DisplayHotKeys.French.isl"
Name: "italian"; MessagesFile: "compiler:Languages\Italian.isl,{#DistDir}\languages\DisplayHotKeys.Italian.isl"
Name: "brazilianportuguese"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl,{#DistDir}\languages\DisplayHotKeys.BrazilianPortuguese.isl"
Name: "russian"; MessagesFile: "compiler:Languages\Russian.isl,{#DistDir}\languages\DisplayHotKeys.Russian.isl"
Name: "japanese"; MessagesFile: "compiler:Languages\Japanese.isl,{#DistDir}\languages\DisplayHotKeys.Japanese.isl"
Name: "korean"; MessagesFile: "compiler:Languages\Korean.isl,{#DistDir}\languages\DisplayHotKeys.Korean.isl"
Name: "chinesesimplified"; MessagesFile: "compiler:Languages\ChineseSimplified.isl,{#DistDir}\languages\DisplayHotKeys.ChineseSimplified.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[Files]
// The portable cleanup script ships only in the portable package, so exclude it
Source: "{#DistDir}\jpackage-out\DisplayHotKeys\*"; DestDir: "{app}"; Excludes: "uninstall.bat"; Flags: ignoreversion recursesubdirs createallsubdirs

[INI]
// The app switches to the language picked for setup after every install, which the new install ID marks
Filename: "{app}\{#MyDefaultsFileName}"; Section: "Application"; Key: "defaultLanguage"; String: "{cm:AppLanguageTag}"
Filename: "{app}\{#MyDefaultsFileName}"; Section: "Application"; Key: "installId"; String: "{code:GetInstallId}"

[Icons]
Name: "{autoprograms}\{#MyAppName}"; Filename: "{app}\{#MyAppLauncherExeName}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppLauncherExeName}"; Tasks: desktopicon

[InstallDelete]
// Clear the app's root files and folders, including names older versions used, so an upgrade keeps no stale file
Type: filesandordirs; Name: {app}\DisplayHotKeys.exe;
Type: filesandordirs; Name: {app}\DisplayHotKeysLauncher.exe;
Type: filesandordirs; Name: {app}\README.txt;
Type: filesandordirs; Name: {app}\LICENSE.txt;
Type: filesandordirs; Name: {app}\ADDITIONAL_TERMS.txt;
Type: filesandordirs; Name: {app}\MIT_LICENSE_3RD_PARTY.txt;
Type: filesandordirs; Name: {app}\APACHE_2.0_LICENSE_3RD_PARTY.txt;
Type: filesandordirs; Name: {app}\app;
Type: filesandordirs; Name: {app}\runtime;
Type: filesandordirs; Name: {app}\SetDisplay.exe;
Type: filesandordirs; Name: {app}\APACHE_LICENSE_3RD_PARTY.txt;
Type: filesandordirs; Name: {app}\AGPL_3.0_LICENSE_3RD_PARTY.txt;
Type: filesandordirs; Name: {app}\JDK;
Type: filesandordirs; Name: {app}\EnumDisplayIds.dll;
Type: filesandordirs; Name: {app}\EnumDisplayModes.dll;
Type: filesandordirs; Name: {app}\SetDisplay.dll;
Type: filesandordirs; Name: {app}\GetDisplay.dll;
Type: filesandordirs; Name: {app}\StableDisplayId.dll;
Type: filesandordirs; Name: {app}\DisplayEventNotifier.dll;
Type: filesandordirs; Name: {app}\SystemTrayIcon.dll;
Type: filesandordirs; Name: {app}\NativeInputHook.dll;
Type: filesandordirs; Name: {app}\DisplayInfoOverlay.dll;
Type: filesandordirs; Name: {app}\WindowPlacement.dll;

[Code]
const
  EM_GETRECT = $00B2;
  EM_LINEINDEX = $00BB;
  EM_LINELENGTH = $00C1;
  EM_POSFROMCHAR = $00D6;

type
  TPointL = record
    X: Longint;
    Y: Longint;
  end;

function SendRectMessage(WindowHandle: HWND; MessageId: Cardinal; WordParam: NativeInt; var Rect: TRect): NativeInt;
  external 'SendMessageW@user32.dll stdcall';

function SendPointMessage(WindowHandle: HWND; MessageId: Cardinal; var Point: TPointL; LongParam: NativeInt): NativeInt;
  external 'SendMessageW@user32.dll stdcall';

function GetInstallId(Param: String): String;
begin
  // Every install writes a new value, so the app can tell a reinstall in the same language from no install at all
  Result := GetDateTimeString('yyyymmddhhnnss', #0, #0);
end;

procedure ForceCloseRunningApp;
var
  TaskKillResultCode: Integer;
  WaitResultCode: Integer;
  ProcessNames: String;
begin
  // Force close the running app (the launcher and its JVM child) before its files are replaced or removed
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/f /t /im {#MyAppExeName}', '',
    SW_HIDE, ewWaitUntilTerminated, TaskKillResultCode);

  // The launcher is a separate image, so it survives the kill above and can still hold a handle
  Exec(ExpandConstant('{sys}\taskkill.exe'), '/f /t /im {#MyAppLauncherExeName}', '',
    SW_HIDE, ewWaitUntilTerminated, TaskKillResultCode);

  // A kill only requests termination, so wait for the exits, which Windows signals after closing the file handles
  ProcessNames := ChangeFileExt('{#MyAppExeName}', '') + ', ' + ChangeFileExt('{#MyAppLauncherExeName}', '');
  Exec(ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe'),
    '-NoProfile -NonInteractive -Command "Wait-Process -Name ' + ProcessNames + ' -ErrorAction SilentlyContinue"', '',
    SW_HIDE, ewWaitUntilTerminated, WaitResultCode);
end;

procedure RemoveTask;
var
  TaskDeleteResultCode: Integer;
begin
  // Delete the task that would otherwise outlive the uninstall and fail to start every login
  Exec(ExpandConstant('{sys}\schtasks.exe'), '/Delete /TN "{#MyAppName}" /F', '',
    SW_HIDE, ewWaitUntilTerminated, TaskDeleteResultCode);
end;

function GetUserProfileRoots: TStringList;
var
  ProfileSids: TArrayOfString;
  ProfilePath: String;
  SidIndex: Integer;
begin
  Result := TStringList.Create;

  if not RegGetSubkeyNames(HKEY_LOCAL_MACHINE, '{#ProfileListKey}', ProfileSids) then
    Exit;

  for SidIndex := 0 to GetArrayLength(ProfileSids) - 1 do
  begin
    // Only user accounts hold app state, so this prefix skips the built-in system and service profiles
    if Pos('S-1-5-21-', ProfileSids[SidIndex]) <> 1 then
      Continue;

    if RegQueryStringValue(HKEY_LOCAL_MACHINE, '{#ProfileListKey}\' + ProfileSids[SidIndex], 'ProfileImagePath',
      ProfilePath) then
      Result.Add(ProfilePath);
  end;
end;

function GetProfileSettingsDirs: TStringList;
var
  ProfileRoots: TStringList;
  SettingsDir: String;
  RootIndex: Integer;
begin
  Result := TStringList.Create;
  ProfileRoots := GetUserProfileRoots;

  try
    for RootIndex := 0 to ProfileRoots.Count - 1 do
    begin
      // The app builds this path from the profile root itself
      SettingsDir := ProfileRoots[RootIndex] + '\Documents\{#MySettingsDirName}';

      if DirExists(SettingsDir) then
        Result.Add(SettingsDir);
    end;
  finally
    ProfileRoots.Free;
  end;
end;

procedure RemoveStartupFiles;
var
  ProfileRoots: TStringList;
  RootIndex: Integer;
begin
  ProfileRoots := GetUserProfileRoots;

  try
    // The app falls back to this file when it cannot register the task, so it would fail to start at every login
    for RootIndex := 0 to ProfileRoots.Count - 1 do
      DeleteFile(ProfileRoots[RootIndex] + '\{#MyStartupFilePath}');
  finally
    ProfileRoots.Free;
  end;
end;

procedure RemoveUpdateCheckFiles;
var
  ProfileRoots: TStringList;
  UpdateCheckDir: String;
  RootIndex: Integer;
begin
  ProfileRoots := GetUserProfileRoots;

  try
    // The app keeps its last update check here for itself, so this is no setting to ask about
    for RootIndex := 0 to ProfileRoots.Count - 1 do
    begin
      UpdateCheckDir := ProfileRoots[RootIndex] + '\{#MyUpdateCheckDirPath}';
      DeleteFile(UpdateCheckDir + '\{#MyUpdateCheckFileName}');

      // Leave the folder alone unless the removed file was the only thing in it
      RemoveDir(UpdateCheckDir);
    end;
  finally
    ProfileRoots.Free;
  end;
end;

procedure RemoveSettings;
var
  SettingsDirs: TStringList;
  SettingsPrompt: String;
  DirIndex: Integer;
begin
  SettingsDirs := GetProfileSettingsDirs;

  try
    // Only offer to delete settings that actually exist, so a clean uninstall is not interrupted
    if SettingsDirs.Count = 0 then
      Exit;

    // The prompt comes in the language picked for setup, which the uninstaller keeps using
    SettingsPrompt := CustomMessage('RemoveSettingsPrompt');

    if SuppressibleMsgBox(SettingsPrompt, mbConfirmation, MB_YESNO or MB_DEFBUTTON2, IDNO) <> IDYES then
      Exit;

    for DirIndex := 0 to SettingsDirs.Count - 1 do
    begin
      DeleteFile(SettingsDirs[DirIndex] + '\{#MySettingsFileName}');

      // The app leaves its single-instance lock file behind on exit, which would otherwise keep the folder populated
      DeleteFile(SettingsDirs[DirIndex] + '\{#MyLockFileName}');

      // Leave the folder alone unless the removed files were the only things in it
      RemoveDir(SettingsDirs[DirIndex]);
    end;
  finally
    SettingsDirs.Free;
  end;
end;

procedure RemoveInstallerDefaults;
begin
  // The [INI] uninstall flags would only empty this file, and the leftover file would keep the app folder in place
  DeleteFile(ExpandConstant('{app}\{#MyDefaultsFileName}'));
end;

procedure InitializeWizard;
var
  LicenseMemo: TRichEditViewer;
  FormatRect: TRect;
  LineEnd: TPointL;
  LineStart: Integer;
  LineIndex: Integer;
  WidestLineEnd: Integer;
begin
  LicenseMemo := WizardForm.LicenseMemo;
  WidestLineEnd := 0;

  // The memo's own layout places each line's end, because a GDI measure of the same text drifts a few pixels per run
  for LineIndex := 0 to LicenseMemo.Lines.Count - 1 do
  begin
    LineStart := SendMessage(LicenseMemo.Handle, EM_LINEINDEX, LineIndex, 0);
    SendPointMessage(LicenseMemo.Handle, EM_POSFROMCHAR, LineEnd,
      LineStart + SendMessage(LicenseMemo.Handle, EM_LINELENGTH, LineStart, 0));

    if LineEnd.X > WidestLineEnd then
      WidestLineEnd := LineEnd.X;
  end;

  // The license is hard-wrapped narrower than the page, so end the text area exactly where its widest line does
  SendRectMessage(LicenseMemo.Handle, EM_GETRECT, 0, FormatRect);
  LicenseMemo.Width := LicenseMemo.Width - (FormatRect.Right - WidestLineEnd);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  // Close the app before the in-use scan runs, so an upgrade over a running copy never prompts
  ForceCloseRunningApp;

  // An empty result lets the installation proceed
  Result := '';
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usUninstall then
  begin
    // Close the app only once the uninstall is confirmed, and before its files are removed
    ForceCloseRunningApp;
    RemoveTask;
    RemoveStartupFiles;
    RemoveUpdateCheckFiles;
    RemoveSettings;
    RemoveInstallerDefaults;
  end;
end;
