package com.padink.tablet

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Compact Binary Wire Protocol v1 matching padink_host.py.
 * Eliminates JSON overhead so Xiaomi Pad 8 Pro's 240Hz stylus stream runs at <3ms latency.
 */
object PadInkProtocol {
    const val DEFAULT_PORT = 19420

    const val PKT_PEN: Byte = 0x01
    const val PKT_HOTKEY: Byte = 0x02
    const val PKT_SCROLL: Byte = 0x03
    const val PKT_STREAM_CTRL: Byte = 0x04
    const val PKT_PING: Byte = 0x05
    const val PKT_PONG: Byte = 0x06
    const val PKT_VIDEO_FRAME: Byte = 0x10
    const val PKT_HOST_INFO: Byte = 0x11

    const val ACTION_HOVER: Byte = 0
    const val ACTION_DOWN: Byte = 1
    const val ACTION_MOVE: Byte = 2
    const val ACTION_UP: Byte = 3
    const val ACTION_HOVER_EXIT: Byte = 4

    const val FLAG_BARREL = 0x01
    const val FLAG_ERASER = 0x02
    const val FLAG_RELATIVE = 0x04

    // Windows Virtual-Key codes for ExpressKeys
    const val VK_CTRL: Byte = 0x11
    const val VK_SHIFT: Byte = 0x10
    const val VK_ALT: Byte = 0x12
    const val VK_SPACE: Byte = 0x20
    const val VK_B: Byte = 0x42
    const val VK_E: Byte = 0x45
    const val VK_Z: Byte = 0x5A
    const val VK_LBRACKET: Byte = 0xDB.toByte()
    const val VK_RBRACKET: Byte = 0xDD.toByte()

    fun encodePenPacket(
        action: Byte,
        x: Float,
        y: Float,
        pressure: Float,
        rotationDeg: Int,
        tiltXDeg: Int,
        tiltYDeg: Int,
        flags: Int,
        buttons: Int
    ): ByteArray {
        val buf = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(PKT_PEN)
        buf.put(action)
        buf.putFloat(x)
        buf.putFloat(y)
        val pressureU16 = (pressure.coerceIn(0f, 1f) * 65535f).roundToInt().coerceIn(0, 65535)
        buf.putShort(pressureU16.toShort())
        buf.putShort((rotationDeg % 360).toShort())
        buf.putShort(tiltXDeg.coerceIn(-90, 90).toShort())
        buf.putShort(tiltYDeg.coerceIn(-90, 90).toShort())
        buf.put(flags.toByte())
        buf.put(buttons.toByte())
        return buf.array()
    }

    fun encodeHotkeyPacket(action: Byte, vkCodes: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(3 + vkCodes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(PKT_HOTKEY)
        buf.put(action)
        buf.put(vkCodes.size.toByte())
        buf.put(vkCodes)
        return buf.array()
    }

    fun encodeScrollPacket(dx: Int, dy: Int): ByteArray {
        val buf = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(PKT_SCROLL)
        buf.putShort(dx.coerceIn(-32767, 32767).toShort())
        buf.putShort(dy.coerceIn(-32767, 32767).toShort())
        return buf.array()
    }

    fun encodeStreamControl(enableVideo: Boolean, targetW: Int, targetH: Int, quality: Int): ByteArray {
        val buf = ByteBuffer.allocate(7).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(PKT_STREAM_CTRL)
        buf.put(if (enableVideo) 1.toByte() else 0.toByte())
        buf.putShort(targetW.coerceIn(320, 2560).toShort())
        buf.putShort(targetH.coerceIn(240, 1600).toShort())
        buf.put(quality.coerceIn(30, 92).toByte())
        return buf.array()
    }

    /**
     * Converts Android MotionEvent AXIS_TILT (radians 0..PI/2) and AXIS_ORIENTATION (-PI..PI)
     * into Windows Ink tiltX / tiltY degrees (-90..+90).
     */
    fun androidTiltToWindows(tiltRad: Float, orientationRad: Float): Pair<Int, Int> {
        if (tiltRad <= 0.001f) return 0 to 0
        val tiltDeg = Math.toDegrees(tiltRad.toDouble())
        val tx = (sin(orientationRad.toDouble()) * tiltDeg).roundToInt().coerceIn(-90, 90)
        val ty = (-cos(orientationRad.toDouble()) * tiltDeg).roundToInt().coerceIn(-90, 90)
        return tx to ty
    }
}
