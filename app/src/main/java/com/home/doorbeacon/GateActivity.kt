package com.home.doorbeacon

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/** 화면 없이 '공동현관' 아이콘을 누르면 바로 신호를 보내고 닫힙니다. */
class GateActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !BeaconConfig.hasAdvertisePermission(this)) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE), 1)
            return
        }
        go()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (BeaconConfig.hasAdvertisePermission(this)) {
            go()
        } else {
            Toast.makeText(this, "'근처 기기' 권한이 있어야 문을 열 수 있어요", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun go() {
        val btOn = getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
        if (!btOn) {
            Toast.makeText(this, "블루투스를 켜 주세요", Toast.LENGTH_SHORT).show()
        } else {
            GateService.start(this)
            val msg = if (GateConfig.isAlways(this)) "공동현관 신호 항상 보내는 중" else "공동현관 신호 ${GateConfig.minutes(this)}분"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        finish()
    }
}
