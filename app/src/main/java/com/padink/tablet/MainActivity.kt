package com.padink.tablet

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var stylusView: StylusSurfaceView
    private lateinit var statusLabel: TextView
    private lateinit var telemetryLabel: TextView
    private lateinit var hostInput: EditText
    private lateinit var videoToggleBtn: Button
    private lateinit var palmToggleBtn: Button
    private lateinit var modeToggleBtn: Button

    private lateinit var connection: SuperDisplayConnection
    private var videoEnabled = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep Xiaomi Pad 8 Pro display awake and run full-bleed immersive mode
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestHighestRefreshRate()
        enableImmersiveFullscreen()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0D10"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Compact Top Studio Strip
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#14171D"))
            setPadding(18, 8, 18, 8)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(50)
            )
        }

        val prefs = getSharedPreferences("padink_prefs", MODE_PRIVATE)
        val savedHost = prefs.getString("host_ip", "127.0.0.1") ?: "127.0.0.1"

        hostInput = EditText(this).apply {
            setText(savedHost)
            hint = "127.0.0.1 (USB) или IP ПК"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#9CA3AF"))
            textSize = 13f
            setSingleLine(true)
            setBackgroundColor(Color.parseColor("#0B0D10"))
            setPadding(16, 6, 16, 6)
            layoutParams = LinearLayout.LayoutParams(dp(190), dp(36)).apply {
                marginEnd = dp(8)
            }
        }

        val btnUsb = makeBarButton("USB-C") {
            hostInput.setText("127.0.0.1")
            prefs.edit().putString("host_ip", "127.0.0.1").apply()
            connection.connect("127.0.0.1")
        }

        val btnConnect = makeBarButton("Подключить", accent = true) {
            val ip = hostInput.text.toString().trim().ifEmpty { "127.0.0.1" }
            prefs.edit().putString("host_ip", ip).apply()
            connection.connect(ip)
        }

        videoToggleBtn = makeBarButton("Экран ПК: ВКЛ") {
            videoEnabled = !videoEnabled
            stylusView.showVideoStream = videoEnabled
            videoToggleBtn.text = if (videoEnabled) "Экран ПК: ВКЛ" else "Планшет (тёмный)"
            sendStreamControl()
            stylusView.invalidate()
        }

        modeToggleBtn = makeBarButton("Планшет 1:1") {
            stylusView.relativeMode = !stylusView.relativeMode
            modeToggleBtn.text = if (stylusView.relativeMode) "Трекпад" else "Планшет 1:1"
        }

        palmToggleBtn = makeBarButton("Только перо") {
            stylusView.palmRejectionEnabled = !stylusView.palmRejectionEnabled
            palmToggleBtn.text = if (stylusView.palmRejectionEnabled) "Только перо" else "Перо + палец"
        }

        statusLabel = TextView(this).apply {
            text = "Не подключено"
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 12f
            setPadding(dp(12), 0, dp(8), 0)
        }

        telemetryLabel = TextView(this).apply {
            text = "Нажим 0% · 0°/0°"
            setTextColor(Color.parseColor("#D1D5DB"))
            textSize = 12f
        }

        topBar.addView(hostInput)
        topBar.addView(btnUsb)
        topBar.addView(btnConnect)
        topBar.addView(videoToggleBtn)
        topBar.addView(modeToggleBtn)
        topBar.addView(palmToggleBtn)
        topBar.addView(statusLabel)
        topBar.addView(telemetryLabel)

        // Main horizontal area: ExpressKeys rail + Stylus Surface
        val workspace = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val rail = buildExpressKeyRail()
        stylusView = StylusSurfaceView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            onTelemetry = { p, tx, ty, _ ->
                runOnUiThread {
                    telemetryLabel.text = "Нажим $p% · $tx°/$ty°"
                }
            }
        }

        workspace.addView(rail)
        workspace.addView(stylusView)
        root.addView(topBar)
        root.addView(workspace)
        setContentView(root)

        connection = SuperDisplayConnection(
            onStatus = { connected, msg ->
                runOnUiThread {
                    statusLabel.text = msg
                    statusLabel.setTextColor(
                        if (connected) Color.parseColor("#22C55E") else Color.parseColor("#F59E0B")
                    )
                    if (connected) {
                        sendStreamControl()
                    }
                }
            },
            onHostInfo = { caps ->
                runOnUiThread {
                    stylusView.setHostAspect(caps.screenWidth, caps.screenHeight)
                    val inkText = if (caps.hasWindowsInk) "Windows Ink" else "Win32"
                    statusLabel.text = "Подключено · $inkText (${caps.screenWidth}x${caps.screenHeight})"
                }
            },
            onVideoFrame = { bmp ->
                stylusView.updateVideoFrame(bmp)
            }
        )
        stylusView.connection = connection
        connection.connect(savedHost)
    }

    private fun sendStreamControl() {
        connection.send(
            PadInkProtocol.encodeStreamControl(
                enableVideo = videoEnabled,
                targetW = 1440,
                targetH = 960,
                quality = 68
            )
        )
    }

    private fun buildExpressKeyRail(): LinearLayout {
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#12151A"))
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(dp(86), LinearLayout.LayoutParams.MATCH_PARENT)
        }

        data class EKey(val title: String, val keys: ByteArray, val holdable: Boolean = false)

        val items = listOf(
            EKey("Отмена\nCtrl+Z", byteArrayOf(PadInkProtocol.VK_CTRL, PadInkProtocol.VK_Z)),
            EKey("Повтор\nCtrl+Sh+Z", byteArrayOf(PadInkProtocol.VK_CTRL, PadInkProtocol.VK_SHIFT, PadInkProtocol.VK_Z)),
            EKey("Кисть\nB", byteArrayOf(PadInkProtocol.VK_B)),
            EKey("Ластик\nE", byteArrayOf(PadInkProtocol.VK_E)),
            EKey("Размер -\n[", byteArrayOf(PadInkProtocol.VK_LBRACKET)),
            EKey("Размер +\n]", byteArrayOf(PadInkProtocol.VK_RBRACKET)),
            EKey("Рука\nSpace", byteArrayOf(PadInkProtocol.VK_SPACE), holdable = true),
            EKey("Пипетка\nAlt", byteArrayOf(PadInkProtocol.VK_ALT), holdable = true)
        )

        for (item in items) {
            val btn = Button(this).apply {
                text = item.title
                textSize = 10.5f
                isAllCaps = false
                setTextColor(Color.parseColor("#F1F3F5"))
                setBackgroundColor(Color.parseColor("#1C2028"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ).apply {
                    bottomMargin = dp(6)
                }
                setOnTouchListener { v, ev ->
                    when (ev.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.setBackgroundColor(Color.parseColor("#FF6900"))
                            val act: Byte = if (item.holdable) 1 else 0
                            connection.send(PadInkProtocol.encodeHotkeyPacket(act, item.keys))
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            v.setBackgroundColor(Color.parseColor("#1C2028"))
                            if (item.holdable) {
                                connection.send(PadInkProtocol.encodeHotkeyPacket(2, item.keys))
                            }
                            true
                        }
                        else -> false
                    }
                }
            }
            rail.addView(btn)
        }
        return rail
    }

    private fun makeBarButton(label: String, accent: Boolean = false, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor(if (accent) "#FF6900" else "#232833"))
            setPadding(dp(12), 0, dp(12), 0)
            minWidth = 0
            minimumWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(36)
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun requestHighestRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val modes = display?.supportedModes ?: return
            val best = modes.maxByOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            lp.preferredDisplayModeId = best.modeId
            window.attributes = lp
        }
    }

    private fun enableImmersiveFullscreen() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onDestroy() {
        connection.disconnect()
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
