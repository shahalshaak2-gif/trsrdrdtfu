package com.wincontroller.ets2

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import org.json.JSONObject
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : AppCompatActivity(), SensorEventListener {

    private val executor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private var activeProfile = "ets2"
    private var gtaVehicleMode = "foot"
    private var lastGtaVehicle = "car"
    private var fifaEditMode = false
    private var gtaStickEditMode = false
    private var fifaBtnScale = 1.0f
    private var stickScale = 1.0f
    private var fifaXboxMode = true
    private var crashFoulRumble = true
    private var vibrationIntensity = 85
    private var activeTheme = "crimson"
    private var lastRumbleTime = 0L
    private var prevSpeedKmh = 0f
    private var fifaSprintHeld = false
    private var fifaJockeyHeld = false

    private var connMode = "wifi"
    private var deviceSlot = 1
    private var deviceUid = "0001"
    private var tiltEnabled = false
    private var hapticEnabled = true
    private var pcIp = "192.168.1.15"
    private var pcPin = ""

    private var usbSocket: Socket? = null
    private var usbOut: OutputStream? = null
    private var udpSocket: DatagramSocket? = null
    private var btSocket: BluetoothSocket? = null
    private var btOut: OutputStream? = null

    private lateinit var sensorManager: SensorManager
    private lateinit var mainContent: View
    private lateinit var tvStatus: TextView
    private lateinit var btnTilt: Button
    private lateinit var btnSlot: Button
    private lateinit var btnGameEts2: Button
    private lateinit var btnGameFifa: Button
    private lateinit var btnGameGta: Button

    // 3 Game Screens
    private lateinit var layoutEts2: View
    private lateinit var layoutFifa: View
    private lateinit var layoutGta: View

    // Overlays (Connection UI + Settings Menu)
    private lateinit var panelConnection: View
    private lateinit var panelSettings: View
    private lateinit var tvConnHeader: TextView
    private lateinit var tvSetHeader: TextView
    private lateinit var etConnIp: EditText
    private lateinit var etConnPin: EditText

    // ETS2 Views
    private lateinit var steeringWheel: SteeringWheelView
    private lateinit var dashCluster: DashboardClusterView
    private lateinit var ets2LookPad: TouchMovePadView
    private lateinit var gasPedal: PedalView
    private lateinit var brakePedal: PedalView

    // FIFA 22 Views + Adjustable Buttons & Stick
    private lateinit var fifaStick: VirtualStickView
    private lateinit var fifaLookPad: TouchMovePadView
    private lateinit var tvFifaHint: TextView
    private lateinit var btnFcEditHud: Button
    private lateinit var btnFcStickUp: Button
    private lateinit var btnFcStickDown: Button
    private lateinit var btnFcSizeUp: Button
    private lateinit var btnFcSizeDown: Button
    private lateinit var btnFcResetHud: Button
    private lateinit var fifaAdjustableBtns: List<Pair<String, Button>>

    // GTA V Dynamic Views
    private lateinit var tvGtaMode: TextView
    private lateinit var btnGtaFoot: Button
    private lateinit var btnGtaCar: Button
    private lateinit var btnGtaBike: Button
    private lateinit var btnGtaHeli: Button
    private lateinit var btnGtaEditStick: Button
    private lateinit var btnGtaEnterExit: Button
    private lateinit var gtaStick: VirtualStickView
    private lateinit var gtaWheel: SteeringWheelView
    private lateinit var gtaCluster: DashboardClusterView
    private lateinit var gtaLookPad: TouchMovePadView
    private lateinit var gtaRightFoot: View
    private lateinit var gtaRightDrive: View
    private lateinit var gtaRightHeli: View
    private lateinit var gtaGasPedal: PedalView
    private lateinit var gtaBrakePedal: PedalView

    private var lastTiltSent = 0f
    private var currentGas = 0f
    private var currentBrake = 0f
    private var gearIndex = 0
    private var tickCount = 0

    private val dashTicker = object : Runnable {
        override fun run() {
            tickCount++
            val activeCluster = if (activeProfile == "gta5") gtaCluster else dashCluster
            val beforeSpeed = activeCluster.speedKmh
            if (activeCluster.engineOn && !activeCluster.parkingBrake) {
                if (currentGas > 0.05f) {
                    activeCluster.speedKmh = (activeCluster.speedKmh + currentGas * 1.8f).coerceAtMost(140f)
                    activeCluster.rpmRatio = (0.20f + currentGas * 0.76f).coerceIn(0.15f, 0.96f)
                } else if (currentBrake > 0.05f) {
                    activeCluster.speedKmh = (activeCluster.speedKmh - currentBrake * 3.4f).coerceAtLeast(0f)
                    activeCluster.rpmRatio = 0.14f
                } else {
                    activeCluster.speedKmh = (activeCluster.speedKmh - 0.4f).coerceAtLeast(0f)
                    activeCluster.rpmRatio = (0.14f + (activeCluster.speedKmh / 200f)).coerceAtMost(0.45f)
                }
            } else {
                activeCluster.speedKmh = (activeCluster.speedKmh - 2.4f).coerceAtLeast(0f)
                activeCluster.rpmRatio = if (activeCluster.engineOn) 0.14f else 0f
            }

            // Detect heavy crash / high-speed slam impact in ETS2 & GTA V driving modes
            val isDriving = (activeProfile == "ets2") || (activeProfile == "gta5" && (gtaVehicleMode == "car" || gtaVehicleMode == "bike"))
            if (isDriving && beforeSpeed > 52f && (currentBrake > 0.85f || activeCluster.parkingBrake)) {
                val drop = beforeSpeed - activeCluster.speedKmh
                if (drop >= 2.2f) {
                    triggerRumble("crash")
                }
            }
            prevSpeedKmh = activeCluster.speedKmh

            if (tickCount % 12 == 0) {
                dashCluster.blinkPhase = !dashCluster.blinkPhase
            }
            if (activeProfile == "ets2") {
                dashCluster.invalidate()
            } else if (activeProfile == "gta5" && gtaVehicleMode != "foot") {
                gtaCluster.invalidate()
            }
            uiHandler.postDelayed(this, 32L)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        mainContent = findViewById(R.id.mainContent)
        tvStatus = findViewById(R.id.tvStatus)
        btnTilt = findViewById(R.id.btnTilt)
        btnSlot = findViewById(R.id.btnSlot)
        btnGameEts2 = findViewById(R.id.btnGameEts2)
        btnGameFifa = findViewById(R.id.btnGameFifa)
        btnGameGta = findViewById(R.id.btnGameGta)

        layoutEts2 = findViewById(R.id.layoutEts2)
        layoutFifa = findViewById(R.id.layoutFifa)
        layoutGta = findViewById(R.id.layoutGta)

        panelConnection = findViewById(R.id.panelConnection)
        panelSettings = findViewById(R.id.panelSettings)
        tvConnHeader = findViewById(R.id.tvConnHeader)
        tvSetHeader = findViewById(R.id.tvSetHeader)
        etConnIp = findViewById(R.id.etConnIp)
        etConnPin = findViewById(R.id.etConnPin)

        steeringWheel = findViewById(R.id.steeringWheel)
        dashCluster = findViewById(R.id.dashCluster)
        ets2LookPad = findViewById(R.id.ets2LookPad)
        gasPedal = findViewById(R.id.gasPedal)
        brakePedal = findViewById(R.id.brakePedal)

        fifaStick = findViewById(R.id.fifaStick)
        fifaLookPad = findViewById(R.id.fifaLookPad)
        tvFifaHint = findViewById(R.id.tvFifaHint)
        btnFcEditHud = findViewById(R.id.btnFcEditHud)
        btnFcStickUp = findViewById(R.id.btnFcStickUp)
        btnFcStickDown = findViewById(R.id.btnFcStickDown)
        btnFcSizeUp = findViewById(R.id.btnFcSizeUp)
        btnFcSizeDown = findViewById(R.id.btnFcSizeDown)
        btnFcResetHud = findViewById(R.id.btnFcResetHud)
        fifaAdjustableBtns = listOf(
            "pass" to findViewById(R.id.btnFcPass),
            "shoot" to findViewById(R.id.btnFcShoot),
            "through" to findViewById(R.id.btnFcThrough),
            "lob" to findViewById(R.id.btnFcLob),
            "sprint" to findViewById(R.id.btnFcSprint)
        )

        tvGtaMode = findViewById(R.id.tvGtaMode)
        btnGtaFoot = findViewById(R.id.btnGtaFoot)
        btnGtaCar = findViewById(R.id.btnGtaCar)
        btnGtaBike = findViewById(R.id.btnGtaBike)
        btnGtaHeli = findViewById(R.id.btnGtaHeli)
        btnGtaEditStick = findViewById(R.id.btnGtaEditStick)
        btnGtaEnterExit = findViewById(R.id.btnGtaEnterExit)
        gtaStick = findViewById(R.id.gtaStick)
        gtaWheel = findViewById(R.id.gtaWheel)
        gtaCluster = findViewById(R.id.gtaCluster)
        gtaLookPad = findViewById(R.id.gtaLookPad)
        gtaRightFoot = findViewById(R.id.gtaRightFoot)
        gtaRightDrive = findViewById(R.id.gtaRightDrive)
        gtaRightHeli = findViewById(R.id.gtaRightHeli)
        gtaGasPedal = findViewById(R.id.gtaGasPedal)
        gtaBrakePedal = findViewById(R.id.gtaBrakePedal)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager

        val prefs = getSharedPreferences("ets2_pad", MODE_PRIVATE)
        pcIp = prefs.getString("ip", "192.168.1.15") ?: "192.168.1.15"
        pcPin = prefs.getString("pin", "") ?: ""
        deviceSlot = prefs.getInt("slot", 1).coerceIn(1, 4)
        deviceUid = prefs.getString("uid", null) ?: UUID.randomUUID().toString().substring(0, 4).uppercase().also {
            prefs.edit().putString("uid", it).apply()
        }
        btnSlot.text = "P$deviceSlot"
        updateStatusLabel("Wi-Fi: $pcIp")
        udpSocket = try { DatagramSocket() } catch (_: Exception) { null }

        // Smooth Dock Hover Magnification Wave across dock & control rows
        listOf(
            R.id.gameDockRow, R.id.actionDockRow, R.id.leftStalkRow, R.id.rightTopRow,
            R.id.consoleRow1, R.id.consoleRow2, R.id.consoleRow3, R.id.consoleRow4,
            R.id.fcTacticsRow, R.id.fcModRow1, R.id.fcModRow2,
            R.id.gtaVehicleDock, R.id.gtaRow1, R.id.gtaRow2, R.id.gtaRow3
        ).forEach { id ->
            DockWaveHelper.attachRow(findViewById<ViewGroup>(id), maxScale = 1.15f, liftDp = 5f, pushDp = 7f)
        }

        listOf(
            btnGameEts2, btnGameFifa, btnGameGta, btnSlot, btnTilt,
            findViewById<Button>(R.id.btnScanQr), findViewById<Button>(R.id.btnSetup),
            findViewById<Button>(R.id.btnSettings), findViewById<Button>(R.id.btnPause)
        ).forEach { DockWaveHelper.attachBounce(it) }

        // Top Bar Actions
        btnGameEts2.setOnClickListener { switchGameProfile("ets2", true) }
        btnGameFifa.setOnClickListener { switchGameProfile("fifa22", true) }
        btnGameGta.setOnClickListener { switchGameProfile("gta5", true) }
        findViewById<Button>(R.id.btnScanQr).setOnClickListener { launchWifiQrScanner() }
        findViewById<Button>(R.id.btnSetup).setOnClickListener { openConnectionUi() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener { openSettingsUi() }
        findViewById<Button>(R.id.btnPause).setOnClickListener { sendPacket(JSONObject().put("cmd", "tap").put("name", "pause")) }

        btnSlot.setOnClickListener {
            deviceSlot = if (deviceSlot >= 4) 1 else deviceSlot + 1
            prefs.edit().putInt("slot", deviceSlot).apply()
            btnSlot.text = "P$deviceSlot"
            updateStatusLabel(connMode.uppercase())
            sendPacket(JSONObject().put("cmd", "hello"))
            Toast.makeText(this, "Player Slot: ${currentDeviceId()}", Toast.LENGTH_SHORT).show()
        }

        btnTilt.setOnClickListener {
            tiltEnabled = !tiltEnabled
            btnTilt.text = if (tiltEnabled) "Tilt: ON" else "Tilt: OFF"
            if (!tiltEnabled) {
                steeringWheel.setExternalSteer(0f)
                gtaWheel.setExternalSteer(0f)
                sendPacket(JSONObject().put("cmd", "steer").put("value", 0.0))
            }
        }

        setupConnectionUi()
        setupSettingsUi()
        setupEts2Controls()
        setupFifaControls()
        setupGtaControls()

        applyUserTheme(activeTheme, false)
        switchGameProfile("ets2", false)
    }

    // -----------------------------------------------------------------------
    // Real Vibration Engine (Vehicle Crashes & FIFA 22 Fouls)
    // -----------------------------------------------------------------------
    @Suppress("DEPRECATION")
    private fun triggerRumble(kind: String, force: Boolean = false) {
        if (!force && (!crashFoulRumble || vibrationIntensity <= 0)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastRumbleTime < 750L) return
        lastRumbleTime = now

        val amp = ((vibrationIntensity.coerceIn(10, 100) / 100f) * 255f).toInt().coerceIn(25, 255)
        val timings = when (kind) {
            "crash" -> longArrayOf(0, 95, 40, 150, 35, 85)
            "foul" -> longArrayOf(0, 75, 45, 130)
            else -> longArrayOf(0, 40)
        }
        val amplitudes = when (kind) {
            "crash" -> intArrayOf(0, amp, 0, amp, 0, (amp * 0.7f).toInt().coerceAtLeast(20))
            "foul" -> intArrayOf(0, (amp * 0.8f).toInt().coerceAtLeast(20), 0, amp)
            else -> intArrayOf(0, (amp * 0.6f).toInt().coerceAtLeast(20))
        }

        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
            } else {
                vibrator.vibrate(timings, -1)
            }
        } catch (_: Exception) {
        }
    }

    // -----------------------------------------------------------------------
    // Customizable UI Theme Engine (Crimson / Cyan / Emerald / Royal Gold)
    // -----------------------------------------------------------------------
    private fun themeColors(theme: String): Triple<Int, Int, Int> {
        return when (theme) {
            "cyan" -> Triple(Color.parseColor("#0EA5E9"), Color.parseColor("#7DD3FC"), Color.parseColor("#06131F"))
            "emerald" -> Triple(Color.parseColor("#10B981"), Color.parseColor("#6EE7B7"), Color.parseColor("#051710"))
            "gold" -> Triple(Color.parseColor("#F59E0B"), Color.parseColor("#FCD34D"), Color.parseColor("#171105"))
            else -> Triple(Color.parseColor("#EF4444"), Color.parseColor("#FCA5A5"), Color.parseColor("#140609"))
        }
    }

    private fun makeAccentPill(accent: Int): GradientDrawable {
        val d = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(accent, Color.argb(220, Color.red(accent) / 2, Color.green(accent) / 2, Color.blue(accent) / 2))
        )
        d.cornerRadius = 18f
        d.setStroke(2, Color.argb(190, 255, 255, 255))
        return d
    }

    private fun applyUserTheme(theme: String, showToast: Boolean) {
        activeTheme = theme
        getSharedPreferences("ets2_pad", MODE_PRIVATE).edit().putString("ui_theme", theme).apply()
        val (accent, soft, bgDark) = themeColors(theme)

        findViewById<View>(R.id.rootGlassBg).setBackgroundColor(bgDark)
        tvStatus.setTextColor(soft)
        btnSlot.setTextColor(accent)
        tvConnHeader.setTextColor(accent)
        tvSetHeader.setTextColor(accent)
        tvFifaHint.setTextColor(soft)
        tvGtaMode.setTextColor(accent)

        steeringWheel.accentColor = accent
        dashCluster.accentColor = accent
        ets2LookPad.accentColor = accent
        fifaStick.accentColor = accent
        fifaLookPad.accentColor = accent
        gtaStick.accentColor = accent
        gtaWheel.accentColor = accent
        gtaCluster.accentColor = accent
        gtaLookPad.accentColor = accent

        // Highlight active accent buttons
        listOf(
            R.id.btnScanQr, R.id.btnSetup, R.id.btnFcEditHud, R.id.btnGtaEnterExit,
            R.id.btnSetClose, R.id.btnSetTestRumble, R.id.btnConnQr, R.id.btnConnWifiApply
        ).forEach { id ->
            findViewById<Button>(id).background = makeAccentPill(accent)
        }

        // Highlight active theme selector pill
        val themeBtns = mapOf(
            "crimson" to findViewById<Button>(R.id.btnThemeCrimson),
            "cyan" to findViewById<Button>(R.id.btnThemeCyan),
            "emerald" to findViewById<Button>(R.id.btnThemeEmerald),
            "gold" to findViewById<Button>(R.id.btnThemeGold)
        )
        for ((key, btn) in themeBtns) {
            if (key == theme) {
                btn.background = makeAccentPill(accent)
                btn.setTextColor(Color.WHITE)
            } else {
                btn.setBackgroundResource(R.drawable.bg_glass_btn)
            }
        }

        // Re-apply active game & GTA mode pill accents
        switchGameProfile(activeProfile, false)
        setGtaVehicleMode(gtaVehicleMode, false)
        if (showToast) {
            Toast.makeText(this, "Theme applied: ${theme.uppercase()}", Toast.LENGTH_SHORT).show()
        }
    }

    // -----------------------------------------------------------------------
    // Dedicated Liquid Glass Connection Hub (Single QR for All Devices)
    // -----------------------------------------------------------------------
    private fun selectConnTab(tab: String) {
        val (accent, _, _) = themeColors(activeTheme)
        val tabWifi = findViewById<Button>(R.id.tabConnWifi)
        val tabUsb = findViewById<Button>(R.id.tabConnUsb)
        val tabBt = findViewById<Button>(R.id.tabConnBt)
        val bodyWifi = findViewById<View>(R.id.connTabWifiBody)
        val bodyUsb = findViewById<View>(R.id.connTabUsbBody)
        val bodyBt = findViewById<View>(R.id.connTabBtBody)

        if (tab == "wifi") tabWifi.background = makeAccentPill(accent) else tabWifi.setBackgroundResource(R.drawable.bg_glass_btn)
        if (tab == "usb") tabUsb.background = makeAccentPill(accent) else tabUsb.setBackgroundResource(R.drawable.bg_glass_btn)
        if (tab == "bt") tabBt.background = makeAccentPill(accent) else tabBt.setBackgroundResource(R.drawable.bg_glass_btn)

        bodyWifi.visibility = if (tab == "wifi") View.VISIBLE else View.GONE
        bodyUsb.visibility = if (tab == "usb") View.VISIBLE else View.GONE
        bodyBt.visibility = if (tab == "bt") View.VISIBLE else View.GONE
    }

    private fun setupConnectionUi() {
        findViewById<Button>(R.id.btnConnClose).setOnClickListener { panelConnection.visibility = View.GONE }
        findViewById<Button>(R.id.tabConnWifi).setOnClickListener { selectConnTab("wifi") }
        findViewById<Button>(R.id.tabConnUsb).setOnClickListener { selectConnTab("usb") }
        findViewById<Button>(R.id.tabConnBt).setOnClickListener { selectConnTab("bt") }

        findViewById<Button>(R.id.btnConnQr).setOnClickListener {
            panelConnection.visibility = View.GONE
            launchWifiQrScanner()
        }
        findViewById<Button>(R.id.btnConnUsb).setOnClickListener {
            panelConnection.visibility = View.GONE
            connectUsb()
        }
        findViewById<Button>(R.id.btnConnBt).setOnClickListener {
            panelConnection.visibility = View.GONE
            pickBluetoothDevice()
        }
        findViewById<Button>(R.id.btnConnWifiApply).setOnClickListener {
            pcIp = etConnIp.text.toString().trim().ifEmpty { pcIp }
            pcPin = etConnPin.text.toString().trim()
            getSharedPreferences("ets2_pad", MODE_PRIVATE).edit()
                .putString("ip", pcIp)
                .putString("pin", pcPin)
                .apply()
            connMode = "wifi"
            updateStatusLabel("Wi-Fi: $pcIp")
            sendPacket(JSONObject().put("cmd", "hello"))
            sendPacket(JSONObject().put("cmd", "profile").put("value", activeProfile))
            panelConnection.visibility = View.GONE
            Toast.makeText(this, "Connected as ${currentDeviceId()} -> $pcIp", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openConnectionUi() {
        tvConnHeader.text = "CONNECTION HUB  •  ${currentDeviceId()}"
        findViewById<TextView>(R.id.tvConnSub).text = "Active: ${tvStatus.text} • Same QR works for P1–P4"
        etConnIp.setText(pcIp)
        etConnPin.setText(pcPin)
        selectConnTab(connMode)
        animateViewIn(panelConnection)
    }

    // -----------------------------------------------------------------------
    // Expanded User-Friendly Settings Menu
    // -----------------------------------------------------------------------
    private fun setupSettingsUi() {
        val prefs = getSharedPreferences("ets2_pad", MODE_PRIVATE)
        val tvStickSize = findViewById<TextView>(R.id.tvSetStickSize)
        val sbStickSize = findViewById<SeekBar>(R.id.sbStickSize)
        val tvLookSens = findViewById<TextView>(R.id.tvSetLookSens)
        val sbLookSens = findViewById<SeekBar>(R.id.sbLookSens)
        val tvVib = findViewById<TextView>(R.id.tvSetVib)
        val sbVib = findViewById<SeekBar>(R.id.sbVibIntensity)
        val tvSteer = findViewById<TextView>(R.id.tvSetSteer)
        val sbSteer = findViewById<SeekBar>(R.id.sbSteerSens)
        val tvDz = findViewById<TextView>(R.id.tvSetDeadzone)
        val sbDz = findViewById<SeekBar>(R.id.sbDeadzone)
        val tvOp = findViewById<TextView>(R.id.tvSetOpacity)
        val sbOp = findViewById<SeekBar>(R.id.sbOpacity)

        val swFifaXbox = findViewById<Switch>(R.id.swFifaXbox)
        val swCrashRumble = findViewById<Switch>(R.id.swCrashRumble)
        val swHaptic = findViewById<Switch>(R.id.swHaptic)
        val swKeepAwake = findViewById<Switch>(R.id.swKeepAwake)
        val swAutoCenter = findViewById<Switch>(R.id.swAutoCenter)
        val swAnim = findViewById<Switch>(R.id.swAnimations)

        // Load saved preferences
        activeTheme = prefs.getString("ui_theme", "crimson") ?: "crimson"
        val savedStickPct = prefs.getInt("set_stick_pct", 35)
        val savedLook = prefs.getInt("set_look", 50)
        vibrationIntensity = prefs.getInt("set_vib", 85)
        val savedSteer = prefs.getInt("set_steer", 50)
        val savedDz = prefs.getInt("set_dz", 8)
        val savedOp = prefs.getInt("set_op", 45)
        fifaXboxMode = prefs.getBoolean("set_fifa_xbox", true)
        crashFoulRumble = prefs.getBoolean("set_crash_rumble", true)
        hapticEnabled = prefs.getBoolean("set_haptic", true)
        val savedAwake = prefs.getBoolean("set_awake", true)
        val savedCenter = prefs.getBoolean("set_center", true)
        val savedAnim = prefs.getBoolean("set_anim", true)

        sbStickSize.progress = savedStickPct
        sbLookSens.progress = savedLook
        sbVib.progress = vibrationIntensity
        sbSteer.progress = savedSteer
        sbDz.progress = savedDz
        sbOp.progress = savedOp
        swFifaXbox.isChecked = fifaXboxMode
        swCrashRumble.isChecked = crashFoulRumble
        swHaptic.isChecked = hapticEnabled
        swKeepAwake.isChecked = savedAwake
        swAutoCenter.isChecked = savedCenter
        swAnim.isChecked = savedAnim

        fun applySettings() {
            stickScale = (0.65f + (sbStickSize.progress / 100f)).coerceIn(0.65f, 1.35f)
            fifaStick.stickScale = stickScale
            gtaStick.stickScale = stickScale
            tvStickSize.text = "Analog Stick Size: ${(stickScale * 100).toInt()}%"

            val lookSens = 0.5f + (sbLookSens.progress / 100f)
            ets2LookPad.sensitivity = lookSens
            fifaLookPad.sensitivity = lookSens
            gtaLookPad.sensitivity = lookSens
            tvLookSens.text = "Screen Move Pad Sensitivity: ${(lookSens * 100).toInt()}%"

            vibrationIntensity = sbVib.progress
            tvVib.text = "Crash & Foul Vibration Intensity: $vibrationIntensity%"

            val sens = 0.5f + (sbSteer.progress / 100f)
            steeringWheel.sensitivity = sens
            gtaWheel.sensitivity = sens
            tvSteer.text = "Steering Sensitivity: ${(sens * 100).toInt()}%"

            val dz = sbDz.progress / 100f
            fifaStick.deadzone = dz
            gtaStick.deadzone = dz
            tvDz.text = "Stick Deadzone: ${sbDz.progress}%"

            val op = 0.50f + (sbOp.progress / 100f)
            mainContent.alpha = op.coerceIn(0.55f, 1.0f)
            tvOp.text = "Glass Panel Opacity: ${(op * 100).toInt()}%"

            fifaXboxMode = swFifaXbox.isChecked
            crashFoulRumble = swCrashRumble.isChecked
            hapticEnabled = swHaptic.isChecked
            steeringWheel.hapticEnabled = hapticEnabled
            gtaWheel.hapticEnabled = hapticEnabled
            steeringWheel.autoCenter = swAutoCenter.isChecked
            gtaWheel.autoCenter = swAutoCenter.isChecked
            DockWaveHelper.animationsEnabled = swAnim.isChecked

            if (swKeepAwake.isChecked) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            if (!fifaEditMode) {
                tvFifaHint.text = if (fifaXboxMode) "FIFA 22 • XBOX 360 / STEAM CONTROLLER" else "FIFA 22 • KEYBOARD MODE"
            }

            prefs.edit()
                .putInt("set_stick_pct", sbStickSize.progress)
                .putInt("set_look", sbLookSens.progress)
                .putInt("set_vib", vibrationIntensity)
                .putInt("set_steer", sbSteer.progress)
                .putInt("set_dz", sbDz.progress)
                .putInt("set_op", sbOp.progress)
                .putBoolean("set_fifa_xbox", fifaXboxMode)
                .putBoolean("set_crash_rumble", crashFoulRumble)
                .putBoolean("set_haptic", hapticEnabled)
                .putBoolean("set_awake", swKeepAwake.isChecked)
                .putBoolean("set_center", swAutoCenter.isChecked)
                .putBoolean("set_anim", swAnim.isChecked)
                .apply()
        }
        applySettings()

        val seekListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { applySettings() }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        }
        sbStickSize.setOnSeekBarChangeListener(seekListener)
        sbLookSens.setOnSeekBarChangeListener(seekListener)
        sbVib.setOnSeekBarChangeListener(seekListener)
        sbSteer.setOnSeekBarChangeListener(seekListener)
        sbDz.setOnSeekBarChangeListener(seekListener)
        sbOp.setOnSeekBarChangeListener(seekListener)

        swFifaXbox.setOnCheckedChangeListener { _, checked ->
            applySettings()
            sendPacket(JSONObject().put("cmd", "mode").put("value", if (checked) "xbox360" else "keyboard"))
        }
        swCrashRumble.setOnCheckedChangeListener { _, _ -> applySettings() }
        swHaptic.setOnCheckedChangeListener { _, _ -> applySettings() }
        swKeepAwake.setOnCheckedChangeListener { _, _ -> applySettings() }
        swAutoCenter.setOnCheckedChangeListener { _, _ -> applySettings() }
        swAnim.setOnCheckedChangeListener { _, _ -> applySettings() }

        findViewById<Button>(R.id.btnThemeCrimson).setOnClickListener { applyUserTheme("crimson", true) }
        findViewById<Button>(R.id.btnThemeCyan).setOnClickListener { applyUserTheme("cyan", true) }
        findViewById<Button>(R.id.btnThemeEmerald).setOnClickListener { applyUserTheme("emerald", true) }
        findViewById<Button>(R.id.btnThemeGold).setOnClickListener { applyUserTheme("gold", true) }

        findViewById<Button>(R.id.btnSetTestRumble).setOnClickListener {
            triggerRumble("crash", force = true)
            Toast.makeText(this, "Testing Crash / Foul Rumble!", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnSetResetFifa).setOnClickListener {
            resetAllHudLayouts()
            sbStickSize.progress = 35
            Toast.makeText(this, "All buttons & stick positions reset", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnSetClose).setOnClickListener { panelSettings.visibility = View.GONE }
    }

    private fun openSettingsUi() {
        animateViewIn(panelSettings)
    }

    private fun setupEts2Controls() {
        dashCluster.modeBadge = "ETS2 CAB"
        ets2LookPad.label = "SWIPE: CAB LOOK / MOUSE"
        ets2LookPad.onMoveDelta = { dx, dy ->
            sendPacket(JSONObject().put("cmd", "mouse_move").put("dx", dx.toDouble()).put("dy", dy.toDouble()))
        }
        ets2LookPad.onTap = {
            sendPacket(JSONObject().put("cmd", "tap").put("name", "cam_cabin"))
        }

        gasPedal.isGas = true
        gasPedal.label = "GAS"
        brakePedal.isGas = false
        brakePedal.label = "BRAKE"

        steeringWheel.onSteer = { v -> sendPacket(JSONObject().put("cmd", "steer").put("value", v.toDouble())) }
        steeringWheel.onHorn = { down -> sendPacket(JSONObject().put("cmd", "btn").put("name", "horn").put("down", down)) }

        gasPedal.onPedal = { v ->
            currentGas = v
            if (gearIndex == 0 && v > 0.1f) {
                gearIndex = 1
                updateGearLabel()
            }
            sendPacket(JSONObject().put("cmd", "pedal").put("which", "gas").put("value", v.toDouble()))
        }
        brakePedal.onPedal = { v ->
            currentBrake = v
            sendPacket(JSONObject().put("cmd", "pedal").put("which", "brake").put("value", v.toDouble()))
        }

        bindHold(R.id.btnAirHorn, "airhorn")
        bindHold(R.id.btnRetarder, "eng_brake")
        bindTap(R.id.btnEngine, "engine") { dashCluster.engineOn = !dashCluster.engineOn }
        bindTap(R.id.btnHandbrake, "handbrake") {
            dashCluster.parkingBrake = !dashCluster.parkingBrake
            if (dashCluster.parkingBrake && dashCluster.speedKmh > 45f) triggerRumble("crash")
        }
        bindTap(R.id.btnCruise, "cruise") { dashCluster.cruiseOn = !dashCluster.cruiseOn }
        bindTap(R.id.btnLights, "lights") { dashCluster.lightsOn = !dashCluster.lightsOn }
        bindTap(R.id.btnHiBeam, "highbeam") { dashCluster.highBeamOn = !dashCluster.highBeamOn }
        bindTap(R.id.btnWipers, "wipers")
        bindTap(R.id.btnTrailer, "trailer")
        bindTap(R.id.btnCam1, "cam_cabin")
        bindTap(R.id.btnCam2, "cam_chase")
        bindTap(R.id.btnMap, "map")
        bindTap(R.id.btnBlinkL, "blinker_left") {
            dashCluster.leftBlinker = !dashCluster.leftBlinker
            if (dashCluster.leftBlinker) dashCluster.rightBlinker = false
        }
        bindTap(R.id.btnBlinkR, "blinker_right") {
            dashCluster.rightBlinker = !dashCluster.rightBlinker
            if (dashCluster.rightBlinker) dashCluster.leftBlinker = false
        }
        bindTap(R.id.btnHazard, "hazards") {
            val both = !(dashCluster.leftBlinker && dashCluster.rightBlinker)
            dashCluster.leftBlinker = both
            dashCluster.rightBlinker = both
        }
        bindTap(R.id.btnGearUp, "shift_up") {
            gearIndex = (gearIndex + 1).coerceAtMost(12)
            updateGearLabel()
        }
        bindTap(R.id.btnGearDown, "shift_down") {
            gearIndex = (gearIndex - 1).coerceAtLeast(-1)
            updateGearLabel()
        }
    }

    // -----------------------------------------------------------------------
    // FIFA 22 (Xbox 360 / Steam + FC Mobile + Adjustable Stick & Buttons)
    // -----------------------------------------------------------------------
    @SuppressLint("ClickableViewAccessibility")
    private fun setupFifaControls() {
        val prefs = getSharedPreferences("ets2_pad", MODE_PRIVATE)
        fifaStick.label = "MOVE"
        fifaStick.translationX = prefs.getFloat("fc_stick_tx", 0f)
        fifaStick.translationY = prefs.getFloat("fc_stick_ty", 0f)
        fifaStick.stickScale = stickScale
        fifaStick.onMove = { x, y ->
            sendPacket(JSONObject().put("cmd", "stick").put("x", x.toDouble()).put("y", y.toDouble()))
        }
        fifaStick.onPositionChanged = { tx, ty ->
            prefs.edit().putFloat("fc_stick_tx", tx).putFloat("fc_stick_ty", ty).apply()
        }

        fifaLookPad.label = "SWIPE: CAMERA / RIGHT STICK"
        fifaLookPad.onMoveDelta = { dx, dy ->
            sendPacket(JSONObject().put("cmd", "mouse_move").put("dx", dx.toDouble()).put("dy", dy.toDouble()))
        }
        fifaLookPad.onTap = {
            sendPacket(JSONObject().put("cmd", "tap").put("name", "select"))
        }

        fifaBtnScale = prefs.getFloat("fc_scale", 1.0f).coerceIn(0.75f, 1.35f)
        for ((key, btn) in fifaAdjustableBtns) {
            btn.translationX = prefs.getFloat("fc_tx_$key", 0f)
            btn.translationY = prefs.getFloat("fc_ty_$key", 0f)
            btn.scaleX = fifaBtnScale
            btn.scaleY = fifaBtnScale
            bindAdjustableFifaButton(key, btn)
        }

        btnFcEditHud.setOnClickListener {
            fifaEditMode = !fifaEditMode
            fifaStick.editMode = fifaEditMode
            val vis = if (fifaEditMode) View.VISIBLE else View.GONE
            btnFcStickUp.visibility = vis
            btnFcStickDown.visibility = vis
            btnFcSizeUp.visibility = vis
            btnFcSizeDown.visibility = vis
            btnFcResetHud.visibility = vis
            btnFcEditHud.text = if (fifaEditMode) "SAVE HUD" else "ADJUST HUD"
            tvFifaHint.text = if (fifaEditMode) {
                "DRAG STICK & BUTTONS  •  S-/S+ STICK  •  A-/A+ BUTTONS"
            } else {
                if (fifaXboxMode) "FIFA 22 • XBOX 360 / STEAM CONTROLLER" else "FIFA 22 • KEYBOARD MODE"
            }
            if (!fifaEditMode) {
                Toast.makeText(this, "Stick & FIFA 22 HUD saved!", Toast.LENGTH_SHORT).show()
            }
        }
        btnFcStickUp.setOnClickListener { updateStickScale(stickScale + 0.08f) }
        btnFcStickDown.setOnClickListener { updateStickScale(stickScale - 0.08f) }
        btnFcSizeUp.setOnClickListener { updateFifaButtonScale(fifaBtnScale + 0.08f) }
        btnFcSizeDown.setOnClickListener { updateFifaButtonScale(fifaBtnScale - 0.08f) }
        btnFcResetHud.setOnClickListener { resetAllHudLayouts() }

        // Expanded FIFA 22 Buttons
        bindTap(R.id.btnFcTacUp, "tactics_up")
        bindTap(R.id.btnFcTacDn, "tactics_down")
        bindTap(R.id.btnFcTacL, "tactics_left")
        bindTap(R.id.btnFcTacR, "tactics_right")

        bindHold(R.id.btnFcSwitch, "switch")
        bindHold(R.id.btnFcJockey, "jockey") { down -> fifaJockeyHeld = down }
        bindHold(R.id.btnFcChip, "chip")
        bindHold(R.id.btnFcFinesse, "finesse")
        bindTap(R.id.btnFcFakeShot, "fake_shot")
        bindTap(R.id.btnFcSelect, "select")

        bindHold(R.id.btnFcSkillUp, "skill_up")
        bindHold(R.id.btnFcSkillDn, "skill_down")
        bindHold(R.id.btnFcSkillL, "skill_left")
        bindHold(R.id.btnFcSkillR, "skill_right")
    }

    private fun updateStickScale(newScale: Float) {
        stickScale = newScale.coerceIn(0.65f, 1.35f)
        fifaStick.stickScale = stickScale
        gtaStick.stickScale = stickScale
        val pct = ((stickScale - 0.65f) * 100f).toInt().coerceIn(0, 70)
        getSharedPreferences("ets2_pad", MODE_PRIVATE).edit().putInt("set_stick_pct", pct).apply()
        findViewById<SeekBar>(R.id.sbStickSize).progress = pct
    }

    private fun updateFifaButtonScale(newScale: Float) {
        fifaBtnScale = newScale.coerceIn(0.75f, 1.35f)
        getSharedPreferences("ets2_pad", MODE_PRIVATE).edit().putFloat("fc_scale", fifaBtnScale).apply()
        for ((_, btn) in fifaAdjustableBtns) {
            btn.animate().scaleX(fifaBtnScale).scaleY(fifaBtnScale).setDuration(120L).start()
        }
    }

    private fun resetAllHudLayouts() {
        fifaBtnScale = 1.0f
        stickScale = 1.0f
        val ed = getSharedPreferences("ets2_pad", MODE_PRIVATE).edit()
            .putFloat("fc_scale", 1.0f)
            .putInt("set_stick_pct", 35)
            .putFloat("fc_stick_tx", 0f)
            .putFloat("fc_stick_ty", 0f)
            .putFloat("gta_stick_tx", 0f)
            .putFloat("gta_stick_ty", 0f)
        for ((key, btn) in fifaAdjustableBtns) {
            ed.putFloat("fc_tx_$key", 0f).putFloat("fc_ty_$key", 0f)
            btn.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(200L).start()
        }
        ed.apply()
        fifaStick.stickScale = 1.0f
        gtaStick.stickScale = 1.0f
        fifaStick.animate().translationX(0f).translationY(0f).setDuration(200L).start()
        gtaStick.animate().translationX(0f).translationY(0f).setDuration(200L).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindAdjustableFifaButton(cmdName: String, btn: Button) {
        var downRawX = 0f
        var downRawY = 0f
        var startTx = 0f
        var startTy = 0f
        val prefs = getSharedPreferences("ets2_pad", MODE_PRIVATE)

        btn.setOnTouchListener { v, event ->
            if (fifaEditMode) {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startTx = v.translationX
                        startTy = v.translationY
                        v.alpha = 0.85f
                    }
                    MotionEvent.ACTION_MOVE -> {
                        v.translationX = (startTx + (event.rawX - downRawX)).coerceIn(-160f, 160f)
                        v.translationY = (startTy + (event.rawY - downRawY)).coerceIn(-120f, 120f)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.alpha = 1f
                        prefs.edit()
                            .putFloat("fc_tx_$cmdName", v.translationX)
                            .putFloat("fc_ty_$cmdName", v.translationY)
                            .apply()
                    }
                }
                true
            } else {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        if (hapticEnabled) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        if (cmdName == "sprint") fifaSprintHeld = true
                        // FIFA 22 Foul / Hard Slide Tackle vibration feedback
                        if (cmdName == "lob" || (cmdName == "shoot" && (fifaSprintHeld || fifaJockeyHeld))) {
                            triggerRumble("foul")
                        }
                        if (DockWaveHelper.animationsEnabled) {
                            v.animate().scaleX(fifaBtnScale * 1.12f).scaleY(fifaBtnScale * 1.12f).setDuration(75L).start()
                        }
                        sendPacket(JSONObject().put("cmd", "btn").put("name", cmdName).put("down", true))
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        if (cmdName == "sprint") fifaSprintHeld = false
                        if (DockWaveHelper.animationsEnabled) {
                            v.animate().scaleX(fifaBtnScale).scaleY(fifaBtnScale).setDuration(200L).setInterpolator(OvershootInterpolator(2.0f)).start()
                        }
                        sendPacket(JSONObject().put("cmd", "btn").put("name", cmdName).put("down", false))
                    }
                }
                true
            }
        }
    }

    private fun setupGtaControls() {
        val prefs = getSharedPreferences("ets2_pad", MODE_PRIVATE)
        gtaCluster.engineOn = true
        gtaGasPedal.isGas = true
        gtaGasPedal.label = "GAS"
        gtaBrakePedal.isGas = false
        gtaBrakePedal.label = "BRAKE"

        gtaStick.translationX = prefs.getFloat("gta_stick_tx", 0f)
        gtaStick.translationY = prefs.getFloat("gta_stick_ty", 0f)
        gtaStick.stickScale = stickScale
        gtaStick.onPositionChanged = { tx, ty ->
            prefs.edit().putFloat("gta_stick_tx", tx).putFloat("gta_stick_ty", ty).apply()
        }

        gtaLookPad.label = "SCREEN / CAMERA LOOK PAD"
        gtaLookPad.onMoveDelta = { dx, dy ->
            sendPacket(JSONObject().put("cmd", "mouse_move").put("dx", dx.toDouble()).put("dy", dy.toDouble()))
        }
        gtaLookPad.onTap = {
            sendPacket(JSONObject().put("cmd", "tap").put("name", "camera"))
        }

        btnGtaEditStick.setOnClickListener {
            gtaStickEditMode = !gtaStickEditMode
            gtaStick.editMode = gtaStickEditMode
            btnGtaEditStick.text = if (gtaStickEditMode) "SAVE STICK" else "MOVE STICK"
            if (!gtaStickEditMode) {
                Toast.makeText(this, "GTA stick position saved!", Toast.LENGTH_SHORT).show()
            }
        }

        gtaStick.onMove = { x, y ->
            if (gtaVehicleMode == "heli") {
                sendPacket(JSONObject().put("cmd", "btn").put("name", "roll_left").put("down", x < -0.28f))
                sendPacket(JSONObject().put("cmd", "btn").put("name", "roll_right").put("down", x > 0.28f))
                sendPacket(JSONObject().put("cmd", "btn").put("name", "pitch_up").put("down", y < -0.28f))
                sendPacket(JSONObject().put("cmd", "btn").put("name", "pitch_down").put("down", y > 0.28f))
            } else {
                sendPacket(JSONObject().put("cmd", "stick").put("x", x.toDouble()).put("y", y.toDouble()))
            }
        }

        gtaWheel.onSteer = { v -> sendPacket(JSONObject().put("cmd", "steer").put("value", v.toDouble())) }
        gtaWheel.onHorn = { down -> sendPacket(JSONObject().put("cmd", "btn").put("name", "horn").put("down", down)) }

        gtaGasPedal.onPedal = { v ->
            currentGas = v
            sendPacket(JSONObject().put("cmd", "pedal").put("which", "gas").put("value", v.toDouble()))
        }
        gtaBrakePedal.onPedal = { v ->
            currentBrake = v
            sendPacket(JSONObject().put("cmd", "pedal").put("which", "brake").put("value", v.toDouble()))
        }

        btnGtaFoot.setOnClickListener { setGtaVehicleMode("foot", true) }
        btnGtaCar.setOnClickListener { lastGtaVehicle = "car"; setGtaVehicleMode("car", true) }
        btnGtaBike.setOnClickListener { lastGtaVehicle = "bike"; setGtaVehicleMode("bike", true) }
        btnGtaHeli.setOnClickListener { lastGtaVehicle = "heli"; setGtaVehicleMode("heli", true) }

        DockWaveHelper.attachBounce(btnGtaEnterExit)
        btnGtaEnterExit.setOnClickListener {
            sendPacket(JSONObject().put("cmd", "tap").put("name", "enter_car"))
            val nextMode = if (gtaVehicleMode == "foot") lastGtaVehicle else "foot"
            setGtaVehicleMode(nextMode, true)
        }

        bindTap(R.id.btnGta1, "reload")
        bindHold(R.id.btnGta2, "weapon")
        bindTap(R.id.btnGta3, "cover")
        bindTap(R.id.btnGta4, "camera")
        bindTap(R.id.btnGta5, "phone")
        bindTap(R.id.btnGta6, "special")
        bindHold(R.id.btnGta7, "duck")
        bindHold(R.id.btnGta8, "horn")
        bindTap(R.id.btnGta9, "headlights")

        bindHold(R.id.btnGtaAim, "aim")
        bindHold(R.id.btnGtaFire, "shoot")
        bindHold(R.id.btnGtaJump, "jump")
        bindHold(R.id.btnGtaSprint, "sprint")

        bindHold(R.id.btnGtaHandbrake, "handbrake") { down ->
            if (down && gtaCluster.speedKmh > 55f) triggerRumble("crash")
        }
        bindHold(R.id.btnGtaDriveFire, "shoot")

        bindHold(R.id.btnHeliYawL, "yaw_left")
        bindHold(R.id.btnHeliYawR, "yaw_right")
        bindHold(R.id.btnHeliUp, "gas")
        bindHold(R.id.btnHeliDown, "brake")
        bindTap(R.id.btnHeliGear, "gear_toggle")
        bindHold(R.id.btnHeliFire, "fire_weapon")

        setGtaVehicleMode("foot", false)
    }

    private fun animateViewIn(v: View) {
        v.visibility = View.VISIBLE
        if (!DockWaveHelper.animationsEnabled) {
            v.alpha = 1f
            v.scaleX = 1f
            v.scaleY = 1f
            return
        }
        v.alpha = 0f
        v.scaleX = 0.94f
        v.scaleY = 0.94f
        v.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
    }

    private fun setGtaVehicleMode(mode: String, animate: Boolean) {
        val (accent, _, _) = themeColors(activeTheme)
        gtaVehicleMode = mode
        tvGtaMode.text = when (mode) {
            "car" -> "GTA V • CAR MODE"
            "bike" -> "GTA V • BIKE MODE"
            "heli" -> "GTA V • HELI / JET"
            else -> "GTA V • ON FOOT"
        }
        btnGtaEnterExit.text = if (mode == "foot") "ENTER ${lastGtaVehicle.uppercase()} (F)" else "EXIT VEHICLE (F)"

        fun stylePill(b: Button, active: Boolean) {
            if (active) b.background = makeAccentPill(accent) else b.setBackgroundResource(R.drawable.bg_glass_btn)
            b.setTextColor(if (active) Color.WHITE else Color.parseColor("#E2E8F0"))
        }
        stylePill(btnGtaFoot, mode == "foot")
        stylePill(btnGtaCar, mode == "car")
        stylePill(btnGtaBike, mode == "bike")
        stylePill(btnGtaHeli, mode == "heli")

        val useWheel = (mode == "car" || mode == "bike")
        gtaWheel.visibility = if (useWheel) View.VISIBLE else View.GONE
        gtaStick.visibility = if (useWheel) View.GONE else View.VISIBLE
        gtaStick.label = if (mode == "heli") "PITCH / ROLL" else "WALK / RUN"
        gtaStick.invalidate()

        gtaCluster.visibility = if (mode == "foot") View.GONE else View.VISIBLE
        gtaCluster.modeBadge = when (mode) {
            "car" -> "GTA CAR"
            "bike" -> "GTA BIKE"
            "heli" -> "GTA AIR"
            else -> "GTA FOOT"
        }
        gtaCluster.gearText = when (mode) {
            "car" -> "D"
            "bike" -> "M"
            "heli" -> "ALT"
            else -> "N"
        }

        gtaRightFoot.visibility = View.GONE
        gtaRightDrive.visibility = View.GONE
        gtaRightHeli.visibility = View.GONE

        val activeRight = when (mode) {
            "car", "bike" -> gtaRightDrive
            "heli" -> gtaRightHeli
            else -> gtaRightFoot
        }
        if (animate) {
            animateViewIn(activeRight)
            animateViewIn(if (useWheel) gtaWheel else gtaStick)
        } else {
            activeRight.visibility = View.VISIBLE
        }
    }

    private fun switchGameProfile(profile: String, notifyPc: Boolean) {
        val (accent, _, _) = themeColors(activeTheme)
        activeProfile = profile
        fun styleGameBtn(btn: Button, selected: Boolean) {
            if (selected) btn.background = makeAccentPill(accent) else btn.setBackgroundResource(R.drawable.bg_glass_btn)
            btn.setTextColor(if (selected) Color.WHITE else Color.parseColor("#CBD5E1"))
        }
        styleGameBtn(btnGameEts2, profile == "ets2")
        styleGameBtn(btnGameFifa, profile == "fifa22")
        styleGameBtn(btnGameGta, profile == "gta5")

        layoutEts2.visibility = View.GONE
        layoutFifa.visibility = View.GONE
        layoutGta.visibility = View.GONE

        val target = when (profile) {
            "fifa22" -> layoutFifa
            "gta5" -> layoutGta
            else -> layoutEts2
        }
        animateViewIn(target)

        if (notifyPc) {
            sendPacket(JSONObject().put("cmd", "profile").put("value", profile))
            if (profile == "fifa22") {
                sendPacket(JSONObject().put("cmd", "mode").put("value", if (fifaXboxMode) "xbox360" else "keyboard"))
            }
            val label = when (profile) {
                "fifa22" -> if (fifaXboxMode) "FIFA 22 (Xbox 360 / Steam)" else "FIFA 22 (Keyboard)"
                "gta5" -> "GTA V (Auto-Vehicle)"
                else -> "ETS2 Truck Cab"
            }
            Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
        }
    }

    private fun currentDeviceId(): String = "P$deviceSlot-$deviceUid"

    private fun updateStatusLabel(detail: String) {
        tvStatus.text = "P$deviceSlot • $detail"
    }

    private fun bindTap(id: Int, name: String, onLocal: (() -> Unit)? = null) {
        val v = findViewById<View>(id)
        DockWaveHelper.attachBounce(v)
        v.setOnClickListener {
            if (hapticEnabled) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onLocal?.invoke()
            sendPacket(JSONObject().put("cmd", "tap").put("name", name))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindHold(id: Int, name: String, onState: ((Boolean) -> Unit)? = null) {
        val density = resources.displayMetrics.density
        findViewById<View>(id).setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    if (hapticEnabled) v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    if (DockWaveHelper.animationsEnabled) {
                        v.animate().scaleX(1.12f).scaleY(1.12f).translationY(-4f * density).setDuration(80L).start()
                    }
                    onState?.invoke(true)
                    sendPacket(JSONObject().put("cmd", "btn").put("name", name).put("down", true))
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    if (DockWaveHelper.animationsEnabled) {
                        v.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(220L).setInterpolator(OvershootInterpolator(2.2f)).start()
                    }
                    onState?.invoke(false)
                    sendPacket(JSONObject().put("cmd", "btn").put("name", name).put("down", false))
                }
            }
            true
        }
    }

    private fun launchWifiQrScanner() {
        try {
            val scanner = GmsBarcodeScanning.getClient(this)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue ?: return@addOnSuccessListener
                    parseQrAndConnect(raw)
                }
                .addOnFailureListener {
                    Toast.makeText(this, "QR scanner unavailable; use Connection Hub.", Toast.LENGTH_SHORT).show()
                    openConnectionUi()
                }
        } catch (_: Exception) {
            openConnectionUi()
        }
    }

    private fun parseQrAndConnect(rawUrl: String) {
        try {
            val uri = Uri.parse(rawUrl.trim())
            val host = uri.host
            val pinParam = uri.getQueryParameter("pin") ?: ""
            if (!host.isNullOrBlank()) {
                pcIp = host
                pcPin = pinParam
                getSharedPreferences("ets2_pad", MODE_PRIVATE).edit()
                    .putString("ip", pcIp)
                    .putString("pin", pcPin)
                    .apply()
                connMode = "wifi"
                updateStatusLabel("Wi-Fi QR: $pcIp")
                sendPacket(JSONObject().put("cmd", "hello"))
                sendPacket(JSONObject().put("cmd", "profile").put("value", activeProfile))
                if (activeProfile == "fifa22") {
                    sendPacket(JSONObject().put("cmd", "mode").put("value", if (fifaXboxMode) "xbox360" else "keyboard"))
                }
                Toast.makeText(this, "Connected as ${currentDeviceId()} via shared QR!", Toast.LENGTH_LONG).show()
                return
            }
        } catch (_: Exception) {
        }
        Toast.makeText(this, "Invalid WinController QR code", Toast.LENGTH_SHORT).show()
    }

    private fun updateGearLabel() {
        dashCluster.gearText = when {
            gearIndex < 0 -> "R"
            gearIndex == 0 -> "N"
            else -> gearIndex.toString()
        }
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(dashTicker)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) {
            sensorManager.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(dashTicker)
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!tiltEnabled) return
        val wheel = if (activeProfile == "gta5") gtaWheel else steeringWheel
        if (activeProfile == "fifa22" || (activeProfile == "gta5" && (gtaVehicleMode == "foot" || gtaVehicleMode == "heli"))) return
        if (wheel.isTouched) return
        val norm = ((event.values[1] / 5.5f) * wheel.sensitivity).coerceIn(-1f, 1f)
        if (abs(norm - lastTiltSent) > 0.04f) {
            lastTiltSent = norm
            wheel.setExternalSteer(norm)
            sendPacket(JSONObject().put("cmd", "steer").put("value", norm.toDouble()))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun hasBtPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private fun pickBluetoothDevice() {
        if (!hasBtPermission()) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                301
            )
            return
        }
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter: BluetoothAdapter? = manager.adapter
        if (adapter == null || !adapter.isEnabled) {
            Toast.makeText(this, "Turn ON Bluetooth first", Toast.LENGTH_SHORT).show()
            return
        }
        val paired = adapter.bondedDevices.toList()
        if (paired.isEmpty()) {
            Toast.makeText(this, "Pair your Windows PC in Bluetooth settings first", Toast.LENGTH_LONG).show()
            return
        }
        val labels = paired.map { "${it.name ?: "PC"} (${it.address})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Select Windows PC")
            .setItems(labels) { _, which -> connectBluetooth(paired[which]) }
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun connectBluetooth(device: BluetoothDevice) {
        updateStatusLabel("BT Connecting...")
        executor.execute {
            try {
                btSocket?.close()
                val sock: BluetoothSocket = try {
                    val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    m.invoke(device, 4) as BluetoothSocket
                } catch (_: Exception) {
                    device.createRfcommSocketToServiceRecord(sppUuid)
                }
                sock.connect()
                btSocket = sock
                btOut = sock.outputStream
                connMode = "bt"
                runOnUiThread {
                    updateStatusLabel("BT Connected")
                    sendPacket(JSONObject().put("cmd", "hello"))
                }
            } catch (e: Exception) {
                runOnUiThread {
                    updateStatusLabel("BT Failed")
                    Toast.makeText(this, "Bluetooth failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun connectUsb() {
        updateStatusLabel("USB Connecting...")
        executor.execute {
            try {
                usbSocket?.close()
                val sock = Socket("127.0.0.1", 8767)
                sock.tcpNoDelay = true
                usbSocket = sock
                usbOut = sock.getOutputStream()
                connMode = "usb"
                runOnUiThread {
                    updateStatusLabel("USB Connected")
                    sendPacket(JSONObject().put("cmd", "hello"))
                }
            } catch (_: Exception) {
                runOnUiThread {
                    updateStatusLabel("USB Failed")
                    Toast.makeText(
                        this,
                        "USB connect failed. Plug USB cable, enable USB Debugging, and click 'Enable USB Cable Bridge (ADB)' on PC.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun sendPacket(payload: JSONObject) {
        payload.put("pin", pcPin)
        payload.put("dev_id", currentDeviceId())
        executor.execute {
            if (connMode == "usb") {
                try {
                    val out = usbOut ?: return@execute
                    out.write((payload.toString() + "
").toByteArray(Charsets.UTF_8))
                    out.flush()
                } catch (_: Exception) {
                    runOnUiThread { updateStatusLabel("USB Lost") }
                }
            } else if (connMode == "bt") {
                try {
                    val out = btOut ?: return@execute
                    out.write((payload.toString() + "
").toByteArray(Charsets.UTF_8))
                    out.flush()
                } catch (_: Exception) {
                    runOnUiThread { updateStatusLabel("BT Lost") }
                }
            } else {
                try {
                    val bytes = payload.toString().toByteArray(Charsets.UTF_8)
                    val pkt = DatagramPacket(bytes, bytes.size, InetAddress.getByName(pcIp), 8766)
                    udpSocket?.send(pkt)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacks(dashTicker)
        try { usbSocket?.close() } catch (_: Exception) {}
        try { btSocket?.close() } catch (_: Exception) {}
        try { udpSocket?.close() } catch (_: Exception) {}
        executor.shutdownNow()
    }
}
