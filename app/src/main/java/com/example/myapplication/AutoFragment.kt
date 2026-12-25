package com.example.myapplication

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class AutoFragment : Fragment() {

    private lateinit var previewView: PreviewView
    private lateinit var overlayView: OverlayView
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button
    private lateinit var statsText: TextView

    private var cameraExecutor: ExecutorService? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var cameraProvider: ProcessCameraProvider? = null

    private val isCapturing = AtomicBoolean(false)

    // Параметры детекции
    private var lowerThreshold = 5
    private var upperThreshold = 15
    private var framesToStop = 3
    private var delayFrames = 2
    private val timeoutFrames = 150  // ~5 сек при 30 fps
    private val minMovingFrames = 15 // ~0.5 сек при 30 fps

    // Состояние
    private enum class State { MOVING, STOPPED, CAPTURED }
    private var state = State.MOVING
    private var stoppedFrames = 0
    private var movingFrames = 0
    private var captureDelayCounter = 0

    // Предыдущий уменьшенный серый кадр
    private var prevGray: ByteArray? = null

    // Статистика
    private var taktCount = 0
    private var captureCount = 0
    private var lastCaptureTime = "—"
    private var fps = 0
    private var frameCounter = 0
    private var lastFpsTime = System.currentTimeMillis()

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera()
        else Toast.makeText(requireContext(), "Разрешение не получено", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_auto, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        previewView = view.findViewById(R.id.previewView)
        overlayView = view.findViewById(R.id.overlayView)
        btnStart = view.findViewById(R.id.btnStart)
        btnStop = view.findViewById(R.id.btnStop)
        statsText = view.findViewById(R.id.statsText)

        // Слайдеры
        setupSlider(R.id.sliderLowerThreshold, R.id.labelLowerThreshold, "Порог разницы (нижний)") { lowerThreshold = it }
        setupSlider(R.id.sliderUpperThreshold, R.id.labelUpperThreshold, "Порог гистерезиса (верхний)") { upperThreshold = it }
        setupSlider(R.id.sliderFramesToStop, R.id.labelFramesToStop, "Кадров подряд") { framesToStop = it }
        setupSlider(R.id.sliderDelayFrames, R.id.labelDelayFrames, "Задержка (кадров)") { delayFrames = it }

        // Справка
        setupHelp(R.id.helpLowerThreshold, R.string.help_lower_threshold_title, R.string.help_lower_threshold_text)
        setupHelp(R.id.helpUpperThreshold, R.string.help_upper_threshold_title, R.string.help_upper_threshold_text)
        setupHelp(R.id.helpFramesToStop, R.string.help_frames_to_stop_title, R.string.help_frames_to_stop_text)
        setupHelp(R.id.helpDelayFrames, R.string.help_delay_frames_title, R.string.help_delay_frames_text)

        btnStart.setOnClickListener {
            if (isCapturing.get()) return@setOnClickListener
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
                startCamera()
            } else {
                requestPermission.launch(Manifest.permission.CAMERA)
            }
        }

        btnStop.setOnClickListener {
            stopCamera()
        }
    }

    private fun setupSlider(sliderId: Int, labelId: Int, labelPrefix: String, onChange: (Int) -> Unit) {
        val slider = view?.findViewById<SeekBar>(sliderId) ?: return
        val label = view?.findViewById<TextView>(labelId) ?: return
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                label.text = "$labelPrefix: $progress"
                onChange(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun setupHelp(buttonId: Int, titleRes: Int, textRes: Int) {
        view?.findViewById<ImageButton>(buttonId)?.setOnClickListener {
            android.app.AlertDialog.Builder(requireContext())
                .setTitle(titleRes)
                .setMessage(textRes)
                .setPositiveButton("Понятно", null)
                .show()
        }
    }

    private fun startCamera() {
        if (isCapturing.get()) return

        cameraExecutor = Executors.newSingleThreadExecutor()

        val providerFuture = ProcessCameraProvider.getInstance(requireContext())
        providerFuture.addListener({
            try {
                cameraProvider = providerFuture.get()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                imageAnalysis = ImageAnalysis.Builder()
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetResolution(android.util.Size(640, 480))
                    .build()

                imageAnalysis?.setAnalyzer(cameraExecutor!!) { imageProxy ->
                    processFrame(imageProxy)
                }

                cameraProvider?.unbindAll()
                cameraProvider?.bindToLifecycle(
                    viewLifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )

                isCapturing.set(true)
                resetState()
                Log.d("AutoMode", "Camera started")
            } catch (e: Exception) {
                Log.e("AutoMode", "Ошибка запуска камеры", e)
            }
        }, ContextCompat.getMainExecutor(requireContext()))
    }

    private fun stopCamera() {
        isCapturing.set(false)
        cameraProvider?.unbindAll()
        cameraExecutor?.shutdown()
        cameraExecutor = null
        resetState()
        resetStats()
        Log.d("AutoMode", "Camera stopped")
    }

    private fun resetState() {
        state = State.MOVING
        stoppedFrames = 0
        movingFrames = 0
        captureDelayCounter = 0
        prevGray = null
    }

    private fun resetStats() {
        taktCount = 0
        captureCount = 0
        lastCaptureTime = "—"
        fps = 0
        frameCounter = 0
        lastFpsTime = System.currentTimeMillis()
        updateStats()
    }

    private fun processFrame(imageProxy: ImageProxy) {
        if (!isCapturing.get()) {
            imageProxy.close()
            return
        }

        try {
            val plane = imageProxy.planes[0]
            val buffer = plane.buffer
            buffer.rewind()
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)

            val width = imageProxy.width
            val height = imageProxy.height
            val rowStride = plane.rowStride

            // Детекция движения
            val gray160 = downsampleToGray(bytes, width, height, rowStride, 160, 120)
            val diff = meanAbsDiff(prevGray, gray160)
            prevGray = gray160

            // Обновление FPS
            frameCounter++
            val now = System.currentTimeMillis()
            if (now - lastFpsTime >= 1000) {
                fps = frameCounter
                frameCounter = 0
                lastFpsTime = now
                updateStats()
            }

            // Машина состояний
            when (state) {
                State.MOVING -> {
                    if (diff < lowerThreshold) {
                        stoppedFrames++
                        if (stoppedFrames >= framesToStop) {
                            state = State.STOPPED
                            captureDelayCounter = 0
                        }
                    } else {
                        stoppedFrames = 0
                        movingFrames++
                    }
                }
                State.STOPPED -> {
                    captureDelayCounter++
                    if (captureDelayCounter >= delayFrames) {
                        state = State.CAPTURED
                        saveCapture(bytes, width, height, rowStride)
                        taktCount++
                        updateStats()
                    }
                    if (diff > upperThreshold) {
                        state = State.MOVING
                        stoppedFrames = 0
                    }
                }
                State.CAPTURED -> {
                    if (diff > upperThreshold) {
                        state = State.MOVING
                        stoppedFrames = 0
                        movingFrames = 0
                    }
                }
            }

            // Таймаут «стояния»
            if (state == State.STOPPED && captureDelayCounter > timeoutFrames) {
                state = State.MOVING
                stoppedFrames = 0
            }
        } catch (e: Exception) {
            Log.e("AutoMode", "Ошибка обработки кадра", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun downsampleToGray(
        bytes: ByteArray, width: Int, height: Int, rowStride: Int,
        targetW: Int, targetH: Int
    ): ByteArray {
        val gray = ByteArray(targetW * targetH)
        val stepX = width / targetW
        val stepY = height / targetH
        for (y in 0 until targetH) {
            for (x in 0 until targetW) {
                val srcX = x * stepX
                val srcY = y * stepY
                val idx = srcY * rowStride + srcX * 4
                if (idx + 3 < bytes.size) {
                    val r = bytes[idx].toInt() and 0xFF
                    val g = bytes[idx + 1].toInt() and 0xFF
                    val b = bytes[idx + 2].toInt() and 0xFF
                    gray[y * targetW + x] = ((r * 77 + g * 150 + b * 29) shr 8).toByte()
                }
            }
        }
        return gray
    }

    private fun meanAbsDiff(a: ByteArray?, b: ByteArray): Double {
        if (a == null || a.size != b.size) return 0.0
        var sum = 0L
        for (i in a.indices) {
            val diff = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
            sum += kotlin.math.abs(diff)
        }
        return sum.toDouble() / a.size
    }

    private fun saveCapture(bytes: ByteArray, width: Int, height: Int, rowStride: Int) {
        try {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val intPixels = IntArray(width * height)
            for (i in intPixels.indices) {
                val idx = i * 4
                val r = bytes[idx].toInt() and 0xFF
                val g = bytes[idx + 1].toInt() and 0xFF
                val b = bytes[idx + 2].toInt() and 0xFF
                val a = bytes[idx + 3].toInt() and 0xFF
                intPixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            bitmap.setPixels(intPixels, 0, width, 0, 0, width, height)

            val filename = "takt${taktCount}_${System.currentTimeMillis()}.jpg"
            val folder = "Okraina/Auto"
            if (ImageSaver.saveBitmap(requireContext(), bitmap, folder, filename)) {
                captureCount++
                lastCaptureTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                Log.d("AutoMode", "Saved capture: $filename")
            } else {
                Log.e("AutoMode", "Failed to save capture")
            }
        } catch (e: Exception) {
            Log.e("AutoMode", "Ошибка сохранения", e)
        }
    }

    private fun updateStats() {
        requireActivity().runOnUiThread {
            statsText.text = "FPS: $fps\nТактов: $taktCount\nСнимков: $captureCount\nПоследний: $lastCaptureTime"
        }
    }

    override fun onDestroyView() {

        super.onDestroyView()
        stopCamera()
    }
}