package com.padink.tablet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

data class HostCapabilities(
    val screenWidth: Int,
    val screenHeight: Int,
    val hasWindowsInk: Boolean,
    val videoAvailable: Boolean
)

/**
 * High-speed TCP client with TCP_NODELAY matching SuperDisplay USB (127.0.0.1) & Wi-Fi transport.
 */
class SuperDisplayConnection(
    private val onStatus: (connected: Boolean, message: String) -> Unit,
    private val onHostInfo: (HostCapabilities) -> Unit,
    private val onVideoFrame: (Bitmap) -> Unit
) {
    private val running = AtomicBoolean(false)
    private val sendQueue = LinkedBlockingQueue<ByteArray>(512)
    @Volatile private var socket: Socket? = null
    private var ioThread: Thread? = null
    private var writeThread: Thread? = null

    fun connect(host: String, port: Int = PadInkProtocol.DEFAULT_PORT) {
        disconnect()
        running.set(true)

        ioThread = Thread {
            while (running.get()) {
                try {
                    onStatus(false, "Подключение к $host:$port...")
                    val s = Socket()
                    s.tcpNoDelay = true
                    s.connect(InetSocketAddress(host, port), 3000)
                    socket = s
                    onStatus(true, "Подключено ($host)")

                    val outStream = BufferedOutputStream(s.getOutputStream(), 8192)
                    val inStream = DataInputStream(BufferedInputStream(s.getInputStream(), 65536))

                    writeThread = Thread {
                        try {
                            while (running.get() && !s.isClosed) {
                                val pkt = sendQueue.take()
                                outStream.write(pkt)
                                // Drain queued coalesced packets before flushing
                                while (true) {
                                    val next = sendQueue.poll() ?: break
                                    outStream.write(next)
                                }
                                outStream.flush()
                            }
                        } catch (_: Exception) {
                        }
                    }.apply {
                        name = "PadInk-Writer"
                        isDaemon = true
                        start()
                    }

                    val header4 = ByteArray(4)
                    val hostInfoBuf = ByteArray(6)
                    val pongBuf = ByteArray(8)

                    while (running.get() && !s.isClosed) {
                        val ptype = inStream.readByte()
                        when (ptype) {
                            PadInkProtocol.PKT_HOST_INFO -> {
                                inStream.readFully(hostInfoBuf)
                                val bb = ByteBuffer.wrap(hostInfoBuf).order(ByteOrder.LITTLE_ENDIAN)
                                val w = bb.short.toInt() and 0xFFFF
                                val h = bb.short.toInt() and 0xFFFF
                                val ink = bb.get().toInt() != 0
                                val vid = bb.get().toInt() != 0
                                onHostInfo(HostCapabilities(w, h, ink, vid))
                            }
                            PadInkProtocol.PKT_VIDEO_FRAME -> {
                                inStream.readFully(header4)
                                val len = ByteBuffer.wrap(header4).order(ByteOrder.LITTLE_ENDIAN).int
                                if (len in 1..8_000_000) {
                                    val jpeg = ByteArray(len)
                                    inStream.readFully(jpeg)
                                    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, len)
                                    if (bmp != null) {
                                        onVideoFrame(bmp)
                                    }
                                }
                            }
                            PadInkProtocol.PKT_PONG -> {
                                inStream.readFully(pongBuf)
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (running.get()) {
                        onStatus(false, "Ожидание хоста Windows ($host)...")
                        try {
                            Thread.sleep(1500)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                } finally {
                    try {
                        socket?.close()
                    } catch (_: Exception) {
                    }
                    socket = null
                }
            }
        }.apply {
            name = "PadInk-Reader"
            isDaemon = true
            start()
        }
    }

    fun send(packet: ByteArray) {
        if (!running.get()) return
        if (!sendQueue.offer(packet)) {
            sendQueue.poll()
            sendQueue.offer(packet)
        }
    }

    fun disconnect() {
        running.set(false)
        sendQueue.clear()
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        ioThread?.interrupt()
        writeThread?.interrupt()
        ioThread = null
        writeThread = null
    }
}
