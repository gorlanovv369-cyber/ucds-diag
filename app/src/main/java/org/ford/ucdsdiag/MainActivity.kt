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
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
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
        private const val REQ_PICK_FIRMWARE = 4001
        private const val REQ_PICK_CONFIG = 4002
        private const val MAX_FIRMWARE_BYTES = 32 * 1024 * 1024

        private const val PREFS_NAME = "ucds_diag_prefs"
        private const val KEY_AUTO_UPDATE = "auto_update_enabled"
        private const val KEY_LAST_ETAG = "last_apk_etag"
        private const val KEY_DEMO_MODE = "demo_mode_enabled"
        private const val KEY_VEHICLE_PROFILE = "selected_vehicle_profile_id"
        private const val GITHUB_APK_DIRECT_URL =
            "https://github.com/gorlanovv369-cyber/ucds-diag/releases/latest/download/app-debug.apk"
    }

    private lateinit var usbManager: UsbManager
    private lateinit var mainContainer: LinearLayout
    private lateinit var liveContainer: LinearLayout
    private lateinit var hexContainer: LinearLayout
    private lateinit var lookupContainer: LinearLayout
    private lateinit var flashContainer: LinearLayout
    private lateinit var configScreen: VehicleConfigScreen
    private lateinit var configContainer: LinearLayout

    private lateinit var tvModeBadge: TextView
    private lateinit var logScroll: ScrollView
    private lateinit var logView: TextView
    private lateinit var btnVehicleProfile: Button
    private lateinit var btnTargetModule: Button
    private lateinit var btnScan: Button
    private lateinit var btnProtocol: Button
    private lateinit var btnConfig: Button
    private lateinit var btnFlash: Button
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

    // Элементы экрана Прошивки / VBF
    private lateinit var tvFlashStatus: TextView
    private lateinit var tvFlashSummary: TextView
    private lateinit var btnFlashPick: Button
    private lateinit var btnFlashDemo: Button
    private lateinit var btnFlashRun: Button
    private lateinit var flashLogScroll: ScrollView
    private lateinit var flashLogView: TextView

    private var currentProfile: VehicleProfile = VehicleProfiles.focus2
    private var selectedModuleIndex = 0
    private var loadedFirmware: ParsedFirmwareFile? = null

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
        actionBar?.hide()
        window.statusBarColor = Color.parseColor("#121212")
        window.navigationBarColor = Color.parseColor("#121212")

        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoUpdateEnabled = prefs.getBoolean(KEY_AUTO_UPDATE, false)
        val demoModeEnabled = prefs.getBoolean(KEY_DEMO_MODE, true)
        currentProfile = VehicleProfiles.byId(prefs.getString(KEY_VEHICLE_PROFILE, VehicleProfiles.focus2.id))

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
        flashContainer = buildFlashScreen().apply { visibility = View.GONE }
        configScreen = VehicleConfigScreen(
            activity = this,
            getProfile = { currentProfile },
            isDemoMode = { swDemoMode.isChecked },
            onBack = { closeConfigScreen() },
            onPickFile = { pickConfigFile() },
            onSaveToDownloads = { name, content -> saveTextToDownloads(name, content) },
            resolveFileName = { uri -> resolveDisplayName(uri) },
            checkUsbReady = { checkUsbAdapterReady() }
        )
        configContainer = configScreen.rootView.apply { visibility = View.GONE }

        val match = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.MATCH_PARENT
        )
        root.addView(mainContainer, match)
        root.addView(liveContainer, match)
        root.addView(hexContainer, match)
        root.addView(lookupContainer, match)
        root.addView(flashContainer, match)
        root.addView(configContainer, match)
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

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            liveContainer.visibility == View.VISIBLE -> closeLiveDataScreen()
            hexContainer.visibility == View.VISIBLE -> closeHexConsoleScreen()
            lookupContainer.visibility == View.VISIBLE -> closeDtcLookupScreen()
            flashContainer.visibility == View.VISIBLE -> closeFlashScreen()
            configContainer.visibility == View.VISIBLE -> closeConfigScreen()
            else -> super.onBackPressed()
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
            setPadding(12, 16, 12, 16)
            setOnClickListener { onClick() }
        }
    }

    private fun applySwitchStyle(sw: Switch, label: String, onHex: String = "#00E676") {
        val checked = sw.isChecked
        sw.text = "$label: ${if (checked) "ВКЛ" else "ВЫКЛ"}"
        sw.setTextColor(Color.parseColor(if (checked) "#ECEFF1" else "#90A4AE"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            sw.thumbTintList = ColorStateList.valueOf(
                Color.parseColor(if (checked) onHex else "#78909C")
            )
            sw.trackTintList = ColorStateList.valueOf(
                Color.parseColor(if (checked) "#1B5E20" else "#37474F")
            )
        }
    }

    private fun updateModeBadge() {
        val isDemo = swDemoMode.isChecked
        tvModeBadge.text = if (isDemo) "DEMO" else "USB OTG"
        tvModeBadge.setTextColor(Color.parseColor(if (isDemo) "#00E676" else "#4FC3F7"))
        tvModeBadge.background = roundedBg(
            if (isDemo) "#102A1C" else "#0D2538",
            14f,
            if (isDemo) "#00C853" else "#0288D1"
        )
    }

    private fun getSelectedTargets(): List<CanModuleTarget> {
        val all = currentProfile.modules
        return if (selectedModuleIndex <= 0 || selectedModuleIndex > all.size) {
            all
        } else {
            listOf(all[selectedModuleIndex - 1])
        }
    }

    private fun updateProfileAndModuleUi() {
        btnVehicleProfile.text = "Авто: ${currentProfile.name} (${currentProfile.years}) ▼"
        val all = currentProfile.modules
        if (selectedModuleIndex <= 0 || selectedModuleIndex > all.size) {
            selectedModuleIndex = 0
            btnTargetModule.text = "Модуль: Все модули (${all.size}) ▼"
            btnProtocol.text = "Сканировать ${currentProfile.shortName} (${all.size})"
        } else {
            val m = all[selectedModuleIndex - 1]
            val hex = "0x${m.txId.toString(16).uppercase()}"
            val busShort = if (m.bus == CanBusType.HS_CAN) "HS" else "MS"
            val shortName = m.name.substringBefore(" ")
            btnTargetModule.text = "Модуль: $hex — ${m.name} [$busShort] ▼"
            btnProtocol.text = "Сканировать $hex ($shortName)"
        }
    }

    private fun showVehicleProfileDialog(prefs: android.content.SharedPreferences) {
        if (isBusy) return
        val profiles = VehicleProfiles.all
        val items = Array(profiles.size) { idx ->
            val p = profiles[idx]
            "${p.name} (${p.years}) • ${p.modules.size} бл."
        }
        val currentIdx = profiles.indexOfFirst { it.id == currentProfile.id }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Выбор автомобиля")
            .setSingleChoiceItems(items, currentIdx) { dialog, which ->
                currentProfile = profiles[which]
                selectedModuleIndex = 0
                prefs.edit().putString(KEY_VEHICLE_PROFILE, currentProfile.id).apply()
                updateProfileAndModuleUi()
                log("Выбран профиль авто: ${currentProfile.name} (${currentProfile.modules.size} модулей)")
                dialog.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showTargetModuleDialog() {
        if (isBusy) return
        val all = currentProfile.modules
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
            .setTitle("Модули: ${currentProfile.shortName}")
            .setSingleChoiceItems(items, selectedModuleIndex) { dialog, which ->
                selectedModuleIndex = which
                updateProfileAndModuleUi()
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
            setPadding(24, 20, 24, 18)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 0, 4, 10)
        }

        val header = TextView(this).apply {
            text = "UCDS Diag PRO"
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4FC3F7"))
        }

        tvModeBadge = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(16, 7, 16, 7)
        }

        headerRow.addView(header, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        headerRow.addView(tvModeBadge)

        val switchesCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#1E1E1E", 18f, "#2C2C2C")
            setPadding(20, 10, 20, 10)
        }

        swDemoMode = Switch(this).apply {
            textSize = 14f
            isChecked = demoModeEnabled
            setPadding(0, 4, 0, 8)
            applySwitchStyle(this, "Демо-режим (без OTG)", "#00E676")
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(KEY_DEMO_MODE, isChecked).apply()
                applySwitchStyle(this, "Демо-режим (без OTG)", "#00E676")
                updateModeBadge()
                log("Режим работы: ${if (isChecked) "ДЕМО (эмулятор)" else "РЕАЛЬНЫЙ USB OTG"}")
            }
        }

        swAutoUpdate = Switch(this).apply {
            textSize = 14f
            isChecked = autoUpdateEnabled
            setPadding(0, 4, 0, 4)
            applySwitchStyle(this, "Автообновление APK", "#4FC3F7")
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean(KEY_AUTO_UPDATE, isChecked).apply()
                applySwitchStyle(this, "Автообновление APK", "#4FC3F7")
                log("Автообновление: ${if (isChecked) "ВКЛ" else "ВЫКЛ"}")
            }
        }

        updateModeBadge()
        switchesCard.addView(swDemoMode)
        switchesCard.addView(swAutoUpdate)

        btnVehicleProfile = Button(this).apply {
            textSize = 13.5f
            isAllCaps = false
            setTextColor(Color.parseColor("#A5D6A7"))
            setTypeface(null, Typeface.BOLD)
            background = roundedBg("#162820", 16f, "#2E7D32")
            setPadding(16, 14, 16, 14)
            setOnClickListener { showVehicleProfileDialog(prefs) }
        }

        btnTargetModule = Button(this).apply {
            textSize = 13.5f
            isAllCaps = false
            setTextColor(Color.parseColor("#81D4FA"))
            setTypeface(null, Typeface.BOLD)
            background = roundedBg("#1B263B", 16f, "#37474F")
            setPadding(16, 14, 16, 14)
            setOnClickListener { showTargetModuleDialog() }
        }

        btnProtocol = styledButton("Сканировать модули и DTC", "#1976D2", 15f) {
            if (swDemoMode.isChecked) runDemoProtocol() else scanUsb(runProtocolTest = true)
        }

        updateProfileAndModuleUi()

        btnLiveData = styledButton("Датчики", "#00796B", 13.5f) {
            openLiveDataScreen()
        }

        btnHexConsole = styledButton("HEX", "#E65100", 13.5f) {
            openHexConsoleScreen()
        }

        btnDtcLookup = styledButton("Справочник", "#0277BD", 13.5f) {
            openDtcLookupScreen()
        }

        btnConfig = styledButton("Конфиг", "#00838F", 13.5f) {
            openConfigScreen()
        }

        btnFlash = styledButton("Прошивка", "#6A1B9A", 13.5f) {
            openFlashScreen()
        }

        btnClearDtc = styledButton("Сброс DTC", "#C62828", 13.5f) {
            confirmAndClearDtc()
        }

        btnScan = styledButton("Тест USB", "#37474F", 13f) {
            if (swDemoMode.isChecked) runDemoInspect() else scanUsb(runProtocolTest = false)
        }

        btnSaveReport = styledButton("Отчёт", "#4527A0", 13f) {
            saveReportToDownloads()
        }

        btnCheckUpdate = styledButton("Обновить", "#263238", 13f) {
            checkAndDownloadUpdate(force = true)
        }

        val rowTools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnLiveData, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 5, 0)
            })
            addView(btnHexConsole, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 5, 0)
            })
            addView(btnDtcLookup, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 0, 0)
            })
        }

        val rowActions1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnConfig, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 5, 0)
            })
            addView(btnFlash, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 5, 0)
            })
            addView(btnClearDtc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 0, 0)
            })
        }

        val rowActions2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnScan, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 5, 0)
            })
            addView(btnSaveReport, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 5, 0)
            })
            addView(btnCheckUpdate, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 0, 0)
            })
        }

        val logLabel = TextView(this).apply {
            text = "ЖУРНАЛ ДИАГНОСТИКИ"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#78909C"))
            setPadding(4, 10, 0, 5)
        }

        logView = TextView(this).apply {
            text = if (demoModeEnabled) {
                "[DEMO] Профиль: ${currentProfile.name} (${currentProfile.modules.size} модулей).\nВыбери авто/блок и нажми «Сканировать».\n"
            } else {
                "[USB] Профиль: ${currentProfile.name}. Подключи адаптер через OTG.\n"
            }
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(5f, 1.0f)
        }

        logScroll = ScrollView(this).apply {
            background = roundedBg("#0D1117", 16f, "#30363D")
            setPadding(16, 12, 16, 12)
            addView(logView)
        }

        layout.addView(headerRow)
        layout.addView(switchesCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })

        layout.addView(btnVehicleProfile, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })

        layout.addView(btnTargetModule, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })

        layout.addView(btnProtocol, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })

        layout.addView(rowTools, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })

        layout.addView(rowActions1, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })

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

    // ==================== ЭКРАН КОНФИГУРАЦИИ ====================

    private fun openConfigScreen() {
        mainContainer.visibility = View.GONE
        configContainer.visibility = View.VISIBLE
        configScreen.onOpen()
    }

    private fun closeConfigScreen() {
        configContainer.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    @Suppress("DEPRECATION")
    private fun pickConfigFile() {
        if (isBusy) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_PICK_CONFIG)
        } catch (e: Exception) {
            log("Не удалось открыть проводник: ${e.message}")
        }
    }

    private fun checkUsbAdapterReady(): String? {
        val device = usbManager.deviceList.values.firstOrNull {
            it.vendorId == UCDS_VID && it.productId == UCDS_PID
        } ?: return "Адаптер UCDS (0x0483:0x1234) не подключён."
        if (!usbManager.hasPermission(device)) {
            return "Нет разрешения USB. Нажми «Тест USB» в главном меню."
        }
        return null
    }

    // ==================== ЭКРАН ПРОШИВКИ / VBF & AS-BUILT ====================

    private fun buildFlashScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 20)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            closeFlashScreen()
        }

        tvFlashStatus = TextView(this).apply {
            text = "Прошивка VBF / As-Built (Beta)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#CE93D8"))
            setPadding(4, 14, 0, 10)
        }

        btnFlashPick = styledButton("Выбрать .vbf / .bin", "#1976D2", 14f) {
            pickFirmwareFile()
        }

        btnFlashDemo = styledButton("Тестовый VBF (Focus 2)", "#00796B", 14f) {
            loadDemoVbfFile()
        }

        val rowPick = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnFlashPick, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 6, 0)
            })
            addView(btnFlashDemo, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 0, 0)
            })
        }

        tvFlashSummary = TextView(this).apply {
            text = "Файл не выбран.\nВыбери заводской файл .vbf / .bin / .ab или нажми «Тестовый VBF (Focus 2)»."
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#ECEFF1"))
            setLineSpacing(5f, 1.0f)
            background = roundedBg("#1E1E1E", 16f, "#37474F")
            setPadding(18, 16, 18, 16)
        }

        btnFlashRun = styledButton("Бэкап и проверка записи (Beta)", "#6A1B9A", 15f) {
            confirmAndRunFlashSequence()
        }

        flashLogView = TextView(this).apply {
            text = "Журнал проверки и записи прошивки.\n"
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(5f, 1.0f)
        }

        flashLogScroll = ScrollView(this).apply {
            background = roundedBg("#0D1117", 18f, "#30363D")
            setPadding(18, 14, 18, 14)
            addView(flashLogView)
        }

        layout.addView(btnBack)
        layout.addView(tvFlashStatus)
        layout.addView(rowPick, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })
        layout.addView(tvFlashSummary, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })
        layout.addView(btnFlashRun, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 12) })
        layout.addView(flashLogScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun openFlashScreen() {
        mainContainer.visibility = View.GONE
        flashContainer.visibility = View.VISIBLE
        val mode = if (swDemoMode.isChecked) "ДЕМО" else "USB OTG"
        tvFlashStatus.text = "Прошивка VBF | ${currentProfile.shortName} | $mode"
    }

    private fun closeFlashScreen() {
        flashContainer.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    private fun flashLog(msg: String) {
        flashLogView.append("$msg\n")
        flashLogScroll.post { flashLogScroll.fullScroll(View.FOCUS_DOWN) }
    }

    @Suppress("DEPRECATION")
    private fun pickFirmwareFile() {
        if (isBusy) return
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_PICK_FIRMWARE)
        } catch (e: Exception) {
            flashLog("Не удалось открыть проводник: ${e.message}")
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            when (requestCode) {
                REQ_PICK_FIRMWARE -> loadFirmwareFromUri(uri)
                REQ_PICK_CONFIG -> configScreen.handlePickedUri(uri)
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment ?: "firmware.bin"
    }

    private fun loadFirmwareFromUri(uri: Uri) {
        if (isBusy) return
        isBusy = true
        setFlashControlsEnabled(false)
        flashLog("Читаю файл...")

        Thread {
            try {
                val fileName = resolveDisplayName(uri)
                val bytes = contentResolver.openInputStream(uri)?.use { input ->
                    val raw = input.readBytes()
                    if (raw.size > MAX_FIRMWARE_BYTES) {
                        throw IllegalArgumentException("Файл слишком большой (> 32 МБ)")
                    }
                    raw
                } ?: throw IllegalStateException("Не удалось прочитать содержимое файла")

                val parsed = VbfParser.parse(fileName, bytes)
                runOnUiThread { applyParsedFirmware(parsed) }
            } catch (e: Exception) {
                runOnUiThread { flashLog("Ошибка чтения файла: ${e.message}") }
            } finally {
                runOnUiThread {
                    isBusy = false
                    setFlashControlsEnabled(true)
                }
            }
        }.start()
    }

    private fun loadDemoVbfFile() {
        if (isBusy) return
        val (name, bytes) = VbfParser.createDemoFocus2Vbf()
        val parsed = VbfParser.parse(name, bytes)
        applyParsedFirmware(parsed)
    }

    private fun applyParsedFirmware(fw: ParsedFirmwareFile) {
        loadedFirmware = fw
        val formatLabel = when (fw.format) {
            FirmwareFormat.FORD_VBF -> "Ford VBF v${fw.vbfVersion ?: "?"}"
            FirmwareFormat.FORD_ASBUILT -> "Ford As-Built"
            FirmwareFormat.RAW_BIN -> "Raw Binary (.bin)"
        }
        val crcSummary = when (fw.format) {
            FirmwareFormat.FORD_VBF -> {
                val okBlocks = fw.blocks.count { it.crcOk }
                val fileStatus = when (fw.fileCrcOk) {
                    true -> "OK"
                    false -> "ОШИБКА"
                    null -> "нет в заголовке"
                }
                "Блоков: ${fw.blocks.size} (CRC16 OK: $okBlocks/${fw.blocks.size}) | CRC32: $fileStatus"
            }
            FirmwareFormat.FORD_ASBUILT -> "Строк конфигурации: ${fw.asBuiltEntries.size}"
            FirmwareFormat.RAW_BIN -> "Сегментов (по 4 КБ): ${fw.blocks.size}"
        }

        tvFlashSummary.text = buildString {
            appendLine("Файл: ${fw.fileName} (${fw.totalBytes} Б)")
            appendLine("Формат: $formatLabel")
            if (fw.swPartNumber != null || fw.ecuAddressHex != null) {
                appendLine("ECU: ${fw.ecuAddressHex ?: "?"} | Шина: ${fw.network ?: "?"} | Тип: ${fw.swPartType ?: "?"}")
                appendLine("Партномер ПО: ${fw.swPartNumber ?: "?"}")
            }
            appendLine(crcSummary)
            append("SHA-256: ${fw.sha256.take(24)}...")
        }

        flashLog("\n=== Разбор файла: ${fw.fileName} ===")
        flashLog("Формат: $formatLabel | Размер: ${fw.totalBytes} Б")
        if (fw.eraseRegions.isNotEmpty()) {
            val regionsText = fw.eraseRegions.joinToString(", ") { (addr, len) ->
                "0x%08X (%d Б)".format(addr, len)
            }
            flashLog("Области очистки (erase): $regionsText")
        }
        for (b in fw.blocks.take(8)) {
            val status = if (b.crcOk) "OK" else "BAD"
            flashLog(
                "  Блок #${b.index}: 0x%08X | %d Б | CRC16=0x%04X [%s]".format(
                    b.startAddress,
                    b.length,
                    b.actualCrc16,
                    status
                )
            )
        }
        if (fw.blocks.size > 8) {
            flashLog("  ... и ещё ${fw.blocks.size - 8} блоков")
        }
        for (entry in fw.asBuiltEntries.take(6)) {
            flashLog("  AB: $entry")
        }
        for (w in fw.warnings) {
            flashLog("  [!] $w")
        }
    }

    private fun setFlashControlsEnabled(enabled: Boolean) {
        btnFlashPick.isEnabled = enabled
        btnFlashDemo.isEnabled = enabled
        btnFlashRun.isEnabled = enabled
    }

    private fun confirmAndRunFlashSequence() {
        if (isBusy) return
        val fw = loadedFirmware
        if (fw == null) {
            flashLog("Сначала выбери файл прошивки или нажми «Тестовый VBF (Focus 2)».")
            return
        }

        val hasBadCrc = fw.blocks.any { !it.crcOk } || fw.fileCrcOk == false
        val warningText = if (hasBadCrc) {
            "ВНИМАНИЕ: контрольная сумма файла повреждена! Запись такого файла заблокирована.\n\n"
        } else {
            ""
        }
        val modeLabel = if (swDemoMode.isChecked) "ДЕМО (симуляция UDS по блокам)" else "USB OTG (предпроверка)"

        AlertDialog.Builder(this)
            .setTitle("Бэкап и проверка записи")
            .setMessage(
                "${warningText}Файл: ${fw.fileName}\n" +
                    "ECU: ${fw.ecuAddressHex ?: "по выбранному модулю"}\n" +
                    "Блоков: ${fw.blocks.size}\n" +
                    "Режим: $modeLabel\n\n" +
                    "Перед запуском будет сохранён бэкап-манифест в папку Загрузки. Продолжить?"
            )
            .setPositiveButton("Запустить") { _, _ ->
                if (hasBadCrc) {
                    flashLog("[СТОП] Контрольная сумма не совпала — запись отменена для защиты блока.")
                } else {
                    runFlashBetaSequence(fw)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun runFlashBetaSequence(fw: ParsedFirmwareFile) {
        isBusy = true
        setFlashControlsEnabled(false)

        Thread {
            try {
                val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
                val backupName = "UCDS_FlashBackup_$stamp.txt"
                val backupContent = buildString {
                    appendLine("=== БЭКАП-МАНИФЕСТ ПРОШИВКИ UCDS ===")
                    appendLine("Авто: ${currentProfile.name}")
                    appendLine("Файл: ${fw.fileName}")
                    appendLine("Формат: ${fw.format}")
                    appendLine("Размер: ${fw.totalBytes} Б")
                    appendLine("ECU: ${fw.ecuAddressHex ?: "-"}")
                    appendLine("Партномер: ${fw.swPartNumber ?: "-"}")
                    appendLine("SHA-256: ${fw.sha256}")
                    appendLine("Блоков: ${fw.blocks.size}")
                    fw.blocks.forEach { b ->
                        appendLine("  #${b.index}: addr=0x%08X len=%d crc16=0x%04X".format(b.startAddress, b.length, b.actualCrc16))
                    }
                }

                val savedPath = saveTextToDownloads(backupName, backupContent)
                runOnUiThread {
                    flashLog("\n--- Старт последовательности (Beta) ---")
                    flashLog("1. Бэкап-манифест сохранён: ${savedPath ?: "ошибка сохранения"}")
                }

                if (swDemoMode.isChecked) {
                    val ecu = fw.ecuAddressHex ?: "0x7E0"
                    runOnUiThread { flashLog("2. [DEMO] Переход в Programming Session (0x10 02) -> $ecu...") }
                    Thread.sleep(220)
                    runOnUiThread { flashLog("   RX: 50 02 (Programming Session OK)") }

                    runOnUiThread { flashLog("3. [DEMO] Security Access (0x27 01 / 0x27 02)...") }
                    Thread.sleep(220)
                    runOnUiThread { flashLog("   RX: 67 02 (Доступ к записи открыт)") }

                    for (b in fw.blocks) {
                        runOnUiThread {
                            flashLog(
                                "4. [DEMO] RequestDownload (0x34) блок #${b.index}: 0x%08X (%d Б)...".format(
                                    b.startAddress,
                                    b.length
                                )
                            )
                        }
                        Thread.sleep(200)
                        runOnUiThread {
                            flashLog("   TransferData (0x36) + Exit (0x37) -> OK (CRC16=0x%04X)".format(b.actualCrc16))
                        }
                    }

                    runOnUiThread { flashLog("5. [DEMO] CheckMemory (0x31) и сброс ECU (0x11 01) -> OK!") }
                    Thread.sleep(180)
                    runOnUiThread { flashLog("[DEMO] Проверка записи завершена успешно.") }
                } else {
                    val usbError = checkUsbAdapterReady()
                    if (usbError != null) {
                        runOnUiThread { flashLog("2. [USB] $usbError") }
                        return@Thread
                    }
                    runOnUiThread {
                        flashLog("2. [USB] Адаптер UCDS обнаружен и готов.")
                        flashLog(
                            "3. [ЗАЩИТА] Реальная отправка кадров 0x34/0x36 заблокирована до переноса шифрования 05 CA в UcdsProtocol.kt."
                        )
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { flashLog("Ошибка проверки прошивки: ${e.message}") }
            } finally {
                runOnUiThread {
                    isBusy = false
                    setFlashControlsEnabled(true)
                }
            }
        }.start()
    }

    // ==================== СПРАВОЧНИК DTC ====================

    private fun buildDtcLookupScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 20)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            closeDtcLookupScreen()
        }

        val title = TextView(this).apply {
            text = "Справочник DTC (Ford / OBD-II)"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4FC3F7"))
            setPadding(4, 16, 0, 12)
        }

        etDtcSearch = EditText(this).apply {
            hint = "Код (P0420, U1900, P0902) или слово (АКПП, AWD)..."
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

    // ==================== HEX-КОНСОЛЬ ====================

    private fun buildHexConsoleScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 20)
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
            textSize = 14f
            isChecked = true
            setPadding(4, 6, 4, 12)
            applySwitchStyle(this, "Канал CTRL (EP 0x02)", "#FFB74D")
            setOnCheckedChangeListener { _, _ ->
                applySwitchStyle(this, "Канал CTRL (EP 0x02)", "#FFB74D")
            }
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
            setPadding(18, 14, 18, 14)
            addView(hexLogView)
        }

        layout.addView(btnBack)
        layout.addView(tvHexStatus)
        layout.addView(swHexCtrl)
        val elmPresetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val e1 = styledButton("ELM ATI", "#1B5E20", 12f) { etHexInput.setText("ATI") }
            val e2 = styledButton("АКБ", "#1B5E20", 12f) { etHexInput.setText("ATRV") }
            val e3 = styledButton("RPM", "#1B5E20", 12f) { etHexInput.setText("010C") }
            val e4 = styledButton("VIN", "#1B5E20", 12f) { etHexInput.setText("0902") }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(4, 0, 4, 0)
            }
            addView(e1, lp)
            addView(e2, lp)
            addView(e3, lp)
            addView(e4, lp)
        }

        layout.addView(presetRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })
        layout.addView(elmPresetRow, LinearLayout.LayoutParams(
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

    private fun saveTextToDownloads(fileName: String, text: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    }
                    "Загрузки/$fileName"
                } else {
                    null
                }
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                val file = File(dir, fileName)
                file.writeText(text, Charsets.UTF_8)
                file.absolutePath
            }
        } catch (_: Exception) {
            null
        }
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
            appendLine("Авто: ${currentProfile.name}")
            appendLine("Режим: $mode")
            appendLine("=========================")
            appendLine()
            appendLine(content)
        }

        val saved = saveTextToDownloads(fileName, dumpText)
        hexLog(if (saved != null) "HEX-лог сохранён: $saved" else "Ошибка сохранения HEX-лога.")
    }

    private fun sendManualHex() {
        if (isBusy) return
        val raw = etHexInput.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) {
            hexLog("Ошибка: введи HEX-байты (UCDS) или AT/OBD команду (ELM327).")
            return
        }

        val isCtrl = swHexCtrl.isChecked
        val isDemo = swDemoMode.isChecked
        val detected = if (isDemo) null else UsbAdapterDetector.findBestAdapter(usbManager.deviceList.values)

        if (!isDemo && detected == null) {
            hexLog("Ошибка USB: адаптер UCDS или ELM327 не найден.")
            return
        }

        val useElm = !isDemo && detected?.kind == DetectedAdapterKind.ELM327_USB
        val cleanHex = raw.replace(Regex("[^0-9a-fA-F]"), "")
        if (!useElm && (cleanHex.isEmpty() || cleanHex.length % 2 != 0)) {
            if (isDemo && raw.uppercase(Locale.US).startsWith("AT")) {
                hexLog("TX [ELM DEMO] -> ${raw.uppercase(Locale.US)}")
                hexLog("RX [ELM DEMO] <- ${if (raw.equals("ATRV", true)) "14.1V" else "ELM327 v1.5 (DEMO)"}")
                return
            }
            hexLog("Ошибка: для UCDS введи чётное количество HEX-символов (напр. 05 0E).")
            return
        }

        val channelName = when {
            useElm -> "ELM327"
            isCtrl -> "CTRL"
            else -> "CAN"
        }
        val txDisplay = if (useElm) raw.uppercase(Locale.US) else cleanHex.uppercase().chunked(2).joinToString(" ")
        hexLog("TX [$channelName] -> $txDisplay")

        isBusy = true
        btnHexSend.isEnabled = false

        Thread {
            try {
                if (isDemo) {
                    val rx = UcdsEmulator.sendDemoHex(cleanHex, isCtrl)
                    runOnUiThread { hexLog("RX [$channelName] <- $rx") }
                } else {
                    val adapter = detected!!
                    if (!usbManager.hasPermission(adapter.device)) {
                        runOnUiThread { hexLog("Ошибка USB: нет разрешения. Нажми «Тест USB» в главном меню.") }
                        return@Thread
                    }
                    val conn = usbManager.openDevice(adapter.device)
                    if (conn == null) {
                        runOnUiThread { hexLog("Ошибка USB: не удалось открыть соединение.") }
                        return@Thread
                    }
                    try {
                        if (useElm) {
                            val elm = Elm327UsbTransport(conn, adapter.device)
                            if (!elm.open()) {
                                runOnUiThread { hexLog("Ошибка USB: не удалось открыть ELM327.") }
                                return@Thread
                            }
                            try {
                                if (elm.initAdapter { }) {
                                    val resp = elm.sendCommand(raw, 2000)
                                    runOnUiThread { hexLog("RX [ELM327] <- ${resp.ifEmpty { "Нет ответа" }}") }
                                } else {
                                    runOnUiThread { hexLog("RX [ELM327] <- Не удалось инициализировать ELM327") }
                                }
                            } finally {
                                elm.close()
                            }
                        } else {
                            val bytes = cleanHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                            val ucds = UcdsProtocol(conn, adapter.device)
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
            appendLine("Авто: ${currentProfile.name}")
            appendLine("Режим: $mode")
            appendLine("==============================")
            appendLine()
            appendLine(logContent)
        }

        val saved = saveTextToDownloads(fileName, reportText)
        log(if (saved != null) "\nОтчёт сохранён: $saved" else "\nОшибка сохранения отчёта.")
    }

    private fun confirmAndClearDtc() {
        if (isBusy) return
        val targets = getSelectedTargets()
        val scopeLabel = if (targets.size == 1) {
            "блоке 0x${targets[0].txId.toString(16).uppercase()} (${targets[0].name})"
        } else {
            "всех ${targets.size} блоках (${currentProfile.shortName})"
        }
        val modeLabel = if (swDemoMode.isChecked) "в ДЕМО-режиме" else "по USB OTG"
        AlertDialog.Builder(this)
            .setTitle("Сброс ошибок DTC")
            .setMessage("Точно очистить ошибки DTC в $scopeLabel ($modeLabel)?")
            .setPositiveButton("Сбросить") { _, _ ->
                if (swDemoMode.isChecked) {
                    runDemoClearDtc(targets)
                } else {
                    runUsbClearDtc(targets)
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun runUsbClearDtc(targets: List<CanModuleTarget>) {
        val adapter = UsbAdapterDetector.findBestAdapter(usbManager.deviceList.values)
        if (adapter == null) {
            logView.text = "--- Сброс DTC (USB) ---\nАдаптер UCDS или ELM327 не найден. Проверь OTG-кабель.\n"
            return
        }
        if (adapter.kind != DetectedAdapterKind.ELM327_USB) {
            logView.text = "--- Сброс DTC (UCDS) ---\nПодключён UCDS: для сброса 0x14 через UCDS нужен кодировщик 05 CA (через ELM327 USB сброс уже работает).\n"
            return
        }
        if (!usbManager.hasPermission(adapter.device)) {
            logView.text = "--- Сброс DTC (ELM327) ---\nНет разрешения USB. Нажми «Тест USB» в главном меню.\n"
            return
        }
        val conn = usbManager.openDevice(adapter.device)
        if (conn == null) {
            logView.text = "Не удалось открыть USB-соединение с ELM327.\n"
            return
        }

        isBusy = true
        setControlsEnabled(false)
        logView.text = ""
        val profile = currentProfile

        Thread {
            try {
                val elm = Elm327UsbTransport(conn, adapter.device)
                if (!elm.open()) {
                    runOnUiThread { log("Не удалось захватить интерфейс ELM327.") }
                    return@Thread
                }
                try {
                    if (elm.initAdapter { msg -> runOnUiThread { log(msg) } }) {
                        elm.clearDtcs(profile, targets) { msg -> runOnUiThread { log(msg) } }
                    }
                } finally {
                    elm.close()
                }
            } catch (e: Exception) {
                runOnUiThread { log("Ошибка сброса DTC: ${e.message}") }
            } finally {
                conn.close()
                runOnUiThread {
                    isBusy = false
                    setControlsEnabled(true)
                    log("Сброс завершён.")
                }
            }
        }.start()
    }

    private fun runDemoClearDtc(targets: List<CanModuleTarget>) {
        isBusy = true
        setControlsEnabled(false)
        logView.text = ""
        val profile = currentProfile

        Thread {
            try {
                UcdsEmulator.clearDemoDtc(profile, targets) { msg ->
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

    // ==================== ЖИВЫЕ ДАТЧИКИ (LIVE DATA) ====================

    private fun buildLiveDataScreen(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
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
        val mode = if (swDemoMode.isChecked) "ДЕМО" else "USB OTG"
        tvLiveStatus.text = "${currentProfile.shortName} | Режим: $mode | Готов к запуску"
    }

    private fun closeLiveDataScreen() {
        stopLivePolling()
        liveContainer.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    private fun startLivePolling() {
        if (swDemoMode.isChecked) {
            isLivePolling = true
            btnLiveToggle.text = "Стоп"
            btnLiveToggle.background = roundedBg("#C62828", 20f)
            tvLiveStatus.text = "${currentProfile.shortName} | ДЕМО | Опрос активен (2 Гц)..."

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
            return
        }

        val adapter = UsbAdapterDetector.findBestAdapter(usbManager.deviceList.values)
        if (adapter == null) {
            tvLiveStatus.text = "USB: адаптер не найден. Подключи ELM327 через OTG."
            return
        }
        if (adapter.kind != DetectedAdapterKind.ELM327_USB) {
            tvLiveStatus.text = "UCDS: для Live Data нужен кодировщик 05 CA (подключи ELM327 USB)"
            return
        }
        if (!usbManager.hasPermission(adapter.device)) {
            tvLiveStatus.text = "Нет разрешения USB. Нажми «Тест USB» в главном меню."
            return
        }
        val conn = usbManager.openDevice(adapter.device)
        if (conn == null) {
            tvLiveStatus.text = "Ошибка: не удалось открыть ELM327 USB."
            return
        }

        isLivePolling = true
        btnLiveToggle.text = "Стоп"
        btnLiveToggle.background = roundedBg("#C62828", 20f)
        tvLiveStatus.text = "ELM327 (${adapter.chipName}) | Инициализация..."

        Thread {
            val elm = Elm327UsbTransport(conn, adapter.device)
            try {
                if (!elm.open() || !elm.initAdapter { }) {
                    runOnUiThread {
                        tvLiveStatus.text = "ELM327: ошибка инициализации (проверь зажигание)"
                        stopLivePolling()
                    }
                    return@Thread
                }
                elm.prepareLiveData()
                runOnUiThread {
                    tvLiveStatus.text = "ELM327 (${adapter.chipName}) | Живые данные OBD-II"
                }
                while (isLivePolling) {
                    val snap = elm.readLiveData()
                    runOnUiThread {
                        tvRpmVal.text = "${snap.rpm} RPM"
                        tvTempVal.text = "${snap.coolantTempC} °C"
                        tvVoltVal.text = String.format(Locale.US, "%.1f V", snap.batteryVolts)
                        tvSpeedVal.text = "${snap.speedKmh} км/ч"
                    }
                    try {
                        Thread.sleep(250)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    tvLiveStatus.text = "Ошибка ELM327: ${e.message}"
                    stopLivePolling()
                }
            } finally {
                elm.close()
                conn.close()
            }
        }.start()
    }

    private fun stopLivePolling() {
        isLivePolling = false
        btnLiveToggle.text = "Старт опроса датчиков"
        btnLiveToggle.background = roundedBg("#00796B", 20f)
        val mode = if (swDemoMode.isChecked) "ДЕМО" else "USB OTG"
        tvLiveStatus.text = "${currentProfile.shortName} | Режим: $mode | Остановлено"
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
        btnVehicleProfile.isEnabled = enabled
        btnTargetModule.isEnabled = enabled
        btnScan.isEnabled = enabled
        btnProtocol.isEnabled = enabled
        btnConfig.isEnabled = enabled
        btnFlash.isEnabled = enabled
        btnClearDtc.isEnabled = enabled
        btnSaveReport.isEnabled = enabled
        btnLiveData.isEnabled = enabled
        btnHexConsole.isEnabled = enabled
        btnDtcLookup.isEnabled = enabled
        btnCheckUpdate.isEnabled = enabled
    }

    private fun printDtcSummary(reports: List<ModuleDtcReport>) {
        log("\n=== СВОДКА DTC (${currentProfile.shortName}) ===")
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
        val profile = currentProfile
        val targets = getSelectedTargets()
        isBusy = true
        setControlsEnabled(false)
        logView.text = ""

        Thread {
            try {
                val reports = UcdsEmulator.runDemoScan(profile, targets) { msg ->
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

        for (dev in devices) {
            val tag = UsbAdapterDetector.classify(dev)?.let { " [${it.kind.title}: ${it.chipName}]" } ?: ""
            log("Найдено: ${dev.deviceName} | VID=0x${dev.vendorId.toString(16)} PID=0x${dev.productId.toString(16)}$tag")
        }

        val adapter = UsbAdapterDetector.findBestAdapter(devices)
        if (adapter == null) {
            log("Адаптер UCDS или ELM327 USB не найден.")
            return
        }
        val found = adapter.device

        if (!usbManager.hasPermission(found)) {
            log("Запрашиваю разрешение Android на доступ к ${adapter.kind.title} (${adapter.chipName})...")
            val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pi = PendingIntent.getBroadcast(this, 0, intent, flags)
            usbManager.requestPermission(found, pi)
            return
        }

        if (runProtocolTest) {
            runProtocol(adapter)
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

    private fun runProtocol(adapter: DetectedUsbAdapter) {
        val conn = usbManager.openDevice(adapter.device)
        if (conn == null) {
            log("Не удалось открыть USB-соединение.")
            return
        }

        val profile = currentProfile
        val targets = getSelectedTargets()
        isBusy = true
        setControlsEnabled(false)
        log("Адаптер: ${adapter.kind.title} (${adapter.chipName}) | Авто: ${profile.name}")

        Thread {
            try {
                if (adapter.kind == DetectedAdapterKind.ELM327_USB) {
                    val elm = Elm327UsbTransport(conn, adapter.device)
                    if (!elm.open()) {
                        runOnUiThread { log("Не удалось захватить USB-интерфейс ELM327.") }
                        return@Thread
                    }
                    try {
                        val ok = elm.initAdapter { msg -> runOnUiThread { log(msg) } }
                        if (ok) {
                            elm.readVin()?.let { vin -> runOnUiThread { log("VIN: $vin") } }
                            val reports = elm.scanModules(profile, targets) { msg ->
                                runOnUiThread { log(msg) }
                            }
                            runOnUiThread { printDtcSummary(reports) }
                        }
                    } finally {
                        elm.close()
                    }
                } else {
                    val ucds = UcdsProtocol(conn, adapter.device)
                    if (!ucds.open()) {
                        runOnUiThread { log("Не удалось захватить USB-интерфейс UCDS.") }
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
                }
            } catch (e: Exception) {
                runOnUiThread { log("Ошибка обмена: ${e.message}") }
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
