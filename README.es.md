<div align="center">

# Canta · unicanta

**Desinstala aplicaciones del sistema sin root**

[简体中文](README.zh-CN.md) | [English](README.md) | [繁體中文](README.zh-TW.md) | [日本語](README.ja.md) | [한국어](README.ko.md) | [Русский](README.ru.md) | **Español** | [Français](README.fr.md) | [Deutsch](README.de.md) | [Português (BR)](README.pt-BR.md) | [Tiếng Việt](README.vi.md) | [Türkçe](README.tr.md) | [हिन्दी](README.hi.md) | [العربية](README.ar.md)

Basado en el proyecto upstream Canta, con autorización de [Shizuku](https://shizuku.rikka.app/),
nombre de paquete `io.github.a303562915.unicanta`, nombre en clave interno **unicanta**.

</div>

---

## Qué hace este fork

El Canta upstream es «elige una app → pulsa la papelera → desinstala». Esta rama añade tres cosas
**antes y después de desinstalar**: saber qué estás borrando (reglas por dispositivo + planes de la comunidad),
poder darte cuenta de un error (señales de rescate ante bootloop + protecciones para lotes grandes)
y **no depender de los servidores upstream** (backend de telemetría propio, autoalojable y totalmente offline).

| Área | Upstream | Este fork |
|---|---|---|
| Idioma de la interfaz | Mayoritariamente inglés | Traducción completa al chino; nombres de apps y opciones de ajustes en chino |
| ID de la app | `io.github.samolego.canta` | `io.github.a303562915.unicanta` |
| Backend de telemetría | Servidor del upstream | Cloudflare Workers + D1; referencia independiente en `server/node` |
| Recomendaciones de desinstalación | Listas de debloat genéricas | Reglas de seguridad según **marca / modelo / versión de ROM** |
| Señal de rescate ante bootloop | No existe | Nuevo evento `restored` (el build no cambió pero la app volvió a instalarse = rescate manual), se cuenta aparte en la puntuación |
| Desinstalación masiva | Se ejecuta directamente | Antes de lotes grandes se muestra una advertencia con la lista de «paquetes instalados después del lote anterior» |
| Planes de la comunidad | No existe | Subir / leer / votar / comentar, con deduplicación por identidad de instalación |
| Adaptación a ROM | Algunas ROM no dejan leer la lista de paquetes | Solución alternativa y entrada de autorización para la lista de paquetes oculta en HyperOS / MIUI |

---

## Cambios principales

### 1. Telemetría con Cloudflare

El cliente (`util/Telemetry.kt`) envía análisis opcionales de paquetes al servicio Cloudflare de este proyecto. El código del Worker y las migraciones D1 se publican en [`edge/`](edge/).

| Ruta | Función |
|---|---|
| `POST /api/v1/telemetry-challenges` | Emitir un challenge de Proof of Work de un solo uso |
| `POST /api/v1/telemetry-events` | Validar y aceptar eventos anónimos de paquetes |
| `GET /api/v1/package-scores` | Leer las puntuaciones globales agregadas de paquetes desde D1 |

Las puntuaciones específicas de ROM también usan las instantáneas públicas sin conexión. El cliente ya no tiene un endpoint de base de datos antiguo ni un ajuste de compilación para una clave API. La compilación y la validación se ejecutan en GitHub Actions.

[`server/node/`](server/node/) se conserva como implementación SQLite independiente del protocolo de telemetría original y referencia para despliegues separados; la aplicación actual usa las rutas Cloudflare anteriores.

**La Proof of Work es idéntica a la del cliente en `util/Pow.kt`**, el servidor no necesita confiar en lo que reporta el cliente:

```
prefix = challenge + ":" + hex(sha256(payload)) + ":" + x
通过条件：sha256(prefix) 前 8 字节大端 < floor(2^64 / (10000 * 事件数))
```

Un mismo challenge reenviado se rechaza, y si el payload se altera la verificación de PoW falla.

### 2. Evento `restored` y protección para desinstalaciones masivas

Tipos de evento: `uninstalled` / `survived_reboot` / `reinstalled` / `voided` / **`restored`**.

`restored` es nuevo en este fork: si el paquete vuelve a instalarse sin que cambie el número de build,
solo puede haberlo hecho una persona a mano; es la única fuente de datos de «este lote de desinstalaciones
evitó un bootloop» y la señal con más peso en la puntuación.

Comportamiento de interfaz asociado: cuando el lote de desinstalación es demasiado grande se muestra primero
`UnsafeSelectionDialog`; los paquetes que aparecieron después del lote anterior se señalan por nombre,
y los lotes que se recuperaron se destacan aparte en la lista (`RestoreSuspectsDialog`).

Umbrales de puntuación (definidos por este proyecto, el upstream no los publica):

```
uninstalls < 5                              -> INSUFFICIENT
restored / uninstalls >= 15%                -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 30% -> BOOTLOOP
(reinstalled + restored) / uninstalls >= 10% -> BREAKS
survived >= 50% 且上面 <= 2%                -> SAFE
其余                                         -> UNCLEAR
```

### 3. Página de seguridad del dispositivo y reglas de desinstalación

`util/SafetyRules.kt` eleva la pregunta «¿se puede borrar este paquete?» del nombre del paquete
a una **decisión por dispositivo**: las reglas vienen de `files/safety_rules.json`, se cruzan por
`brand / model / rom / romVersion` y producen tres niveles `SAFE` / `RISKY` / `CRITICAL`. El perfil del
dispositivo (incluido el fingerprint) se usa solo en el propio teléfono y **no se sube**; eso es justo
lo que la telemetría promete no enviar.

`SafetyRulesScreen` tiene dos pestañas: las reglas que coinciden con este dispositivo + la entrada
a los planes de la comunidad.

### 4. Planes de la comunidad

`data/community/PlanRepository.kt`: un plan es un lote de paquetes borrados en un teléfono y ya validado
por un reinicio. Se admite subir, leer completo, votar y comentar; cada instalación tiene su propia identidad
y solo quien subió un plan puede borrarlo; las subidas de prueba se marcan y no entran en la clasificación
normal. Cloudflare D1 sirve el contenido de la comunidad; el esquema público está en [`edge/migrations/`](edge/migrations/) y las reglas de acceso en [`edge/src/`](edge/src/).

### 5. Rediseño de la interfaz

- Barra inferior flotante tipo cápsula `FloatingPillBar`: esquinas redondeadas con efecto esmerilado, icono arriba y texto abajo, cuatro accesos con etiquetas fijas en chino;
- La primera pestaña pasa a ser un **ranking de desinstalaciones por votos**;
- Filas de lista más densas y estado seleccionado en forma de cápsula más ancha;
- **Página de trucos del sistema** (`TweaksScreen` + `util/RomTweaks.kt`): ordenada en cinco grupos Xiaomi / OPPO / vivo / Huawei / Samsung,
  el grupo del dispositivo actual va primero y el título dice directamente «Disponible en este dispositivo» en lugar del nombre del fabricante más una línea «tu sistema»; solo esos cinco grupos, sin «otros» ni «general»; dentro del grupo hay funciones pulsables:
  restaurar todas las apps desinstaladas, al pulsar se avisa primero y se confirma cuántas se van a reinstalar, luego se restauran una a una, junto con el comando equivalente `pm install-existing`;
- Página de detalle del plan, diálogo de subida y lista de comentarios.

### 6. Adaptación a ROM y permisos

- `hasInstalledAppsPermission()` pasa a usar explícitamente `packageManager.checkPermission(...)`,
  porque en algunas ROM la consulta de permiso devuelve siempre `false`;
- Se solicita `com.android.permission.GET_INSTALLED_APPS` en tiempo de ejecución;
- La lista de paquetes se lee preferentemente del runtime privilegiado y, si no se puede, se muestra un diálogo que guía a activar el interruptor «lista de paquetes» de la ROM (HyperOS / MIUI);
- Esa entrada de autorización está siempre visible en la interfaz, no escondida en los ajustes.

### 7. Compilación y CI

- `applicationId` propio; en release se activa la compresión R8 y se completan las reglas keep que faltaban;
- Se añade tiempo límite a la descarga del wrapper de Gradle para que el CI no se quede colgado bajando la distribution;
- `pull_request_build.yml` — comprueba las pruebas compartidas y las compilaciones Android, de escritorio y WASM para los PR.
- `build.yml` — ejecuta las pruebas y genera el Debug APK de los cambios en `master`.
- `development-release.yml` — publica la versión preliminar `dev` firmada y continua al hacer push a `master`.
- `release.yml` — publica una versión estable firmada con sumas de verificación y atestación mediante una etiqueta `v*` o ejecución manual.

---

## Instalación

Igual que en el upstream: necesitas Shizuku (en Android 16 se recomienda la [versión fork](https://github.com/thedjchi/Shizuku)).

1. Instala y activa [Shizuku](https://shizuku.rikka.app/guide/setup/);
2. Instala el APK que compila este repositorio: toma el paquete firmado directamente de la
   [página de descarga](https://303562915.github.io/unicanta/) o de
   [Releases](https://github.com/303562915/unicanta/releases), no hace falta compilar nada;
3. Elige una app → pulsa la papelera.

> [!Warning]
> **Aviso legal**: úsalo bajo tu responsabilidad. Desinstalar **apps críticas** provoca un bootloop y solo
> se arregla restaurando los ajustes de fábrica.
> Algunas apps de oplus se sabe que rechazan la desinstalación; ver el issue #338 del upstream.

## Compilación

**No se compila en local**: toda la compilación y la validación se ejecutan en GitHub Actions. No hace falta preparar JDK ni caché de Gradle en local.

- `pull_request_build.yml` — comprueba las pruebas compartidas y las compilaciones Android, de escritorio y WASM para los PR.
- `build.yml` — ejecuta las pruebas y genera el Debug APK de los cambios en `master`.
- `development-release.yml` — publica la versión preliminar `dev` firmada y continua al hacer push a `master`.
- `release.yml` — publica una versión estable firmada con sumas de verificación y atestación mediante una etiqueta `v*` o ejecución manual.

## Regresión local

```bash
# 自托管单文件后端
cd server/node && node test/e2e.test.mjs
```

Cubre: escritura normal, rechazo de un challenge reenviado, payload alterado → fallo de PoW, tipo de evento inválido,
los cinco verdict, consultas a nivel de versión de ROM y de familia, `purge_raw_events`.

## Privacidad

- Solo se guardan `brand` / familia de ROM / versión mayor de ROM / SDK, además del tipo de evento y el cubo del lote;
- Modelo, número de build, fingerprint e ID de instalación **nunca se suben**;
- Los eventos crudos se descartan a los 35 días con `purge_raw_events()`, solo quedan los agregados;
- El código de [`edge/`](edge/) describe las lecturas, escrituras y comprobaciones de identidad actuales en Cloudflare. Las interfaces públicas ofrecen contenido público y agregados; consulta los detalles en la [política de privacidad](privacy_policy.md).

## Directorios

| Ruta | Contenido |
|---|---|
| `composeApp/` | UI y lógica de negocio compartidas (Compose Multiplatform) |
| `androidApp/` | Envoltorio de Android, manifiesto, iconos |
| `desktopApp/` `webApp/` | Envoltorio de escritorio y web |
| `server/node/` | Backend autoalojado de un solo archivo + pruebas e2e |
| `docs/` | Sitio de documentación VitePress |
| `packages/` | Paquetes auxiliares específicos de plataforma |

## Pendientes conocidos

- Este fork no hace firma ni distribución de release; `build.yml` ya admite producir el Release APK
  cuando se configuran secrets como `CANTA_KEYSTORE_BASE64`, y si no están, la tarea se salta automáticamente.

## Agradecimientos

- **Canta**: la base de este proyecto;
- [Universal-Debloater-Alliance](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation/): fuente de las listas de debloat y de las recomendaciones de seguridad;
  > El cliente **no se conecta directamente** al upstream: `bloat-list-sync.yml` sincroniza cada semana
  > el `uad_lists.json` del upstream a `site/bloat/bloat_list.json` de este repositorio (con un `_sync_meta.json`
  > que registra el commit del upstream), y la app lee por defecto esta copia propia.
  > Las discrepancias de nivel no van al upstream ni a la base de datos, sino a `site/bloat/level_fixes.json`
  > de este repositorio: quien quiera cambiarlo abre un issue siguiendo `.github/ISSUE_TEMPLATE/level-correction.md`,
  > el mantenedor pone la etiqueta `level-fix-confirm`, `bloat-corrections.yml` lo verifica y lo fusiona en ese archivo,
  > y en una semana el cambio se aplica solo en todos los teléfonos, sin publicar versión.
- [@RikkaApps](https://github.com/RikkaApps): Shizuku;
- Iconos de [icon kitchen](https://icon.kitchen).

Huella SHA-256 del certificado del paquete de distribución del upstream (sirve para verificar el paquete **del upstream**, no los artefactos de este fork):

```
0A:26:40:31:7C:43:27:21:88:C3:E1:31:94:C1:54:60:69:1F:12:C3:9E:A1:9B:BA:72:7D:D6:7F:B5:62:89:D4
```

## Capturas

| <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-main.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-search.png"> | <img width="220" src="metadata/en-US/images/phoneScreenshots/screenshot-uninstall-dialog.png"> |
|:---:|:---:|:---:|
| Interfaz principal | Búsqueda | Desinstalar |

Las capturas son de la versión del upstream; en este fork la interfaz ya usa barra inferior tipo cápsula y etiquetas en chino.
