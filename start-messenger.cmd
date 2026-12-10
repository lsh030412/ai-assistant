@echo off
rem Double-click to start the messenger version (backend + frontend). Loads .env from this folder.
rem It uses its own database (ai_assistant_messenger) so the original version's data is not touched.
cd /d "%~dp0"
if not exist .env (echo .env not found & pause & exit /b 1)

rem stop the backend that is already running on port 18080
for /f "tokens=5" %%p in ('netstat -ano ^| findstr /r /c:":18080 .*LISTENING"') do taskkill /PID %%p /F

for /f "usebackq eol=# tokens=1,* delims==" %%a in (".env") do set "%%a=%%~b"
set "DB_URL=jdbc:postgresql://127.0.0.1:5433/ai_assistant_messenger"
set "UPLOAD_DIR=uploads-messenger"

rem create the database the first time (the error when it already exists is ignored)
docker exec ai-assistant-db-1 sh -c "createdb -U \"$POSTGRES_USER\" ai_assistant_messenger" 2>nul

start "frontend" /min /d "%~dp0frontend" cmd /k npm run dev -- --bypass-lock

cd backend
call "%~dp0backend\gradlew.bat" bootRun
pause
