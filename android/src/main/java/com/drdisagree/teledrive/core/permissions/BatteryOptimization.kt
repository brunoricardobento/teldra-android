package com.drdisagree.teledrive.core.permissions

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

@SuppressLint("BatteryLife")
fun openBatteryOptimization(context: Context) {
    val request = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.fromParts("package", context.packageName, null)
    )
    runCatching { context.startActivity(request) }
        .recoverCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
}

/**
 * Transmitir filmes longos para a TV: o telemóvel serve o vídeo durante horas com o ecrã
 * desligado. Com a otimização da bateria ligada, alguns telemóveis cortam a rede à app e a
 * TV pára a meio (19/12, filme parado aos 45 min). Pergunta uma só vez, na 1.ª transmissão.
 */
fun askBatteryOnceForCasting(context: Context) {
    val pm = context.getSystemService(android.os.PowerManager::class.java) ?: return
    if (pm.isIgnoringBatteryOptimizations(context.packageName)) return
    val prefs = context.getSharedPreferences("teldra_streaming", Context.MODE_PRIVATE)
    if (prefs.getBoolean(KEY_BATTERY_ASKED, false)) return
    prefs.edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
    openBatteryOptimization(context)
}

private const val KEY_BATTERY_ASKED = "bateria_perguntada_cast"
