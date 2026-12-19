package com.example.miplayerv13.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * Widget Mediano Izem: Funda LP, vinilo asomando, metadatos y botones multimedia interactivos.
 */
class IzemMediumWidgetProvider : AppWidgetProvider() {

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
