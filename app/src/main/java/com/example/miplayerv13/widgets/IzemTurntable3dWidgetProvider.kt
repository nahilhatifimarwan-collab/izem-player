package com.example.miplayerv13.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context

/**
 * Widget Tocadiscos 3D Nuvio:
 * - Arriba: Artista · Álbum · Año · Formato
 * - Centro: Escena 3D fotorrealista con carátula 1:1 en soporte de madera, vinilo y brazo
 * - Abajo: Título, Artista y controles (Anterior / Play-Pausa / Siguiente) sobre fondo Nuvio dinámico
 */
class IzemTurntable3dWidgetProvider : AppWidgetProvider() {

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
