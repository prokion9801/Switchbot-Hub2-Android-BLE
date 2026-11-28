package com.example.switchbotbletest

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.exp
import kotlin.math.roundToInt

class BleScanService : Service() {

    companion object {
        private const val TAG = "BleScanService"
        private const val CHANNEL_ID = "switchbot_ble_channel"
        private const val NOTIFICATION_ID = 1
        private const val COMPANY_ID_SWITCHBOT = 0x0969

        const val ACTION_START = "com.example.switchbotbletest.ACTION_START"
        const val ACTION_STOP = "com.example.switchbotbletest.ACTION_STOP"

        // ★ 環境に合わせて書き換えてください
        private const val TARGET_MAC = "XX:XX:XX:XX:XX:XX"
        private const val GAS_WEBHOOK_URL = "https://script.google.com/macros/s/あなたのデプロイID/exec"
        private const val BLE_AUTH_TOKEN = "あなたの認証トークン"
    }

    private var isScanning = false
    private var lastTempTenths: Int = -9999
    private var lastHumidity: Int = -1
    private val networkExecutor = Executors.newSingleThreadExecutor()

    private val bleScanner by lazy {
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothManager.adapter?.bluetoothLeScanner
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val deviceAddress = result.device?.address ?: return
            if (!deviceAddress.equals(TARGET_MAC, ignoreCase = true)) return

            val scanRecord = result.scanRecord ?: return
            val mfgData = scanRecord.getManufacturerSpecificData(COMPANY_ID_SWITCHBOT) ?: return
            if (mfgData.size < 16) return

            val decInt = mfgData[13].toInt() and 0x0F
            val rawTempByte = mfgData[14].toInt()
            val intPart = rawTempByte and 0x7F
            val isPositive = (rawTempByte and 0x80) != 0

            val signedTenths = if (isPositive) {
                intPart * 10 + decInt
            } else {
                -(intPart * 10 + decInt)
            }
            val temperature = signedTenths / 10.0
            val humidity = mfgData[15].toInt() and 0x7F

            // 温湿度に変化がないパケットはここで即return（CPU負荷ほぼゼロ）
            if (signedTenths == lastTempTenths && humidity == lastHumidity) return

            lastTempTenths = signedTenths
            lastHumidity = humidity

            val absHumidity = calcAbsHumidity(temperature, humidity)
            val timestampIso = currentIsoTimestamp()
            val timeShort = SimpleDateFormat("HH:mm:ss", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Tokyo")
            }.format(Date())

            updateNotification("最新: ${temperature}℃ / ${humidity}% (${absHumidity}g/m³) [$timeShort]")
            postToGasAsync(deviceAddress, temperature, humidity, absHumidity, timestampIso)
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "BLEスキャン失敗: errorCode=$errorCode")
            isScanning = false
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopBleScan()
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, buildNotification("BLE低電力監視中... ($TARGET_MAC)"))
        startBleScan()
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        stopBleScan()
        networkExecutor.shutdown()
        Log.i(TAG, "BleScanServiceを終了しました")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    private fun startBleScan() {
        if (isScanning) return
        val scanner = bleScanner ?: return

        val filter = ScanFilter.Builder()
            .setDeviceAddress(TARGET_MAC)
            .build()

        // OS・Bluetoothチップのハードウェア省電力スキャン（LOW_POWER）を使用
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()

        scanner.startScan(listOf(filter), settings, scanCallback)
        isScanning = true
        Log.i(TAG, "フォアグラウンドBLEスキャン開始 (LOW_POWER / Target=$TARGET_MAC)")
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScan() {
        if (!isScanning) return
        bleScanner?.stopScan(scanCallback)
        isScanning = false
        Log.i(TAG, "BLEスキャン停止")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "SwitchBot BLE バックアップ受信",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "SwitchBot ハブ2 の温湿度BLEパケットをバックグラウンド受信します"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("SwitchBot BLE 監視中")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun calcAbsHumidity(tempC: Double, rhPercent: Int): Double {
        val es = 6.1078 * exp((17.27 * tempC) / (tempC + 237.3))
        val e = es * (rhPercent / 100.0)
        val vh = (216.7 * e) / (tempC + 273.15)
        return (vh * 100.0).roundToInt() / 100.0
    }

    private fun currentIsoTimestamp(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Tokyo")
        return sdf.format(Date())
    }

    private fun postToGasAsync(
        deviceMac: String,
        temperature: Double,
        humidity: Int,
        absHumidity: Double,
        timeOfSample: String
    ) {
        networkExecutor.execute {
            var conn: HttpURLConnection? = null
            try {
                val contextObj = JSONObject().apply {
                    put("deviceMac", deviceMac)
                    put("temperature", temperature)
                    put("humidity", humidity)
                    put("absHumidity", absHumidity)
                    put("timeOfSample", timeOfSample)
                }
                val payload = JSONObject().apply {
                    put("source", "android_ble")
                    put("token", BLE_AUTH_TOKEN)
                    put("context", contextObj)
                }

                val url = URL(GAS_WEBHOOK_URL)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    instanceFollowRedirects = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val responseCode = conn.responseCode
                Log.i(TAG, "GAS送信完了: HTTP $responseCode [${temperature}℃, ${humidity}%, ${absHumidity}g/m³]")
            } catch (e: Exception) {
                Log.e(TAG, "GAS送信エラー: ${e.message}", e)
            } finally {
                conn?.disconnect()
            }
        }
    }
}
