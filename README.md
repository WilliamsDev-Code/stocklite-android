# StockLite — Inventario Ligero para Android

Aplicación nativa de gestión de inventario para Android (Kotlin + Material Design 3 + SQLite nativo), diseñada para ser rápida, completa, 100% offline y ultra ligera.

## Funcionalidades principales

- **Resumen (Dashboard)**: valor total del inventario a precio de venta, costo invertido, ganancia estimada, conteo de productos/unidades, alertas de stock bajo y agotado con reposición rápida, y gráfica nativa en `Canvas` por categoría.
- **Catálogo de productos**: búsqueda instantánea (nombre, SKU, categoría, ubicación, proveedor), filtros por estado y categoría, ordenamiento, ficha completa con cálculo en vivo de margen y controles rápidos `-1`, `+1` y `Mover`.
- **Kardex (Historial)**: registro automático de entradas, salidas y ajustes con stock anterior/nuevo, fecha/hora y motivo.
- **Ajustes y respaldos**: moneda configurable (`S/`, `$`, `€`, etc.), tema claro/oscuro/automático, categorías personalizadas, exportación CSV compatible con Excel (UTF-8 BOM) para productos y kardex, y respaldo/restauración JSON mediante Storage Access Framework (sin requerir permisos de almacenamiento).
- **Actualizaciones desde GitHub Releases**: configura tu `usuario/repositorio` en *Ajustes → Actualizaciones desde GitHub* (o compila con `-PGITHUB_REPO=usuario/repositorio`). La app revisa `releases/latest`, compara la versión, muestra novedades, descarga el `.apk` con barra de progreso y abre el instalador nativo.

## Compilación

```bash
gradle testDebugUnitTest assembleRelease -PGITHUB_REPO=tu-usuario/tu-repo
```

El APK optimizado con R8 se genera en:
`app/build/outputs/apk/release/app-release.apk`

## Publicar una nueva versión en GitHub

El workflow `.github/workflows/release.yml` compila y publica automáticamente el APK al subir una etiqueta:

```bash
git tag v1.0.1
git push origin v1.0.1
```
