@echo off
rem Dois cliques instalam o assistente a partir desta pasta. Aceita os mesmos parametros do install.ps1.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install.ps1" %*
echo.
pause
