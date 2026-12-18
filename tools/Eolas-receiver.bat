@echo off
rem Starts the Eolas receiver. Books go into the parent folder of this folder.
rem It closes itself after one complete book; add --stay to keep it running.
title Eolas receiver
py -3 "%~dp0eolas-receiver.py" %*
