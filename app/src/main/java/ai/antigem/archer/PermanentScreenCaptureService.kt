package ai.antigem.archer

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import ai.antigem.MainActivity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "PermanentScreenCapture"
private const val CHANNEL_ID = "archer_permanent_screen_channel"
private const val NOTIFICATION_ID = 4409
private const val PREFS_SCREEN_SHARE = "archer_screen_share_prefs"
private const val KEY_PERMANENT_SCREEN_ENABLED = "permanent_screen_share_enabled"

object ScreenCaptureSessionBus {
    private val _state = MutableStateFlow(ScreenCaptureSessionState())
    val state: StateFlow<ScreenCaptureSessionState> = _state.asStateFlow()

    private val _latestBitmapFlow = MutableStateFlow<Bitmap?>(null)
    val latestBitmapFlow: StateFlow<Bitmap?> = _latestBitmapFlow.asStateFlow()

    private val _permissionRequestEvents = MutableSharedFlow<Long>(extraBufferCapacity = 4)
    val permissionRequestEvents: SharedFlow<Long> = _permissionRequestEvents.asSharedFlow()

    @Volatile
    var latestCapturedBitmap: Bitmap? = null
        private set

    fun isPermanentlyReady(): Boolean {
        return _state.value.hasMediaProjectionGrant
    }

    fun syncSavedPreference(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_SCREEN_SHARE, Context.MODE_PRIVATE)
        val saved = prefs.getBoolean(KEY_PERMANENT_SCREEN_ENABLED, true)
        _state.value = _state.value.copy(isPermanentAutoResumeEnabled = saved)
        return saved || _state.value.hasMediaProjectionGrant
    }

    fun setPermanentAutoResume(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_SCREEN_SHARE, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_PERMANENT_SCREEN_ENABLED, enabled).apply()
        _state.value = _state.value.copy(isPermanentAutoResumeEnabled = enabled)
    }

    fun requestOneTimeScreenCapturePermission() {
        _permissionRequestEvents.tryEmit(System.currentTimeMillis())
    }

    fun onFrameCaptured(bitmap: Bitmap, fromMediaProjection: Boolean = true) {
        latestCapturedBitmap = bitmap
        _latestBitmapFlow.value = bitmap
        val nextCount = _state.value.capturedFrameCount + 1
        _state.value = _state.value.copy(
            hasMediaProjectionGrant = if (fromMediaProjection) true else _state.value.hasMediaProjectionGrant,
            isCapturingFrames = true,
            capturedFrameCount = nextCount,
            statusBn = if (fromMediaProjection || _state.value.hasMediaProjectionGrant) {
                "হাই-স্পিড লাইভ স্ক্রিন শেয়ার সচল (ফ্রেম #$nextCount)"
            } else {
                "স্ক্রিন ভিশন সচল (ফ্রেম #$nextCount)"
            }
        )
    }

    fun updateSessionState(
        hasGrant: Boolean,
        isCapturing: Boolean,
        statusBn: String
    ) {
        _state.value = _state.value.copy(
            hasMediaProjectionGrant = hasGrant,
            isCapturingFrames = isCapturing,
            statusBn = statusBn
        )
    }

    fun requestLiveScreenFrame(onBitmapReady: (Bitmap?) -> Unit) {
        val bmp = latestCapturedBitmap
        if (bmp != null) {
            onBitmapReady(bmp)
            return
        }
        onBitmapReady(null)
    }
}

class PermanentScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var screenWidth = 720
    private var screenHeight = 1280
    private var screenDensity = 320

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startBackgroundThread()
    }

    private fun startBackgroundThread() {
        backgroundThread = HandlerThread("ArcherScreenCaptureThread").apply {
            start()
            backgroundHandler = Handler(looper)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP_CAPTURE) {
            stopScreenProjection()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildForegroundNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed: ${e.message}")
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == Activity.RESULT_OK && resultData != null) {
            setupMediaProjection(resultCode, resultData)
        }

        return START_STICKY
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        stopScreenProjection()
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return

        try {
            val dm = resources.displayMetrics
            val maxDim = 960
            val aspect = dm.heightPixels.toFloat() / dm.widthPixels.coerceAtLeast(1).toFloat()
            if (dm.widthPixels > dm.heightPixels) {
                screenWidth = maxDim
                screenHeight = (maxDim * aspect).toInt().coerceAtLeast(480)
            } else {
                screenHeight = maxDim
                screenWidth = (maxDim / aspect).toInt().coerceAtLeast(480)
            }
            if (screenWidth % 2 != 0) screenWidth++
            if (screenHeight % 2 != 0) screenHeight++
            screenDensity = dm.densityDpi

            val mp = projectionManager.getMediaProjection(resultCode, data) ?: run {
                Log.e(TAG, "MediaProjectionManager returned null projection")
                ScreenCaptureSessionBus.updateSessionState(
                    hasGrant = false,
                    isCapturing = false,
                    statusBn = "স্ক্রিন শেয়ার পারমিশন পাওয়া যায়নি"
                )
                return
            }
            mediaProjection = mp

            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    ScreenCaptureSessionBus.updateSessionState(
                        hasGrant = false,
                        isCapturing = false,
                        statusBn = "স্ক্রিন শেয়ার পারমিশন শেষ হয়েছে"
                    )
                    stopScreenProjection()
                }
            }, backgroundHandler)

            val reader = ImageReader.newInstance(
                screenWidth,
                screenHeight,
                PixelFormat.RGBA_8888,
                3
            )
            imageReader = reader

            reader.setOnImageAvailableListener({ ir ->
                var image: android.media.Image? = null
                try {
                    image = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val planes = image.planes
                    if (planes.isEmpty()) return@setOnImageAvailableListener
                    val buffer = planes[0].buffer
                    val pixelStride = planes[0].pixelStride
                    val rowStride = planes[0].rowStride
                    val rowPadding = rowStride - pixelStride * screenWidth

                    val bmp = Bitmap.createBitmap(
                        screenWidth + rowPadding / pixelStride,
                        screenHeight,
                        Bitmap.Config.ARGB_8888
                    )
                    bmp.copyPixelsFromBuffer(buffer)

                    val cleanBmp = if (rowPadding == 0) {
                        bmp
                    } else {
                        val cropped = Bitmap.createBitmap(bmp, 0, 0, screenWidth, screenHeight)
                        bmp.recycle()
                        cropped
                    }

                    ScreenCaptureSessionBus.onFrameCaptured(cleanBmp, fromMediaProjection = true)
                } catch (e: Exception) {
                    Log.w(TAG, "Frame decode error: ${e.message}")
                } finally {
                    image?.close()
                }
            }, backgroundHandler)

            virtualDisplay = mp.createVirtualDisplay(
                "ArcherScreenCaptureDisplay",
                screenWidth,
                screenHeight,
                screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                backgroundHandler
            )

            ScreenCaptureSessionBus.updateSessionState(
                hasGrant = true,
                isCapturing = true,
                statusBn = "পার্মানেন্ট লাইভ স্ক্রিন শেয়ার সচল — এজেন্ট সরাসরি আপনার স্ক্রিন দেখছে"
            )
        } catch (e: Exception) {
            Log.e(TAG, "setupMediaProjection failed: ${e.message}")
            ScreenCaptureSessionBus.updateSessionState(
                hasGrant = false,
                isCapturing = false,
                statusBn = "স্ক্রিন শেয়ার শুরু করা যায়নি: ${e.message}"
            )
        }
    }

    private fun stopScreenProjection() {
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {}
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (_: Exception) {}
        imageReader = null

        try {
            mediaProjection?.stop()
        } catch (_: Exception) {}
        mediaProjection = null
    }

    override fun onDestroy() {
        stopScreenProjection()
        try {
            backgroundThread?.quitSafely()
        } catch (_: Exception) {}
        backgroundThread = null
        backgroundHandler = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ARCHER AI Permanent Screen Vision",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps live screen sharing ready so Archer AI can inspect the screen anytime without re-prompting."
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundNotification(): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("ARCHER AI — পার্মানেন্ট স্ক্রিন ভিশন সচল")
            .setContentText("স্ক্রিন শেয়ার প্রস্তুত: 'স্ক্রিনে দেখ' বললেই সাথে সাথে স্ক্রিন দেখে কাজ করবে")
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val ACTION_START_CAPTURE = "ai.antigem.archer.action.START_SCREEN_CAPTURE"
        const val ACTION_STOP_CAPTURE = "ai.antigem.archer.action.STOP_SCREEN_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        fun startWithProjectionGrant(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, PermanentScreenCaptureService::class.java).apply {
                action = ACTION_START_CAPTURE
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopService(context: Context) {
            ScreenCaptureSessionBus.updateSessionState(
                hasGrant = false,
                isCapturing = false,
                statusBn = "স্ক্রিন শেয়ার বন্ধ করা হয়েছে"
            )
            try {
                val intent = Intent(context, PermanentScreenCaptureService::class.java).apply {
                    action = ACTION_STOP_CAPTURE
                }
                context.startService(intent)
            } catch (_: Exception) {}
        }
    }
}
