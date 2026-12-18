@echo off
rem Starts the Eolas receiver. Books go into the parent folder of this folder.
title Eolas receiver
py -3 "%~dp0eolas-receiver.py" %*
pause
