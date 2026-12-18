package com.example.myapplication

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var overlayView: OverlayView
    private lateinit var cameraExecutor: ExecutorService
    private var visionEngine: PyObject? = null

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera()
        else Log.e("CameraX", "Разрешение не получено")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        overlayView = findViewById(R.id.overlayView)
        cameraExecutor = Executors.newSingleThreadExecutor()

        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        visionEngine = Python.getInstance().getModule("vision_engine")

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            requestPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val analysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                processFrame(imageProxy)
            }

            try {
                provider.unbindAll()
                provider.bindToLifecycle(
                    this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                )
            } catch (e: Exception) {
                Log.e("CameraX", "Ошибка привязки", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun processFrame(imageProxy: ImageProxy) {
        try {
            val plane = imageProxy.planes[0]
            val buffer = plane.buffer
            buffer.rewind()

            // Извлекаем данные из DirectByteBuffer в ByteArray
            val bytes = ByteArray(buffer.remaining())
            buffer.get(bytes)

            val result = visionEngine?.callAttr(
                "process_frame",
                bytes,  // Передаём ByteArray, а не DirectByteBuffer
                imageProxy.width,
                imageProxy.height,
                plane.rowStride
            )
            Log.d("VisionResult", result?.toString() ?: "null")

            val defects = parseDefects(result)
            val w = imageProxy.width
            val h = imageProxy.height

            runOnUiThread {
                overlayView.updateDefects(defects, w, h)
            }

        } catch (e: Exception) {
            Log.e("VisionEngine", "Ошибка обработки", e)
        } finally {
            imageProxy.close()
        }
    }

    private fun parseDefects(result: PyObject?): List<Triple<Float, Float, Float>> {
        if (result == null) return emptyList()
        return try {
            result.asList().map { item ->
                val coords = item.asList()
                Triple(
                    coords[0].toFloat(),
                    coords[1].toFloat(),
                    coords[2].toFloat()
                )
            }
        } catch (e: Exception) {
            Log.e("VisionEngine", "Ошибка парсинга результата", e)
            emptyList()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}