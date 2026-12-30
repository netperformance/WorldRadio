@echo off
cd /d "%~dp0"
set PYTHONUTF8=1
python sender_pruefen.py --protokoll daten\lauf.log
