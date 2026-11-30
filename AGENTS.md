# Ghi chu cho agent / nguoi phat trien

- DB: `scripts/start-db.ps1` (cluster PG14 rieng `.pgdata`, cong 55432, demo/demo). Khong dung DB postgres co san tren may.
- Seed/reset: `cd backend; uv run python -m app.seed` (~1 phut). Khoi dong lai backend sau khi seed.
- Backend: `cd backend; uv run uvicorn app.main:app --host 0.0.0.0 --port 8000`
- Kiem thu backend: `cd backend; $env:PYTHONIOENCODING="utf-8"; uv run python tests/smoke_test.py`
- App: `cd android; .\gradlew.bat assembleDebug` roi `adb -s emulator-5554 install -r app\build\outputs\apk\debug\app-debug.apk`
- Trong Git Bash, adb shell can `MSYS_NO_PATHCONV=1` de khong bi doi duong dan /sdcard.
- Heredoc dai trong Git Bash co the bi cat; file lon nen ghi bang cong cu ghi file.
