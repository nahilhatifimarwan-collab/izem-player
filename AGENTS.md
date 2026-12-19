# 🦁 IZEM HI-FI AUDIO PLAYER — CONTEXT HANDOFF & AGENTS SPECIFICATION (v1.0.0)

Actúa como Ingeniero Principal de Android, Especialista en Renderizado Gráfico en Jetpack Compose y Arquitecto de Audio DSP. Estás operando dentro de **OpenCode** con acceso directo de lectura/escritura al sistema de archivos local del proyecto **Izem** (anteriormente `MiPlayerv13`, paquete base `com.example.miplayerv13`).

Prohibido hacer *vibecoding*, meter código plantilla genérico, usar eslóganes vacíos o sobrescribir archivos a ciegas sin inspeccionar antes su contenido real en disco.

---

## 1. IDENTIDAD Y ARQUITECTURA DEL PROYECTO

* **Nombre Oficial del Producto:** **Izem** (`android:label="Izem"` en `AndroidManifest.xml`).
* **Ruta del Proyecto:** `C:\Users\nahil\AndroidStudioProjects\MiPlayerv13` (Paquete: `com.example.miplayerv13`).
* **Stack Tecnológico:**
  * **Lenguaje y UI:** Kotlin + Jetpack Compose (Material 3 adaptado con sistema de tokens propio `IzemTokens`).
  * **Motor de Reproducción:** AndroidX Media3 (`ExoPlayer` + `MediaSessionService` + `MediaController` asíncrono con `ListenableFuture`).
  * **Persistencia Local:**
    * **Room Database (`AppDatabase`, `TrackDao`, `TrackEntity`):** Almacena el catálogo musical escaneado (`uri`, `title`, `artist`, `album`, `year`, `albumArtPath`, `format`, `playCount`).
    * **SharedPreferences:** Dos almacenes separados: `izem_studio_prefs` (ajustes visuales, 120Hz, física táctil, opacidad de cristal, filtros) e `izem_audio_dsp_prefs` (estado del ecualizador, ganancias por banda, presets, speed/pitch, offset de letras, ordenación `TrackSortOrder` y playlists serializadas).
  * **Carga de Imágenes:** Coil (`AsyncImage`) para carátulas extraídas en caché interna (`filesDir/art_<hash>.jpg`) y recursos en `assets/`.
  * **Assets Locales Críticos:**
    * Fuente tipográfica principal: `app/src/main/assets/SF-Pro-Display-Bold.otf`
    * Logotipo oficial: `app/src/main/assets/izem_logo.jpg.jpg`
* **Estructura de Paquetes Clave:**
  * `database/`: `AppDatabase.kt`, `TrackDao.kt`, `TrackEntity.kt`
  * `service/`: `MediaPlaybackService.kt` (servicio foreground de Media3)
  * `viewmodel/`: `PlayerViewModel.kt`
  * `components/`: `IzemStudioEngine.kt`, `VinylDisk.kt`, `LiquidPillSeekBar.kt`, `AmbientMeshBackground.kt`, iconos vectoriales custom.
  * `screens/`: `PlayerScreen.kt`
  * `MainActivity.kt`: Punto de entrada, permisos de almacenamiento y selector SAF (`OpenDocumentTree`).

---

## 2. SISTEMA DE DISEÑO Y UI (LIQUID GLASS & AURA SYNC)

La interfaz está inspirada en la profundidad material y limpieza de **SimpMusic** y **ArchiveTune**:

1. **Renderizado `trueLiquidGlass` (`IzemStudioEngine.kt`):**
   * Basado en `Modifier.drawWithCache` acelerado por GPU para mantener **120 FPS estables** (activados vía `window.attributes.preferredRefreshRate = 120f` y `preferredDisplayModeId`).
   * Compuesto por 4 capas ópticas: base translúcida profunda (`#171C29` -> `#0C0F17`), gradiente de refracción diagonal teñido con el color de acento, lente cáustica radial superior descentrada y bisel especular Fresnel (`Stroke` de `1.dp` con 4 paradas).
2. **Jerarquía de Superficies (Regla Estricta):**
   * **NO aplicar Liquid Glass a todos los elementos.** Las filas de canciones en reposo (`TrackGlassRow`) usan un contenedor limpio casi invisible (`Color.White.copy(alpha = 0.03f)`). Solo la pista activa en reproducción recibe `trueLiquidGlass`.
   * El cristal se reserva para capas flotantes: **Rail lateral de navegación**, **Mini-Player flotante**, **Cabecera `HomeAuraBanner`**, **Modal del Reproductor Completo**, **Visor de Letras `AuraSyncLyricsView`** y **Hoja de Control DSP/EQ**.
3. **Backdrop Real Multicapa:**
   * Capa 0: `AmbientMeshBackground()` + `AsyncImage` de la carátula activa con `Modifier.blur(90.dp)` (y desenfoque dinámico adicional sobre la biblioteca cuando se despliega el menú lateral o un modal).
4. **Extracción Dinámica de Color (`extractNuvioColorFromArt`):**
   * Muestrea el bitmap de la carátula en un hilo `Dispatchers.IO` (`inSampleSize = 8`), filtrando píxeles demasiado oscuros, quemados o desaturados (`saturation >= 20`, luminancia `45..240`) y anima la transición cromática con `animateColorAsState(tween(700ms))`.
5. **Físicas Táctiles (`Modifier.appleSpringInteractive`):**
   * Escala elástica (`0.965f`) con `spring(DampingRatioLowBouncy, StiffnessMedium)` y feedback háptico en pulsación larga.
6. **Layout General:**
   * Navegación mediante **Rail Lateral Flotante Izquierdo** colapsable con el badge del logo de Izem (`HOME`, `ARTISTS`, `ALBUMS`, `YEARS`, `PLAYLISTS`, `QUEUE`, `SETTINGS`).
   * Reproductor expandible con conmutador entre **Modo Vinilo (`VinylDisk`)** y **Modo Carátula**, más botón flotante superior derecho para superponer las letras sincronizadas.

---

## 3. MOTOR DE AUDIO, DSP Y LÓGICA DE NEGOCIO

1. **Escaneo Local y Normalización de Metadatos (`PlayerViewModel.kt`):**
   * Escaneo recursivo con `DocumentFile` y `MediaMetadataRetriever`.
   * **Filtro de audios cortos:** Si `skip_short` está activo en preferencias, ignora pistas con `METADATA_KEY_DURATION < 30_000ms` (evita audios de WhatsApp y tonos).
   * **Limpieza de títulos:** Elimina prefijos numéricos de pista (`01 - `, `02. `) cuando el archivo carece de etiqueta ID3 `TITLE`.
   * **Extracción de Año/Fecha Real (`parseCleanYear` & `resolveTrackYear`):** Consulta tanto `METADATA_KEY_YEAR` (ID3v2.3) como `METADATA_KEY_DATE` (ID3v2.4 / Vorbis FLAC) buscando años válidos con Regex `\b(19[5-9]\d|20[0-2]\d)\b`. Prohibido usar generadores aleatorios por hash; si no existe fecha real, devuelve `"Sin año"`.
2. **Ordenación Alfabética Natural A–Z (`TrackSortOrder`):**
   * Orden predeterminado: `TITLE_ASC` (A–Z).
   * La función `cleanSortKey` normaliza texto (`Normalizer.Form.NFD`), elimina tildes/diacríticos y símbolos iniciales para ordenar alfabéticamente de forma natural Canciones, Artistas, Álbumes y Playlists.
   * Soporta cambio en vivo entre: `TITLE_ASC` (A–Z), `TITLE_DESC` (Z–A), `ARTIST_ASC` (Artista), `ALBUM_ASC` (Álbum) y `YEAR_DESC` (Año).
3. **DSP en Tiempo Real (`PlaybackParameters` & Hardware `Equalizer`):**
   * **Speed & Pitch Métrico:** Control independiente en pasos de `0.01x` (`0.25x..2.50x` para velocidad, `0.50x..2.00x` para tono) aplicado directamente a `MediaController.playbackParameters`.
   * **Ecualizador Hardware de 5 Bandas (`60Hz`, `230Hz`, `910Hz`, `3.6kHz`, `14kHz`):** Conectado a `android.media.audiofx.Equalizer`. Mapea las ganancias en dB (`-12f..12f`) a milibelios (`bandLevelRange`) sobre las bandas físicas del DAC y persiste los presets (`Izem Studio`, `Plano`, `Graves`, `Voces`, `Acústico`, `Cálido`, `Personalizado`).
4. **Smart Shuffle (`pickSmartNextTrack`) y Sleep Timer:**
   * Algoritmo de puntuación por afinidad (mismo artista +35, mismo álbum +20, misma década +30, mismo formato +15) excluyendo las últimas pistas reproducidas en `recentHistoryUris`.
   * Temporizador de apagado real con corrutina (`15m`, `30m`, `60m`) que pausa el `controller` al finalizar.
5. **Sistema de Letras Sincronizadas (`AuraSyncLyricsView` & `loadBestLyrics`):**
   * Polling de posición en `PlayerViewModel` a **50ms** cuando `isPlaying == true` (250ms en pausa).
   * Prioridad 1: Archivo `.lrc` local en la misma carpeta del audio (`file://` o `content://` vía `DocumentFile`).
   * Prioridad 2: Búsqueda online en **LRCLIB** (`https://lrclib.net/api/search?track_name=...&artist_name=...`) limpiando antes tags como `(Remastered)`, `[Official Audio]`, etc.
   * **Filtro crítico de duración:** Recorre el JSON de LRCLIB y selecciona exclusivamente el `syncedLyrics` cuya duración tenga la menor desviación (`abs(itemDur - durationSec)`) respecto a la pista local, cacheándolo en `filesDir`.
   * **Sincronización Palabra por Palabra + Offset en Vivo:** Interpolación ponderada por longitud silábica de cada palabra y controles inferiores `-0.2s` / `+0.2s` (`lyricsOffsetMs` persistido en `SharedPreferences`).

---

## 4. ESTADO ACTUAL DEL CÓDIGO Y PUNTOS CRÍTICOS A VIGILAR

* **Archivos recién refactorizados y cerrados:**
  * `app/src/main/AndroidManifest.xml` (Usa `@android:style/Theme.DeviceDefault.NoActionBar` para no depender nunca de estilos XML externos borrados y fija `android:label="Izem"`).
  * `app/src/main/java/com/example/miplayerv13/viewmodel/PlayerViewModel.kt`
  * `app/src/main/java/com/example/miplayerv13/components/IzemStudioEngine.kt`
  * `app/src/main/java/com/example/miplayerv13/screens/PlayerScreen.kt`
* **Problemas técnicos conocidos / Deuda técnica pendiente para el Release v1.0.0 en GitHub:**
  1. **`audioSessionId` del Ecualizador Hardware:** Actualmente `initHardwareEqualizer(0)` se enlaza a la sesión `0` global. En algunos dispositivos Android modernos (como HyperOS / Android 14+), enlazar a la sesión `0` puede ser ignorado o lanzar excepción silenciosa. Lo ideal es obtener el `audioSessionId` real desde `ExoPlayer` en `MediaPlaybackService` y exponerlo al `PlayerViewModel` o instanciar el `Equalizer` dentro del propio `MediaPlaybackService`.
  2. **Re-escaneo y actualización de años en pistas antiguas de Room:** Si una canción ya estaba guardada en la base de datos SQLite (`AppDatabase`) antes de mejorar el extractor de metadatos, `extractAndSaveMetadata` hace `if (existing == null)` y no actualiza el campo `year` en disco si antes se guardó como `"----"`. Hay que permitir un *upsert* o actualización de metadatos al re-escanear.
  3. **Vinculación de Ajustes DSP adicionales:** En `IzemSettingsState` existen los toggles `crossfadeSeconds`, `replayGainNormalized` y `vinylAnalogWarmth`, que guardan su estado en preferencias pero aún deben conectarse al procesador de audio real en `MediaPlaybackService`.
  4. **Gestión de Playlists Completa:** Se pueden crear playlists y añadir canciones a `"Favoritos Izem"`, pero falta un menú contextual en cada `TrackGlassRow` para añadir cualquier canción a una playlist personalizada específica o eliminarla de la cola/playlist.

---

## 5. INSTRUCCIONES DE OPERACIÓN INMEDIATA PARA OPENCODE

En cuanto recibas este prompt, ejecuta **obligatoriamente** esta secuencia antes de escribir o modificar una sola línea de código:

1. **Escaneo del Proyecto:** Inspecciona la estructura real del directorio local:
   * Lee `build.gradle.kts` (nivel proyecto y módulo `:app`) y `gradle/libs.versions.toml`.
   * Lista todos los archivos dentro de `app/src/main/java/com/example/miplayerv13/` y `app/src/main/assets/`.
   * Verifica el estado actual de `AndroidManifest.xml`, `PlayerViewModel.kt`, `IzemStudioEngine.kt`, `PlayerScreen.kt` y `MediaPlaybackService.kt`.
2. **Reporte de Verificación Conciso:** Confírmame en menos de 15 líneas que has leído el árbol de archivos, que todo coincide con esta especificación y dime si detectas algún error de compilación o importación pendiente.
3. **Pregunta de Acción:** Pregúntame cuál de las tareas pendientes (o qué nueva función para el Release de GitHub) atacamos primero.