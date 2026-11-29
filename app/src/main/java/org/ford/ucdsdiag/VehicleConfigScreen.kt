package org.ford.ucdsdiag

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VehicleConfigScreen(
    private val activity: Activity,
    private val getProfile: () -> VehicleProfile,
    private val isDemoMode: () -> Boolean,
    private val onBack: () -> Unit,
    private val onPickFile: () -> Unit,
    private val onSaveToDownloads: (fileName: String, content: String) -> String?,
    private val resolveFileName: (Uri) -> String,
    private val checkUsbReady: () -> String?
) {
    val rootView: LinearLayout

    private lateinit var tvStatus: TextView
    private lateinit var tvHexPreview: TextView
    private lateinit var btnLoad: Button
    private lateinit var btnSave: Button
    private lateinit var btnReset: Button
    private lateinit var btnApply: Button
    private lateinit var optionsHost: LinearLayout
    private lateinit var tvLog: TextView
    private lateinit var bodyScroll: ScrollView

    private val optionSwitches = LinkedHashMap<String, Switch>()
    private var loadedProfileId: String = ""
    private var baselineState: MutableMap<String, Boolean> = LinkedHashMap()
    private var currentState: MutableMap<String, Boolean> = LinkedHashMap()
    private var isUpdatingUi = false

    @Volatile
    private var isBusy = false

    init {
        rootView = buildLayout()
        loadProfileUi(getProfile())
    }

    fun onOpen() {
        val profile = getProfile()
        val mode = if (isDemoMode()) "ДЕМО" else "USB OTG"
        tvStatus.text = "Конфиг: ${profile.name} | $mode"
        if (loadedProfileId != profile.id) {
            loadProfileUi(profile)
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

    private fun styledButton(label: String, bgHex: String, textSizeSp: Float = 13f, onClick: () -> Unit): Button {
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

    private fun applySwitchTint(sw: Switch) {
        val checked = sw.isChecked
        sw.setTextColor(Color.parseColor(if (checked) "#ECEFF1" else "#90A4AE"))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            sw.thumbTintList = ColorStateList.valueOf(
                Color.parseColor(if (checked) "#00E676" else "#78909C")
            )
            sw.trackTintList = ColorStateList.valueOf(
                Color.parseColor(if (checked) "#1B5E20" else "#37474F")
            )
        }
    }

    private fun buildLayout(): LinearLayout {
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 20)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val btnBack = styledButton("← Назад в меню", "#37474F", 15f) {
            if (!isBusy) onBack()
        }

        tvStatus = TextView(activity).apply {
            text = "Конфигурация (CCC / As-Built)"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#4FC3F7"))
            setPadding(4, 12, 0, 8)
        }

        tvHexPreview = TextView(activity).apply {
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#B2FF59"))
            setLineSpacing(5f, 1.0f)
            background = roundedBg("#0D1117", 16f, "#30363D")
            setPadding(18, 14, 18, 14)
        }

        btnLoad = styledButton("Загрузить .ab", "#1976D2", 13f) {
            if (!isBusy) onPickFile()
        }
        btnSave = styledButton("Сохранить .ab", "#4527A0", 13f) {
            exportCurrentConfig()
        }
        btnReset = styledButton("Сбросить", "#455A64", 13f) {
            resetToBaseline()
        }

        val rowFile = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(btnLoad, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 5, 0)
            })
            addView(btnSave, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(5, 0, 5, 0)
            })
            addView(btnReset, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f).apply {
                setMargins(5, 0, 0, 0)
            })
        }

        btnApply = styledButton("Бэкап и запись в блоки (BCM / IPC)", "#00796B", 14f) {
            confirmAndApplyConfig()
        }

        val contentList = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 6, 0, 12)
        }

        optionsHost = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        val logHeader = TextView(activity).apply {
            text = "ЖУРНАЛ КОНФИГУРАЦИИ"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#78909C"))
            setPadding(4, 16, 0, 6)
        }

        tvLog = TextView(activity).apply {
            text = ""
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#C9D1D9"))
            setLineSpacing(5f, 1.0f)
            background = roundedBg("#0D1117", 16f, "#30363D")
            setPadding(16, 14, 16, 14)
        }

        contentList.addView(optionsHost)
        contentList.addView(logHeader)
        contentList.addView(tvLog)

        bodyScroll = ScrollView(activity).apply {
            addView(contentList)
        }

        layout.addView(btnBack)
        layout.addView(tvStatus)
        layout.addView(tvHexPreview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })
        layout.addView(rowFile, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 8) })
        layout.addView(btnApply, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 6) })
        layout.addView(bodyScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        return layout
    }

    private fun loadProfileUi(profile: VehicleProfile) {
        loadedProfileId = profile.id
        baselineState = VehicleConfigManager.defaultState(profile.id)
        currentState = VehicleConfigManager.defaultState(profile.id)
        optionSwitches.clear()
        optionsHost.removeAllViews()

        val allOptions = VehicleConfigManager.optionsForProfile(profile.id)
        if (!profile.supportsAsBuilt || allOptions.isEmpty()) {
            val infoCard = TextView(activity).apply {
                text = "Профиль «${profile.name}» работает по стандартному протоколу OBD-II (диагностика ошибок и Live Data).\n\nРедактор As-Built / CCC доступен для профилей Ford (выбери модель Ford на главном экране)."
                textSize = 13.5f
                setTextColor(Color.parseColor("#B0BEC5"))
                setLineSpacing(6f, 1.0f)
                background = roundedBg("#1E1E1E", 18f, "#37474F")
                setPadding(20, 18, 20, 18)
            }
            optionsHost.addView(infoCard)
            tvHexPreview.text = "Режим OBD-II: редактирование As-Built не требуется."
            setButtonsEnabled(false)
            tvLog.text = "Активен универсальный профиль OBD-II.\n"
            return
        }

        setButtonsEnabled(true)
        for (group in ConfigBlockGroup.values()) {
            val groupOpts = allOptions.filter { it.group == group }
            if (groupOpts.isEmpty()) continue

            val sectionTitle = TextView(activity).apply {
                text = group.blockTitle
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#81D4FA"))
                setPadding(4, 14, 4, 8)
            }
            optionsHost.addView(sectionTitle)

            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = roundedBg("#1E1E1E", 18f, "#2C2C2C")
                setPadding(18, 10, 18, 10)
            }

            for ((idx, opt) in groupOpts.withIndex()) {
                val itemBox = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, 8, 0, 8)
                }

                val sw = Switch(activity).apply {
                    text = opt.title
                    textSize = 14f
                    isChecked = currentState[opt.id] == true
                    applySwitchTint(this)
                    setOnCheckedChangeListener { _, isChecked ->
                        applySwitchTint(this)
                        if (!isUpdatingUi) {
                            currentState[opt.id] = isChecked
                            updatePreviewCard()
                        }
                    }
                }
                optionSwitches[opt.id] = sw

                val sub = TextView(activity).apply {
                    text = opt.subtitle
                    textSize = 12f
                    setTextColor(Color.parseColor("#78909C"))
                    setPadding(0, 2, 0, 0)
                }

                itemBox.addView(sw)
                itemBox.addView(sub)
                card.addView(itemBox)

                if (idx < groupOpts.lastIndex) {
                    val divider = View(activity).apply {
                        setBackgroundColor(Color.parseColor("#2A2F36"))
                    }
                    card.addView(divider, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        1
                    ).apply { setMargins(0, 4, 0, 4) })
                }
            }

            optionsHost.addView(card)
        }

        tvLog.text = "Загружен профиль: ${profile.name} (${allOptions.size} параметров).\n"
        updatePreviewCard()
    }

    private fun appendLog(msg: String) {
        tvLog.append("$msg\n")
        bodyScroll.post { bodyScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun refreshAllUi() {
        val profile = getProfile()
        isUpdatingUi = true
        for (opt in VehicleConfigManager.optionsForProfile(profile.id)) {
            optionSwitches[opt.id]?.let { sw ->
                sw.isChecked = currentState[opt.id] == true
                applySwitchTint(sw)
            }
        }
        isUpdatingUi = false
        updatePreviewCard()
    }

    private fun updatePreviewCard() {
        val profile = getProfile()
        if (!profile.supportsAsBuilt) return
        val bcm = VehicleConfigManager.buildAsBuiltLine(profile.id, ConfigBlockGroup.BCM, currentState)
        val ipc = VehicleConfigManager.buildAsBuiltLine(profile.id, ConfigBlockGroup.IPC, currentState)
        val diffCount = VehicleConfigManager.diffOptions(profile.id, baselineState, currentState).size
        tvHexPreview.text = buildString {
            appendLine("BCM  ${bcm.formatted()}")
            appendLine("IPC  ${ipc.formatted()}")
            append("Изменено параметров: $diffCount")
        }
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        btnLoad.isEnabled = enabled
        btnSave.isEnabled = enabled
        btnReset.isEnabled = enabled
        btnApply.isEnabled = enabled
    }

    fun handlePickedUri(uri: Uri) {
        val profile = getProfile()
        if (isBusy || !profile.supportsAsBuilt) return
        isBusy = true
        setButtonsEnabled(false)
        appendLog("Загружаю файл конфигурации...")

        Thread {
            try {
                val fileName = resolveFileName(uri)
                val text = activity.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size > 2 * 1024 * 1024) {
                        throw IllegalArgumentException("Файл слишком большой для As-Built (> 2 МБ)")
                    }
                    String(bytes, Charsets.UTF_8)
                } ?: throw IllegalStateException("Не удалось прочитать файл")

                val (parsedState, matchedBlocks) = VehicleConfigManager.parseAsBuiltText(profile.id, text)
                activity.runOnUiThread {
                    if (matchedBlocks == 0) {
                        appendLog("[!] В файле $fileName не найдены строки 726-01-01 / 720-01-01.")
                    } else {
                        baselineState = LinkedHashMap(parsedState)
                        currentState = LinkedHashMap(parsedState)
                        refreshAllUi()
                        appendLog("Загружен $fileName (распознано блоков: $matchedBlocks).")
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread { appendLog("Ошибка чтения файла: ${e.message}") }
            } finally {
                activity.runOnUiThread {
                    isBusy = false
                    setButtonsEnabled(true)
                }
            }
        }.start()
    }

    private fun exportCurrentConfig() {
        val profile = getProfile()
        if (isBusy || !profile.supportsAsBuilt) return
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val fileName = "UCDS_${profile.id}_$stamp.ab"
        val xml = VehicleConfigManager.exportAsBuiltXml(profile, currentState)
        val saved = onSaveToDownloads(fileName, xml)
        appendLog(if (saved != null) "Конфигурация сохранена: $saved" else "Ошибка сохранения файла.")
    }

    private fun resetToBaseline() {
        if (isBusy) return
        currentState = LinkedHashMap(baselineState)
        refreshAllUi()
        appendLog("Изменения сброшены к исходному профилю.")
    }

    private fun confirmAndApplyConfig() {
        val profile = getProfile()
        if (isBusy || !profile.supportsAsBuilt) return
        val diffs = VehicleConfigManager.diffOptions(profile.id, baselineState, currentState)
        if (diffs.isEmpty()) {
            appendLog("Нет изменённых параметров — сначала переключи нужные опции.")
            return
        }

        val diffText = diffs.joinToString("\n") { (opt, oldVal, newVal) ->
            "• ${opt.title}: ${if (oldVal) "ВКЛ" else "ВЫКЛ"} → ${if (newVal) "ВКЛ" else "ВЫКЛ"}"
        }
        val modeLabel = if (isDemoMode()) "ДЕМО (симуляция)" else "USB OTG (предпроверка)"

        AlertDialog.Builder(activity)
            .setTitle("Запись конфигурации (${profile.shortName})")
            .setMessage(
                "Режим: $modeLabel\nИзменений: ${diffs.size}\n\n$diffText\n\n" +
                    "Перед записью в Загрузки сохранится бэкап исходного .ab. Продолжить?"
            )
            .setPositiveButton("Записать") { _, _ ->
                runApplySequence(profile, diffs)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun runApplySequence(
        profile: VehicleProfile,
        diffs: List<Triple<VehicleConfigOption, Boolean, Boolean>>
    ) {
        isBusy = true
        setButtonsEnabled(false)

        Thread {
            try {
                val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
                val backupName = "UCDS_${profile.id}_Backup_$stamp.ab"
                val backupXml = VehicleConfigManager.exportAsBuiltXml(profile, baselineState, "Original_Backup")
                val backupPath = onSaveToDownloads(backupName, backupXml)

                val affectedGroups = diffs.map { it.first.group }.distinct()
                activity.runOnUiThread {
                    appendLog("\n--- Применение (${profile.shortName}, ${diffs.size} изм.) ---")
                    appendLog("1. Бэкап исходного профиля: ${backupPath ?: "ошибка"}")
                }

                if (isDemoMode()) {
                    for (group in affectedGroups) {
                        val line = VehicleConfigManager.buildAsBuiltLine(profile.id, group, currentState)
                        val hexId = "0x${group.moduleId.toString(16).uppercase()}"
                        activity.runOnUiThread {
                            appendLog("2. [DEMO] Extended Session (0x10 03) -> $hexId...")
                        }
                        Thread.sleep(200)
                        activity.runOnUiThread {
                            appendLog("   WriteData (0x2E) ${line.formatted()} -> 6E (OK)")
                        }
                        Thread.sleep(200)
                        activity.runOnUiThread {
                            appendLog("   Hard Reset (0x11 01) -> 51 01 ($hexId перезагружен)")
                        }
                    }

                    activity.runOnUiThread {
                        baselineState = LinkedHashMap(currentState)
                        updatePreviewCard()
                        appendLog("[DEMO] Новая конфигурация применена успешно!")
                    }
                } else {
                    val usbError = checkUsbReady()
                    if (usbError != null) {
                        activity.runOnUiThread { appendLog("2. [USB] $usbError") }
                        return@Thread
                    }
                    activity.runOnUiThread {
                        appendLog("2. [USB] Адаптер UCDS обнаружен и готов.")
                        appendLog(
                            "3. [ЗАЩИТА] Реальная запись As-Built (0x2E) заблокирована до переноса шифрования 05 CA в UcdsProtocol.kt."
                        )
                    }
                }
            } catch (e: Exception) {
                activity.runOnUiThread { appendLog("Ошибка применения: ${e.message}") }
            } finally {
                activity.runOnUiThread {
                    isBusy = false
                    setButtonsEnabled(true)
                }
            }
        }.start()
    }
}
