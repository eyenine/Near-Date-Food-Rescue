@echo off
title Nourish backend
REM Starts the Nourish AI Spring Boot API on http://localhost:8080
cd /d "%~dp0backend"
call mvnw.cmd spring-boot:run
