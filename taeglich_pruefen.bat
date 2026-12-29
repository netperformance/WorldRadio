@echo off
cd /d "%~dp0"
set PYTHONUTF8=1
python sender_pruefen.py >> daten\lauf.log 2>&1
