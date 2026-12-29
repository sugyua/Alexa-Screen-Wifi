@echo off
cls
title Alexa Screen Wi-Fi - emissor
cd /d "%~dp0"
echo Conferindo dependencias (mss + Pillow)...
python -c "import mss, PIL" 2>nul || python -m pip install mss pillow
echo.
echo Ligando o emissor. O endereco para digitar na Echo aparece abaixo.
echo Para trocar de monitor: feche e rode  python emissor.py --monitor 2
echo.
python emissor.py %*
pause
