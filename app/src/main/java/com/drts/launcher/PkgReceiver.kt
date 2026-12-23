package com.drts.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** После обновления своего пакета — вернуть выбор «Дом» (Android его при этом сбрасывает). */
class PkgReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        HomeKeeper.ensure(context.applicationContext)
    }
}
