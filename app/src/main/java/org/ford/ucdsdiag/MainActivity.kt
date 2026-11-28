package org.ford.ucdsdiag

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    companion object {
        private const val UCDS_VID = 0x0483
        private const val UCDS_PID = 0x1234
        private const val ACTION_USB_PERMISSION = "org.ford.ucdsdiag.USB_PERMISSION"

        // Ключ автообновления приложения
        private const val PREFS_NAME = "ucds_diag_prefs"
        private const val KEY_AUTO_UPDATE = "auto_update_enabled"
        private const val CURRENT_BUILD_TAG = "latest"
        private const val GITHUB_RELEASES_LATEST_URL =
            "https://api.github.com/repos/gorlanovv369-cyber/ucds_app/releases/latest"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var logView: TextView
    private lateinit var btnScan: Button
    private lateinit var btnProtocol: Button
    private lateinit var btnCheckUpdate: Button
    private lateinit var swAutoUpdate: Switch

    @Volatile
    private var isBusy = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_USB_PERMISSION) {
                val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                }
                val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                if (granted && device != null) {
                    log("Разрешение получено! Открываю UCDS...")
                    inspectDevice(device)
                } else {
                    log("Доступ к USB отклонён пользователем.")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        swAutoUpdate = Switch(this).apply {
            text = "Ключ автообновления приложения"
            textSize = 16f
            isChecked = autoUpdateEnabled
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(KEY_AUTO_UPDATE, isChecked).apply()
                log("Автообновление: ${if (isChecked) "ВКЛ" else "ВЫКЛ"}")
            }
        }

        btnScan = Button(this).apply {
            text = "Найти и подключить UCDS"
            textSize = 17f
            setOnClickListener { scanUsb(runProtocolTest = false) }
        }

        btnProtocol = Button(this).apply {
            text = "Сканировать модули и DTC"
            textSize = 17f
            setOnClickListener { scanUsb(runProtocolTest = true) }
        }

        btnCheckUpdate = Button(this).apply {
            text = "Проверить обновление APK"
            textSize = 16f
            setOnClickListener { checkAndDownloadUpdate(force = true) }
        }

        logView = TextView(this).apply {
            text = "Подключи адаптер UCDS через OTG и нажми кнопку.\n"
            textSize = 14f
            setPadding(0, 20, 0, 0)
        }

        val scroll = ScrollView(this).apply { addView(logView) }
        layout.addView(swAutoUpdate)
        layout.addView(btnScan)
        layout.addView(btnProtocol)
        layout.addView(btnCheckUpdate)
        layout.addView(scroll)
        setContentView(layout)

        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
        }

        if (autoUpdateEnabled) {
            checkAndDownloadUpdate(force = false)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(usbReceiver)
    }

    private fun log(msg: String) {
        logView.append("$msg\n")
    }

    private fun setControlsEnabled(enabled: Boolean) {
        btnScan.isEnabled = enabled
        btnProtocol.isEnabled = enabled
        btnCheckUpdate.isEnabled = enabled
    }

    private fun checkAndDownloadUpdate(force: Boolean) {
        if (!force && !swAutoUpdate.isChecked) return
        if (isBusy) return

        isBusy = true
        setControlsEnabled(false)
        log("Проверяю обновления на GitHub...")

        Thread {
            try {
                val conn = (URL(GITHUB_RELEASES_LATEST_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "UCDS-Diag-Android")
                    connectTimeout = 8000
                    readTimeout = 8000
                }

                if (conn.responseCode !in 200..299) {
                    runOnUiThread { log("Релиз не найден (HTTP ${conn.responseCode}).") }
                    conn.disconnect()
                    return@Thread
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val tagName = json.optString("tag_name", "")
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                var apkName = "app-debug.apk"

                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.getJSONObject(i)
                        val name = asset.optString("name", "")
                        if (name.endsWith(".apk")) {
                            apkName = name
                            apkUrl = asset.optString("browser_download_url", null)
                            break
                        }
                    }
                }

                if (apkUrl == null) {
                    runOnUiThread { log("В релизе ($tagName) нет .apk файла.") }
                    return@Thread
                }

                runOnUiThread { log("Найден APK ($tagName): скачиваю $apkName...") }

                val outDir = File("/sdcard/Download/UCDS_Diag_APK")
                if (!outDir.exists()) outDir.mkdirs()
                val outFile = File(outDir, apkName)

                val dlConn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    setRequestProperty("User-Agent", "UCDS-Diag-Android")
                    connectTimeout = 10000
                    readTimeout = 20000
                }
                dlConn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                dlConn.disconnect()

                runOnUiThread {
                    log("APK сохранён: ${outFile.absolutePath} (${outFile.length()} Б)")
                    installApk(outFile)
                }
            } catch (e: Exception) {
                runOnUiThread { log("Ошибка автообновления: ${e.message}") }
            } finally {
                runOnUiThread {
                    isBusy = false
                    setControlsEnabled(true)
                }
            }
        }.start()
    }

    private fun installApk(apkFile: File) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(
                        this@MainActivity,
                        "${packageName}.fileprovider",
                        apkFile
                    )
                } else {
                    Uri.fromFile(apkFile)
                }
                setDataAndType(uri, "application/vnd.android.package-archive")
            }
            startActivity(intent)
        } catch (_: Exception) {
            log("Установи APK вручную из папки: ${apkFile.absolutePath}")
        }
    }

    private fun scanUsb(runProtocolTest: Boolean) {
        if (isBusy) return
        logView.text = "--- Сканирование USB ---\n"
        val devices = usbManager.deviceList.values
        if (devices.isEmpty()) {
            log("USB-устройства не найдены. Проверь OTG-переходник и питание.")
            return
        }

        var found: UsbDevice? = null
        for (dev in devices) {
            log("Найдено: ${dev.deviceName} | VID=0x${dev.vendorId.toString(16)} PID=0x${dev.productId.toString(16)}")
            if (dev.vendorId == UCDS_VID && dev.productId == UCDS_PID) {
                found = dev
            }
        }

        if (found == null) {
            log("Адаптер UCDS (0x0483:0x1234) не найден.")
            return
        }

        if (!usbManager.hasPermission(found)) {
            log("Запрашиваю разрешение Android на доступ к USB...")
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(this, 0, intent, flags)
            usbManager.requestPermission(found, pi)
            return
        }

        if (runProtocolTest) {
            runProtocol(found)
        } else {
            inspectDevice(found)
        }
    }

    private fun inspectDevice(device: UsbDevice) {
        val conn = usbManager.openDevice(device)
        if (conn == null) {
            log("Не удалось открыть USB-соединение.")
            return
        }

        log("Соединение открыто! Интерфейсов: ${device.interfaceCount}")
        for (i in 0 until device.interfaceCount) {
            val iface = device.getInterface(i)
            log("  Интерфейс #$i: class=${iface.interfaceClass}, endpoints=${iface.endpointCount}")
            for (j in 0 until iface.endpointCount) {
                val ep = iface.getEndpoint(j)
                log("    EP #$j: addr=0x${ep.address.toString(16)}, type=${ep.type}, dir=${ep.direction}, maxPkt=${ep.maxPacketSize}")
            }
        }
        conn.close()
        log("Тест завершён успешно.")
    }

    private fun runProtocol(device: UsbDevice) {
        val conn = usbManager.openDevice(device)
        if (conn == null) {
            log("Не удалось открыть USB-соединение.")
            return
        }

        isBusy = true
        setControlsEnabled(false)
        log("Запускаю протокол UCDS...")

        Thread {
            try {
                val ucds = UcdsProtocol(conn, device)
                if (!ucds.open()) {
                    runOnUiThread { log("Не удалось захватить USB-интерфейс.") }
                    return@Thread
                }

                try {
                    val ok = ucds.initAndEnterCanMode { msg ->
                        runOnUiThread { log(msg) }
                    }
                    if (ok) {
                        val reports = ucds.scanModules { msg ->
                            runOnUiThread { log(msg) }
                        }
                        runOnUiThread {
                            log("=== СВОДКА DTC ===")
                            for (rep in reports) {
                                val dtcText = if (rep.dtcCodes.isNotEmpty()) {
                                    rep.dtcCodes.joinToString(", ")
                                } else {
                                    rep.statusNote
                                }
                                log("${rep.moduleIdHex} (${rep.moduleName}): $dtcText")
                            }
                        }
                    }
                } finally {
                    ucds.close()
                }
            } finally {
                conn.close()
                runOnUiThread {
                    isBusy = false
                    setControlsEnabled(true)
                    log("Обмен завершён.")
                }
            }
        }.start()
    }
}
