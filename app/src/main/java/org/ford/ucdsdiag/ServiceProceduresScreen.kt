package org.ford.ucdsdiag

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbManager
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ServiceProceduresScreen(
    private val activity: Activity,
    private val usbManager: UsbManager,
    private val getProfile: () -> VehicleProfile,
    private val isDemoMode: () -> Boolean,
    private val onBack: () -> Unit,
    private val onSaveToDownloads: (fileName: String, content: String) -> String?
) {
    val rootView: LinearLayout

    private lateinit var tvStatus: TextView
    private lateinit var cardsHost: LinearLayout
    private lateinit var tvLog: TextView
    private lateinit var bodyScroll: ScrollView
    private lateinit var btnSaveLog: Button

    private val runButtons = mutableListOf<Button>()
    private var loadedProfileId = ""

    @Volatile
    private var isBusy = false

    init {
        rootView = buildLayout()
        rebuildCards(getProfile())
    }

    fun onOpen() {
        val profile = getProfile()
        val mode = if (isDemoMode()) "ДЕМО" else "USB OTG"
        tvStatus.text = "Сервисные процедуры | ${profile.shortName} | $mode"
        if (loadedProfileId != profile.id) {
            rebuildCards(profile)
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

    private fun styledButton(label: String, bgHex: String, textSizeSp: Float = 13.5f, onClick: () -> Unit): Button {
        return Button(activity).apply {
            text = label
            textSize = textSizeSp
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(bgHex, 16f)
            setPadding(14, 14, 14, 14)
            setOnClickListener { onClick() }
        }
    }

    private fun buildLayout(): LinearLayout {
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 18)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val topRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 14.5f) {
            if (!isBusy) onBack()
        }

        btnSaveLog = styledButton("Сохранить лог", "#4527A0", 13.5f) {
            saveServiceLog()
        }

        topRow.addView(btnBack, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f).apply {
            setMargins(0, 0, 6, 0)
        })
        topRow.addView(btnSaveLog, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(6, 0, 0, 0)
        })

        tvStatus = TextView(activity).apply {
            text = "Сервисные процедуры"
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFB74D"))
            setPadding(4, 12, 0, 8)
        }

        cardsHost = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        val logHeader = TextView(activity).apply {
            text = "ЖУРНАЛ СЕРВИСНЫХ ПРОЦЕДУР"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#78909C"))
            setPadding(4, 12, 0, 6)
        }

        tvLog = TextView(activity).apply {
            text = "Выбери процедуру выше. Для реального запуска по USB подключи ELM327 (HS-CAN).\n"
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(5f, 1.0f)
            background = roundedBg("#0D1117", 16f, "#30363D")
            setPadding(16, 12, 16, 12)
        }

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(cardsHost)
            addView(logHeader)
            addView(tvLog)
        }

        bodyScroll = ScrollView(activity).apply {
            addView(content)
        }

        layout.addView(topRow)
        layout.addView(tvStatus)
        layout.addView(bodyScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun rebuildCards(profile: VehicleProfile) {
        loadedProfileId = profile.id
        cardsHost.removeAllViews()
        runButtons.clear()

        val procedures = ServiceProcedures.forProfile(profile)
        for (proc in procedures) {
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg("#1E1E1E", 18f, "#2C2C2C")
                setPadding(18, 14, 18, 14)
            }

            val metaRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val badge = TextView(activity).apply {
                text = proc.category.badge
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = roundedBg(proc.category.colorHex, 10f)
                setPadding(12, 4, 12, 4)
            }

            val targetHex = "0x${proc.targetTxId.toString(16).uppercase()}"
            val busTag = if (proc.bus == CanBusType.HS_CAN) "HS-CAN" else "MS-CAN"
            val targetInfo = TextView(activity).apply {
                text = "  $targetHex • $busTag"
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#90A4AE"))
            }

            metaRow.addView(badge)
            metaRow.addView(targetInfo)

            val title = TextView(activity).apply {
                text = proc.title
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#ECEFF1"))
                setPadding(0, 8, 0, 4)
            }

            val subtitle = TextView(activity).apply {
                text = proc.subtitle
                textSize = 12.5f
                setTextColor(Color.parseColor("#90A4AE"))
                setPadding(0, 0, 0, 10)
            }

            val btnRun = styledButton(
                if (proc.isReadOnly) "Прочитать" else "Запустить процедуру",
                proc.category.colorHex,
                13.5f
            ) {
                confirmAndRun(proc)
            }
            runButtons.add(btnRun)

            card.addView(metaRow)
            card.addView(title)
            card.addView(subtitle)
            card.addView(btnRun, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))

            cardsHost.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 10) })
        }
    }

    private fun appendLog(msg: String) {
        tvLog.append("$msg\n")
        bodyScroll.post { bodyScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun setBusyState(busy: Boolean) {
        isBusy = busy
        btnSaveLog.isEnabled = !busy
        for (b in runButtons) {
            b.isEnabled = !busy
        }
    }

    private fun confirmAndRun(proc: ServiceProcedure) {
        if (isBusy) return
        if (proc.isReadOnly) {
            executeProcedure(proc)
            return
        }

        val modeLabel = if (isDemoMode()) "ДЕМО (эмулятор)" else "РЕАЛЬНЫЙ USB OTG"
        AlertDialog.Builder(activity)
            .setTitle(proc.title)
            .setMessage(
                "Режим: $modeLabel\n" +
                    "Блок: 0x${proc.targetTxId.toString(16).uppercase()} (${proc.bus})\n\n" +
                    "${proc.safetyNote}\n\n" +
                    "Запустить процедуру?"
            )
            .setPositiveButton("Выполнить") { _, _ ->
                executeProcedure(proc)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun executeProcedure(proc: ServiceProcedure) {
        setBusyState(true)
        appendLog("\n=== ${proc.title} ===")

        Thread {
            try {
                if (isDemoMode()) {
                    for ((idx, step) in proc.steps.withIndex()) {
                        activity.runOnUiThread {
                            appendLog("${idx + 1}. [DEMO] ${step.title} -> TX: ${step.commandHex}")
                        }
                        Thread.sleep(200)
                        val respText = if (step.decodeAscii && step.commandHex.length >= 6) {
                            val prefix = "62" + step.commandHex.substring(2, 6)
                            val decoded = ServiceProcedures.decodeAsciiFromUds(step.demoResponseHex, prefix)
                            if (decoded != null) "OK -> $decoded" else step.demoResponseHex
                        } else {
                            "OK (${step.demoResponseHex})"
                        }
                        activity.runOnUiThread { appendLog("   RX: $respText") }
                    }
                    activity.runOnUiThread { appendLog("[DEMO] Процедура выполнена успешно.") }
                } else {
                    val adapter = UsbAdapterDetector.findBestAdapter(usbManager.deviceList.values)
                    if (adapter == null) {
                        activity.runOnUiThread { appendLog("[USB] Адаптер не найден. Подключи ELM327 или UCDS через OTG.") }
                        return@Thread
                    }
                    if (adapter.kind != DetectedAdapterKind.ELM327_USB) {
                        activity.runOnUiThread {
                            appendLog("[UCDS] Обнаружен адаптер UCDS. Произвольные сервисные UDS-команды заработают через UCDS после переноса кодировщика 05 CA (через ELM327 USB уже работают).")
                        }
                        return@Thread
                    }
                    if (!usbManager.hasPermission(adapter.device)) {
                        activity.runOnUiThread { appendLog("[USB] Нет разрешения. Нажми «Тест USB» в главном меню.") }
                        return@Thread
                    }
                    val conn = usbManager.openDevice(adapter.device)
                    if (conn == null) {
                        activity.runOnUiThread { appendLog("[USB] Не удалось открыть соединение с ELM327.") }
                        return@Thread
                    }
                    try {
                        val elm = Elm327UsbTransport(conn, adapter.device)
                        if (!elm.open()) {
                            activity.runOnUiThread { appendLog("[USB] Не удалось захватить интерфейс ELM327.") }
                            return@Thread
                        }
                        try {
                            if (elm.initAdapter { msg -> activity.runOnUiThread { appendLog(msg) } }) {
                                val ok = elm.runServiceProcedure(proc) { msg ->
                                    activity.runOnUiThread { appendLog(msg) }
                                }
                                activity.runOnUiThread {
                                    appendLog(if (ok) "Процедура завершена." else "Блок не подтвердил выполнение процедуры.")
                                }
                            }
                        } finally {
                            elm.close()
                        }
                    } finally {
                        conn.close()
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread { appendLog("Ошибка выполнения: ${e.message}") }
            } finally {
                activity.runOnUiThread { setBusyState(false) }
            }
        }.start()
    }

    private fun saveServiceLog() {
        val text = tvLog.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val fileName = "UCDS_Service_$stamp.txt"
        val dump = buildString {
            appendLine("=== ЛОГ СЕРВИСНЫХ ПРОЦЕДУР UCDS ===")
            appendLine("Авто: ${getProfile().name}")
            appendLine("Режим: ${if (isDemoMode()) "DEMO" else "USB OTG"}")
            appendLine("====================================")
            appendLine()
            appendLine(text)
        }
        val saved = onSaveToDownloads(fileName, dump)
        appendLog(if (saved != null) "Лог сохранён: $saved" else "Ошибка сохранения лога.")
    }
}
