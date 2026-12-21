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

class ManualFragment : Fragment() {

    private lateinit var imageView: ImageView
    private lateinit var overlayView: OverlayView
    private lateinit var imagePlaceholder: TextView
    private lateinit var filtersContainer: LinearLayout
    private lateinit var resultsText: TextView

    private var currentImagePath: String? = null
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

        imageView = view.findViewById(R.id.imageView)
        overlayView = view.findViewById(R.id.overlayView)
        imagePlaceholder = view.findViewById(R.id.imagePlaceholder)
        filtersContainer = view.findViewById(R.id.filtersContainer)
        resultsText = view.findViewById(R.id.resultsText)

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
            toast("Сохранить — будет реализовано на Этапе 5")
        }
        view.findViewById<Button>(R.id.btnReset).setOnClickListener {
            resetState()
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
        Log.d("VisionResult", "processImage called, path=$currentImagePath")
        val path = currentImagePath
        if (path == null) {
            toast("Сначала выберите изображение")
            return
        }

        val selected = getSelectedFilterIds()
        Log.d("VisionResult", "selected filters=$selected")
        if (selected.isEmpty()) {
            toast("Выберите хотя бы один фильтр")
            return
        }

        val bmp = BitmapFactory.decodeFile(path)
        if (bmp == null) {
            toast("Не удалось загрузить изображение")
            return
        }

        // Конвертируем Bitmap в ByteArray (RGBA)
        val width = bmp.width
        val height = bmp.height
        val bytes = ByteArray(width * height * 4)
        val intPixels = IntArray(width * height)
        bmp.getPixels(intPixels, 0, width, 0, 0, width, height)

        // Bitmap хранит ARGB (int), а Python ждёт RGBA (4 байта на пиксель)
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

        Log.d("VisionResult", "visionEngine=$visionEngine, bytes=${bytes.size}, w=$width, h=$height, stride=${width * 4}")
        val results = visionEngine?.callAttr(
            "process_filters",
            bytes,
            width,
            height,
            width * 4,  // rowStride = width * 4 для ровного RGBA
            filterIdsJson
        )

        Log.d("VisionResult", "results=$results")

        // Парсим результаты
        val parsed = parseResults(results)
        showResults(parsed)

        // Отрисовка результатов поверх изображения
        val overlayRegions = mutableListOf<OverlayView.Region>()
        for (r in parsed) {
            for (region in r.regions) {
                overlayRegions.add(
                    OverlayView.Region(
                        cx = region.first,
                        cy = region.second,
                        radius = region.third,
                        filterNumber = r.number
                    )
                )
            }
        }
        Log.d("VisionResult", "overlayRegions=$overlayRegions")
        overlayView.updateRegions(overlayRegions, width, height)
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
        for (i in 0 until filtersContainer.childCount) {
            (filtersContainer.getChildAt(i) as? CheckBox)?.isChecked = false
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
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