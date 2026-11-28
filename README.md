# Switchbot-Hub2-Android-BLE

SwitchBot ハブ2（Hub 2）の BLE アドバタイズパケットをパッシブ受信し、温度・相対湿度・容積絶対湿度を Google Apps Script（GAS）の Webhook へ送信する Android（Kotlin）常駐アプリです。

An Android (Kotlin) foreground service application that passively scans SwitchBot Hub 2 BLE advertisement packets and forwards temperature, relative humidity, and volumetric absolute humidity data to a Google Apps Script (GAS) Webhook.

---

## 概要 / Overview

- **目的 / Purpose:**
  - SwitchBot クラウド Webhook の送信間隔（5分バッチおよび連続変化時の間引き）を補完し、リアルタイムな温湿度変化をローカル BLE 経由で取得します。
  - PC 電源オフ時（就寝中・外出中など）のバックアップ受信機として、引退した Android スマートフォン等で 24 時間省電力稼働させることを想定しています（Windows 版姉妹リポジトリ: `go-Switchbot-Hub2-Windows-BLE`）。
  - Complements SwitchBot Cloud Webhook batching/throttling by capturing real-time temperature and humidity changes via local BLE advertisements.
  - Designed to run 24/7 with low power consumption on a repurposed Android device as a backup receiver when a PC is powered off (Companion Windows version: `go-Switchbot-Hub2-Windows-BLE`).

## 主な特徴 / Features

- **コネクションレス・パッシブ受信 / Connectionless Passive Scan:**
  - ペアリングや GATT 接続を行わず、Hub 2 がブロードキャストする Manufacturer Specific Data（Company ID: `0x0969`）を受動的に傍受します。公式アプリと通信が競合しません。
  - Passively intercepts Manufacturer Specific Data (`0x0969`) without pairing or establishing a GATT connection, avoiding conflicts with the official SwitchBot app.
- **画面消灯時の安定稼働 / Reliable Background Operation:**
  - フォアグラウンドサービス（`startForeground`）とハードウェアフィルタ（`ScanFilter` による MAC アドレス指定）、および `SCAN_MODE_LOW_POWER` を組み合わせることで、画面オフ（Doze モード）中も低消費電力で継続受信します。
  - Combines a Foreground Service (`startForeground`), hardware MAC filtering (`ScanFilter`), and `SCAN_MODE_LOW_POWER` for continuous, low-power scanning even while the screen is off.
- **差分送信と容積絶対湿度の算出 / Delta Transmission & Absolute Humidity:**
  - Tetens の式により容積絶対湿度（`g/m³`）を自動計算し、温湿度に変化があったタイミングのみ別スレッドで GAS へ非同期 HTTP POST します。
  - Calculates volumetric absolute humidity (`g/m³`) using Tetens' equation and asynchronously POSTs to GAS on a dedicated worker thread only when values change.

## ファイル構成 / Project Structure

```text
app/src/main/
├── AndroidManifest.xml
└── java/com/example/switchbotbletest/
    ├── MainActivity.kt      # 権限リクエスト・サービス起動/停止 UI / Permission handling & Service control UI
    └── BleScanService.kt    # BLE 常駐スキャン・パケット解析・GAS 送信 / Background BLE scan, parsing & GAS POST
```

## セットアップ方法 / Setup

1. **Android Studio でプロジェクトを作成 / Create Project:**
   - Empty Views Activity（Kotlin / `minSdk 28` 以上）で新規プロジェクトを作成し、本リポジトリの `AndroidManifest.xml`、`MainActivity.kt`、`BleScanService.kt` を配置します。
   - Create a new Empty Views Activity project (Kotlin, `minSdk 28`+) in Android Studio and place `AndroidManifest.xml`, `MainActivity.kt`, and `BleScanService.kt` into `app/src/main/`.

2. **設定値の書き換え / Configure Constants:**
   - `BleScanService.kt` 内の以下の定数を、ご自身の環境に合わせて書き換えます。
   - Update the following constants in `BleScanService.kt` to match your environment:
   ```kotlin
   private const val TARGET_MAC = "XX:XX:XX:XX:XX:XX"
   private const val GAS_WEBHOOK_URL = "https://script.google.com/macros/s/YOUR_SCRIPT_ID/exec"
   private const val AUTH_TOKEN = "YOUR_AUTH_TOKEN"
   ```

3. **実機での運用設定（Android 9 等の場合）/ Device Settings (Android 9+):**
   - **位置情報サービス / Location Services:** Android 9 では BLE スキャンに端末の位置情報サービス ON と位置情報権限の許可が必要です。
   - **省電力設定 / Battery Optimization:** 端末の「電池 / アプリ起動」設定から本アプリの自動管理を OFF にし、バックグラウンド実行を許可してください。

## 送信 JSON ペイロード例 / Webhook JSON Payload Example

```json
{
  "source": "android_ble",
  "token": "YOUR_AUTH_TOKEN",
  "context": {
    "deviceMac": "XX:XX:XX:XX:XX:XX",
    "temperature": 21.5,
    "humidity": 54,
    "absHumidity": 10.17,
    "timeOfSample": 1732752000000
  }
}
```

## ライセンス / License

MIT License
