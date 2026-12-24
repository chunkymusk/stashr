; Stashr used to be called Fetchly and still lives in a folder with that name on upgraded computers.
; Install into Programs\Stashr instead. The old version's own uninstaller then removes the old folder;
; the library, playlists and settings are elsewhere (%APPDATA%\Stashr) and are not touched.
!macro customInit
  StrLen $R8 "\Fetchly"
  StrCpy $R9 $INSTDIR "" -$R8
  ${If} $R9 == "\Fetchly" ; NSIS compares without regard to case
    ; The installer only closes a running app inside the folder it installs to, so close this one here.
    nsExec::Exec 'taskkill /IM Stashr.exe'
    Pop $R7
    ${If} $R7 == 0
      Sleep 2500
      nsExec::Exec 'taskkill /F /T /IM Stashr.exe'
      Pop $R7
    ${EndIf}
    StrCpy $INSTDIR $INSTDIR -$R8
    StrCpy $INSTDIR "$INSTDIR\Stashr"
  ${EndIf}
!macroend

; Runs after the new files are in place. If the old folder is still there (its uninstaller was missing or
; not registered), remove it. Only a folder that holds this app is touched.
!macro customInstall
  StrCpy $R9 "$LOCALAPPDATA\Programs\Fetchly"
  ${If} $INSTDIR != $R9
    ${If} ${FileExists} "$R9\Uninstall Stashr.exe"
    ${OrIf} ${FileExists} "$R9\Uninstall Fetchly.exe"
      RMDir /r "$R9"
    ${EndIf}
  ${EndIf}
!macroend
