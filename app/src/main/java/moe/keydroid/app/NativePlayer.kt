// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal object NativePlayer {
    init {
        System.loadLibrary("game_launcher")
        System.loadLibrary("keydroid_jni")
    }
    @Synchronized external fun initAndroidContext(context: Context)
    external fun create(surface: Surface, width: Int, height: Int, scale: Double, root: ByteArray): Long
    external fun step(id: Long, dt: Int): Int
    external fun resize(id: Long, w: Int, h: Int)
    external fun setSurface(id: Long, surface: Surface?, w: Int, h: Int): Boolean
    external fun touch(id: Long, phase: Int, x: Double, y: Double)
    external fun keyDown(id: Long, code: Int)
    external fun keyUp(id: Long, code: Int)
    external fun keyEvent(id: Long, code: Int, text: ByteArray?, repeat: Boolean)
    external fun setMessageboxCallback(id: Long, listener: SiglusPlayerActivity)
    external fun submitMessageboxResult(id: Long, request: Long, value: Int)
    external fun destroy(id: Long)
    external fun addFontFile(path: ByteArray): Boolean
    external fun fbOpen(root: ByteArray, engine: ByteArray, nls: ByteArray?): Long
    external fun fbStep(id: Long, dt: Int): Int
    external fun fbRenderToBitmap(id: Long, reuse: Bitmap?): Bitmap?
    fun allocateBitmap(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    external fun fbPointerMove(id: Long, x: Int, y: Int)
    external fun fbPointerButton(id: Long, button: Int, pressed: Boolean)
    external fun fbWheel(id: Long, up: Boolean)
    external fun fbKey(id: Long, code: Int, pressed: Boolean)
    external fun fbText(id: Long, text: ByteArray)
    external fun fbTitle(id: Long): String?
    external fun fbClose(id: Long)
}

// Each activity has one owner for its Rust handle, surface, input and shutdown.
abstract class PlayerActivity : Activity(), SurfaceHolder.Callback {
    protected abstract val engine: String
    protected var handle = 0L
    protected lateinit var root: File
    protected var font: File? = null
    protected lateinit var owner: Handler
    private lateinit var thread: HandlerThread
    private var surface: Surface? = null
    private var w = 0
    private var h = 0
    private var needsAttach = false
    private var previous = 0L
    private var stopped = false
    private val tapSteps = ArrayDeque<() -> Unit>()
    private var verifyFrames = false
    private var frames = 0L
    private var lastReport = 0L
    private val readWatches = mutableListOf<FileObserver>()
    private val pressedKeys = mutableMapOf<Int, Int>()
    private var hudExpanded = false
    private var skipping = false
    private var skipButton: TextView? = null
    @Volatile private var foreground = false
    @Volatile private var available = false

    protected abstract fun open(surface: Surface, w: Int, h: Int)
    protected open fun resized(surface: Surface, w: Int, h: Int, replacement: Boolean) {}
    protected abstract fun frame(surface: Surface, dt: Int): Int
    protected abstract fun close()
    protected abstract fun hover(x: Float, y: Float)
    protected abstract fun tap(x: Float, y: Float, menu: Boolean)
    protected abstract fun scroll(up: Boolean)
    protected abstract fun key(code: Int, unicode: Int, down: Boolean, repeat: Boolean)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        thread = HandlerThread("Keydroid-$engine").apply { start() }
        owner = Handler(thread.looper)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val supplied = intent.getStringExtra("extra_engine")
        val dir = intent.getStringExtra("extra_game_dir")
        if (dir.isNullOrBlank() || (supplied != null && supplied != engine)) {
            fail("Expected extra_game_dir and engine $engine")
            return
        }
        root = File(dir)
        verifyFrames = debuggableVerify(intent)
        font = intent.getStringExtra("extra_font_path")?.takeIf { it.isNotBlank() }?.let(::File)
        val view = SurfaceView(this)
        view.holder.addCallback(this)
        var multi = false
        var swiped = false
        var anchor = 0f
        val threshold = 48f * resources.displayMetrics.density
        view.setOnTouchListener { _, e ->
            val x = e.x
            val y = e.y
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { multi = false; swiped = false; anchor = y }
                MotionEvent.ACTION_POINTER_DOWN -> { multi = true; anchor = y }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.abs(y - anchor) >= threshold) {
                    val up = y > anchor
                    swiped = true
                    anchor = y
                    input { scroll(up) }
                }
                MotionEvent.ACTION_UP -> if (!swiped) {
                    val menu = multi
                    queueTap(x, y, menu)
                }
            }
            true
        }
        val container = FrameLayout(this)
        container.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        container.addView(buildHudOverlay(view))
        setContentView(container)
    }

    private fun styleHudPill(tv: TextView, active: Boolean) {
        val stroke = maxOf(1, resources.displayMetrics.density.toInt())
        tv.background = GradientDrawable().apply {
            cornerRadius = 999f
            setColor(if (active) 0xD90284C7.toInt() else 0xC4111827.toInt())
            setStroke(stroke, if (active) 0xFF38BDF8.toInt() else 0xFF334155.toInt())
        }
        tv.setTextColor(if (active) Color.WHITE else 0xFFF1F5F9.toInt())
    }

    private fun buildHudOverlay(surfaceView: SurfaceView): View {
        val dp = { value: Int -> (value * resources.displayMetrics.density).toInt() }
        fun pill(label: String, accent: Int? = null, onClick: () -> Unit): TextView = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            if (accent != null) {
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(0xC4111827.toInt())
                    setStroke(maxOf(1, dp(1)), accent)
                }
                setTextColor(accent)
            } else {
                styleHudPill(this, active = false)
            }
            setOnClickListener { onClick() }
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val toggleBtn = pill("控制") {}
        val actionsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        fun refreshHud() {
            actionsPanel.visibility = if (hudExpanded) View.VISIBLE else View.GONE
            toggleBtn.text = if (hudExpanded) "收起" else "控制"
            styleHudPill(toggleBtn, active = hudExpanded)
        }
        toggleBtn.setOnClickListener { hudExpanded = !hudExpanded; refreshHud() }

        val gap = { View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) } }
        fun addAction(view: View) {
            actionsPanel.addView(view)
            actionsPanel.addView(gap())
        }
        addAction(pill("菜单") { queueTap(surfaceView.width / 2f, surfaceView.height / 2f, menu = true) })
        val skip = pill("快进") {
            val next = !skipping
            skipping = next
            skipButton?.let { styleHudPill(it, active = next) }
            input { key(KeyEvent.KEYCODE_CTRL_LEFT, 0, next, false) }
        }
        skipButton = skip
        addAction(skip)
        addAction(pill("回想") { input { scroll(true) } })
        addAction(pill("退出", accent = 0xFFFCA5A5.toInt()) { finish() })

        bar.addView(actionsPanel)
        bar.addView(toggleBtn)
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            setMargins(dp(12), dp(40), dp(12), dp(12))
        }
        bar.layoutParams = lp
        bar.setOnApplyWindowInsetsListener { v, insets ->
            val cut = insets.displayCutout
            val safeTop = cut?.safeInsetTop ?: 0
            val safeRight = cut?.safeInsetRight ?: 0
            (v.layoutParams as FrameLayout.LayoutParams).setMargins(
                dp(12), dp(40) + safeTop, dp(12) + safeRight, dp(12),
            )
            v.requestLayout()
            insets
        }
        return bar
    }

    private fun fail(message: String) {
        Log.e("KeydroidPlayer", "$engine: $message")
        runOnUiThread {
            if (!isDestroyed && !isFinishing) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private inline fun guarded(action: () -> Unit) {
        if (stopped) return
        try { action() }
        catch (e: Exception) { stopped = true; Log.e("KeydroidPlayer", engine, e); fail(e.toString()) }
        catch (e: LinkageError) { stopped = true; fail(e.toString()) }
    }

    private fun queueTap(x: Float, y: Float, menu: Boolean) = input {
        // Let the VM resolve hover on one tick before it sees the press on the next.
        tapSteps.addLast { hover(x, y) }
        tapSteps.addLast { tap(x, y, menu) }
    }

    private fun debuggableVerify(source: Intent): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
            source.getBooleanExtra("extra_verify_phase1", false)

    // A voice bank read is evidence of a resource request, not proof of audible playback.
    private fun watchVerificationReads() {
        val folders = setOf("savedata", "savedata_rs", "koe")
        root.listFiles()?.filter { it.isDirectory && it.name.lowercase() in folders }?.forEach { dir ->
            val watch = object : FileObserver(dir, FileObserver.CLOSE_NOWRITE) {
                override fun onEvent(event: Int, path: String?) {
                    if (path != null && event and CLOSE_NOWRITE != 0)
                        Log.i("KeydroidVerify", "$engine read=${dir.name}/$path")
                }
            }
            watch.startWatching()
            readWatches.add(watch)
        }
    }

    private fun input(action: () -> Unit) {
        owner.post { if (foreground && available && handle != 0L) guarded(action) }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val code = e.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE ||
            !::owner.isInitialized || (e.action != KeyEvent.ACTION_DOWN && e.action != KeyEvent.ACTION_UP))
            return super.dispatchKeyEvent(e)
        val down = e.action == KeyEvent.ACTION_DOWN
        val unicode = if (down) e.unicodeChar.also { pressedKeys[code] = it }
            else pressedKeys.remove(code) ?: e.unicodeChar
        val repeat = e.repeatCount != 0
        input { key(code, unicode, down, repeat) }
        return true
    }

    private val tick = object : Runnable {
        override fun run() {
            val s = surface ?: return
            if (!foreground || !available || stopped) return
            guarded {
                if (handle == 0L) {
                    require(root.isAbsolute && root.isDirectory) { "Invalid game directory: $root" }
                    if (verifyFrames) watchVerificationReads()
                    NativePlayer.initAndroidContext(applicationContext)
                    open(s, w, h)
                    check(handle != 0L) { "Unable to open $engine at $root" }
                    needsAttach = false
                } else if (needsAttach) {
                    resized(s, w, h, true)
                    needsAttach = false
                }
                if (!foreground || !available) return@guarded
                val now = SystemClock.uptimeMillis()
                val dt = if (previous == 0L) 16 else (now - previous).coerceIn(1, 250).toInt()
                previous = now
                tapSteps.removeFirstOrNull()?.invoke()
                val status = frame(s, dt)
                if (verifyFrames) {
                    frames++
                    if (now - lastReport >= 1000) {
                        Log.i("KeydroidVerify", "$engine completedFrame=$frames status=$status")
                        lastReport = now
                    }
                }
                when (status) {
                    0 -> owner.postAtTime(this, now + 16)
                    1 -> { stopped = true; runOnUiThread { finish() } }
                    else -> error("$engine step returned $status")
                }
            }
        }
    }

    private fun restartClock() {
        owner.removeCallbacks(tick)
        previous = 0
        if (foreground && available && !stopped) owner.post(tick)
    }

    override fun onResume() {
        super.onResume()
        window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
        foreground = true
        owner.post { restartClock() }
    }

    override fun onPause() {
        foreground = false
        val wasSkipping = skipping
        if (wasSkipping) {
            skipping = false
            skipButton?.let { styleHudPill(it, active = false) }
        }
        val held = pressedKeys.toMap()
        pressedKeys.clear()
        owner.post {
            tapSteps.clear()
            guarded {
                if (handle != 0L) {
                    if (wasSkipping) key(KeyEvent.KEYCODE_CTRL_LEFT, 0, false, false)
                    for ((code, unicode) in held) key(code, unicode, false, false)
                }
            }
            restartClock()
        }
        super.onPause()
    }

    override fun onNewIntent(next: Intent) {
        super.onNewIntent(next)
        val changed = listOf("extra_engine", "extra_game_dir", "extra_nls", "extra_font_path")
            .any { intent.getStringExtra(it) != next.getStringExtra(it) } ||
            debuggableVerify(intent) != debuggableVerify(next)
        setIntent(next)
        if (changed) recreate()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {} // Wait for its actual dimensions.

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val next = holder.surface
        available = width > 0 && height > 0 && next.isValid
        owner.post {
            guarded {
                needsAttach = needsAttach || surface == null || surface !== next
                surface = next
                w = width; h = height
                if (available && handle != 0L && !needsAttach) resized(next, w, h, false)
                restartClock()
            }
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        available = false
        // SurfaceHolder requires an in-flight draw to finish before this callback returns.
        waitForOwner { owner.removeCallbacks(tick); tapSteps.clear(); surface = null; previous = 0 }
    }

    private fun waitForOwner(action: () -> Unit) {
        val done = CountDownLatch(1)
        if (owner.post { try { action() } finally { done.countDown() } } &&
            !done.await(1500, TimeUnit.MILLISECONDS)) {
            Log.w("KeydroidPlayer", "$engine: owner thread timed out after 1500ms")
        }
    }

    override fun onDestroy() {
        foreground = false
        waitForOwner {
            stopped = true
            readWatches.forEach { it.stopWatching() }
            owner.removeCallbacks(tick)
            try { if (handle != 0L) close() } finally { handle = 0; thread.quitSafely() }
        }
        super.onDestroy()
    }
}
