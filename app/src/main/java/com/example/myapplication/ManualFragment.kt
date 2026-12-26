package com.example.myapplication

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale

class ManualFragment : Fragment() {

    private lateinit var imageView: ImageView
    private lateinit var overlayView: OverlayView
    private lateinit var imagePlaceholder: TextView
    private lateinit var filtersContainer: LinearLayout
    private lateinit var resultsText: TextView
    private lateinit var prefs: PreferencesHelper

    private lateinit var stepSpinner: android.widget.Spinner

    private lateinit var stepParams: StepParams
    private val processingExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var currentStep = 0

    private var lastOverlayRegions: List<OverlayView.Region> = emptyList()

    private val stepCache = mutableMapOf<Int, android.graphics.Bitmap>()

    private var currentImagePath: String? = null

    private var filterParams: JSONObject = JSONObject()
    private var visionEngine: PyObject? = null

    private var filterIds = listOf(
        FilterInfo(id = "glove", number = 1, name = "Перчатки")
    )

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val path = result.data?.getStringExtra("image_path")
            if (path != null) {
                currentImagePath = path
                showImageFromFile(path)
                resultsText.text = getString(R.string.no_filters_selected)
            }
        }
    }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val path = copyUriToCache(uri)
            if (path != null) {
                currentImagePath = path
                showImageFromFile(path)
                resultsText.text = getString(R.string.no_filters_selected)
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_manual, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        stepParams = StepParams(requireContext())
        imageView = view.findViewById(R.id.imageView)
        overlayView = view.findViewById(R.id.overlayView)
        imagePlaceholder = view.findViewById(R.id.imagePlaceholder)
        filtersContainer = view.findViewById(R.id.filtersContainer)
        prefs = PreferencesHelper(requireContext())
        filterParams = JSONObject(prefs.getFilterParams())
        resultsText = view.findViewById(R.id.resultsText)

        stepSpinner = view.findViewById(R.id.stepSpinner)
        val steps = listOf("Оригинал", "Шаг 1: ROI", "Шаг 2: включения", "Шаг 3: результат")
        val adapter = android.widget.ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, steps)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        stepSpinner.adapter = adapter

        stepSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                currentStep = position
                if (currentImagePath != null) {
                    renderStep(position)
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        // Инициализация Python (если ещё не запущен)
        if (!Python.isStarted()) {
            Python.start(com.chaquo.python.android.AndroidPlatform(requireContext()))
        }
        visionEngine = Python.getInstance().getModule("vision_engine")
        Log.d("VisionEngine", "visionEngine loaded: $visionEngine")

        // Загружаем реестр фильтров из Python
        loadFilterRegistry()
        buildFiltersPanel()

        view.findViewById<Button>(R.id.btnCapture).setOnClickListener {
            cameraLauncher.launch(Intent(requireContext(), CameraCaptureActivity::class.java))
        }
        view.findViewById<Button>(R.id.btnLoad).setOnClickListener {
            galleryLauncher.launch("image/*")
        }
        view.findViewById<Button>(R.id.btnProcess).setOnClickListener {
            processImage()
        }
        view.findViewById<Button>(R.id.btnSave).setOnClickListener {
            saveResult()
        }
        view.findViewById<Button>(R.id.btnSave).setOnLongClickListener {
            showFolderDialog()
            true
        }
        view.findViewById<Button>(R.id.btnReset).setOnClickListener {
            resetState()
        }
        view.findViewById<Button>(R.id.btnStepSettings).setOnClickListener {
            startActivity(Intent(requireContext(), StepSettingsActivity::class.java))
        }
    }

    private fun loadFilterRegistry() {
        try {
            val registry = visionEngine?.callAttr("get_filter_registry")
            if (registry != null) {
                filterIds = registry.asList().map { item ->
                    val id = item.get("id")!!.toString()
                    val number = item.get("number")!!.toInt()
                    val name = item.get("name")!!.toString()
                    FilterInfo(id, number, name)
                }
            }
        } catch (e: Exception) {
            Log.e("VisionEngine", "Ошибка загрузки реестра фильтров", e)
        }
    }

    private fun buildFiltersPanel() {
        filtersContainer.removeAllViews()
        filterIds.forEach { info ->
            val cb = CheckBox(requireContext()).apply {
                text = "#${info.number} ${info.name}"
                tag = info.id
                setOnLongClickListener {
                    FilterSettingsDialog(
                        requireContext(),
                        info.id,
                        visionEngine,
                        filterParams.optJSONObject(info.id)
                    ) { newParams ->
                        filterParams.put(info.id, newParams)
                        prefs.setFilterParams(filterParams.toString())
                    }.show()
                    true
                }
            }
            filtersContainer.addView(cb)
        }
    }

    private fun getSelectedFilterIds(): List<String> {
        val selected = mutableListOf<String>()
        for (i in 0 until filtersContainer.childCount) {
            val cb = filtersContainer.getChildAt(i) as? CheckBox ?: continue
            if (cb.isChecked) {
                selected.add(cb.tag.toString())
            }
        }
        return selected
    }

    private fun processImage() {
        val path = currentImagePath
        if (path == null) { toast("Сначала выберите изображение"); return }
        val selected = getSelectedFilterIds()
        if (selected.isEmpty()) { toast("Выберите хотя бы один фильтр"); return }

        resultsText.text = "Обработка..."
        processingExecutor.execute {
            try {
                val bmp = BitmapFactory.decodeFile(path) ?: return@execute
                val width = bmp.width
                val height = bmp.height
                val bytes = ByteArray(width * height * 4)
                val intPixels = IntArray(width * height)
                bmp.getPixels(intPixels, 0, width, 0, 0, width, height)

                for (i in intPixels.indices) {
                    val p = intPixels[i]
                    val a = (p shr 24) and 0xFF
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val idx = i * 4
                    bytes[idx] = r.toByte()
                    bytes[idx + 1] = g.toByte()
                    bytes[idx + 2] = b.toByte()
                    bytes[idx + 3] = a.toByte()
                }

                val filterIdsJson = JSONArray(selected).toString()
                val paramsJson = stepParams.toJson()

                Log.d("VisionResult", "processImage: stepParams=${stepParams.toJson()}")
                val results = visionEngine?.callAttr(
                    "process_filters", bytes, width, height, width * 4,
                    filterIdsJson, paramsJson
                )
                val parsed = parseResults(results)

                val overlayRegions = mutableListOf<OverlayView.Region>()
                for (r in parsed) for (region in r.regions) {
                    overlayRegions.add(OverlayView.Region(region.first, region.second, region.third, r.number))
                }

                requireActivity().runOnUiThread {
                    showResults(parsed)
                    lastOverlayRegions = overlayRegions
                    overlayView.updateRegions(overlayRegions, width, height)
                    renderStep(currentStep)
                }
            } catch (e: Exception) {
                Log.e("VisionEngine", "Ошибка обработки", e)
                requireActivity().runOnUiThread { resultsText.text = "Ошибка: ${e.message}" }
            }
        }
    }

    private fun parseResults(results: PyObject?): List<FilterResult> {
        if (results == null) return emptyList()
        return try {
            results.asList().map { item ->
                val map = item.asMap()
                val entries = map.entries.associate { it.key.toString() to it.value }
                val id = entries["id"]?.toString() ?: ""
                val number = entries["number"]?.toInt() ?: 0
                val found = entries["found"]?.toBoolean() ?: false
                val count = entries["count"]?.toInt() ?: 0
                val regionsPy = entries["regions"]
                val regions = regionsPy?.asList()?.map { r ->
                    val coords = r.asList()
                    Triple(
                        coords[0].toFloat(),
                        coords[1].toFloat(),
                        coords[2].toFloat()
                    )
                } ?: emptyList()

                FilterResult(id, number, found, count, regions)
            }
        } catch (e: Exception) {
            Log.e("VisionEngine", "Ошибка парсинга результатов", e)
            emptyList()
        }
    }

    private fun showResults(results: List<FilterResult>) {
        val sb = StringBuilder()
        for (r in results) {
            val status = when {
                r.error != null -> "⚠️ Ошибка: ${r.error}"
                r.found -> "✅ Найдено (${r.count})"
                else -> "❌ Не найдено"
            }
            sb.append("#${r.number} ${r.id}: $status\n")
        }
        resultsText.text = sb.toString()
    }

    private fun showImageFromFile(path: String) {
        val bitmap = BitmapFactory.decodeFile(path)
        if (bitmap != null) {
            imageView.setImageBitmap(bitmap)
            imagePlaceholder.visibility = View.GONE
            overlayView.clear()
        } else {
            toast("Не удалось загрузить изображение")
        }
    }

    private fun copyUriToCache(uri: Uri): String? {
        return try {
            val input = requireContext().contentResolver.openInputStream(uri) ?: return null
            val file = File(requireContext().cacheDir, "loaded_${System.currentTimeMillis()}.jpg")
            file.outputStream().use { output ->
                input.copyTo(output)
            }
            input.close()
            file.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    private fun resetState() {
        currentImagePath = null
        imageView.setImageDrawable(null)
        imagePlaceholder.visibility = View.VISIBLE
        resultsText.text = getString(R.string.no_filters_selected)
        overlayView.clear()
        overlayView.visibility = View.GONE
        for (i in 0 until filtersContainer.childCount) {
            (filtersContainer.getChildAt(i) as? CheckBox)?.isChecked = false
        }
        lastOverlayRegions = emptyList()
    }

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }

    private fun saveResult() {
        val path = currentImagePath
        if (path == null) {
            toast("Сначала выберите изображение")
            return
        }

        // Собираем итоговое изображение: исходное + нарисованные кружки
        val sourceBmp = BitmapFactory.decodeFile(path)
        if (sourceBmp == null) {
            toast("Не удалось загрузить изображение")
            return
        }

        // Рисуем кружки на копии изображения
        val resultBmp = drawOverlayOnBitmap(sourceBmp)

        val folder = prefs.getSaveFolder()
        val filename = "okraina_${System.currentTimeMillis()}.jpg"

        if (ImageSaver.saveBitmap(requireContext(), resultBmp, folder, filename)) {
            toast("Сохранено в Pictures/$folder/$filename")
        } else {
            toast("Ошибка сохранения")
        }
    }

    private fun drawOverlayOnBitmap(source: android.graphics.Bitmap): android.graphics.Bitmap {
        val mutable = source.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        val canvas = android.graphics.Canvas(mutable)

        // Масштаб: координаты из Python — в пикселях исходного изображения
        // (mutable имеет тот же размер, что source, поэтому масштаб = 1)
        val circlePaint = android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 8f
            isAntiAlias = true
        }
        val textPaint = android.graphics.Paint().apply {
            color = android.graphics.Color.YELLOW
            textSize = 48f
            isAntiAlias = true
            setShadowLayer(4f, 2f, 2f, android.graphics.Color.BLACK)
        }

        // Получаем регионы из OverlayView (нужно сохранить их в поле)
        val regions = lastOverlayRegions
        for (r in regions) {
            circlePaint.color = filterColor(r.filterNumber)
            canvas.drawCircle(r.cx, r.cy, r.radius, circlePaint)
            canvas.drawText("#${r.filterNumber}", r.cx + r.radius + 8f, r.cy - r.radius - 8f, textPaint)
        }

        return mutable
    }

    private fun filterColor(number: Int): Int {
        return when (number) {
            1 -> android.graphics.Color.CYAN
            2 -> android.graphics.Color.GREEN
            3 -> android.graphics.Color.MAGENTA
            4 -> android.graphics.Color.YELLOW
            5 -> android.graphics.Color.RED
            else -> android.graphics.Color.WHITE
        }
    }

    private fun renderStep(stepIndex: Int) {
        val path = currentImagePath ?: return

        // Показываем OverlayView только для финального результата (шаг 3)
        overlayView.visibility = if (stepIndex == 3) View.VISIBLE else View.GONE

        processingExecutor.execute {
            try {
                val bmp = BitmapFactory.decodeFile(path) ?: return@execute
                val width = bmp.width
                val height = bmp.height
                val bytes = ByteArray(width * height * 4)
                val intPixels = IntArray(width * height)
                bmp.getPixels(intPixels, 0, width, 0, 0, width, height)

                for (i in intPixels.indices) {
                    val p = intPixels[i]
                    val a = (p shr 24) and 0xFF
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    val idx = i * 4
                    bytes[idx] = r.toByte()
                    bytes[idx + 1] = g.toByte()
                    bytes[idx + 2] = b.toByte()
                    bytes[idx + 3] = a.toByte()
                }

                val paramsJson = stepParams.toJson()
                val result = visionEngine?.callAttr(
                    "process_debug_step",
                    bytes, width, height, width * 4,
                    stepIndex, paramsJson
                )

                if (result != null) {
                    val outBytes = result.toJava(ByteArray::class.java)
                    Log.d("VisionResult", "step $stepIndex: outBytes.size=${outBytes.size}, nonzero=${outBytes.count { it.toInt() != 0 }}")
                    val outIntPixels = IntArray(width * height)
                    for (i in outIntPixels.indices) {
                        val idx = i * 4
                        val r = outBytes[idx].toInt() and 0xFF
                        val g = outBytes[idx + 1].toInt() and 0xFF
                        val b = outBytes[idx + 2].toInt() and 0xFF
                        val a = outBytes[idx + 3].toInt() and 0xFF
                        outIntPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    val outBmp = createBitmap(width, height)
                    outBmp.setPixels(outIntPixels, 0, width, 0, 0, width, height)

                    requireActivity().runOnUiThread {
                        val maxDim = 1024
                        val scale = maxDim.toFloat() / maxOf(outBmp.width, outBmp.height)
                        val newW = (outBmp.width * scale).toInt()
                        val newH = (outBmp.height * scale).toInt()
                        val displayBmp = outBmp.scale(newW, newH)
                        imageView.setImageBitmap(displayBmp)
                        imagePlaceholder.visibility = View.GONE
                    }
                } else {
                    Log.e("VisionResult", "step $stepIndex: result is null")
                }
            } catch (e: Exception) {
                Log.e("VisionEngine", "Ошибка renderStep", e)
            }
        }
    }

    private fun showFolderDialog() {
        val editText = android.widget.EditText(requireContext()).apply {
            setText(prefs.getSaveFolder())
        }
        android.app.AlertDialog.Builder(requireContext())
            .setTitle("Папка сохранения")
            .setView(editText)
            .setPositiveButton("OK") { _, _ ->
                val newFolder = editText.text.toString().trim().ifEmpty { "Okraina/Manual" }
                prefs.setSaveFolder(newFolder)
                toast("Папка: Pictures/$newFolder")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        stepParams = StepParams(requireContext())
        Log.d("VisionResult", "onResume: stepParams reloaded, json=${stepParams.toJson()}")
    }

    data class FilterInfo(val id: String, val number: Int, val name: String)
    data class FilterResult(
        val id: String,
        val number: Int,
        val found: Boolean,
        val count: Int,
        val regions: List<Triple<Float, Float, Float>>,
        val error: String? = null
    )
}