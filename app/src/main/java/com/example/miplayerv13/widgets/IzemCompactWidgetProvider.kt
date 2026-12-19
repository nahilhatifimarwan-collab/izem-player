package com.example.miplayerv13.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * Widget Compacto Izem: Información de pista, carátula y control esencial Play/Pausa interactivo.
 */
class IzemCompactWidgetProvider : AppWidgetProvider() {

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
