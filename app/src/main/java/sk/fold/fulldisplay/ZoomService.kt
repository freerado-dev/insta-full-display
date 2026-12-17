package sk.fold.fulldisplay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.MagnificationConfig
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import kotlin.math.abs

/**
 * Sleduje, ktorá aplikácia je v popredí. Vo vybraných aplikáciách zobrazí plávajúce
 * tlačidlo a priblíži obrazovku (systémové zväčšenie), aby video vyplnilo displej.
 */
class ZoomService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: SharedPreferences
    private lateinit var wm: WindowManager
    private var button: TextView? = null
    private var params: WindowManager.LayoutParams? = null

    private var currentPkg: String? = null
    private var zoomOn = false
    private var screenOn = true
    private var imePackages: Set<String> = emptySet()

    private val ignored = setOf(
        "com.android.systemui",
        "android",
        "com.samsung.android.app.cocktailbarservice", // Edge panel
    )

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> { screenOn = false; applyZoom() }
                Intent.ACTION_USER_PRESENT -> { screenOn = true; applyZoom() }
            }
        }
    }

    override fun onServiceConnected() {
        prefs = Prefs.get(this)
        prefs.registerOnSharedPreferenceChangeListener(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imePackages = imm.enabledInputMethodList.map { it.packageName }.toSet()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        })
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg in ignored || pkg in imePackages) return
        if (pkg == currentPkg) return
        currentPkg = pkg
        if (isTarget()) {
            zoomOn = prefs.getBoolean(Prefs.AUTO, true)
            showButton()
        } else {
            zoomOn = false
            hideButton()
        }
        applyZoom()
    }

    private fun isTarget() = currentPkg != null && currentPkg in Prefs.apps(prefs)

    override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
        if (key == Prefs.BTN_X || key == Prefs.BTN_Y) return
        if (!isTarget()) { zoomOn = false; hideButton() } else showButton()
        applyZoom()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Zloženie / rozloženie telefónu: iný displej → iná úroveň zoomu a poloha tlačidla
        button?.let { b -> params?.let { clampButton(it); runCatching { wm.updateViewLayout(b, it) } } }
        button?.postDelayed({ applyZoom() }, 400)
        applyZoom()
    }

    private fun isInnerDisplay() = resources.configuration.smallestScreenWidthDp >= 600

    @Suppress("DEPRECATION")
    private fun applyZoom() {
        val mc = magnificationController
        val active = zoomOn && screenOn && isTarget()
        if (!active) {
            if (Build.VERSION.SDK_INT >= 33) mc.resetCurrentMagnification(true) else mc.reset(true)
            updateButtonLook()
            return
        }
        val b = wm.currentWindowMetrics.bounds
        val pkg = currentPkg ?: return
        val scale = Prefs.scale(prefs, pkg, isInnerDisplay())
        val cx = b.width() / 2f
        val cy = b.height() * Prefs.posY(prefs, pkg)
        if (Build.VERSION.SDK_INT >= 33) {
            val cfg = MagnificationConfig.Builder()
                .setMode(MagnificationConfig.MAGNIFICATION_MODE_FULLSCREEN)
                .setScale(scale)
                .setCenterX(cx)
                .setCenterY(cy)
                .build()
            if (!mc.setMagnificationConfig(cfg, true)) {
                mc.setScale(scale, true); mc.setCenter(cx, cy, true)
            }
        } else {
            mc.setScale(scale, true)
            mc.setCenter(cx, cy, true)
        }
        updateButtonLook()
    }

    // ---------- Plávajúce tlačidlo ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showButton() {
        if (button != null) return
        val size = dp(46)
        val tv = TextView(this).apply {
            text = "⛶"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(Prefs.BTN_X, -1).let { if (it < 0) dp(12) else it }
            y = prefs.getInt(Prefs.BTN_Y, -1).let { if (it < 0) dp(160) else it }
        }
        clampButton(lp)
        tv.setOnTouchListener(DragListener(lp))
        runCatching { wm.addView(tv, lp) }.onSuccess {
            button = tv; params = lp
            updateButtonLook()
        }
    }

    private fun hideButton() {
        button?.let { runCatching { wm.removeView(it) } }
        button = null; params = null
    }

    // Zoom zapnutý = tlačidlo svieti (ružové so žiarou), vypnutý = tmavé a priehľadné
    private fun updateButtonLook() {
        val b = button ?: return
        b.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (zoomOn) {
                setColor(0xFFE1306C.toInt())
                setStroke(dp(3), 0xFFFFD1E0.toInt())
            } else {
                setColor(0x88000000.toInt())
                setStroke(dp(2), 0x99FFFFFF.toInt())
            }
        }
        b.alpha = if (zoomOn) 1f else 0.6f
        b.elevation = if (zoomOn) dp(8).toFloat() else 0f
        b.text = "⛶"
    }

    private fun clampButton(lp: WindowManager.LayoutParams) {
        val b = wm.currentWindowMetrics.bounds
        lp.x = lp.x.coerceIn(0, (b.width() - lp.width).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(0, (b.height() - lp.height).coerceAtLeast(0))
    }

    private fun toggle() {
        zoomOn = !zoomOn
        applyZoom()
    }

    private inner class DragListener(private val lp: WindowManager.LayoutParams) : View.OnTouchListener {
        private var downX = 0f; private var downY = 0f
        private var startX = 0; private var startY = 0
        private var moved = false
        private var downTime = 0L
        private val slop = ViewConfiguration.get(this@ZoomService).scaledTouchSlop

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false; downTime = System.currentTimeMillis()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        clampButton(lp)
                        runCatching { wm.updateViewLayout(v, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        prefs.edit().putInt(Prefs.BTN_X, lp.x).putInt(Prefs.BTN_Y, lp.y).apply()
                    } else if (System.currentTimeMillis() - downTime > 600) {
                        // Dlhé podržanie → nastavenia
                        startActivity(Intent(this@ZoomService, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } else {
                        toggle()
                    }
                }
            }
            return true
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun cleanup() {
        hideButton()
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { prefs.unregisterOnSharedPreferenceChangeListener(this) }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) magnificationController.resetCurrentMagnification(false)
            else magnificationController.reset(false)
        }
    }
}
