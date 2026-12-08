// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.Surface

class RealLivePlayerActivity : PlayerActivity() {
    override val engine = "reallive"
    private var bitmap: Bitmap? = null
    private val bounds = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var button = -1

    override fun open(surface: Surface, w: Int, h: Int) {
        font?.let {
            val path = it.canonicalPath
            require(it.isFile) { "Font not found: $path" }
            if (registeredFont != path) {
                check(registeredFont == null) { "Restart the RealLive process to replace its registered font" }
                check(NativePlayer.addFontFile(path.encodeToByteArray())) { "Cannot register font: $path" }
                registeredFont = path
            }
        }
        handle = NativePlayer.fbOpen(root.absolutePath.encodeToByteArray(), engine.encodeToByteArray(),
            intent.getStringExtra("extra_nls")?.encodeToByteArray())
        check(handle != 0L) { "RealLive could not open $root" }
        NativePlayer.fbTitle(handle)?.let { runOnUiThread { title = it } }
    }

    override fun frame(surface: Surface, dt: Int): Int {
        val status = NativePlayer.fbStep(handle, dt)
        if (button >= 0) { NativePlayer.fbPointerButton(handle, button, false); button = -1 }
        if (status != 0) return status
        val image = NativePlayer.fbRenderToBitmap(handle, bitmap) ?: return 0
        bitmap = image
        val canvas = surface.lockCanvas(null)
        try {
            val scale = minOf(canvas.width.toFloat() / image.width, canvas.height.toFloat() / image.height)
            val x = (canvas.width - image.width * scale) / 2
            val y = (canvas.height - image.height * scale) / 2
            bounds.set(x, y, canvas.width - x, canvas.height - y)
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(image, null, bounds, paint)
        } finally { surface.unlockCanvasAndPost(canvas) }
        return 0
    }

    override fun hover(x: Float, y: Float) {
        val image = bitmap ?: return
        if (!bounds.contains(x, y)) return
        val px = ((x - bounds.left) * image.width / bounds.width()).toInt().coerceIn(0, image.width - 1)
        val py = ((y - bounds.top) * image.height / bounds.height()).toInt().coerceIn(0, image.height - 1)
        NativePlayer.fbPointerMove(handle, px, py)
    }

    override fun tap(x: Float, y: Float, menu: Boolean) {
        if (!bounds.contains(x, y)) return
        if (button >= 0) NativePlayer.fbPointerButton(handle, button, false)
        button = if (menu) 1 else 0
        NativePlayer.fbPointerButton(handle, button, true)
    }
    override fun scroll(up: Boolean) = NativePlayer.fbWheel(handle, up)

    override fun key(code: Int, unicode: Int, down: Boolean, repeat: Boolean) {
        val k = when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> 1
            KeyEvent.KEYCODE_ESCAPE -> 2
            KeyEvent.KEYCODE_SPACE -> 3
            KeyEvent.KEYCODE_DPAD_UP -> 4
            KeyEvent.KEYCODE_DPAD_DOWN -> 5
            KeyEvent.KEYCODE_DPAD_LEFT -> 6
            KeyEvent.KEYCODE_DPAD_RIGHT -> 7
            KeyEvent.KEYCODE_PAGE_UP -> 8
            KeyEvent.KEYCODE_PAGE_DOWN -> 9
            KeyEvent.KEYCODE_MOVE_HOME -> 10
            KeyEvent.KEYCODE_MOVE_END -> 11
            KeyEvent.KEYCODE_DEL -> 12
            KeyEvent.KEYCODE_TAB -> 13
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> 14
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> 15
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 0x101 + code - KeyEvent.KEYCODE_F1
            else -> if (unicode >= 32 && Character.isValidCodePoint(unicode)) 0x10000 + unicode else return
        }
        NativePlayer.fbKey(handle, k, down)
        if (down && unicode >= 32 && Character.isValidCodePoint(unicode))
            NativePlayer.fbText(handle, String(Character.toChars(unicode)).encodeToByteArray())
    }
    override fun close() { NativePlayer.fbClose(handle); bitmap = null }

    companion object { private var registeredFont: String? = null }
}
