package com.home.doorgate

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 폰을 켜거나 앱이 업데이트되면 '항상 보내기' 모드를 다시 켭니다. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (GateConfig.isAlways(context) && GateConfig.hasAdvertisePermission(context)) {
            try {
                GateService.start(context)
            } catch (_: Exception) {
            }
        }
    }
}
