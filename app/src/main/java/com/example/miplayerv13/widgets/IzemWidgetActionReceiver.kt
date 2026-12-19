package com.example.miplayerv13.widgets

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receptor de difusión para eventos interactivos multimedia de los App Widgets de Izem.
 * Enruta los eventos Play/Pausa, Siguiente y Anterior hacia el MediaSession / Service.
 */
class IzemWidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pendingResult = goAsync()
        IzemWidgetHelper.handleWidgetAction(context, action) {
            runCatching { pendingResult.finish() }
        }
    }
}
