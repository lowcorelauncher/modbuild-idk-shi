#ifndef MyAppVersion
  #define MyAppVersion "1.3.4"
#endif
#ifndef MyAppVersion4
  #define MyAppVersion4 MyAppVersion + ".0"
#endif

[Setup]
AppId={{C78E4F10-5629-4B9A-992B-0E49D372861F}
AppName=LowCore Client
AppVersion={#MyAppVersion}
AppPublisher=LowCore Studios
AppPublisherURL=https://github.com/lowcorelauncher/LowCore-Launcher-WEBSITE-
AppSupportURL=https://github.com/lowcorelauncher/LowCore-Launcher-WEBSITE-
AppUpdatesURL=https://github.com/lowcorelauncher/LowCore-Launcher-WEBSITE-/releases
DefaultDirName={autopf}\LowCoreClient
DefaultGroupName=LowCore Client
OutputDir=release_out_win
OutputBaseFilename=LowCoreClientSetup
#if FileExists("assets\logo.ico")
SetupIconFile=assets\logo.ico
#endif
UninstallDisplayIcon={app}\main.exe
Compression=lzma2
SolidCompression=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
WizardStyle=modern dynamic
CloseApplications=force
VersionInfoVersion={#MyAppVersion4}
VersionInfoCompany=LowCore Studios
VersionInfoDescription=LowCore Client Setup
VersionInfoCopyright=Copyright (C) 2026 LowCore Studios
VersionInfoProductName=LowCore Client
VersionInfoProductVersion={#MyAppVersion4}

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "nuitka_dist\main.dist\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
#if FileExists("assets\logo.ico")
Name: "{group}\LowCore Client"; Filename: "{app}\main.exe"; WorkingDir: "{app}"; IconFilename: "{app}\assets\logo.ico"
Name: "{autodesktop}\LowCore Client"; Filename: "{app}\main.exe"; WorkingDir: "{app}"; IconFilename: "{app}\assets\logo.ico"; Tasks: desktopicon
#else
Name: "{group}\LowCore Client"; Filename: "{app}\main.exe"; WorkingDir: "{app}"
Name: "{autodesktop}\LowCore Client"; Filename: "{app}\main.exe"; WorkingDir: "{app}"; Tasks: desktopicon
#endif

[Run]
Filename: "{app}\main.exe"; WorkingDir: "{app}"; Description: "{cm:LaunchProgram,LowCore Client}"; Flags: nowait postinstall skipifsilent
