@echo off
chcp 65001 >nul
setlocal
if "%~1"=="" goto hilfe
set "ARGS="
set /p TITEL=Titel des Buchs (Enter = Ordnername): 
set /p AUTOR=Autor (Enter = Unbekannt): 
set /p SPRACHE=Sprache der Buchtexte, eng oder deu (Enter = eng): 
if defined TITEL set ARGS=%ARGS% --titel "%TITEL%"
if defined AUTOR set ARGS=%ARGS% --autor "%AUTOR%"
if defined SPRACHE set ARGS=%ARGS% --sprache %SPRACHE%
echo.
py -3 "%~dp0buch2epub.py" "%~1" %ARGS%
echo.
pause
exit /b
:hilfe
echo Ziehe einen Ordner mit Buchfotos auf diese Datei.
pause
