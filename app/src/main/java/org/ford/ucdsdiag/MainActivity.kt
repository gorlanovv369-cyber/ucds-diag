package org.ford.ucdsdiag

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    companion object {
        private const val UCDS_VID = 0x0483
        private const val UCDS_PID = 0x1234
        private const val ACTION_USB_PERMISSION = "org.ford.ucdsdiag.USB_PERMISSION"
        private const val ACTION_INSTALL_COMPLETE = "org.ford.ucdsdiag.INSTALL_COMPLETE"

        private const val PREFS_NAME = "ucds_diag_prefs"
        private const val KEY_AUTO_UPDATE = "auto_update_enabled"
        private const val KEY_LAST_ETAG = "last_apk_etag"
        private const val KEY_DEMO_MODE = "demo_mode_enabled"
        private const val GITHUB_APK_DIRECT_URL =
            "https://github.com/gorlanovv369-cyber/ucds-diag/releases/latest/download/app-debug.apk"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var mainContainer: LinearLayout
    private lateinit var liveContainer: LinearLayout
    private lateinit var hexContainer: LinearLayout
    private lateinit var lookupContainer: LinearLayout

    private lateinit var logScroll: ScrollView
    private lateinit var logView: TextView
    private lateinit var btnTargetModule: Button
    private lateinit var btnScan: Button
    private lateinit var btnProtocol: Button
    private lateinit var btnClearDtc: Button
    private lateinit var btnSaveReport: Button
    private lateinit var btnLiveData: Button
    private lateinit var btnHexConsole: Button
    private lateinit var btnDtcLookup: Button
    private lateinit var btnCheckUpdate: Button
    private lateinit var swAutoUpdate: Switch
    private lateinit var swDemoMode: Switch

    // Элементы экрана Live Data
    private lateinit var tvLiveStatus: TextView
    private lateinit var tvRpmVal: TextView
    private lateinit var tvTempVal: TextView
    private lateinit var tvVoltVal: TextView
    private lateinit var tvSpeedVal: TextView
    private lateinit var btnLiveToggle: Button

    // Элементы экрана HEX-консоли
    private lateinit var tvHexStatus: TextView
    private lateinit var swHexCtrl: Switch
    private lateinit var etHexInput: EditText
    private lateinit var btnHexSend: Button
    private lateinit var hexLogScroll: ScrollView
    private lateinit var hexLogView: TextView

    // Элементы экрана Справочника DTC
    private lateinit var etDtcSearch: EditText
    private lateinit var tvDtcCount: TextView
    private lateinit var tvDtcResults: TextView

    // 0 = Все модули, 1..N = конкретный блок из DEFAULT_FORD_MODULES
    private var selectedModuleIndex = 0

    @Volatile
    private var isBusy = false

    @Volatile
    private var isLivePolling = false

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
        window.statusBarColor = Color.parseColor("#121212")
        window.navigationBarColor = Color.parseColor("#121212")

        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, false)
        val demoModeEnabled = prefs.getBoolean(KEY_DEMO_MODE, true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        mainContainer = buildMainScreen(prefs, autoUpdateEnabled, demoModeEnabled)
        liveContainer = buildLiveDataScreen().apply { visibility = View.GONE }
        hexContainer = buildHexConsoleScreen().apply { visibility = View.GONE }
        lookupContainer = buildDtcLookupScreen().apply { visibility = View.GONE }

        val match = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        )
        root.addView(mainContainer, match)
        root.addView(liveContainer, match)
        root.addView(hexContainer, match)
        root.addView(lookupContainer, match)
        setContentView(root)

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

    private fun roundedBg(colorHex: String, radiusDp: Float = 16f, strokeHex: String? = null): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(colorHex))
            cornerRadius = radiusDp
            if (strokeHex != null) {
                setStroke(2, Color.parseColor(strokeHex))
            }
        }
    }

    private fun styledButton(label: String, bgHex: String, textSizeSp: Float = 15f, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = textSizeSp
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(bgHex, 20f)
            setPadding(12, 20, 12, 20)
            setOnClickListener { onClick() }
        }
    }

    private fun getSelectedTargets(): List<CanModuleTarget> {
        val all = UcdsProtocol.DEFAULT_FORD_MODULES
        return if (selectedModuleIndex <= 0 || selectedModuleIndex > all.size) {
            all
        } else {
            listOf(all[selectedModuleIndex - 1])
        }
    }

    private fun updateTargetModuleUi() {
        val all = UcdsProtocol.DEFAULT_FORD_MODULES
        if (selectedModuleIndex <= 0 || selectedModuleIndex > all.size) {
            btnTargetModule.text = "Целевой модуль: Все модули (${all.size}) ▼"
            btnProtocol.text = "Сканировать модули и DTC (${all.size})"
        } else {
            val m = all[selectedModuleIndex - 1]
            val hex = "0x${m.txId.toString(16).uppercase()}"
            val busShort = if (m.bus == CanBusType.HS_CAN) "HS" else "MS"
            val shortName = m.name.substringBefore(" ")
            btnTargetModule.text = "Модуль: $hex — ${m.name} [$busShort] ▼"
            btnProtocol.text = "Сканировать $hex ($shortName)"
        }
    }

    private fun showTargetModuleDialog() {
        if (isBusy) return
        val all = UcdsProtocol.DEFAULT_FORD_MODULES
        val items = Array(all.size + 1) { idx ->
            if (idx == 0) {
                "Все модули (${all.size})"
            } else {
                val m = all[idx - 1]
                val hex = "0x${m.txId.toString(16).uppercase()}"
                val busShort = if (m.bus == CanBusType.HS_CAN) "HS-CAN" else "MS-CAN"
                "$hex — ${m.name} [$busShort]"
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Выбор блока для диагностики")
            .setSingleChoiceItems(items, selectedModuleIndex) { dialog, which ->
                selectedModuleIndex = which
                updateTargetModuleUi()
                log("Целевой блок: ${items[which]}")
                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun buildMainScreen(
        prefs: android.content.SharedPreferences,
        autoUpdateEnabled: Boolean,
        demoModeEnabled: Boolean
    ): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 24)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val header = TextView(this).apply {
            text = "UCDS Diag PRO"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4FC3F7"))
            setPadding(4, 0, 0, 14)
        }

        val switchesCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#1E1E1E", 20f, "#2C2C2C")
            setPadding(24, 14, 24, 14)
        }

        swDemoMode = Switch(this).apply {
            text = "Демо-режим (без OTG)"
            textSize = 15f
            setTextColor(Color.parseColor("#ECEFF1"))
            isChecked = demoModeEnabled
            setPadding(0, 6, 0, 10)
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(KEY_DEMO_MODE, isChecked).apply()
                log("Режим работы: ${if (isChecked) "ДЕМО (эмулятор)" else "РЕАЛЬНЫЙ USB OTG"}")
            }
        }

        swAutoUpdate = Switch(this).apply {
            text = "Автообновление APK"
            textSize = 15f
            setTextColor(Color.parseColor("#B0BEC5"))
            isChecked = autoUpdateEnabled
            setPadding(0, 6, 0, 6)
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(KEY_AUTO_UPDATE, isChecked).apply()
                log("Автообновление: ${if (isChecked) "ВКЛ" else "ВЫКЛ"}")
            }
        }

        switchesCard.addView(swDemoMode)
        switchesCard.addView(swAutoUpdate)

        btnTargetModule = Button(this).apply {
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.parseColor("#81D4FA"))
            setTypeface(null, Typeface.BOLD)
            background = roundedBg("#1B263B", 18f, "#37474F")
            setPadding(20, 18, 20, 18)
            setOnClickListener { showTargetModuleDialog() }
        }

        btnProtocol = styledButton("Сканировать модули и DTC", "#1976D2", 16f) {
            if (swDemoMode.isChecked) runDemoProtocol() else scanUsb(runProtocolTest = true)
        }

        updateTargetModuleUi()

        btnLiveData = styledButton("Датчики", "#00796B", 14f) {
            openLiveDataScreen()
        }

        btnHexConsole = styledButton("HEX", "#E65100", 14f) {
            openHexConsoleScreen()
        }

        btnDtcLookup = styledButton("Справочник", "#0277BD", 14f) {
            openDtcLookupScreen()
        }

        btnScan = styledButton("Тест USB / UCDS", "#37474F", 14f) {
            if (swDemoMode.isChecked) runDemoInspect() else scanUsb(runProtocolTest = false)
        }

        btnClearDtc = styledButton("Сбросить DTC", "#C62828", 14f) {
            confirmAndClearDtc()
        }

        btnSaveReport = styledButton("Сохранить отчёт", "#4527A0", 14f) {
            saveReportToDownloads()
        }

        btnCheckUpdate = styledButton("Обновить APK", "#263238", 14f) {
            checkAndDownloadUpdate(force = true)
        }

        val rowTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnLiveData, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 6, 0)
            })
            addView(btnHexConsole, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 6, 0)
            })
            addView(btnDtcLookup, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 0, 0)
            })
        }

        val rowActions1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnScan, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 8, 0)
            })
            addView(btnClearDtc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(8, 0, 0, 0)
            })
        }

        val rowActions2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnSaveReport, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 8, 0)
            })
            addView(btnCheckUpdate, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(8, 0, 0, 0)
            })
        }

        val logLabel = TextView(this).apply {
            text = "ЖУРНАЛ ДИАГНОСТИКИ"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#78909C"))
            setPadding(4, 14, 0, 8)
        }

        logView = TextView(this).apply {
            text = if (demoModeEnabled) {
                "[DEMO] Готов к работе без OTG-кабеля (10 модулей Focus 2).\nВыбери нужный блок или нажми «Сканировать».\n"
            } else {
                "[USB] Подключи адаптер UCDS через OTG.\n"
            }
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(6f, 1.0f)
        }

        logScroll = ScrollView(this).apply {
            background = roundedBg("#0D1117", 18f, "#30363D")
            setPadding(20, 16, 20, 16)
            addView(logView)
        }

        layout.addView(header)
        layout.addView(switchesCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })

        layout.addView(btnTargetModule, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })

        layout.addView(btnProtocol, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })

        layout.addView(rowTools, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })

        layout.addView(rowActions1, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })

        layout.addView(rowActions2, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        layout.addView(logLabel)
        layout.addView(logScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun buildDtcLookupScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 24)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            closeDtcLookupScreen()
        }

        val title = TextView(this).apply {
            text = "Справочник DTC (Ford Focus 2)"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4FC3F7"))
            setPadding(4, 16, 0, 12)
        }

        etDtcSearch = EditText(this).apply {
            hint = "Код (P0420, U1900) или слово (АКПП, ABS)..."
            setHintTextColor(Color.parseColor("#607D8B"))
            setTextColor(Color.WHITE)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = roundedBg("#1E1E1E", 16f, "#455A64")
            setPadding(22, 20, 22, 20)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    updateDtcLookup(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val fAll = styledButton("Все", "#263238", 13f) { etDtcSearch.setText("") }
            val fP = styledButton("P", "#263238", 13f) { etDtcSearch.setText("P") }
            val fC = styledButton("C", "#263238", 13f) { etDtcSearch.setText("C") }
            val fU = styledButton("U", "#263238", 13f) { etDtcSearch.setText("U") }
            val fB = styledButton("B", "#263238", 13f) { etDtcSearch.setText("B") }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 0, 4, 0)
            }
            addView(fAll, lp)
            addView(fP, lp)
            addView(fC, lp)
            addView(fU, lp)
            addView(fB, lp)
        }

        tvDtcCount = TextView(this).apply {
            text = ""
            textSize = 13f
            setTextColor(Color.parseColor("#90A4AE"))
            setPadding(4, 8, 0, 8)
        }

        tvDtcResults = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.parseColor("#ECEFF1"))
            setLineSpacing(8f, 1.0f)
        }

        val resultsScroll = ScrollView(this).apply {
            background = roundedBg("#0D1117", 18f, "#30363D")
            setPadding(22, 18, 22, 18)
            addView(tvDtcResults)
        }

        layout.addView(btnBack)
        layout.addView(title)
        layout.addView(etDtcSearch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })
        layout.addView(filterRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 6) })
        layout.addView(tvDtcCount)
        layout.addView(resultsScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun openDtcLookupScreen() {
        mainContainer.visibility = View.GONE
        lookupContainer.visibility = View.VISIBLE
        updateDtcLookup(etDtcSearch.text?.toString().orEmpty())
    }

    private fun closeDtcLookupScreen() {
        lookupContainer.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    private fun updateDtcLookup(query: String) {
        val matches = DtcDictionary.search(query)
        tvDtcCount.text = "Найдено кодов: ${matches.size}"
        if (matches.isEmpty()) {
            tvDtcResults.text = "По запросу «$query» ничего не найдено."
        } else {
            tvDtcResults.text = matches.joinToString("\n\n") { (code, desc) ->
                "$code — $desc"
            }
        }
    }

    private fun buildHexConsoleScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 24)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            closeHexConsoleScreen()
        }

        tvHexStatus = TextView(this).apply {
            text = "Консоль HEX | Режим: ДЕМО"
            textSize = 15f
            setTextColor(Color.parseColor("#FFB74D"))
            setPadding(4, 14, 0, 10)
        }

        swHexCtrl = Switch(this).apply {
            text = "Канал CTRL (EP 0x02) вместо CAN (EP 0x01)"
            textSize = 14f
            setTextColor(Color.parseColor("#ECEFF1"))
            isChecked = true
            setPadding(4, 6, 4, 12)
        }

        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val p1 = styledButton("Ping", "#263238", 13f) {
                swHexCtrl.isChecked = true
                etHexInput.setText("05 0E")
            }
            val p2 = styledButton("Ver", "#263238", 13f) {
                swHexCtrl.isChecked = true
                etHexInput.setText("05 09")
            }
            val p3 = styledButton("Ser", "#263238", 13f) {
                swHexCtrl.isChecked = true
                etHexInput.setText("05 15")
            }
            val p4 = styledButton("HS 7E8", "#263238", 13f) {
                swHexCtrl.isChecked = false
                etHexInput.setText("05 0B 07 E8 08 07 FF 00 00 00 00 00 00")
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 0, 4, 0)
            }
            addView(p1, lp)
            addView(p2, lp)
            addView(p3, lp)
            addView(p4, lp)
        }

        etHexInput = EditText(this).apply {
            hint = "Введи HEX (напр. 05 0E)"
            setHintTextColor(Color.parseColor("#607D8B"))
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = roundedBg("#1E1E1E", 16f, "#455A64")
            setPadding(22, 20, 22, 20)
            setText("05 0E")
        }

        btnHexSend = styledButton("Отправить", "#1976D2", 14f) {
            sendManualHex()
        }

        val btnHexSave = styledButton("Сохранить", "#4527A0", 14f) {
            saveHexLogToDownloads()
        }

        val btnHexClear = styledButton("Очистить", "#455A64", 14f) {
            hexLogView.text = ""
        }

        val sendRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnHexSend, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f).apply {
                setMargins(0, 0, 6, 0)
            })
            addView(btnHexSave, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 6, 0)
            })
            addView(btnHexClear, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 0, 0)
            })
        }

        hexLogView = TextView(this).apply {
            text = "Готов к отправке сырых HEX-команд.\nВыбери пресет или введи байты вручную.\n"
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(6f, 1.0f)
        }

        hexLogScroll = ScrollView(this).apply {
            background = roundedBg("#0D1117", 18f, "#30363D")
            setPadding(20, 16, 20, 16)
            addView(hexLogView)
        }

        layout.addView(btnBack)
        layout.addView(tvHexStatus)
        layout.addView(swHexCtrl)
        layout.addView(presetRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 12) })
        layout.addView(etHexInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 12) })
        layout.addView(sendRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 14) })
        layout.addView(hexLogScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun openHexConsoleScreen() {
        mainContainer.visibility = View.GONE
        hexContainer.visibility = View.VISIBLE
        val mode = if (swDemoMode.isChecked) "ДЕМО (без OTG)" else "РЕАЛЬНЫЙ USB OTG"
        tvHexStatus.text = "Консоль HEX | Режим: $mode"
    }

    private fun closeHexConsoleScreen() {
        hexContainer.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    private fun hexLog(msg: String) {
        hexLogView.append("$msg\n")
        hexLogScroll.post { hexLogScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun saveHexLogToDownloads() {
        val content = hexLogView.text?.toString()?.trim().orEmpty()
        if (content.isEmpty()) {
            hexLog("Нечего сохранять — консоль пуста.")
            return
        }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val humanDate = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US).format(Date())
        val mode = if (swDemoMode.isChecked) "DEMO" else "USB OTG"
        val fileName = "UCDS_HEX_$stamp.txt"

        val dumpText = buildString {
            appendLine("=== RAW HEX DUMP UCDS ===")
            appendLine("Дата: $humanDate")
            appendLine("Режим: $mode")
            appendLine("=========================")
            appendLine()
            appendLine(content)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(dumpText.toByteArray(Charsets.UTF_8))
                    }
                    hexLog("HEX-лог сохранён в Загрузки: $fileName")
                } else {
                    hexLog("Ошибка: не удалось создать файл в Загрузках.")
                }
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                val file = File(dir, fileName)
                file.writeText(dumpText, Charsets.UTF_8)
                hexLog("HEX-лог сохранён: ${file.absolutePath}")
            }
        } catch (e: Exception) {
            hexLog("Ошибка сохранения HEX-лога: ${e.message}")
        }
    }

    private fun sendManualHex() {
        if (isBusy) return
        val raw = etHexInput.text?.toString().orEmpty()
        val clean = raw.replace(Regex("[^0-9a-fA-F]"), "")
        if (clean.isEmpty() || clean.length % 2 != 0) {
            hexLog("Ошибка: введи чётное количество HEX-символов (например: 05 0E).")
            return
        }

        val isCtrl = swHexCtrl.isChecked
        val channelName = if (isCtrl) "CTRL" else "CAN"
        val prettyTx = clean.uppercase().chunked(2).joinToString(" ")
        hexLog("TX [$channelName] -> $prettyTx")

        isBusy = true
        btnHexSend.isEnabled = false

        Thread {
            try {
                if (swDemoMode.isChecked) {
                    val rx = UcdsEmulator.sendDemoHex(clean, isCtrl)
                    runOnUiThread { hexLog("RX [$channelName] <- $rx") }
                } else {
                    val bytes = clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                    val device = usbManager.deviceList.values.firstOrNull {
                        it.vendorId == UCDS_VID && it.productId == UCDS_PID
                    }
                    if (device == null) {
                        runOnUiThread { hexLog("Ошибка USB: адаптер UCDS не найден.") }
                        return@Thread
                    }
                    if (!usbManager.hasPermission(device)) {
                        runOnUiThread { hexLog("Ошибка USB: нет разрешения. Нажми «Тест USB» в главном меню.") }
                        return@Thread
                    }
                    val conn = usbManager.openDevice(device)
                    if (conn == null) {
                        runOnUiThread { hexLog("Ошибка USB: не удалось открыть соединение.") }
                        return@Thread
                    }
                    try {
                        val ucds = UcdsProtocol(conn, device)
                        if (!ucds.open()) {
                            runOnUiThread { hexLog("Ошибка USB: не удалось захватить интерфейс.") }
                            return@Thread
                        }
                        try {
                            if (isCtrl) {
                                val rxBytes = ucds.sendControlCommand(bytes)
                                val rxText = rxBytes?.joinToString(" ") { "%02X".format(it) } ?: "Нет ответа / ERR"
                                runOnUiThread { hexLog("RX [$channelName] <- $rxText") }
                            } else {
                                if (ucds.sendCanRaw(bytes)) {
                                    val deadline = System.currentTimeMillis() + 600
                                    var gotData = false
                                    var gotAck = false
                                    while (System.currentTimeMillis() < deadline) {
                                        val rxBytes = ucds.readCanRaw(100) ?: break
                                        if (rxBytes.size == 1 && rxBytes[0] == 0x14.toByte()) {
                                            gotAck = true
                                            Thread.sleep(20)
                                            continue
                                        }
                                        gotData = true
                                        val rxText = rxBytes.joinToString(" ") { "%02X".format(it) }
                                        runOnUiThread { hexLog("RX [$channelName] <- $rxText") }
                                        break
                                    }
                                    if (!gotData) {
                                        val msg = if (gotAck) "14 (ACK, ответа с CAN нет)" else "Нет ответа"
                                        runOnUiThread { hexLog("RX [$channelName] <- $msg") }
                                    }
                                } else {
                                    runOnUiThread { hexLog("RX [$channelName] <- Ошибка отправки") }
                                }
                            }
                        } finally {
                            ucds.close()
                        }
                    } finally {
                        conn.close()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { hexLog("Ошибка: ${e.message}") }
            } finally {
                runOnUiThread {
                    isBusy = false
                    btnHexSend.isEnabled = true
                }
            }
        }.start()
    }

    private fun saveReportToDownloads() {
        val logContent = logView.text?.toString()?.trim().orEmpty()
        if (logContent.isEmpty()) {
            log("Нечего сохранять — сначала выполни сканирование.")
            return
        }

        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val humanDate = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.US).format(Date())
        val mode = if (swDemoMode.isChecked) "DEMO" else "USB OTG"
        val fileName = "UCDS_Report_$stamp.txt"

        val reportText = buildString {
            appendLine("=== ОТЧЁТ ДИАГНОСТИКИ UCDS ===")
            appendLine("Дата: $humanDate")
            appendLine("Режим: $mode")
            appendLine("==============================")
            appendLine()
            appendLine(logContent)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(reportText.toByteArray(Charsets.UTF_8))
                    }
                    log("\nОтчёт сохранён в Загрузки: $fileName")
                } else {
                    log("\nОшибка: не удалось создать файл в Загрузках.")
                }
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                val file = File(dir, fileName)
                file.writeText(reportText, Charsets.UTF_8)
                log("\nОтчёт сохранён: ${file.absolutePath}")
            }
        } catch (e: Exception) {
            log("\nОшибка сохранения отчёта: ${e.message}")
        }
    }

    private fun confirmAndClearDtc() {
        if (isBusy) return
        val targets = getSelectedTargets()
        val scopeLabel = if (targets.size == 1) {
            "блоке 0x${targets[0].txId.toString(16).uppercase()} (${targets[0].name})"
        } else {
            "всех ${targets.size} блоках"
        }
        val modeLabel = if (swDemoMode.isChecked) "в ДЕМО-режиме" else "по USB OTG"
        AlertDialog.Builder(this)
            .setTitle("Сброс ошибок DTC")
            .setMessage("Точно очистить ошибки DTC в $scopeLabel ($modeLabel)?")
            .setPositiveButton("Сбросить") { _, _ ->
                if (swDemoMode.isChecked) {
                    runDemoClearDtc(targets)
                } else {
                    logView.text = "--- Сброс DTC (USB) ---\nДля реального сброса Service 0x14 нужен зашифрованный TX-кадр текущей сессии (снимем из USB-дампа).\n"
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun runDemoClearDtc(targets: List<CanModuleTarget>) {
        isBusy = true
        setControlsEnabled(false)
        logView.text = ""

        Thread {
            try {
                UcdsEmulator.clearDemoDtc(targets) { msg ->
                    runOnUiThread { log(msg) }
                }
            } finally {
                runOnUiThread {
                    isBusy = false
                    setControlsEnabled(true)
                    log("\nТеперь нажми «Сканировать», чтобы убедиться, что ошибок нет.")
                }
            }
        }.start()
    }

    private fun buildLiveDataScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            closeLiveDataScreen()
        }

        tvLiveStatus = TextView(this).apply {
            text = "Режим: ДЕМО | Нажми «Старт»"
            textSize = 15f
            setTextColor(Color.parseColor("#B0BEC5"))
            setPadding(4, 18, 0, 20)
        }

        val (cardRpm, valRpm) = createSensorCard("Обороты двигателя", "0 RPM", "#4FC3F7")
        val (cardTemp, valTemp) = createSensorCard("Температура ОЖ", "-- °C", "#FF8A65")
        val (cardVolt, valVolt) = createSensorCard("Напряжение АКБ", "-- V", "#81C784")
        val (cardSpeed, valSpeed) = createSensorCard("Скорость", "0 км/ч", "#FFD54F")

        tvRpmVal = valRpm
        tvTempVal = valTemp
        tvVoltVal = valVolt
        tvSpeedVal = valSpeed

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cardRpm, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 10, 16)
            })
            addView(cardTemp, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(10, 0, 0, 16)
            })
        }

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cardVolt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 10, 24)
            })
            addView(cardSpeed, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(10, 0, 0, 24)
            })
        }

        btnLiveToggle = styledButton("Старт опроса датчиков", "#00796B", 16f) {
            if (isLivePolling) stopLivePolling() else startLivePolling()
        }

        layout.addView(btnBack)
        layout.addView(tvLiveStatus)
        layout.addView(row1)
        layout.addView(row2)
        layout.addView(btnLiveToggle)
        return layout
    }

    private fun createSensorCard(title: String, initialVal: String, accentHex: String): Pair<LinearLayout, TextView> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 28)
            background = roundedBg("#1E1E1E", 20f, "#2C2C2C")
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val tvTitle = TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(Color.parseColor("#B0BEC5"))
            gravity = Gravity.CENTER
        }

        val tvVal = TextView(this).apply {
            text = initialVal
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(0, 12, 0, 0)
            gravity = Gravity.CENTER
        }

        card.addView(tvTitle)
        card.addView(tvVal)
        return Pair(card, tvVal)
    }

    private fun openLiveDataScreen() {
        mainContainer.visibility = View.GONE
        liveContainer.visibility = View.VISIBLE
        val mode = if (swDemoMode.isChecked) "ДЕМО (без OTG)" else "USB OTG"
        tvLiveStatus.text = "Режим: $mode | Готов к запуску"
    }

    private fun closeLiveDataScreen() {
        stopLivePolling()
        liveContainer.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    private fun startLivePolling() {
        if (!swDemoMode.isChecked) {
            tvLiveStatus.text = "Режим USB: для PID-опроса нужен алгоритм 05 CA или дамп Data Logger"
            return
        }
        isLivePolling = true
        btnLiveToggle.text = "Стоп"
        btnLiveToggle.background = roundedBg("#C62828", 20f)
        tvLiveStatus.text = "Режим: ДЕМО | Опрос активен (2 Гц)..."

        Thread {
            var tick = 0
            while (isLivePolling) {
                val snap = UcdsEmulator.readDemoLiveData(tick++)
                runOnUiThread {
                    tvRpmVal.text = "${snap.rpm} RPM"
                    tvTempVal.text = "${snap.coolantTempC} °C"
                    tvVoltVal.text = String.format(Locale.US, "%.1f V", snap.batteryVolts)
                    tvSpeedVal.text = "${snap.speedKmh} км/ч"
                }
                try {
                    Thread.sleep(500)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.start()
    }

    private fun stopLivePolling() {
        isLivePolling = false
        btnLiveToggle.text = "Старт опроса датчиков"
        btnLiveToggle.background = roundedBg("#00796B", 20f)
        val mode = if (swDemoMode.isChecked) "ДЕМО (без OTG)" else "USB OTG"
        tvLiveStatus.text = "Режим: $mode | Остановлено"
    }

    override fun onDestroy() {
        isLivePolling = false
        super.onDestroy()
        unregisterReceiver(usbReceiver)
    }

    private fun log(msg: String) {
        logView.append("$msg\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setControlsEnabled(enabled: Boolean) {
        btnTargetModule.isEnabled = enabled
        btnScan.isEnabled = enabled
        btnProtocol.isEnabled = enabled
        btnClearDtc.isEnabled = enabled
        btnSaveReport.isEnabled = enabled
        btnLiveData.isEnabled = enabled
        btnHexConsole.isEnabled = enabled
        btnDtcLookup.isEnabled = enabled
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
        val targets = getSelectedTargets()
        isBusy = true
        setControlsEnabled(false)
        logView.text = ""

        Thread {
            try {
                val reports = UcdsEmulator.runDemoScan(targets) { msg ->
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

                val etag = conn.getHeaderField("ETag") ?: conn.getHeaderField("Last-Modified") ?: ""
                val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val savedEtag = prefs.getString(KEY_LAST_ETAG, "")
                if (!force && etag.isNotEmpty() && etag == savedEtag) {
                    runOnUiThread { log("Установлена актуальная версия APK.") }
                    conn.disconnect()
                    return@Thread
                }
                if (etag.isNotEmpty()) {
                    prefs.edit().putString(KEY_LAST_ETAG, etag).apply()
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

        val targets = getSelectedTargets()
        isBusy = true
        setControlsEnabled(false)
        log("Запускаю протокол UCDS (блоков: ${targets.size})...")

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
                        val reports = ucds.scanModules(targets) { msg ->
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
