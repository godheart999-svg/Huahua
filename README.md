# 花花接棒 V0.1

狀態：**測試中的原型，不是正式產品。** 尚未在實體手機上完成驗收。

一支 Android App：把一件事依序交給你已經養好的 AI 夥伴，自動帶上共同規範與前一棒的成果。不新增 AI、不架伺服器、不需要金鑰，App 本身沒有網路權限。

## 編出 APK（擇一）

**A. GitHub 免費雲端編譯**
每次更新 main 都會自動編譯，並在 Android 11 與 15 模擬器上測試。到 Actions 點最新一次執行，下載 `huahua-apk`，解壓縮得到 `app-debug.apk`。

**B. 電腦**：用 Android Studio 開啟這個資料夾，選 Build > Build APK(s)。需要 JDK 17、Android SDK 35、Gradle 8.9。

要能直接更新而不必先移除舊版，請先設固定簽章：
`keytool -genkeypair -keystore huahua.jks -alias huahua -keyalg RSA -keysize 3072 -validity 10000`
再把檔案的 base64 存成 secret `HUAHUA_KEYSTORE_B64`，密碼存成 `HUAHUA_PASSWORD`。簽章檔與密碼不要放進 repo 或雲端硬碟。沒有設定時，每次編出的簽章可能不同，更新前要先在 App 裡備份、移除舊版再裝。

## 檔案

- `app/src/main/assets/index.html`：全部畫面與規則
- `app/src/main/java/.../MainActivity.java`：剪貼簿、開啟對話、分享、存檔、備份
- `app/src/main/java/.../CatchTile.java`：下拉面板的「接棒」

## 測試

- 畫面與規則：`python3 tests/ui_test.py`（瀏覽器，手機功能用替身）
- 實際安裝後的 App：`node tests/device.mjs <apk>`（模擬器或接上 USB 的手機；`shots/` 會有截圖）
- 模擬器測不到：能不能開回你在各 AI 平台原本的對話。這要用登入過的手機確認。
