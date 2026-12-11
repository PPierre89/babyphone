package fr.penpenic.babyphone.core.media

import android.content.Context
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CapturerObserver
import org.webrtc.EglBase
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Caméra arrière pour lire le QR code d'appairage, avec la pile vidéo de WebRTC déjà embarquée
 * (pas de bibliothèque caméra supplémentaire). Les images ne quittent pas le téléphone.
 *
 * @param onLuma reçoit environ 5 fois par seconde le plan de luminance (niveaux de gris) d'une image,
 *   sur un fil de la caméra ; les images suivantes sont ignorées tant que l'appel n'est pas terminé.
 */
class QrCamera(context: Context, private val onLuma: (luma: ByteArray, width: Int, height: Int) -> Unit) {
    private val appContext = context.applicationContext
    val eglBase: EglBase = EglBase.create()
    private var capturer: VideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    private val busy = AtomicBoolean(false)
    private var lastDecodeAt = 0L

    /** Aperçu affiché à l'écran (SurfaceViewRenderer initialisé avec [eglBase]). */
    @Volatile
    var preview: VideoSink? = null

    fun start(): Boolean {
        WebRtcEngine.ensureInitialized(appContext)
        val enumerator: CameraEnumerator = if (Camera2Enumerator.isSupported(appContext)) Camera2Enumerator(appContext) else Camera1Enumerator(false)
        val name = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) } ?: enumerator.deviceNames.firstOrNull() ?: return false
        val camera = enumerator.createCapturer(name, null) ?: return false
        val textureHelper = SurfaceTextureHelper.create("qr", eglBase.eglBaseContext)
        camera.initialize(textureHelper, appContext, observer)
        camera.startCapture(1280, 720, 15)
        capturer = camera
        helper = textureHelper
        return true
    }

    fun stop() {
        capturer?.let {
            val _ = runCatching { it.stopCapture() }
            it.dispose()
        }
        helper?.dispose()
        capturer = null
        helper = null
        preview = null
    }

    fun release() {
        stop()
        eglBase.release()
    }

    private val observer = object : CapturerObserver {
        override fun onCapturerStarted(success: Boolean) = Unit
        override fun onCapturerStopped() = Unit

        override fun onFrameCaptured(frame: VideoFrame) {
            preview?.onFrame(frame)
            val now = System.currentTimeMillis()
            if (now - lastDecodeAt < 200 || !busy.compareAndSet(false, true)) return
            lastDecodeAt = now
            try {
                val i420 = frame.buffer.toI420() ?: return
                val width = i420.width
                val height = i420.height
                val luma = ByteArray(width * height)
                val plane = i420.dataY
                val stride = i420.strideY
                for (row in 0 until height) {
                    plane.position(row * stride)
                    plane.get(luma, row * width, width)
                }
                i420.release()
                onLuma(luma, width, height)
            } finally {
                busy.set(false)
            }
        }
    }
}
