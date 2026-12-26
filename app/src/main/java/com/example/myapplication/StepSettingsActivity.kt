package com.example.myapplication

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import android.widget.ImageButton
class StepSettingsActivity : AppCompatActivity() {

    private lateinit var stepParams: StepParams

    // Параметры сгруппированы по шагам: id -> (label, min, max, step)
    private val groups = mapOf(
        "roi" to listOf(
            ParamSpec(
                "ROI_CLOSE_KSIZE", "Закрытие ROI (ядро)",
                "Морфологическое закрытие красной маски. Заполняет разрывы в маске батона. Больше ядро — сильнее закрытие (батон становится сплошным), но может склеить соседние батоны. Рекомендуется 11–21.",
                1.0, 51.0, 1.0
            ),
            ParamSpec(
                "ROI_OPEN_KSIZE", "Открытие ROI (ядро)",
                "Морфологическое открытие красной маски. Убирает мелкий шум (отдельные красные точки). Больше ядро — сильнее очистка, но может стереть тонкие части батона. Рекомендуется 11–21.",
                1.0, 51.0, 1.0
            ),
            ParamSpec(
                "ROI_FILL_KSIZE", "Заполнение ROI (ядро)",
                "Закрытие объединённой маски батонов. Заполняет щели между контурами. Больше ядро — сильнее заполнение. Рекомендуется 21–31.",
                1.0, 51.0, 1.0
            ),
            ParamSpec(
                "ROI_ERODE_FRAC", "Эрозия ROI (доля)",
                "На сколько сжать ROI внутрь (доля от min(H,W)). Нужно, чтобы включения на самом краю батона не считались. Больше значение — сильнее сжатие (меньше область поиска). Рекомендуется 0.02–0.05.",
                0.0, 0.2, 0.005
            ),
            ParamSpec(
                "SAUSAGE_MIN_AREA_FRAC", "Мин. площадь батона (доля)",
                "Минимальная площадь контура, чтобы считать его батоном (доля от H*W). Меньше значение — больше мелких контуров считается батонами. Больше — только крупные. Рекомендуется 0.005–0.02.",
                0.0, 0.5, 0.005
            ),
            ParamSpec(
                "ROI_HOLE_CLOSE_KSIZE", "Заполнение дырок ROI (ядро)",
                "Закрытие внутренних дырок в маске батона (надписи, этикетки). Больше ядро — лучше заполняются крупные дырки. Рекомендуется 31–81.",
                1.0, 101.0, 1.0
            )
        ),
        "inc" to listOf(
            ParamSpec(
                "INC_H_MIN", "Оттенок (H) мин",
                "Нижняя граница оттенка синего в HSV (0–180). Синий обычно 85–140. Меньше значение — захватывает бирюзовый/голубой. Больше — только насыщенный синий. Рекомендуется 85–100.",
                0.0, 180.0, 1.0
            ),
            ParamSpec(
                "INC_H_MAX", "Оттенок (H) макс",
                "Верхняя граница оттенка синего в HSV (0–180). Рекомендуется 130–145.",
                0.0, 180.0, 1.0
            ),
            ParamSpec(
                "INC_S_MIN", "Насыщенность (S) мин",
                "Минимальная насыщенность синего (0–255). Меньше значение — захватывает бледно-синий/серый. Больше — только ярко-синий. Рекомендуется 60–100.",
                0.0, 255.0, 1.0
            ),
            ParamSpec(
                "INC_V_MIN", "Яркость (V) мин",
                "Минимальная яркость синего (0–255). Меньше значение — захватывает тёмно-синий. Больше — только ярко-синий. Рекомендуется 20–50.",
                0.0, 255.0, 1.0
            ),
            ParamSpec(
                "INC_OPEN_KSIZE", "Открытие включений (ядро)",
                "Морфологическое открытие маски включений. Убирает мелкий шум. Больше ядро — сильнее очистка. Рекомендуется 3–5.",
                1.0, 21.0, 1.0
            ),
            ParamSpec(
                "INC_CLOSE_KSIZE", "Закрытие включений (ядро)",
                "Морфологическое закрытие маски включений. Заполняет разрывы внутри включения. Больше ядро — сильнее закрытие. Рекомендуется 5–7.",
                1.0, 21.0, 1.0
            )
        ),
        "contour" to listOf(
            ParamSpec(
                "MIN_AREA_FRAC", "Мин. площадь включения (доля)",
                "Минимальная площадь контура включения (доля от min(H,W)^2). Меньше значение — больше мелких включений считается. Больше — только крупные. Рекомендуется 0.0003–0.001.",
                0.0, 0.01, 0.0001
            ),
            ParamSpec(
                "MEAN_V_MIN", "Мин. яркость включения",
                "Минимальная средняя яркость пикселей внутри контура (0–255). Меньше значение — захватывает тёмные включения. Больше — только яркие. Рекомендуется 25–40.",
                0.0, 255.0, 1.0
            ),
            ParamSpec(
                "MEAN_S_MAX", "Макс. насыщенность включения",
                "Максимальная средняя насыщенность пикселей внутри контура (0–255). Больше значение — захватывает более насыщенные включения. Рекомендуется 200–255.",
                0.0, 255.0, 1.0
            ),
            ParamSpec(
                "ASPECT_MAX", "Макс. соотношение сторон",
                "Максимальное отношение max(w,h)/min(w,h) для контура. Больше значение — захватывает более вытянутые включения. Рекомендуется 3–6.",
                1.0, 20.0, 0.5
            ),
            ParamSpec(
                "EXTENT_MIN", "Мин. заполнение bbox",
                "Минимальное отношение площади контура к площади bounding box. Больше значение — только «плотные» включения (не рваные). Рекомендуется 0.3–0.5.",
                0.0, 1.0, 0.05
            ),
            ParamSpec(
                "SOLIDITY_MIN", "Мин. solidity",
                "Минимальное отношение площади контура к площади выпуклой оболочки. Больше значение — только «цельные» включения (не с выемками). Рекомендуется 0.5–0.7.",
                0.0, 1.0, 0.05
            ),
            ParamSpec(
                "REQUIRE_CENTER_IN_ROI", "Центр внутри ROI (0/1)",
                "1 — центр включения должен быть внутри ROI (после эрозии). 0 — не проверять. Рекомендуется 1.",
                0.0, 1.0, 1.0
            ),
            ParamSpec(
                "CIRCLE_RADIUS_FRAC", "Радиус кружка (доля)",
                "Радиус кружка для отрисовки включения (доля от min(H,W)). Больше значение — крупнее кружок. Рекомендуется 0.02–0.05.",
                0.0, 0.2, 0.005
            )
        )
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_step_settings)

        stepParams = StepParams(this)

        val roiContainer = findViewById<LinearLayout>(R.id.roiContainer)
        val incContainer = findViewById<LinearLayout>(R.id.incContainer)
        val contourContainer = findViewById<LinearLayout>(R.id.contourContainer)

        buildGroup(roiContainer, groups["roi"]!!)
        buildGroup(incContainer, groups["inc"]!!)
        buildGroup(contourContainer, groups["contour"]!!)

        findViewById<Button>(R.id.btnReset).setOnClickListener {
            stepParams.resetToDefaults()
            rebuildAll()
        }

        findViewById<Button>(R.id.btnClose).setOnClickListener {
            finish()
        }
    }

    private fun rebuildAll() {
        val roiContainer = findViewById<LinearLayout>(R.id.roiContainer)
        val incContainer = findViewById<LinearLayout>(R.id.incContainer)
        val contourContainer = findViewById<LinearLayout>(R.id.contourContainer)
        roiContainer.removeAllViews()
        incContainer.removeAllViews()
        contourContainer.removeAllViews()
        buildGroup(roiContainer, groups["roi"]!!)
        buildGroup(incContainer, groups["inc"]!!)
        buildGroup(contourContainer, groups["contour"]!!)
    }

    private fun buildGroup(container: LinearLayout, specs: List<ParamSpec>) {
        for (spec in specs) {
            val row = LayoutInflater.from(this).inflate(R.layout.row_slider_edit, container, false)
            val label = row.findViewById<TextView>(R.id.sliderLabel)
            val slider = row.findViewById<SeekBar>(R.id.slider)
            val edit = row.findViewById<EditText>(R.id.sliderEdit)
            val helpBtn = row.findViewById<ImageButton>(R.id.helpButton)

            val current = stepParams.get(spec.key)
            val range = spec.max - spec.min
            val steps = (range / spec.step).toInt().coerceAtLeast(1)

            label.text = spec.title
            helpBtn.setOnClickListener {
                android.app.AlertDialog.Builder(this)
                    .setTitle(spec.title)
                    .setMessage(spec.help)
                    .setPositiveButton("Понятно", null)
                    .show()
            }

            slider.max = steps
            val progress = ((current - spec.min) / spec.step).toInt().coerceIn(0, steps)
            slider.progress = progress

            edit.setText(formatValue(current, spec.step))

            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val value = spec.min + progress * spec.step
                        stepParams.set(spec.key, value)
                        edit.setText(formatValue(value, spec.step))
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })

            edit.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    try {
                        val value = edit.text.toString().replace(",", ".").toDouble()
                            .coerceIn(spec.min, spec.max)
                        stepParams.set(spec.key, value)
                        slider.progress = ((value - spec.min) / spec.step).toInt().coerceIn(0, steps)
                        edit.setText(formatValue(value, spec.step))
                    } catch (e: Exception) {
                        edit.setText(formatValue(stepParams.get(spec.key), spec.step))
                    }
                }
            }

            container.addView(row)
        }
    }

    private fun formatValue(value: Double, step: Double): String {
        return if (step >= 1.0) value.toInt().toString() else String.format("%.4f", value)
    }

    data class ParamSpec(
        val key: String,
        val title: String,
        val help: String,
        val min: Double,
        val max: Double,
        val step: Double
    ) {
        constructor(key: String, title: String, help: String, min: Int, max: Int, step: Int) :
                this(key, title, help, min.toDouble(), max.toDouble(), step.toDouble())
    }

}