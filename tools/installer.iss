; Proliferate fork: the Windows installer, made with Inno Setup (tools/make-installer.ps1 runs this). GPL-3.0-or-later.
; It replaces the jpackage/WiX installer, which took 11 to 15 minutes to build. For one user, no administrator needed.
; Updates inside the app don't use it: they swap app\, runtime\ and home\ in place (bridge/src/mtgar/bridge/Updater.java).
;   /KEEPOLD on the installer's command line: leave a version installed by the old installer alone (tests).
#ifndef AppVersion
  #error Run tools\make-installer.ps1
#endif

[Setup]
AppId={{B0C5B7E4-3A0E-4B53-9B6E-6F2B1D0E7A51}
AppName=Nenuco The Gathering
AppVersion={#AppVersion}
AppPublisher=Nenuco The Gathering (fan project)
AppPublisherURL=https://github.com/{#Repo}
DefaultDirName={autopf}\Nenuco The Gathering
DefaultGroupName=Nenuco The Gathering
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
; an open app is closed by the installer, not by the player
CloseApplications=force
RestartApplications=no
LicenseFile={#Root}\LICENSE
SetupIconFile={#Root}\tools\assets\brand\nenuco.ico
UninstallDisplayIcon={app}\Proliferate.exe
WizardStyle=modern
OutputDir={#OutDir}
OutputBaseFilename=Nenuco The Gathering-{#AppVersion}
; several processor cores; "max" and solid made it slower for a few MB
Compression=lzma2/normal
SolidCompression=yes
LZMAUseSeparateProcess=yes
LZMANumBlockThreads=4

[Tasks]
Name: desktopicon; Description: "{cm:CreateDesktopIcon}"

[InstallDelete]
; the shortcuts of the versions called "Proliferate WACK" (up to 0.8.2)
Type: files; Name: "{autoprograms}\Proliferate WACK\Proliferate WACK.lnk"
Type: dirifempty; Name: "{autoprograms}\Proliferate WACK"
Type: files; Name: "{autodesktop}\Proliferate WACK.lnk"
; installing over an older version: files the new one no longer has must not stay behind (logs do)
Type: filesandordirs; Name: "{app}\app"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\runtime"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\home\web"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\previous-version"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\.update-new"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\.update-failed"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\home\forge-run\res"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\home\forge-run\cardsync-pending"; Check: IsUpgrade
Type: filesandordirs; Name: "{app}\home\forge-run\cardsync-staging"; Check: IsUpgrade
Type: files; Name: "{app}\home\forge-run\cardsync-auto.json"; Check: IsUpgrade

[Files]
Source: "{#App}\*"; DestDir: "{app}"; Flags: recursesubdirs createallsubdirs ignoreversion

[Icons]
Name: "{group}\Nenuco The Gathering"; Filename: "{app}\Proliferate.exe"
Name: "{autodesktop}\Nenuco The Gathering"; Filename: "{app}\Proliferate.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Proliferate.exe"; Description: "{cm:LaunchProgram,Nenuco The Gathering}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; what the app and its updates made in their own folders. Decks and results are in Documents\Proliferate and stay
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\home"
Type: filesandordirs; Name: "{app}\previous-version"
Type: filesandordirs; Name: "{app}\.update-new"
Type: filesandordirs; Name: "{app}\.update-failed"
Type: files; Name: "{app}\Proliferate.exe"
Type: dirifempty; Name: "{app}"

[Code]
const OldUpgradeCode = '{6F1D2C8E-9A47-4F3B-8D52-1C7E5B9A0E34}';   // the jpackage installer's (0.5.0 to 0.6.0)

function IsUpgrade: Boolean;
begin
  Result := FileExists(ExpandConstant('{app}\Proliferate.exe'));
end;

function KeepOld: Boolean;
var I: Integer;
begin
  Result := False;
  for I := 1 to ParamCount do if CompareText(ParamStr(I), '/KEEPOLD') = 0 then Result := True;
end;

{ A version from the old installer is a separate program to Windows: take it off, or there would be two in the Start menu. }
procedure RemoveOldInstaller;
var Installer, Found: Variant; I, Code: Integer; Product: String;
begin
  try
    Installer := CreateOleObject('WindowsInstaller.Installer');
    Found := Installer.RelatedProducts(OldUpgradeCode);
    for I := 0 to Found.Count - 1 do begin
      Product := Found.Item(I);
      Log('Removing the version of the old installer: ' + Product);
      if KeepOld then Log('/KEEPOLD: left alone')
      else if not Exec(ExpandConstant('{sys}\msiexec.exe'), '/x ' + Product + ' /qn /norestart', '', SW_HIDE, ewWaitUntilTerminated, Code) or (Code <> 0) then
        Log('It could not be removed (' + IntToStr(Code) + '). It can be removed in Windows Settings > Apps.');
    end;
    Log('Versions of the old installer found: ' + IntToStr(Found.Count));
  except
    Log('Looking for the old installer: ' + GetExceptionMessage);
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
begin
  if CurStep = ssInstall then RemoveOldInstaller;
end;
