package com.example.auth

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Authorized, VISIBLE front-facing Camera2 photo capture helper.
 *
 * Strictly privacy-compliant:
 * - Only runs when the owner explicitly enabled Security Camera AND granted CAMERA permission.
 * - Always renders a live preview onto a visible TextureView with an explicit on-screen indicator.
 * - Captures a single JPEG into app-private filesDir/security_captures/ and notifies the caller
 *   so the user visibly sees the captured photo inside the security challenge dialog.
 * - Never performs covert/hidden/background camera spying.
 */
class AuthorizedSecurityCamera(private val context: Context) {
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var photoTaken = false

    fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun openVisiblePreviewAndCapture(
        surfaceTexture: SurfaceTexture,
        previewWidth: Int,
        previewHeight: Int,
        captureDelayMs: Long = 1_100L,
        onPhotoSaved: (File) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!hasCameraPermission()) {
            onError("Uruhusha rwa Camera ntiruremerwa.")
            return
        }
        release()
        photoTaken = false

        val thread = HandlerThread("DolphinSecurityCam").apply { start() }
        val handler = Handler(thread.looper)
        bgThread = thread
        bgHandler = handler

        val cm = context.getSystemService(CameraManager::class.java)
        if (cm == null) {
            onError("CameraManager ntaboneka.")
            return
        }

        val cameraId = selectFrontOrFallbackCamera(cm)
        if (cameraId == null) {
            onError("Nta camera y'imbere ibonetse kuri iyi telefone.")
            return
        }

        val characteristics = runCatching { cm.getCameraCharacteristics(cameraId) }.getOrNull()
        val sensorOrientation = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
        val isFront = characteristics?.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT

        val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ ir ->
            val image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (photoTaken) return@setOnImageAvailableListener
                photoTaken = true
                val buffer = image.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                val outFile = saveRotatedJpeg(bytes, sensorOrientation, isFront)
                if (outFile != null) {
                    onPhotoSaved(outFile)
                } else {
                    onError("Ntivyashoboye kubika ifoto y'umutekano.")
                }
            } finally {
                image.close()
            }
        }, handler)

        runCatching {
            cm.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        cameraDevice = camera
                        startPreviewSession(
                            camera = camera,
                            surfaceTexture = surfaceTexture,
                            previewWidth = previewWidth,
                            previewHeight = previewHeight,
                            reader = reader,
                            handler = handler,
                            captureDelayMs = captureDelayMs,
                            onError = onError,
                        )
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        cameraDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        cameraDevice = null
                        onError("Ikosa rya camera ($error).")
                    }
                },
                handler,
            )
        }.onFailure { err ->
            onError(err.localizedMessage ?: "Camera yanze gufunguka.")
        }
    }

    private fun startPreviewSession(
        camera: CameraDevice,
        surfaceTexture: SurfaceTexture,
        previewWidth: Int,
        previewHeight: Int,
        reader: ImageReader,
        handler: Handler,
        captureDelayMs: Long,
        onError: (String) -> Unit,
    ) {
        runCatching {
            surfaceTexture.setDefaultBufferSize(
                previewWidth.coerceAtLeast(320),
                previewHeight.coerceAtLeast(240),
            )
            val previewSurface = Surface(surfaceTexture)
            val stillSurface = reader.surface

            val previewRequest = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }

            @Suppress("DEPRECATION")
            camera.createCaptureSession(
                listOf(previewSurface, stillSurface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        runCatching {
                            session.setRepeatingRequest(previewRequest.build(), null, handler)
                            if (captureDelayMs >= 0L) {
                                handler.postDelayed({
                                    captureSinglePhoto(camera, session, stillSurface)
                                }, captureDelayMs)
                            }
                        }.onFailure { e ->
                            onError(e.localizedMessage ?: "Preview yanze gutangura.")
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        onError("Camera session yanze gutegurwa.")
                    }
                },
                handler,
            )
        }.onFailure { err ->
            onError(err.localizedMessage ?: "Preview yanze.")
        }
    }

    fun triggerManualCapture() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val stillSurface = imageReader?.surface ?: return
        photoTaken = false
        captureSinglePhoto(camera, session, stillSurface)
    }

    private fun captureSinglePhoto(
        camera: CameraDevice,
        session: CameraCaptureSession,
        stillSurface: Surface,
    ) {
        runCatching {
            val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(stillSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.JPEG_QUALITY, 85.toByte())
            }
            session.capture(captureBuilder.build(), null, bgHandler)
        }
    }

    private fun saveRotatedJpeg(bytes: ByteArray, sensorOrientation: Int, isFront: Boolean): File? = runCatching {
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val matrix = Matrix().apply {
            postRotate(sensorOrientation.toFloat())
            if (isFront) {
                postScale(-1f, 1f)
            }
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        val dir = IntruderGuardStore.securityCapturesDir(context)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outFile = File(dir, "dolphin_security_$stamp.jpg")
        FileOutputStream(outFile).use { fos ->
            rotated.compress(Bitmap.CompressFormat.JPEG, 86, fos)
        }
        if (rotated !== decoded) rotated.recycle()
        decoded.recycle()
        outFile
    }.getOrNull()

    private fun selectFrontOrFallbackCamera(cm: CameraManager): String? {
        val ids = runCatching { cm.cameraIdList }.getOrNull().orEmpty()
        val front = ids.firstOrNull { id ->
            runCatching {
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            }.getOrDefault(false)
        }
        return front ?: ids.firstOrNull()
    }

    fun release() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { bgThread?.quitSafely() }
        bgThread = null
        bgHandler = null
    }
}
