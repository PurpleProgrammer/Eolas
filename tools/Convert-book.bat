@echo off
chcp 65001 >nul
setlocal
if "%~1"=="" goto help
set "ARGS="
set /p TITLE=Book title (Enter = folder name): 
set /p AUTHOR=Author (Enter = Unknown): 
set /p LANG_=Language of the book text, eng or deu (Enter = eng): 
if defined TITLE set ARGS=%ARGS% --title "%TITLE%"
if defined AUTHOR set ARGS=%ARGS% --author "%AUTHOR%"
if defined LANG_ set ARGS=%ARGS% --lang %LANG_%
echo.
py -3 "%~dp0buch2epub.py" "%~1" %ARGS%
echo.
pause
exit /b
:help
echo Drag a folder with book photos onto this file.
pause
