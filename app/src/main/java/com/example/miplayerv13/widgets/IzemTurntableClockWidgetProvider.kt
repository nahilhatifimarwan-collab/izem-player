package com.example.miplayerv13.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * Widget Grande Estrella Izem: Escena física de Tocadiscos de Roble Claro, Funda LP, Vinilo,
 * Controles multimedia interactivos y Reloj Elegante Integrado.
 */
class IzemTurntableClockWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pending = goAsync()
        IzemWidgetHelper.updateAllWidgets(context) {
            pending?.finish()
        }
    }
}
