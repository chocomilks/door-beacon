package com.home.doorgate

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * 설정 화면. 홈 화면 '공동현관' 아이콘을 길게 눌러 '설정'으로 들어오거나,
 * 항상 보내기 알림을 누르면 열립니다.
 */
class SettingsActivity : Activity() {

    private lateinit var alwaysSwitch: Switch
    private lateinit var minutesButton: Button
    private lateinit var powerText: TextView
    private lateinit var batteryButton: Button
    private var askedOnce = false
    private lateinit var statusView: TextView
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val statusTick = object : Runnable {
        override fun run() {
            statusView.text = "지금 상태: " + (if (GateService.running) GateService.statusText else "꺼짐")
            uiHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        // 제목 (액션바 대신 직접 그림 — Android 15의 화면 끝까지 그리기에서 내용이 가려지지 않게)
        root.addView(TextView(this).apply {
            text = "공동현관 설정"
            textSize = 24f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })

        statusView = TextView(this).apply {
            textSize = 16f
            setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, 0)
        }
        root.addView(statusView)

        root.addView(label("송출 방식"))
        alwaysSwitch = Switch(this).apply {
            text = "항상 보내기"
            textSize = 18f
        }
        root.addView(alwaysSwitch)
        root.addView(note(
            "끄면: '공동현관' 아이콘을 누를 때만 아래 시간 동안 보내요.\n" +
                "켜면: 1층·지하 신호를 계속 보내요(폰을 다시 켜도 이어짐). 배터리를 조금 더 써요."
        ))

        minutesButton = Button(this).apply {
            setOnClickListener {
                // 1분 → 3분 → 5분 → 1분
                val list = GateConfig.DURATION_CHOICES
                val next = list[(list.indexOf(GateConfig.minutes(this@SettingsActivity)) + 1) % list.size]
                GateConfig.setMinutes(this@SettingsActivity, next)
                refresh()
            }
        }
        root.addView(minutesButton)

        root.addView(label("1m 기준 RSSI (리더기 인식 속도)"))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(Button(this).apply { text = "−"; setOnClickListener { changePower(-1) } })
        powerText = TextView(this).apply {
            textSize = 20f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(powerText)
        row.addView(Button(this).apply { text = "+"; setOnClickListener { changePower(+1) } })
        root.addView(row)
        root.addView(Button(this).apply {
            text = "기본값(${GateConfig.DEFAULT_MEASURED_POWER})으로"
            setOnClickListener { changePower(GateConfig.DEFAULT_MEASURED_POWER - GateConfig.measuredPower(this@SettingsActivity)) }
        })
        root.addView(note("-57처럼 낮으면 문이 안 열려요. 7 근처가 가장 빨리 열렸어요."))

        root.addView(label("배터리"))
        batteryButton = Button(this).apply { setOnClickListener { requestBatteryException() } }
        root.addView(batteryButton)
        root.addView(note("항상 보내기를 쓸 때는 절전 예외로 두어야 갤럭시가 송출을 끊지 않아요."))

        val scroll = ScrollView(this).apply { addView(root) }
        // 상태바·내비게이션바·카메라 구멍만큼 안쪽으로 띄움
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                top = i.top; bottom = i.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            v.setPadding(0, top, 0, bottom)
            insets
        }
        scroll.clipToPadding = false
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        uiHandler.post(statusTick)
    }

    override fun onPause() {
        uiHandler.removeCallbacks(statusTick)
        super.onPause()
    }

    private fun refresh() {
        alwaysSwitch.setOnCheckedChangeListener(null)
        alwaysSwitch.isChecked = GateConfig.isAlways(this)
        alwaysSwitch.setOnCheckedChangeListener { _, on -> setAlways(on) }
        minutesButton.text = "아이콘 누르면 보내는 시간: ${GateConfig.minutes(this)}분 (눌러서 변경)"
        minutesButton.isEnabled = !GateConfig.isAlways(this)
        powerText.text = GateConfig.measuredPower(this).toString()
        val exempt = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        batteryButton.text = if (exempt) "절전 예외 설정됨 ✓" else "절전 예외로 설정하기"
        batteryButton.isEnabled = !exempt
    }

    private fun changePower(delta: Int) {
        GateConfig.setMeasuredPower(this, GateConfig.measuredPower(this) + delta)
        GateService.restartIfRunning(this)
        refresh()
    }

    private fun setAlways(on: Boolean) {
        val missing = GateConfig.missingPermissions(this)
        if (on && missing.isNotEmpty() && !askedOnce) {
            // 송출 + 알림 권한을 함께 물어봄 (알림은 거절해도 송출은 됨)
            askedOnce = true
            requestPermissions(missing, 1)
            return
        }
        if (on && !GateConfig.hasAdvertisePermission(this)) {
            Toast.makeText(this, "'근처 기기' 권한이 있어야 공동현관 신호를 보낼 수 있어요", Toast.LENGTH_LONG).show()
            refresh()
            return
        }
        GateConfig.setAlways(this, on)
        if (on) GateService.start(this) else GateService.stop(this)
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        setAlways(true)
    }

    @Suppress("BatteryLife")
    private fun requestBatteryException() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun label(s: String) = TextView(this).apply {
        text = s
        textSize = 15f
        setPadding(0, (20 * resources.displayMetrics.density).toInt(), 0, 8)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun note(s: String) = TextView(this).apply {
        text = s
        textSize = 13f
    }
}
