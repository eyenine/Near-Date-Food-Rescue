@echo off
title Nourish frontend
REM Starts the Nourish AI React app on http://localhost:5173 (backend must be running)
cd /d "%~dp0frontend"
if not exist node_modules call npm install
call npm run dev
