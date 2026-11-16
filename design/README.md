# Referencia de Stitch

Los recursos originales de marca y del PillBox Pro ya están integrados como
recursos locales de Android. Ver [BRAND_ASSETS.md](BRAND_ASSETS.md) para nombres
verificados, dimensiones, optimización, pantallas y validación. La referencia
histórica de Stitch descrita a continuación se conserva.

La exportación `stitch_dispensalud_smart_pill_dispenser.zip` ya estaba disponible y extraída al continuar el trabajo de Antigravity.
Se conservan sus archivos locales en `stitch_export/` y `extracted/`; no se vuelven a extraer ni se eliminan.

Referencias consultadas: `stitch_export/stitch_dispensalud_smart_pill_dispenser/dispensalud_design_system.md`,
el HTML del panel principal y la imagen local del dispensador en `extracted/`.
Se reutilizan el tema, tipografía y componentes Compose que dejó Antigravity, con tarjetas de 20 dp,
paleta oscura y cuatro destinos inferiores.

El prototipo adapta el acceso a una entrada explícita de demostración y muestra los valores de Room.
La fotografía del dispensador incluye cifras incrustadas, por lo que se usa un icono local y textos dinámicos en el panel.
El ZIP, imágenes, SVG y HTML completos quedan excluidos de Git por su tamaño; el documento de diseño queda versionado.
