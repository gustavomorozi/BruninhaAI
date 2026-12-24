package ai.bruninha.app.sistema

import ai.bruninha.app.habilidades.CameraDoModo
import ai.bruninha.app.ia.Olhos
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/**
 * Prévia e foto com a CameraX. A foto só existe na memória, nunca no disco.
 * [abrir] e [fechar] na thread principal; o sistema também solta a câmera quando a tela para.
 */
class CameraVisao(private val contexto: Context) : CameraDoModo {
    val previa = PreviewView(contexto)
    /** Lanterna acesa. */
    val acesa = MutableStateFlow(false)
    private var deFrente = false
    private var dono: LifecycleOwner? = null
    private var provedor: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var aoAbrir: (Boolean) -> Unit = {}

    private val captura = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        // Vai ser reduzida a 1024: não precisa dos megapixels todos.
        .setResolutionSelector(
            ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            ).build(),
        )
        .build()

    /** [aoAbrir] diz se a câmera abriu. */
    fun abrir(quem: LifecycleOwner, aoAbrir: (Boolean) -> Unit) {
        dono = quem
        this.aoAbrir = aoAbrir
        val futuro = ProcessCameraProvider.getInstance(contexto)
        futuro.addListener({
            if (dono !== quem) return@addListener // já fechou
            provedor = runCatching { futuro.get() }.getOrNull()
            aoAbrir(ligar())
        }, ContextCompat.getMainExecutor(contexto))
    }

    fun fechar() {
        dono = null
        camera = null
        acesa.value = false
        provedor?.unbindAll()
    }

    private fun ligar(): Boolean {
        val p = provedor ?: return false
        val quem = dono ?: return false
        return try {
            p.unbindAll()
            acesa.value = false
            val querida = if (deFrente) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val outra = if (deFrente) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            val imagem = Preview.Builder().build()
            imagem.setSurfaceProvider(previa.surfaceProvider)
            camera = p.bindToLifecycle(quem, if (p.hasCamera(querida)) querida else outra, imagem, captura)
            true
        } catch (_: Exception) {
            camera = null
            false
        }
    }

    override suspend fun trocar(): Boolean = withContext(Dispatchers.Main) {
        deFrente = !deFrente
        ligar().also { aoAbrir(it) }
    }

    override suspend fun lanterna(ligar: Boolean): Boolean = withContext(Dispatchers.Main) {
        val c = camera
        if (c == null || !c.cameraInfo.hasFlashUnit()) {
            false
        } else {
            c.cameraControl.enableTorch(ligar)
            acesa.value = ligar
            true
        }
    }

    override suspend fun foto(): ByteArray? = withContext(Dispatchers.Main) {
        if (camera == null) return@withContext null
        previa.display?.let { captura.targetRotation = it.rotation }
        withTimeoutOrNull(8_000) {
            suspendCancellableCoroutine { c ->
                captura.takePicture(
                    Dispatchers.Default.asExecutor(), // converter a imagem fora da thread principal
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            val jpeg = try {
                                runCatching { reduzir(image.toBitmap(), image.imageInfo.rotationDegrees) }.getOrNull()
                            } finally {
                                image.close()
                            }
                            if (c.isActive) c.resume(jpeg)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (c.isActive) c.resume(null)
                        }
                    },
                )
            }
        }
    }

    /** Gira para ficar em pé, limita o lado maior e comprime. Sem espelhar: rótulos precisam sair legíveis. */
    private fun reduzir(original: Bitmap, graus: Int): ByteArray {
        val (l, a) = Olhos.medidas(original.width, original.height)
        val menor = Bitmap.createScaledBitmap(original, l, a, true)
        val emPe = if (graus == 0) menor else {
            Bitmap.createBitmap(menor, 0, 0, l, a, Matrix().apply { postRotate(graus.toFloat()) }, true)
        }
        return ByteArrayOutputStream().also { emPe.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }
}
