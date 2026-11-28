package com.example.switchbotbletest

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_PERMISSIONS = 1001
    }

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // シンプルな操作画面をコードで構築
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        statusText = TextView(this).apply {
            text = "権限を確認中..."
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 48)
        }

        val startBtn = Button(this).apply {
            text = "常駐スキャン開始"
            setOnClickListener { checkPermissionsAndStartService() }
        }

        val stopBtn = Button(this).apply {
            text = "常駐スキャン停止"
            setOnClickListener { stopBleService() }
        }

        layout.addView(statusText)
        layout.addView(startBtn)
        layout.addView(stopBtn)
        setContentView(layout)

        checkPermissionsAndStartService()
    }

    private fun requiredPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
            list.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    private fun checkPermissionsAndStartService() {
        val missing = requiredPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_PERMISSIONS)
        } else {
            startBleService()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startBleService()
        } else {
            statusText.text = "必要な権限が許可されていません"
        }
    }

    private fun startBleService() {
        val serviceIntent = Intent(this, BleScanService::class.java).apply {
            action = BleScanService.ACTION_START
        }
        ContextCompat.startForegroundService(this, serviceIntent)
        statusText.text = "フォアグラウンドサービス稼働中\n（通知バーに最新温湿度が表示されます）"
    }

    private fun stopBleService() {
        val serviceIntent = Intent(this, BleScanService::class.java).apply {
            action = BleScanService.ACTION_STOP
        }
        startService(serviceIntent)
        statusText.text = "サービスを停止しました"
    }
}
