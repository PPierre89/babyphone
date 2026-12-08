package fr.penpenic.babyphone.feature.pairing

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import fr.penpenic.babyphone.core.media.QrCamera
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/**
 * Lecture du QR code d'appairage avec la caméra arrière. [onResult] est appelé une fois,
 * sur le fil principal, avec le texte lu. Les images ne sont ni enregistrées ni envoyées.
 */
@Composable
fun QrScanner(onResult: (String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Column(modifier) {
            Text(stringResource(R.string.pairing_camera_needed), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.pairing_camera_allow)) }
        }
        return
    }

    val callback by rememberUpdatedState(onResult)
    val main = remember { Handler(Looper.getMainLooper()) }
    val reader = remember { QRCodeReader() }
    var done by remember { mutableStateOf(false) }
    val camera = remember {
        QrCamera(context) { luma, width, height ->
            val text = decode(reader, luma, width, height) ?: return@QrCamera
            main.post {
                if (!done) {
                    done = true
                    callback(text)
                }
            }
        }
    }

    Box(modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
        AndroidView(
            factory = { ctx ->
                SurfaceViewRenderer(ctx).apply {
                    init(camera.eglBase.eglBaseContext, null)
                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    camera.preview = this
                }
            },
            onRelease = { it.release() },
            modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
        )
    }
    DisposableEffect(camera) {
        camera.start()
        onDispose { camera.release() }
    }
}

private val hints = mapOf(
    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    DecodeHintType.TRY_HARDER to true,
)

private fun decode(reader: QRCodeReader, luma: ByteArray, width: Int, height: Int): String? = try {
    val source = PlanarYUVLuminanceSource(luma, width, height, 0, 0, width, height, false)
    reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
} catch (e: NotFoundException) {
    null
} catch (e: ReaderException) {
    null
} finally {
    reader.reset()
}
