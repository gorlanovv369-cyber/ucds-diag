package org.ford.ucdsdiag

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {
    companion object {
        private const val UCDS_VID = 0x0483
        private const val UCDS_PID = 0x1234
        private const val ACTION_USB_PERMISSION = "org.ford.ucdsdiag.USB_PERMISSION"
        private const val ACTION_INSTALL_COMPLETE = "org.ford.ucdsdiag.INSTALL_COMPLETE"

        private const val PREFS_NAME = "ucds_diag_prefs"
        private const val KEY_AUTO_UPDATE = "auto_update_enabled"
        private const val KEY_DEMO_MODE = "demo_mode_enabled"
        private const val GITHUB_APK_DIRECT_URL =
            "https://github.com/gorlanovv369-cyber/ucds-diag/releases/latest/download/app-debug.apk"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var logView: TextView
    private lateinit var btnScan: Button
    private lateinit var btnProtocol: Button
    private lateinit var btnCheckUpdate: Button
    private lateinit var swAutoUpdate: Switch
    private lateinit var swDemoMode: Switch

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
            } else if (intent.action == ACTION_INSTALL_COMPLETE) {
                val st = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                        ?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                } else if (st == PackageInstaller.STATUS_SUCCESS) {
                    log("Обновление установлено!")
                } else {
                    log("Ошибка установки: код $st")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        val demoModeEnabled = prefs.getBoolean(KEY_DEMO_MODE, true)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        swDemoMode = Switch(this).apply {
            text = "Демо-режим (без OTG кабеля)"
            textSize = 16f
            isChecked = demoModeEnabled
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(KEY_DEMO_MODE, isChecked).apply()
                log("Режим работы: ${if (isChecked) "ДЕМО (эмулятор)" else "РЕАЛЬНЫЙ USB OTG"}")
            }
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
            setOnClickListener {
                if (swDemoMode.isChecked) runDemoInspect() else scanUsb(runProtocolTest = false)
            }
        }

        btnProtocol = Button(this).apply {
            text = "Сканировать модули и DTC"
            textSize = 17f
            setOnClickListener {
                if (swDemoMode.isChecked) runDemoProtocol() else scanUsb(runProtocolTest = true)
            }
        }

        btnCheckUpdate = Button(this).apply {
            text = "Проверить обновление APK"
            textSize = 16f
            setOnClickListener { checkAndDownloadUpdate(force = true) }
        }

        logView = TextView(this).apply {
            text = if (demoModeEnabled) {
                "Включён ДЕМО-РЕЖИМ. Нажми кнопку для теста без OTG-кабеля.\n"
            } else {
                "Подключи адаптер UCDS через OTG и нажми кнопку.\n"
            }
            textSize = 14f
            setPadding(0, 20, 0, 0)
        }

        val scroll = ScrollView(this).apply { addView(logView) }
        layout.addView(swDemoMode)
        layout.addView(swAutoUpdate)
        layout.addView(btnScan)
        layout.addView(btnProtocol)
        layout.addView(btnCheckUpdate)
        layout.addView(scroll)
        setContentView(layout)

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(ACTION_INSTALL_COMPLETE)
        }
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

    private fun printDtcSummary(reports: List<ModuleDtcReport>) {
        log("\n=== СВОДКА DTC ===")
        for (rep in reports) {
            if (rep.dtcCodes.isNotEmpty()) {
                log("${rep.moduleIdHex} (${rep.moduleName}):")
                for (code in rep.dtcCodes) {
                    log("  • ${DtcDictionary.describe(code)}")
                }
            } else {
                log("${rep.moduleIdHex} (${rep.moduleName}): ${rep.statusNote}")
            }
        }
    }

    private fun runDemoInspect() {
        if (isBusy) return
        logView.text = ""
        UcdsEmulator.inspectDemo { log(it) }
    }

    private fun runDemoProtocol() {
        if (isBusy) return
        isBusy = true
        setControlsEnabled(false)
        logView.text = ""

        Thread {
            try {
                val reports = UcdsEmulator.runDemoScan { msg ->
                    runOnUiThread { log(msg) }
                }
                runOnUiThread { printDtcSummary(reports) }
            } finally {
                runOnUiThread {
                    isBusy = false
                    setControlsEnabled(true)
                    log("\n[DEMO] Обмен завершён.")
                }
            }
        }.start()
    }

    private fun checkAndDownloadUpdate(force: Boolean) {
        if (!force && !swAutoUpdate.isChecked) return
        if (isBusy) return

        isBusy = true
        setControlsEnabled(false)
        log("Скачиваю свежий APK с GitHub...")

        Thread {
            try {
                val outFile = File(cacheDir, "app-debug.apk")
                val conn = (URL(GITHUB_APK_DIRECT_URL).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "UCDS-Diag-Android")
                    connectTimeout = 10000
                    readTimeout = 20000
                }

                if (conn.responseCode !in 200..299) {
                    runOnUiThread { log("APK не найден (HTTP ${conn.responseCode}). Проверь релиз latest.") }
                    conn.disconnect()
                    return@Thread
                }

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                conn.disconnect()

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
            val pi = packageManager.packageInstaller
            val sid = pi.createSession(
                PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            )
            pi.openSession(sid).use { ses ->
                ses.openWrite("app.apk", 0, apkFile.length()).use { o ->
                    apkFile.inputStream().use { it.copyTo(o) }
                    ses.fsync(o)
                }
                val fl = if (Build.VERSION.SDK_INT >= 31) {
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
                ses.commit(
                    PendingIntent.getBroadcast(
                        this,
                        sid,
                        Intent(ACTION_INSTALL_COMPLETE).setPackage(packageName),
                        fl
                    ).intentSender
                )
            }
        } catch (ex: Exception) {
            log("Ошибка установщика: ${ex.message}")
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
                        runOnUiThread { printDtcSummary(reports) }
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
