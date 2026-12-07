package com.example.faceswapandroid

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.faceswapandroid.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.io.OutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var targetBitmap: Bitmap? = null
    private var resultBitmap: Bitmap? = null

    // Liste des visages sources chargés par l'utilisateur
    private val sourceFaces = mutableListOf<Bitmap>()

    // Visages détectés sur la photo cible + index du visage source assigné (-1 = aucun)
    private val detectedFaces = mutableListOf<DetectedTargetFace>()

    data class DetectedTargetFace(
        val id: Int,
        val box: Rect,
        var assignedSourceIndex: Int = -1
    )

    private val pickTargetLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri ?: return@registerForActivityResult
            contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input)?.copy(Bitmap.Config.ARGB_8888, true)
                if (bmp != null) {
                    targetBitmap = bmp
                    resultBitmap = null
                    binding.btnSave.isEnabled = false
                    detectFacesInTarget(bmp)
                }
            }
        }

    private val pickSourceLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri ?: return@registerForActivityResult
            contentResolver.openInputStream(uri)?.use { input ->
                val bmp = BitmapFactory.decodeStream(input)?.copy(Bitmap.Config.ARGB_8888, true)
                if (bmp != null) {
                    sourceFaces.add(bmp)
                    binding.tvSourcesCount.text = "Visages sources chargés : ${sourceFaces.size}"
                    updateSwapButtonState()
                    renderOverlayPreview()
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val cvLoaded = OpenCVLoader.initLocal()
        binding.tvStatus.text = if (cvLoaded) {
            "OpenCV prêt — Choisissez une photo cible"
        } else {
            "Attention : OpenCV non chargé"
        }

        binding.btnPickTarget.setOnClickListener {
            pickTargetLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        binding.btnAddSource.setOnClickListener {
            pickSourceLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        // Appuyer sur l'image permet d'assigner un visage source à un visage détecté
        binding.ivPreview.setOnClickListener {
            if (detectedFaces.isEmpty() || sourceFaces.isEmpty()) return@setOnClickListener
            showAssignFaceDialog()
        }

        binding.btnRunSwap.setOnClickListener {
            runMultipleFaceSwap()
        }

        binding.btnSave.setOnClickListener {
            resultBitmap?.let { saveBitmapToGallery(it) }
        }
    }

    private fun detectFacesInTarget(bitmap: Bitmap) {
        binding.progressBar.visibility = View.VISIBLE
        binding.tvStatus.text = "Détection des visages en cours..."

        lifecycleScope.launch(Dispatchers.Default) {
            // Étape provisoire : détection rapide de base en attendant le module ONNX det_10g
            val faces = detectFacesPlaceholder(bitmap)
            withContext(Dispatchers.Main) {
                detectedFaces.clear()
                faces.forEachIndexed { index, rect ->
                    // Assigne automatiquement un visage source si disponible
                    val defaultSource = if (index < sourceFaces.size) index else -1
                    detectedFaces.add(DetectedTargetFace(index + 1, rect, defaultSource))
                }
                binding.progressBar.visibility = View.GONE
                binding.tvStatus.text =
                    "${detectedFaces.size} visage(s) détecté(s). Touchez l'image pour assigner les sources."
                updateSwapButtonState()
                renderOverlayPreview()
            }
        }
    }

    private fun detectFacesPlaceholder(bitmap: Bitmap): List<Rect> {
        val w = bitmap.width
        val h = bitmap.height
        val boxW = (w * 0.28f).toInt().coerceAtLeast(40)
        val boxH = (h * 0.28f).toInt().coerceAtLeast(40)
        val left = ((w - boxW) / 2f).toInt()
        val top = ((h - boxH) / 3f).toInt()
        return listOf(Rect(left, top, left + boxW, top + boxH))
    }

    private fun showAssignFaceDialog() {
        val targetLabels = detectedFaces.map {
            val srcText = if (it.assignedSourceIndex in sourceFaces.indices) {
                "Source #${it.assignedSourceIndex + 1}"
            } else {
                "Aucun"
            }
            "Visage cible #${it.id} -> $srcText"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Choisir un visage cible à associer")
            .setItems(targetLabels) { _, targetIdx ->
                val sourceLabels = sourceFaces.mapIndexed { idx, _ -> "Visage source #${idx + 1}" }
                    .toMutableList()
                    .apply { add("Ne pas remplacer") }
                    .toTypedArray()

                AlertDialog.Builder(this)
                    .setTitle("Associer à quel visage source ?")
                    .setItems(sourceLabels) { _, srcChoice ->
                        detectedFaces[targetIdx].assignedSourceIndex =
                            if (srcChoice < sourceFaces.size) srcChoice else -1
                        renderOverlayPreview()
                        updateSwapButtonState()
                    }
                    .show()
            }
            .show()
    }

    private fun renderOverlayPreview() {
        val base = resultBitmap ?: targetBitmap ?: return
        val copy = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(copy)

        val boxPaint = Paint().apply {
            color = Color.GREEN
            style = Paint.Style.STROKE
            strokeWidth = (copy.width * 0.006f).coerceAtLeast(4f)
        }
        val textPaint = Paint().apply {
            color = Color.YELLOW
            textSize = (copy.width * 0.04f).coerceAtLeast(28f)
            isFakeBoldText = true
        }

        for (face in detectedFaces) {
            canvas.drawRect(face.box, boxPaint)
            val label = if (face.assignedSourceIndex in sourceFaces.indices) {
                "#${face.id} <- Src #${face.assignedSourceIndex + 1}"
            } else {
                "#${face.id} (non assigné)"
            }
            canvas.drawText(
                label,
                face.box.left.toFloat(),
                (face.box.top - 10).coerceAtLeast(30).toFloat(),
                textPaint
            )
        }

        binding.ivPreview.setImageBitmap(copy)
    }

    private fun updateSwapButtonState() {
        val hasAssigned = detectedFaces.any { it.assignedSourceIndex in sourceFaces.indices }
        binding.btnRunSwap.isEnabled = targetBitmap != null && hasAssigned
    }

    private fun runMultipleFaceSwap() {
        val base = targetBitmap ?: return
        binding.progressBar.visibility = View.VISIBLE
        binding.btnRunSwap.isEnabled = false
        binding.tvStatus.text = "Traitement des visages en cours..."

        lifecycleScope.launch(Dispatchers.Default) {
            val output = base.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(output)

            for (face in detectedFaces) {
                val srcIdx = face.assignedSourceIndex
                if (srcIdx in sourceFaces.indices) {
                    val srcBitmap = sourceFaces[srcIdx]
                    val scaledSrc = Bitmap.createScaledBitmap(
                        srcBitmap,
                        face.box.width().coerceAtLeast(1),
                        face.box.height().coerceAtLeast(1),
                        true
                    )
                    canvas.drawBitmap(scaledSrc, face.box.left.toFloat(), face.box.top.toFloat(), null)
                }
            }

            withContext(Dispatchers.Main) {
                resultBitmap = output
                binding.ivPreview.setImageBitmap(output)
                binding.progressBar.visibility = View.GONE
                binding.btnSave.isEnabled = true
                binding.btnRunSwap.isEnabled = true
                binding.tvStatus.text = "Swap terminé ! Vous pouvez enregistrer l'image."
            }
        }
    }

    private fun saveBitmapToGallery(bitmap: Bitmap) {
        val filename = "FaceSwap_${System.currentTimeMillis()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FaceSwapAndroid")
            }
        }

        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { out: OutputStream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            Toast.makeText(this, "Image enregistrée dans Pictures/FaceSwapAndroid", Toast.LENGTH_LONG).show()
        } else {
            Toast.makeText(this, "Erreur lors de l'enregistrement", Toast.LENGTH_SHORT).show()
        }
    }
}
