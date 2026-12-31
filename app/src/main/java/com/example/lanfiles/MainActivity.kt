package com.example.lanfiles

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private var server: FileServer? = null
    private val port = 8080

    private lateinit var tvStatus: TextView
    private lateinit var tvUrl: TextView
    private lateinit var btnToggle: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvStatus = findViewById(R.id.tvStatus)
        tvUrl = findViewById(R.id.tvUrl)
        btnToggle = findViewById(R.id.btnToggle)

        requestAllFilesPermission()

        btnToggle.setOnClickListener {
            if (server == null) startServer() else stopServer()
        }
    }

    private fun requestAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
                Toast.makeText(this, "请授予“所有文件访问权限”", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun startServer() {
        val ip = getLocalIpAddress()
        if (ip == null) {
            Toast.makeText(this, "未检测到局域网 IP，请先连接 Wi-Fi", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            server = FileServer(port).apply { start() }
            tvStatus.text = "服务运行中（请在同局域网电脑浏览器打开）"
            tvUrl.text = "http://$ip:$port"
            btnToggle.text = "停止服务"
        } catch (e: Exception) {
            Toast.makeText(this, "启动失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopServer() {
        server?.stop()
        server = null
        tvStatus.text = "服务已停止"
        tvUrl.text = "http://--:--"
        btnToggle.text = "启动文件服务"
    }

    private fun getLocalIpAddress(): String? {
        val interfaces = NetworkInterface.getNetworkInterfaces()
        for (intf in interfaces) {
            for (addr in intf.inetAddresses) {
                if (!addr.isLoopbackAddress && addr is Inet4Address) {
                    return addr.hostAddress
                }
            }
        }
        return null
    }

    override fun onDestroy() {
        super.onDestroy()
        stopServer()
    }
}
