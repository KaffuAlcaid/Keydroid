// SPDX-License-Identifier: MIT
package moe.keydroid.app

import android.app.AlertDialog
import android.view.KeyEvent
import android.view.Surface
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class SiglusPlayerActivity : PlayerActivity() {
    override val engine = "siglus"
    private var release: (() -> Unit)? = null
    private var dialog: AlertDialog? = null

    override fun open(surface: Surface, w: Int, h: Int) {
        font?.let { installFont(it) }
        handle = NativePlayer.create(surface, w, h, resources.displayMetrics.density.toDouble(),
            root.absolutePath.encodeToByteArray())
        check(handle != 0L) { "Siglus could not open $root; see siglus_rs in logcat" }
        NativePlayer.setMessageboxCallback(handle, this)
    }

    private fun installFont(file: File) {
        val src = file.canonicalFile
        require(src.isFile && src.extension.lowercase() in setOf("ttf", "otf", "ttc")) { "Invalid font: $src" }
        if (listOf("font", "fonts", "dat").any { File(root, it).canonicalFile == src.parentFile }) return
        val dir = File(root, "font")
        check(dir.isDirectory || dir.mkdirs()) { "Cannot create $dir" }
        val dest = File(dir, src.name)
        if (dest.exists()) {
            fun digest(f: File): ByteArray {
                val hash = MessageDigest.getInstance("SHA-256")
                f.inputStream().use { stream ->
                    val buf = ByteArray(16384)
                    while (true) { val n = stream.read(buf); if (n < 0) break; hash.update(buf, 0, n) }
                }
                return hash.digest()
            }
            require(dest.length() == src.length() && digest(src).contentEquals(digest(dest))) {
                "A different game font already exists at $dest"
            }
            return
        }
        val tmp = File.createTempFile("font-", ".tmp", dir)
        try {
            src.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            Files.move(tmp.toPath(), dest.toPath())
        } finally { tmp.delete() }
    }

    override fun resized(surface: Surface, w: Int, h: Int, replacement: Boolean) {
        if (replacement) check(NativePlayer.setSurface(handle, surface, w, h)) { "Siglus rejected replacement surface" }
        else NativePlayer.resize(handle, w, h)
    }

    override fun frame(surface: Surface, dt: Int): Int {
        val status = NativePlayer.step(handle, dt)
        release?.invoke()
        release = null
        return status
    }

    override fun hover(x: Float, y: Float) = NativePlayer.touch(handle, 1, x.toDouble(), y.toDouble())

    override fun tap(x: Float, y: Float, menu: Boolean) {
        release?.invoke()
        if (menu) {
            NativePlayer.keyDown(handle, 0x1b)
            release = { NativePlayer.keyUp(handle, 0x1b) }
        } else {
            NativePlayer.touch(handle, 0, x.toDouble(), y.toDouble())
            release = { NativePlayer.touch(handle, 2, x.toDouble(), y.toDouble()) }
        }
    }

    override fun scroll(up: Boolean) {
        val k = if (up) 0x26 else 0x28
        release?.invoke()
        NativePlayer.keyDown(handle, k)
        release = { NativePlayer.keyUp(handle, k) }
    }

    override fun key(code: Int, unicode: Int, down: Boolean, repeat: Boolean) {
        val k = when (code) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> 0x0d
            KeyEvent.KEYCODE_ESCAPE -> 0x1b
            KeyEvent.KEYCODE_SPACE -> 0x20
            KeyEvent.KEYCODE_DEL -> 8
            KeyEvent.KEYCODE_TAB -> 9
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> 0x11
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> 0x10
            KeyEvent.KEYCODE_DPAD_LEFT -> 0x25
            KeyEvent.KEYCODE_DPAD_UP -> 0x26
            KeyEvent.KEYCODE_DPAD_RIGHT -> 0x27
            KeyEvent.KEYCODE_DPAD_DOWN -> 0x28
            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 0x41 + code - KeyEvent.KEYCODE_A
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> 0x30 + code - KeyEvent.KEYCODE_0
            else -> 0
        }
        if (down) {
            val text = if (unicode >= 32 && Character.isValidCodePoint(unicode))
                String(Character.toChars(unicode)).encodeToByteArray() else null
            NativePlayer.keyEvent(handle, k, text, repeat)
        } else if (k != 0) NativePlayer.keyUp(handle, k)
    }

    // Called on the engine thread during step; deliver the result after that call unwinds.
    fun onMessagebox(request: Long, kind: Int, title: String, message: String) {
        fun answer(value: Int) { owner.post { if (handle != 0L) NativePlayer.submitMessageboxResult(handle, request, value) } }
        val cancel = when (kind) { 1, 2 -> 1; 3 -> 2; else -> 0 }
        runOnUiThread {
            if (isFinishing || isDestroyed) { answer(cancel); return@runOnUiThread }
            val builder = AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton(if (kind == 2 || kind == 3) "Yes" else "OK") { _, _ -> answer(0) }
                .setOnCancelListener { answer(cancel) }
            if (kind in 1..3) builder.setNegativeButton(if (kind == 1) "Cancel" else "No") { _, _ -> answer(1) }
            if (kind == 3) builder.setNeutralButton("Cancel") { _, _ -> answer(2) }
            dialog = builder.show()
        }
    }

    override fun close() = NativePlayer.destroy(handle)
    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }
}
