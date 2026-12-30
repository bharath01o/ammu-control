package com.bharath.ammu

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingOverlayService : Service(), QuickControlService.ServiceListener {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        const val ACTION_STOP = "com.bharath.ammu.ACTION_STOP_OVERLAY"
        const val ACTION_REFRESH_STYLE = "com.bharath.ammu.ACTION_REFRESH_OVERLAY_STYLE"
        private const val CHANNEL_ID = "ammu_floating_dock_channel"
        private const val NOTIF_ID = 4201
    }

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: ControlPrefs
    private val handler = Handler(Looper.getMainLooper())

    private var bubbleView: View? = null
    private var panelView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var isPanelOpen = false

    override fun onCreate() {
        super.onCreate()
        prefs = ControlPrefs(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        QuickControlService.addListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_REFRESH_STYLE) {
            applyBubbleStyle()
            return START_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant 'Display over other apps' permission first", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification())
        if (bubbleView == null) {
            addBubbleView()
            addPanelView()
        } else {
            applyBubbleStyle()
        }
        isRunning = true
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        QuickControlService.removeListener(this)
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        panelView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView = null
        panelView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onAutoScrollChanged(running: Boolean) {
        handler.post {
            panelView?.findViewById<TextView>(R.id.ovAutoScroll)?.text =
                if (running) "Stop Scroll" else "Auto-Scroll"
        }
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun addBubbleView() {
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_bubble, null)
        val sizePx = dp(prefs.bubbleSizeDp)

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val dm = resources.displayMetrics
            x = if (prefs.bubbleX >= 0) {
                prefs.bubbleX.coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
            } else {
                (dm.widthPixels - sizePx) / 2 // default: top center
            }
            y = prefs.bubbleY.coerceIn(dp(12), (dm.heightPixels - sizePx - dp(24)).coerceAtLeast(dp(12)))
        }

        view.alpha = prefs.bubbleAlphaPct / 100f

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false

        val longPressRunnable = Runnable {
            if (!moved) {
                openMainApp()
            }
        }

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                    handler.postDelayed(longPressRunnable, 650L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > 12 || abs(dy) > 12) {
                        moved = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    params.x = startX + dx
                    params.y = startY + dy
                    runCatching { windowManager.updateViewLayout(view, params) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP) {
                        togglePanel()
                    } else {
                        snapBubbleToEdge(view, params)
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = view
        bubbleParams = params
        windowManager.addView(view, params)
    }

    private fun snapBubbleToEdge(view: View, params: WindowManager.LayoutParams) {
        // Keep the icon EXACTLY where the user placed it (only clamp inside screen bounds)
        val dm = resources.displayMetrics
        val clampedX = params.x.coerceIn(0, (dm.widthPixels - view.width).coerceAtLeast(0))
        val clampedY = params.y.coerceIn(dp(12), (dm.heightPixels - view.height - dp(24)).coerceAtLeast(dp(12)))
        params.x = clampedX
        params.y = clampedY
        runCatching { windowManager.updateViewLayout(view, params) }
        prefs.bubbleX = clampedX
        prefs.bubbleY = clampedY
    }

    private fun addPanelView() {
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_panel, null)
        view.visibility = View.GONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        bindPanelButtons(view)
        panelView = view
        panelParams = params
        windowManager.addView(view, params)
    }

    private fun bindPanelButtons(view: View) {
        fun bind(id: Int, collapseAfter: Boolean = true, action: (QuickControlService) -> Unit) {
            view.findViewById<View>(id)?.setOnClickListener {
                val svc = QuickControlService.instance
                if (svc == null) {
                    Toast.makeText(this, "Enable ammu in Accessibility Settings", Toast.LENGTH_SHORT).show()
                    openMainApp()
                    togglePanel(forceClose = true)
                    return@setOnClickListener
                }
                if (collapseAfter) togglePanel(forceClose = true)
                handler.postDelayed({ action(svc) }, if (collapseAfter) 120L else 0L)
            }
        }

        bind(R.id.ovHome) { it.goHome() }
        bind(R.id.ovBack) { it.goBack() }
        bind(R.id.ovRecents) { it.openRecents() }
        bind(R.id.ovNotif) { it.openNotifications() }
        bind(R.id.ovQs) { it.openQuickSettings() }
        bind(R.id.ovShot) { it.takeScreenshot() }
        bind(R.id.ovLock) { it.lockScreen() }
        bind(R.id.ovPower) { it.openPowerDialog() }
        bind(R.id.ovUp, collapseAfter = false) { it.swipeUp() }
        bind(R.id.ovDown, collapseAfter = false) { it.swipeDown() }
        bind(R.id.ovLeft, collapseAfter = false) { it.swipeLeft() }
        bind(R.id.ovRight, collapseAfter = false) { it.swipeRight() }

        view.findViewById<View>(R.id.ovAutoScroll)?.setOnClickListener {
            val svc = QuickControlService.instance
            if (svc == null) {
                Toast.makeText(this, "Enable ammu in Accessibility Settings", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val nowRunning = svc.toggleAutoScroll()
            view.findViewById<TextView>(R.id.ovAutoScroll)?.text =
                if (nowRunning) "Stop Scroll" else "Auto-Scroll"
            if (nowRunning) togglePanel(forceClose = true)
        }

        view.findViewById<View>(R.id.ovOpenApp)?.setOnClickListener {
            togglePanel(forceClose = true)
            openMainApp()
        }

        view.findViewById<View>(R.id.ovHide)?.setOnClickListener {
            stopSelf()
        }

        view.findViewById<ImageView>(R.id.ovVoice)?.setOnClickListener {
            togglePanel(forceClose = true)
            val voiceIntent = Intent(this, VoiceCommandActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            startActivity(voiceIntent)
        }

        view.findViewById<ImageView>(R.id.ovClose)?.setOnClickListener {
            togglePanel(forceClose = true)
        }
    }

    private fun togglePanel(forceClose: Boolean = false) {
        val panel = panelView ?: return
        val bubble = bubbleView ?: return
        isPanelOpen = if (forceClose) false else !isPanelOpen
        panel.visibility = if (isPanelOpen) View.VISIBLE else View.GONE
        bubble.visibility = if (isPanelOpen) View.INVISIBLE else View.VISIBLE
        if (isPanelOpen) {
            val running = QuickControlService.instance?.isAutoScrolling == true
            panel.findViewById<TextView>(R.id.ovAutoScroll)?.text =
                if (running) "Stop Scroll" else "Auto-Scroll"
        }
    }

    private fun applyBubbleStyle() {
        val view = bubbleView ?: return
        val params = bubbleParams ?: return
        val sizePx = dp(prefs.bubbleSizeDp)
        params.width = sizePx
        params.height = sizePx
        view.alpha = prefs.bubbleAlphaPct / 100f
        runCatching { windowManager.updateViewLayout(view, params) }
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_ammu)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(R.drawable.ic_close, getString(R.string.notif_action_stop), stopIntent)
            .build()
    }
}
