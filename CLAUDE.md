# Gamora

App de finanzas personales (Android, Kotlin con vistas XML) para México y Estados Unidos, en español
(idioma base) e inglés. Backend: Firebase (proyecto `gamora-67`, plan gratuito Spark): Auth, Firestore,
App Check (Play Integrity), AI Logic (Gemini), Crashlytics, Analytics (solo con consentimiento).

Versión actual: **1.0** (`versionCode` 5), la primera que no es beta (antes: 1.1 a 1.3 beta). `versionCode`
siempre sube, en cada APK o bundle que se reparta.

## Compilar y probar

- Windows (Git Bash): `JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest :app:assembleDebug -q`
- Mac: `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"` y
  `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Firebase CLI y GitHub CLI están en `~/.local/bin`.
- Lint debe quedar sin errores: `./gradlew :app:lintDebug` (incluye `MissingTranslation`).
- La versión de depuración solo incluye `arm64-v8a` (para instalar rápido por cable).
- Probar la versión de producción (R8) en el teléfono sin desinstalar: `./gradlew :app:assembleRelease` y volver
  a firmar `app-release.apk` con la llave de depuración (`apksigner sign --ks ~/.android/debug.keystore`). En esa
  instalación el asistente falla por App Check (esa firma no es la de producción).
- AGP se queda en la serie **9.3** (`gradle/libs.versions.toml`): es la más nueva que acepta el Android Studio de
  Windows. No aceptar en la Mac la actualización de AGP hasta actualizar Android Studio en Windows.
- Reglas de Firestore: `firebase deploy --only firestore:rules --project gamora-67` (pedir permiso antes).

## Firmas y App Check

- Hay tres firmas: depuración de Windows, depuración de la Mac y producción (`gamora-produccion.jks`). Pasar de
  una a otra en el mismo teléfono exige desinstalar (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`; pedir permiso antes).
- La huella de cada firma va en Firebase (SHA-1 y SHA-256) **y** en la llave de API de Android (Google Cloud ›
  Credenciales › "Android key", restricción "Apps de Android", SHA-1).
- Depuración: App Check usa un token por instalación (sale en logcat) que se registra en la consola. Es
  secreto: no mostrarlo en el chat ni subirlo a git. Al desinstalar cambia.
- Producción **fuera de Play Store**: `./gradlew :app:assembleRelease` →
  `app/build/outputs/apk/release/app-release.apk`. Probado en un teléfono el 2026-12-02: entrar con correo, con
  Google y el asistente funcionan sin tokens. Requiere, en App Check › Play Integrity, no exigir
  `PLAY_RECOGNIZED` ni `LICENSED` (nivel mínimo: integridad del dispositivo), la SHA-256 de producción
  registrada y la Play Integrity API habilitada. Cuota: 10,000 solicitudes al día por proyecto.

## Archivos que no están en git (pásalos a mano)

- `app/google-services.json` (desde la consola de Firebase).
- `gamora-produccion.jks` y `keystore.properties` (firma de producción; nunca a git).
- `local.properties` (Android Studio lo crea), `scripts/` (generador de páginas legales).

## Reglas del proyecto

- Todo texto visible va en `res/values/strings.xml` y su traducción en `res/values-en/strings.xml`.
  En código: `texto(R.string.x, args)` / `textoPlural(...)` (`core/Textos.kt`). Las pruebas usan `TextosDePrueba`.
- Errores para la persona: `mensajeDeError(error, R.string.porDefecto)` (`core/Errores.kt`), nunca
  `error.localizedMessage` (Firebase responde en inglés técnico).
- Escrituras con una pantalla esperando: `.alGuardar(...)` (sin internet no se queda colgada). Las demás
  escrituras no esperan al servidor: Firestore las aplica en el teléfono y las sube al reconectar.
- Lecturas: cuidar la cuota gratuita (50,000 al día por proyecto). Movimientos: solo 13 meses en vivo y el
  historial desde el caché (`GamoraTransactionStore`). Errores de carga → `EstadoDatos.reportar(...)`.
- Diálogos: `dialogo(context, IconoDialogo.X)` (`core/ui/Dialogos.kt`); con varios campos,
  `contenidoDesplazable(...)` en lugar de `setMessage`; márgenes de 24 dp; no cambiar el color del texto
  del botón principal (en acciones peligrosas el fondo ya es rojo).
- `dialogo(...)` también protege su ventana con `FLAG_SECURE` y permite cerrarla al bloquear
  (`cerrarDialogosAbiertos`): no crear diálogos con `MaterialAlertDialogBuilder` directo.
- Listas que vienen de Firestore: mientras `cargado` sea false mostrar `crearEstadoCargando(...)`, no "vacío".
- Registro: a Inicio solo se entra con correo verificado y perfil (`AuthRepository.puedeEntrar`,
  `VerificarCorreoScreen.entrar`). El siguiente paso lo decide `estadoRegistro` (`core/auth/EstadoRegistro.kt`). Una
  cuenta verificada sin perfil **nunca se borra**: se piden los datos que faltan (`CompletarRegistro.kt`). Solo se
  borra la que este teléfono anotó como eliminación pendiente.
- Reglas de Firestore: escribir exige correo verificado y que la cuenta no se esté eliminando
  (`puedeEscribirDatos`, marca `eliminando` en el perfil); borrar solo exige ser la persona dueña.
- Si la cuenta se eliminó desde otro teléfono, al abrir se borra la copia local (`comprobarCuentaVigente`).
- Asistente: la respuesta vive fuera de la pantalla (`RespuestaEnCurso`) y se descarta si cambia la cuenta. Los
  modelos y su respaldo están en `Modelos.kt` (`MODELOS_GEMINI`; si uno no responde a tiempo, pasa al siguiente).
- Importar: solo se guardan renglones que cumplen las reglas (`esValido`). CSV: `textoCsv(...)` para que Excel no
  ejecute fórmulas. Los archivos se generan fuera del hilo principal.
- Avisos: con el teléfono bloqueado solo se ve un texto genérico, sin montos; al salir de la cuenta se quitan.
- Logo: `drawable/logo_gamora.xml` (pantallas de entrada), `ic_launcher_foreground.xml` y
  `ic_launcher_monochrome.xml` (ícono), fondo `gamora_logo_fondo`. Colores: `docs/paleta-de-colores.md`.
- Correos de verificación y contraseña: Firebase no deja editar el texto (`docs/correos-de-firebase.md`).
- Antes de abrir otra app (elegir archivo, compartir, correo, ajustes): `SalidaBreve.permitir()`, para que
  el bloqueo con huella no se pida al volver.
- Categorías: `core/Categoria.kt`. Firestore guarda la **clave** (`comida`), nunca el nombre. Las reglas
  de Firestore listan las mismas claves (`ReglasCategoriasTest` lo verifica).
- Dinero: siempre centavos en `Long`. "Ahorro" en cualquier dirección (aportar o retirar de una meta) no es
  consumo ni ingreso nuevo (`esAhorro`).
- Versión del aviso y los términos: `core/legal/Politicas.kt` (`VERSION_POLITICAS`). Al subirla, cambiar
  también `firestore.rules` (consentimientos) y la app pedirá aceptarla de nuevo.
- Textos legales: `politica_privacidad` y `terminos_condiciones` en ambos `strings.xml`; las páginas de
  `docs/` (GitHub Pages) se generan con `scripts/generar_paginas_legales.py` (correr después de cambiarlos).
- No subir llaves, contraseñas, estados de cuenta reales ni datos personales; las pruebas usan datos inventados.
- No cambiar el diseño visual sin que el usuario lo pida.
- El usuario hace sus propios commits salvo que pida lo contrario.

## Estructura

- `core/`: autenticación, registro y eliminación de cuenta (`auth/`), categorías, textos, errores y
  conexión (`Errores.kt`, `Conexion.kt`), seguridad (bloqueo con huella), avisos, formato, diálogos y
  accesibilidad (`ui/`).
- `feature/`: entrada y registro (`auth/`: login, register, verificar), inicio, movimientos y recurrentes, análisis, metas, presupuestos, perfil (`ProfileFragment`
  más un archivo por tema: `PerfilCuenta`, `PerfilPreferencias`, `PerfilPrivacidad`, `PerfilRecurrentes`,
  `PerfilAyuda`, `CambioDeMoneda`), asistente (Gemini), exportar (CSV/PDF), bienvenida, importar estados
  de cuenta (`importar/sinia/` lee PDFs y fotos en el teléfono; Gemini solo si no reconoce el formato).
- `docs/superpowers/specs` y `plans`: diseños de cada función y planes aprobados. Leer el diseño de una
  función antes de cambiarla.

## Pendiente antes de publicar

- Respaldar `gamora-produccion.jks` y `keystore.properties` fuera de la computadora: sin ellos no se puede
  actualizar la app a quien ya la tiene.
- Fuera de Play: revisar la verificación de desarrollador de Google para apps instaladas sin tienda.
- Revisión de abogado: `play/para-abogado.md` (confirmar si basta la ciudad como domicilio del responsable).
  Formulario de Play: `play/seguridad-de-datos.md`.
- Prueba interna de Play: subir el bundle firmado con la llave de producción (subir `versionCode` en cada
  envío) y agregar la huella SHA-1/SHA-256 de la llave de firma de Play **en Firebase y también en la llave
  de API de Android** (ver "Firmas y App Check"). Sin esto, la app de Play queda bloqueada por completo ("Requests from this Android client application com.gamora are
  blocked": no entra nadie, ni con correo). Lo mismo con cada computadora nueva (su `debug.keystore`).
- Consolas: App Check obligatorio (después de confirmar la prueba interna), restringir la llave de API,
  límite por usuario en AI Logic. Ya activos: protección contra enumeración de correos y contraseñas de 8+
  con números y caracteres especiales.

## Siguiente

Versión para iPhone: lógica compartida con Kotlin Multiplatform, pantallas en SwiftUI y Android sigue en XML
(`docs/superpowers/specs/2026-11-17-gamora-ios-multiplataforma-design.md`). Se prueba en la Mac de 2015 (Xcode
16.0) y los envíos a la tienda se compilan en la nube. Después: suscripción (RevenueCat, prueba de 5 días,
$99/$249/$399 MXN) y límite diario de Gemini (con servidor necesita el plan Blaze; mientras, un límite en la app).
