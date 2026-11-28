package org.ford.ucdsdiag

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    companion object {
        private const val UCDS_VID = 0x0483
        private const val UCDS_PID = 0x1234
        private const val ACTION_USB_PERMISSION = "org.ford.ucdsdiag.USB_PERMISSION"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var logView: TextView
    private lateinit var btnScan: Button
    private lateinit var btnProtocol: Button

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

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        btnScan = Button(this).apply {
            text = "Найти и подключить UCDS"
            textSize = 18f
            setOnClickListener { scanUsb(runProtocolTest = false) }
        }

        btnProtocol = Button(this).apply {
            text = "Тест протокола и CAN"
            textSize = 18f
            setOnClickListener { scanUsb(runProtocolTest = true) }
        }

        logView = TextView(this).apply {
            text = "Подключи адаптер UCDS через OTG и нажми кнопку.\n"
            textSize = 15f
            setPadding(0, 24, 0, 0)
        }

        val scroll = ScrollView(this).apply { addView(logView) }
        layout.addView(btnScan)
        layout.addView(btnProtocol)
        layout.addView(scroll)
        setContentView(layout)

        val filter = IntentFilter(ACTION_USB_PERMISSION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(usbReceiver, filter)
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
                        val report = ucds.pollModule749Report { msg ->
                            runOnUiThread { log(msg) }
                        }
                        runOnUiThread {
                            if (report.dtcCodes.isNotEmpty()) {
                                log("DTC (${report.moduleIdHex}): ${report.dtcCodes.joinToString(", ")}")
                            } else {
                                log("DTC (${report.moduleIdHex}): коды не найдены (${report.note ?: "пусто"})")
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
