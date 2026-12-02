# Changelog

## [0.6.1] - 2026-12-02 (entrega 011) — UI Películas/Series — Etapa UI.2 (buscar, avatar, hero, accesos rápidos)

### Añadido
- Barra superior Buscar + avatar circular en las pantallas de Películas y Series (estilo Anime/Manga)
- Hero / cabecera destacada con la primera película o serie en tendencia (backdrop, score, géneros, status, sinopsis)
- Tarjetas de acceso rápido: Géneros, Top rated, Popular, Now playing / On the air
- Layout item_tmdb_page_header.xml y drawable gradient_bottom_scrim.xml

### Cambiado
- TmdbCatalogAdapter: ahora gestiona header de página (TYPE_HEADER) + secciones con carruseles (TYPE_SECTION)
- TmdbCatalogFragment: pasa el ítem hero, cablea búsqueda, avatar y acciones rápidas; el carrusel de trending omite el primer ítem si ya está en el hero
- fragment_tmdb_catalog.xml: padding superior ajustado para el nuevo header

## [0.6.0] - 2026-12-02 (entrega 010) — Rediseño visual de Películas y Series al estilo Kuma (Etapa UI.1)

### Añadido
- Carruseles horizontales por sección en Películas y Series (estilo Anime/Manga)
- Layout item_tmdb_section.xml para encabezado + carrusel
- Badge de puntuación rosa y punto de estado en carátulas TMDB

### Cambiado
- item_tmdb_poster.xml: CardView redondeado 14dp, badge de score y tipografía Poppins
- item_tmdb_header.xml: título + flecha → al estilo de las secciones de Anime/Manga
- TmdbCatalogAdapter: ahora gestiona secciones con carruseles horizontales internos
- TmdbCatalogFragment: LinearLayoutManager vertical de secciones en lugar de grid 2 columnas
- fragment_tmdb_catalog.xml: padding y fondo alineados al resto de Kuma

## [0.5.2] - 2026-12-02 (entrega 009) — Descargas, cookies de Cloudflare, servidores y barras del reproductor

### Añadido
- Reproduccion de videos descargados (se busca el archivo en la carpeta Kuma del episodio)
- Reintento automatico con Referer del dominio cuando un servidor (p. ej. mp4upload) rechaza el video
- Si la imagen no vuelve tras adelantar, el reproductor cambia a decodificacion por software

### Cambiado
- Las barras del sistema se ocultan al empezar, al ocultarse los controles y 2,5 s despues de aparecer

### Corregido
- Cookies: el boton abria el sitio de otra extension (singleTask ignoraba la nueva URL) y usaba la primera fuente en vez de la seleccionada
- Cookies: el User-Agent de la extension no se aplicaba (las cabeceras llegaban en minusculas), asi que cf_clearance no era valida
- Barra de estado y de navegacion que no se ocultaban del todo en el reproductor

## [0.5.1] - 2026-12-02 (entrega 008) — Arreglo pantalla negra del reproductor y sesion de AniList

### Añadido
- Registro de errores del reproductor LibVLC (Vout, errores) en el log

### Cambiado
- LibVLC ya no fuerza el decodificador por hardware; si falla o no hay imagen tras 8 s, reintenta con software

### Corregido
- Pantalla negra al reproducir: R8 eliminaba clases de LibVLC que usa el codigo nativo (reglas keep en proguard-rules.pro)
- AniList: el id de usuario se restaura al iniciar, evitando 'User ID/Name & Type arguments required', consultas repetidas que agotaban el limite de peticiones y progreso sin guardar

## [0.5.0] - 2026-12-02 (entrega 007) — LibVLC como unico motor de video

### Añadido
- Reproductor LibVLC: reanuda donde te quedaste, guarda el progreso en AniList/MAL, episodio anterior/siguiente con autoplay, cambio de servidor, audio, subtitulos (incluye externos), velocidad, aspecto y doble toque para saltar
- Reproduccion de archivos descargados guardados como content://

### Cambiado
- Anime, peliculas, series, torrents y descargas se reproducen solo con LibVLC
- Media3 queda unicamente para el sistema de descargas (DownloadManager, DASH/HLS, DRM offline)
- La resolucion de URL de subtitulos pasa a SubtitleUrlResolver
- Quitadas las dependencias media3-ui, session, cast, effect, nextlib, mediarouter y las librerias ASS de ExoPlayer

### Corregido
- Quitado el registro -vvv de LibVLC, que ralentizaba la reproduccion
- Evitado el attachViews repetido al rotar, que podia lanzar una excepcion
- Compilacion: estilo ExoMediaButton propio (antes venia de media3-ui) para los lectores de manga y novela
- Compilacion: las expresiones when sobre MediaType ahora cubren MOVIE y SERIES

## [0.4.0] - 2026-11-25 (entrega 006) — Kuma en espanol: traduccion de la interfaz

### Añadido
- Traduccion completa al espanol de la interfaz (1.191 textos y 9 listas desplegables): ajustes, listas, lector, reproductor, preguntas frecuentes, avisos y notificaciones
- La app se muestra en espanol automaticamente cuando el idioma del telefono es espanol

### Cambiado
- lint.xml ignora MissingTranslation para que textos sin traducir no bloqueen la compilacion

## [0.3.0] - 2026-11-25 (entrega 005) — Identidad Kuma: carpetas, copias de seguridad, textos y sin donaciones

### Cambiado
- Descargas, capturas, copias de seguridad automaticas y manuales usan la carpeta/nombre Kuma en vez de Dantotsu
- Textos visibles (menu Acerca de, preguntas frecuentes, ajustes, notificaciones, widget, Discord) dicen Kuma; se conservan los creditos y la licencia de Dantotsu
- Reglas de R8 para ML Kit (app/proguard-rules.pro) incluidas en el proyecto
- Eliminadas las donaciones (boton Sponsor, objetivo de donacion y aviso aleatorio)
- Politica de privacidad de Dantotsu e iconos de Discord/Forgejo de Dantotsu ocultos

### Corregido
- La app ya no se cierra al arrancar (R8 eliminaba piezas de ML Kit)

## [0.2.2] - 2026-11-25 (entrega 004) — Diagnostico del cierre al arrancar (volcado de error a Descargas)

### Añadido
- Si la app se cierra por un error, guarda el detalle en Descargas/Kuma-crash.txt para poder diagnosticarlo desde el telefono (no envia nada a Internet)

### Cambiado
- Documentacion del proyecto actualizada con el problema conocido y el nuevo plan de entregas

## [0.2.1] - 2026-11-25 (entrega 003) — Diagnostico del cierre al arrancar (volcado de error a Descargas)

### Añadido
- Si la app se cierra por un error, guarda el detalle en Descargas/Kuma-crash.txt para poder diagnosticarlo desde el telefono (no envia nada a Internet)

### Cambiado
- Documentacion del proyecto actualizada con el problema conocido y el nuevo plan de entregas

## [0.2.0] - 2026-11-25 (entrega 002) — Rebranding Kuma: nombre, paquete, iconos y actualizador

### Añadido
- Iconos de Kuma: launcher adaptativo, icono monocromo (iconos temáticos), icono de notificaciones, logo interno y splash
- Actualizador propio: busca nuevas versiones en las Releases de Jhonnyer457/Kuma y descarga la APK de la ABI del dispositivo
- Opción 'Buscar actualizaciones' y comprobación manual (mantener pulsado el logo en Ajustes) disponibles en esta compilación

### Cambiado
- Nombre de la app: Kuma
- Paquete (applicationId): com.kuma.app
- Enlaces del repositorio y de GitHub apuntan a Jhonnyer457/Kuma
- Textos visibles 'Leer/Ver/Stream en Kuma', 'Perfil de Kuma' y etiquetas del manifiesto

## [0.1.0] - 2026-11-25 (entrega 001) — Base Dantotsu + infraestructura CI/CD

### Añadido
- Código base de Dantotsu 3.2.2 importado como punto de partida
- Integración automática de entregas ZIP, compilación firmada y publicación de Releases
- Documentación persistente del proyecto

### Cambiado
- Versión y firma de la APK controladas por CI (app/build.gradle.kts)

