package org.ford.ucdsdiag

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

class LiveDataScreen(
    private val activity: Activity,
    private val usbManager: UsbManager,
    private val getProfile: () -> VehicleProfile,
    private val isDemoMode: () -> Boolean,
    private val onBack: () -> Unit,
    private val onSaveToDownloads: (fileName: String, content: String) -> String?
) {
    val rootView: LinearLayout

    private lateinit var tvStatus: TextView
    private lateinit var swExtended: Switch
    private lateinit var btnToggle: Button
    private lateinit var btnCsv: Button
    private lateinit var btnFreeze: Button
    private lateinit var tvInfo: TextView

    private lateinit var tvRpm: TextView
    private lateinit var tvCoolant: TextView
    private lateinit var tvVolt: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvLoad: TextView
    private lateinit var tvThrottle: TextView
    private lateinit var tvStft: TextView
    private lateinit var tvLtft: TextView
    private lateinit var tvTiming: TextView
    private lateinit var tvMap: TextView
    private lateinit var tvIat: TextView
    private lateinit var tvMaf: TextView

    private val csvRows = Collections.synchronizedList(mutableListOf<String>())

    @Volatile
    private var isPolling = false

    @Volatile
    private var isRecordingCsv = false

    @Volatile
    private var isFreezeBusy = false

    init {
        rootView = buildLayout()
    }

    fun onOpen() {
        val mode = if (isDemoMode()) "ДЕМО" else "USB OTG"
        tvStatus.text = "${getProfile().shortName} | Режим: $mode | Готов к запуску"
    }

    fun stop() {
        isPolling = false
        if (isRecordingCsv) {
            finishCsvRecording()
        }
        activity.runOnUiThread {
            btnToggle.text = "Старт опроса датчиков"
            btnToggle.background = roundedBg("#00796B", 18f)
            val mode = if (isDemoMode()) "ДЕМО" else "USB OTG"
            tvStatus.text = "${getProfile().shortName} | Режим: $mode | Остановлено"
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

    private fun styledButton(label: String, bgHex: String, textSizeSp: Float = 14f, onClick: () -> Unit): Button {
        return Button(activity).apply {
            text = label
            textSize = textSizeSp
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = roundedBg(bgHex, 18f)
            setPadding(10, 16, 10, 16)
            setOnClickListener { onClick() }
        }
    }

    private fun applySwitchStyle(sw: Switch) {
        val checked = sw.isChecked
        sw.text = "Расширенный опрос (12 датчиков): ${if (checked) "ВКЛ" else "ВЫКЛ (4 быстрых)"}"
        sw.setTextColor(Color.parseColor(if (checked) "#ECEFF1" else "#90A4AE"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            sw.thumbTintList = ColorStateList.valueOf(Color.parseColor(if (checked) "#00E676" else "#78909C"))
            sw.trackTintList = ColorStateList.valueOf(Color.parseColor(if (checked) "#1B5E20" else "#37474F"))
        }
    }

    private fun createSensorCard(title: String, initialVal: String, accentHex: String): Pair<LinearLayout, TextView> {
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 18, 16, 18)
            background = roundedBg("#1E1E1E", 18f, "#2C2C2C")
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val tvTitle = TextView(activity).apply {
            text = title
            textSize = 12.5f
            setTextColor(Color.parseColor("#B0BEC5"))
            gravity = Gravity.CENTER
        }

        val tvVal = TextView(activity).apply {
            text = initialVal
            textSize = 21f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(accentHex))
            setPadding(0, 8, 0, 0)
            gravity = Gravity.CENTER
        }

        card.addView(tvTitle)
        card.addView(tvVal)
        return card to tvVal
    }

    private fun makeCardRow(c1: View, c2: View): LinearLayout {
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(c1, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 6, 10)
            })
            addView(c2, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 0, 10)
            })
        }
    }

    private fun buildLayout(): LinearLayout {
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 18)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            stop()
            onBack()
        }

        tvStatus = TextView(activity).apply {
            text = "Режим: ДЕМО | Нажми «Старт»"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4FC3F7"))
            setPadding(4, 12, 0, 8)
        }

        swExtended = Switch(activity).apply {
            textSize = 13f
            isChecked = true
            setPadding(4, 4, 4, 10)
            applySwitchStyle(this)
            setOnCheckedChangeListener { _, _ -> applySwitchStyle(this) }
        }

        btnToggle = styledButton("Старт опроса датчиков", "#00796B", 15f) {
            if (isPolling) stop() else startPolling()
        }

        btnCsv = styledButton("Запись CSV", "#4527A0", 13.5f) {
            toggleCsvRecording()
        }

        btnFreeze = styledButton("Стоп-кадр (Mode 02)", "#E65100", 13.5f) {
            readFreezeFrame()
        }

        val rowTools = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnCsv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 6, 0)
            })
            addView(btnFreeze, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(6, 0, 0, 0)
            })
        }

        val (cRpm, vRpm) = createSensorCard("Обороты ДВС", "0 RPM", "#4FC3F7")
        val (cTemp, vTemp) = createSensorCard("Температура ОЖ", "-- °C", "#FF8A65")
        val (cVolt, vVolt) = createSensorCard("Напряжение АКБ", "-- V", "#81C784")
        val (cSpeed, vSpeed) = createSensorCard("Скорость", "0 км/ч", "#FFD54F")
        val (cLoad, vLoad) = createSensorCard("Нагрузка ДВС", "-- %", "#CE93D8")
        val (cThrottle, vThrottle) = createSensorCard("Дроссель", "-- %", "#80DEEA")
        val (cStft, vStft) = createSensorCard("Коррекция STFT", "-- %", "#AED581")
        val (cLtft, vLtft) = createSensorCard("Коррекция LTFT", "-- %", "#DCE775")
        val (cTiming, vTiming) = createSensorCard("УОЗ (зажигание)", "-- °", "#FFAB91")
        val (cMap, vMap) = createSensorCard("Давление MAP", "-- кПа", "#90CAF9")
        val (cIat, vIat) = createSensorCard("Темп. впуска IAT", "-- °C", "#FFCC80")
        val (cMaf, vMaf) = createSensorCard("Расход MAF", "-- г/с", "#B39DDB")

        tvRpm = vRpm
        tvCoolant = vTemp
        tvVolt = vVolt
        tvSpeed = vSpeed
        tvLoad = vLoad
        tvThrottle = vThrottle
        tvStft = vStft
        tvLtft = vLtft
        tvTiming = vTiming
        tvMap = vMap
        tvIat = vIat
        tvMaf = vMaf

        tvInfo = TextView(activity).apply {
            text = "Data Logger готов. Включи «Запись CSV» для сохранения графика поездки в Загрузки."
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(5f, 1.0f)
            background = roundedBg("#0D1117", 16f, "#30363D")
            setPadding(16, 12, 16, 12)
        }

        val cardsContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 6, 0, 12)
            addView(makeCardRow(cRpm, cTemp))
            addView(makeCardRow(cVolt, cSpeed))
            addView(makeCardRow(cLoad, cThrottle))
            addView(makeCardRow(cStft, cLtft))
            addView(makeCardRow(cTiming, cMap))
            addView(makeCardRow(cIat, cMaf))
            addView(tvInfo, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 4, 0, 0) })
        }

        val scroll = ScrollView(activity).apply {
            addView(cardsContainer)
        }

        layout.addView(btnBack)
        layout.addView(tvStatus)
        layout.addView(swExtended)
        layout.addView(btnToggle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })
        layout.addView(rowTools, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })
        layout.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun renderSnapshot(s: LiveDataSnapshot) {
        tvRpm.text = "${s.rpm} RPM"
        tvCoolant.text = s.coolantTempC?.let { "$it °C" } ?: "-- °C"
        tvVolt.text = s.batteryVolts?.let { String.format(Locale.US, "%.1f V", it) } ?: "-- V"
        tvSpeed.text = "${s.speedKmh} км/ч"
        tvLoad.text = s.engineLoadPct?.let { String.format(Locale.US, "%.1f %%", it) } ?: "-- %"
        tvThrottle.text = s.throttlePct?.let { String.format(Locale.US, "%.1f %%", it) } ?: "-- %"
        tvStft.text = s.stftPct?.let { String.format(Locale.US, "%+.1f %%", it) } ?: "-- %"
        tvLtft.text = s.ltftPct?.let { String.format(Locale.US, "%+.1f %%", it) } ?: "-- %"
        tvTiming.text = s.timingDeg?.let { String.format(Locale.US, "%.1f °", it) } ?: "-- °"
        tvMap.text = s.mapKpa?.let { "$it кПа" } ?: "-- кПа"
        tvIat.text = s.intakeTempC?.let { "$it °C" } ?: "-- °C"
        tvMaf.text = s.mafGs?.let { String.format(Locale.US, "%.1f г/с", it) } ?: "-- г/с"

        if (isRecordingCsv) {
            val ts = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            fun f1(v: Double?): String = v?.let { String.format(Locale.US, "%.1f", it) } ?: ""
            val row = listOf(
                ts,
                s.rpm.toString(),
                s.coolantTempC?.toString() ?: "",
                f1(s.batteryVolts),
                s.speedKmh.toString(),
                f1(s.engineLoadPct),
                f1(s.throttlePct),
                f1(s.stftPct),
                f1(s.ltftPct),
                f1(s.timingDeg),
                s.mapKpa?.toString() ?: "",
                s.intakeTempC?.toString() ?: "",
                f1(s.mafGs)
            ).joinToString(",")
            csvRows.add(row)
            btnCsv.text = "Стоп CSV (${csvRows.size - 1})"
        }
    }

    private fun toggleCsvRecording() {
        if (isRecordingCsv) {
            finishCsvRecording()
            return
        }
        csvRows.clear()
        csvRows.add("Time,RPM,Coolant_C,Battery_V,Speed_kmh,Load_pct,Throttle_pct,STFT_pct,LTFT_pct,Timing_deg,MAP_kPa,IAT_C,MAF_gs")
        isRecordingCsv = true
        btnCsv.text = "Стоп CSV (0)"
        btnCsv.background = roundedBg("#C62828", 18f)
        tvInfo.text = "Идёт запись CSV... ${if (isPolling) "Замеры пишутся." else "Нажми «Старт опроса датчиков»."}"
    }

    private fun finishCsvRecording() {
        isRecordingCsv = false
        val count = (csvRows.size - 1).coerceAtLeast(0)
        val content = synchronized(csvRows) { csvRows.joinToString("\n") }
        csvRows.clear()

        val saved = if (count > 0) {
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            onSaveToDownloads("UCDS_LiveData_$stamp.csv", content)
        } else {
            null
        }

        activity.runOnUiThread {
            btnCsv.text = "Запись CSV"
            btnCsv.background = roundedBg("#4527A0", 18f)
            tvInfo.text = when {
                count == 0 -> "Запись CSV остановлена (0 замеров — файл не создан)."
                saved != null -> "CSV сохранён ($count замеров): $saved"
                else -> "Ошибка сохранения CSV."
            }
        }
    }

    private fun startPolling() {
        if (isDemoMode()) {
            isPolling = true
            btnToggle.text = "Стоп"
            btnToggle.background = roundedBg("#C62828", 18f)
            tvStatus.text = "${getProfile().shortName} | ДЕМО | Опрос активен..."

            Thread {
                var tick = 0
                while (isPolling) {
                    val snap = UcdsEmulator.readDemoLiveData(tick++, extended = swExtended.isChecked)
                    activity.runOnUiThread { renderSnapshot(snap) }
                    try {
                        Thread.sleep(400)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }.start()
            return
        }

        val adapter = UsbAdapterDetector.findBestAdapter(usbManager.deviceList.values)
        if (adapter == null) {
            tvStatus.text = "USB: адаптер не найден. Подключи ELM327 через OTG."
            return
        }
        if (adapter.kind != DetectedAdapterKind.ELM327_USB) {
            tvStatus.text = "UCDS: для Live Data нужен кодировщик 05 CA (подключи ELM327 USB)"
            return
        }
        if (!usbManager.hasPermission(adapter.device)) {
            tvStatus.text = "Нет разрешения USB. Нажми «Тест USB» в главном меню."
            return
        }
        val conn = usbManager.openDevice(adapter.device)
        if (conn == null) {
            tvStatus.text = "Ошибка: не удалось открыть ELM327 USB."
            return
        }

        isPolling = true
        btnToggle.text = "Стоп"
        btnToggle.background = roundedBg("#C62828", 18f)
        tvStatus.text = "ELM327 (${adapter.chipName}) | Инициализация..."

        Thread {
            val elm = Elm327UsbTransport(conn, adapter.device)
            try {
                if (!elm.open() || !elm.initAdapter { }) {
                    activity.runOnUiThread {
                        tvInfo.text = "ELM327 не ответил (проверь зажигание и OTG-кабель)."
                        stop()
                    }
                    return@Thread
                }
                elm.prepareLiveData()
                activity.runOnUiThread {
                    tvStatus.text = "ELM327 (${adapter.chipName}) | Живые данные OBD-II"
                }
                while (isPolling) {
                    val snap = elm.readLiveData(extended = swExtended.isChecked)
                    activity.runOnUiThread { renderSnapshot(snap) }
                    try {
                        Thread.sleep(150)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    tvInfo.text = "Ошибка ELM327: ${e.message}"
                    stop()
                }
            } finally {
                elm.close()
                conn.close()
            }
        }.start()
    }

    private fun readFreezeFrame() {
        if (isFreezeBusy) return
        if (!isDemoMode() && isPolling) {
            tvInfo.text = "Сначала останови опрос датчиков, чтобы освободить ELM327 для чтения стоп-кадра."
            return
        }

        isFreezeBusy = true
        btnFreeze.isEnabled = false
        tvInfo.text = "Читаю стоп-кадр (OBD-II Mode 02)..."

        Thread {
            try {
                val ff = if (isDemoMode()) {
                    Thread.sleep(250)
                    UcdsEmulator.readDemoFreezeFrame(getProfile())
                } else {
                    val adapter = UsbAdapterDetector.findBestAdapter(usbManager.deviceList.values)
                    if (adapter == null || adapter.kind != DetectedAdapterKind.ELM327_USB) {
                        throw IllegalStateException("Для чтения стоп-кадра Mode 02 подключи ELM327 USB.")
                    }
                    if (!usbManager.hasPermission(adapter.device)) {
                        throw IllegalStateException("Нет разрешения USB. Нажми «Тест USB» в главном меню.")
                    }
                    val conn = usbManager.openDevice(adapter.device)
                        ?: throw IllegalStateException("Не удалось открыть USB-соединение с ELM327.")
                    try {
                        val elm = Elm327UsbTransport(conn, adapter.device)
                        if (!elm.open() || !elm.initAdapter { }) {
                            throw IllegalStateException("ELM327 не ответил при инициализации.")
                        }
                        try {
                            elm.readFreezeFrame()
                        } finally {
                            elm.close()
                        }
                    } finally {
                        conn.close()
                    }
                }

                val report = formatFreezeFrame(ff)
                activity.runOnUiThread {
                    tvInfo.text = report
                    AlertDialog.Builder(activity)
                        .setTitle("Стоп-кадр (Freeze Frame)")
                        .setMessage(report)
                        .setPositiveButton("Сохранить .txt") { _, _ ->
                            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
                            val saved = onSaveToDownloads("UCDS_FreezeFrame_$stamp.txt", report)
                            tvInfo.text = if (saved != null) "$report\n\nСохранено: $saved" else report
                        }
                        .setNegativeButton("Закрыть", null)
                        .show()
                }
            } catch (e: Exception) {
                activity.runOnUiThread { tvInfo.text = "Ошибка стоп-кадра: ${e.message}" }
            } finally {
                activity.runOnUiThread {
                    isFreezeBusy = false
                    btnFreeze.isEnabled = true
                }
            }
        }.start()
    }

    private fun formatFreezeFrame(ff: FreezeFrameSnapshot): String {
        val dtcLine = ff.dtcCode?.let { DtcDictionary.describe(it) } ?: "нет кода"
        fun fmtD(v: Double?, unit: String, signed: Boolean = false): String {
            if (v == null) return "--"
            return if (signed) String.format(Locale.US, "%+.1f %s", v, unit)
            else String.format(Locale.US, "%.1f %s", v, unit)
        }
        return buildString {
            appendLine("=== СТОП-КАДР (MODE 02) ===")
            appendLine(ff.statusNote)
            appendLine("Код ошибки: $dtcLine")
            appendLine("Обороты ДВС: ${ff.rpm?.let { "$it RPM" } ?: "--"}")
            appendLine("Температура ОЖ: ${ff.coolantTempC?.let { "$it °C" } ?: "--"}")
            appendLine("Скорость: ${ff.speedKmh?.let { "$it км/ч" } ?: "--"}")
            appendLine("Нагрузка ДВС: ${fmtD(ff.engineLoadPct, "%")}")
            appendLine("STFT / LTFT: ${fmtD(ff.stftPct, "%", true)} / ${fmtD(ff.ltftPct, "%", true)}")
            appendLine("Давление MAP: ${ff.mapKpa?.let { "$it кПа" } ?: "--"}")
            append("Темп. впуска IAT: ${ff.intakeTempC?.let { "$it °C" } ?: "--"}")
        }
    }
}
