# Gamora para iPhone (Kotlin Multiplatform + SwiftUI)

Fecha: 2026-11-17

## Intención

Pidieron Gamora para iPhone. La app de iOS debe hacer **todo lo que hace la de Android** desde el primer
día: movimientos y recurrentes, metas, presupuestos, análisis y consejos, asistente (Gemini), importar estados
de cuenta (PDF y foto), exportar (CSV/PDF), bloqueo con biometría, avisos, perfil, consentimientos legales, en
español e inglés, para México y Estados Unidos. Se quiere que se sienta **100 % nativa** en iPhone.

Una persona debe poder usar la misma cuenta y ver los mismos datos en Android y en iPhone.

## Metas

- App de iOS en SwiftUI con paridad total de funciones con Android.
- La lógica de negocio se escribe una sola vez en Kotlin (módulo compartido) y la usan las dos apps.
- "Iniciar sesión con Apple" en **iOS y Android** (Apple lo exige si se ofrece Google; en las dos para que la
  cuenta funcione en ambos teléfonos).
- Mismos datos en Firestore, mismas reglas, mismos textos en los dos idiomas.

## No metas

- No se cambian las pantallas de Android (siguen en XML, mismo diseño visual).
- No se usa Compose Multiplatform ni se comparte la interfaz.
- No entra aquí la suscripción (RevenueCat) ni el límite diario de Gemini; van después.
- No se cambia el esquema de Firestore salvo lo que pida "Iniciar sesión con Apple" (si pide algo).

## Anti-metas (sería un fracaso aunque funcione)

- Que la lógica se duplique en Swift y las dos apps calculen distinto (dinero, categorías, lector de estados).
- Que la app de iOS lea más de Firestore que la de Android (la cuota gratuita es del proyecto: 50,000 lecturas
  al día entre las dos apps).
- Que Android deje de compilar o publicarse durante la migración.
- Que una cuenta creada en un teléfono no pueda entrar en el otro.

## Restricciones

- **Mac:** MacBook Pro 2015 (Intel, 16 GB), macOS Sonoma 14.8.9, **Xcode 16.0** con simulador iOS 18.
  Se desarrolla y prueba aquí. El simulador en Mac Intel es **x86_64** (target `iosX64`).
- **App Store:** desde abril de 2026 exige compilar con el SDK de iOS 26 (Xcode 26, que pide macOS 15). Los
  builds para TestFlight y la tienda se compilan **en la nube** (GitHub Actions con runner macOS, o Codemagic).
- **Kotlin 2.4.21:** JetBrains bajó de nivel de soporte los targets Intel de Apple (`iosX64`) y prueba con
  Xcode más nuevo que 16.0. Hay que confirmar con una prueba (Etapa 0) que compila y corre en el simulador.
- Firebase en plan Spark (gratuito); App Check con App Attest en iOS (equivalente de Play Integrity).
- Cuenta de Apple Developer Program (99 USD/año) necesaria para Sign in with Apple, App Attest, TestFlight.
- Reglas del proyecto (CLAUDE.md): dinero en centavos `Long`, categorías por clave, errores amables, textos en
  ambos idiomas, `esAhorro`, no subir llaves ni datos reales.

## Enfoques considerados

1. **Compose Multiplatform** (interfaz y lógica compartidas): un solo código, paridad automática, pero rehacer
   las pantallas de Android y una sensación menos nativa en iOS. *Descartado por el usuario: quiere iOS 100 %
   nativa.*
2. **KMP para la lógica + SwiftUI en iOS + XML en Android** — **elegido**. Android casi no cambia; iOS nativa.
   Costo: dos interfaces que mantener; la paridad depende de disciplina (ver "Paridad").
3. Flutter / React Native: descartado, tira todo el Kotlin existente.

## Diseño

### Estructura

```
Gamora/
  shared/        módulo Kotlin Multiplatform (commonMain, androidMain, iosMain, commonTest)
  app/           Android (XML), depende de :shared
  iosApp/        proyecto Xcode SwiftUI, consume Shared.xcframework
```

- `:shared` con targets `androidTarget`, `iosArm64` (teléfono), `iosX64` (simulador en esta Mac) e
  `iosSimulatorArm64` (runners de la nube con Apple Silicon). Se exporta como XCFramework `Shared`.
- Xcode integra el framework con una fase de build que llama a Gradle (`embedAndSignAppleFrameworkForXcode`)
  o con el XCFramework precompilado; decisión del implementador tras la Etapa 0.

### Qué va al módulo compartido

Lógica pura, hoy sin dependencias de Android (o con muy pocas):

- Categorías (`core/Categoria.kt`), políticas (`VERSION_POLITICAS`), formatos de dinero y centavos.
- Movimientos: modelo, filtros, recurrentes, ventana en vivo de 13 meses, `esAhorro`.
- Metas (cálculo de ahorro acumulado), presupuestos, cambio de moneda.
- Análisis: consejos de ahorro, datos de las gráficas (no el dibujo).
- Asistente: contexto financiero, modelos, límite de cuota.
- Importar: `Importacion`, `NominaCfdi`, `sinia/LectorTablas`, `Palabras`, corrección de OCR, detección de tipo.
  La extracción del texto (PDF/OCR) queda en cada plataforma; el análisis del texto es compartido.
- Exportar: armado del CSV y del contenido del PDF (el dibujo del PDF es por plataforma).
- Las pruebas unitarias existentes de esa lógica pasan a `commonTest` y corren en JVM y en iOS.

Los textos: la lógica compartida no usa `R.string`. Recibe una interfaz (`Textos`) que cada plataforma
implementa (Android con `getString`, iOS con `String(localized:)`). `TextosDePrueba` sigue para las pruebas.

### Qué es nativo en cada plataforma

| Función | Android (sin cambios) | iOS (nuevo) |
|---|---|---|
| Pantallas | Fragments + XML | SwiftUI |
| Auth | Firebase Auth, Credential Manager (Google) | Firebase Auth iOS, GoogleSignIn, AuthenticationServices (Apple) |
| Datos | Firestore Android | Firestore iOS SDK, mismas colecciones y campos |
| Gemini | Firebase AI Logic | FirebaseAI iOS SDK |
| App Check | Play Integrity | App Attest (DeviceCheck en desarrollo: proveedor de depuración) |
| PDF / foto | PDFBox, ML Kit | PDFKit, Vision |
| Bloqueo | BiometricPrompt | LocalAuthentication (Face ID / Touch ID) |
| Avisos | WorkManager + notificaciones | UserNotifications |
| Preferencias | DataStore | UserDefaults |
| Crashlytics / Analytics | igual que hoy (Analytics solo con consentimiento) | SDKs de iOS, misma regla de consentimiento |

Firestore en iOS sigue las mismas reglas de lectura que Android: solo 13 meses de movimientos en vivo, historial
desde caché, escrituras locales que suben al reconectar. Los nombres de colecciones y campos (`users`,
`movimientos`, `recurrentes`, `metas`, `preferencias`, `consentimientos`, `chat`) se toman de constantes del
módulo compartido para que no se separen. `firestore.rules` no cambia.

### Textos en iOS

Un script (en `scripts/`, junto al generador de páginas legales) convierte `values/strings.xml` y
`values-en/strings.xml` (≈500 textos, 5 plurales) a un `Localizable.xcstrings`, convirtiendo formatos
(`%1$s` → `%1$@`, plurales). Se corre al cambiar textos; una prueba o paso de build falla si están desfasados.
Los textos legales (`politica_privacidad`, `terminos_condiciones`) salen de la misma fuente.

### Iniciar sesión con Apple (iOS y Android)

- iOS: `ASAuthorizationAppleIDProvider` + nonce → `OAuthProvider.credential(providerID: "apple.com")`.
- Android: `OAuthProvider.newBuilder("apple.com")` de Firebase (flujo web), botón en login y registro con el
  mismo estilo que el de Google (texto nuevo en ambos `strings.xml`).
- Configuración: App ID con Sign in with Apple, Services ID y llave en Apple Developer; proveedor Apple activado
  en Firebase Auth.
- Correo oculto de Apple: la cuenta se identifica por el UID de Firebase, no por el correo. El nombre solo llega
  la primera vez; se guarda entonces.
- Eliminación de cuenta (`AuthRepository`): para cuentas Apple se revoca el token con Apple, como exige la tienda.
- Revisar en el diseño de cuenta y seguridad (`2026-11-15-cuenta-y-seguridad-design.md`) que reautenticación y
  vinculación de proveedores cubran Apple.

### Paridad

- Cada función nueva o cambio de comportamiento se hace primero en `:shared` y luego en las dos interfaces.
- Una lista de pantallas y funciones (checklist en este directorio o en el plan) marca el estado en Android e
  iOS; no se publica iOS hasta tener todo marcado.

### Compilar y publicar iOS

- Desarrollo diario: Xcode 16.0 en esta Mac, simulador iOS 18 y un iPhone por cable.
- TestFlight / App Store: flujo en la nube con Xcode 26 que compila `:shared`, firma y sube. Certificados y
  perfiles como secretos del servicio, nunca en git (igual que `gamora-produccion.jks`).
- `GoogleService-Info.plist` no va a git (como `google-services.json`); se agrega a la lista de CLAUDE.md.

## Decisiones tras la revisión (decisiones del asistente, revisables)

- **Capa de datos compartida.** El acceso a Firestore y Auth que hoy encapsula reglas de cuota (ventana de 13
  meses, historial desde caché en `GamoraTransactionStore`, `.alGuardar`, `EstadoDatos.reportar`) se mueve a
  `:shared` con el SDK de Firebase para Kotlin Multiplatform de GitLive (`dev.gitlive:firebase-*`), que por
  dentro usa los SDKs oficiales de cada plataforma. Así las reglas de lectura se escriben una vez y iOS no puede
  leer más que Android. Gemini, App Check, Crashlytics y Analytics siguen nativos en cada app (la tabla de
  arriba aplica a ellos; para Auth y Firestore manda esta decisión, salvo los botones nativos de Google/Apple,
  que entregan la credencial a `:shared`).
- **Qué se mueve en la Etapa 1.** Se mueven los archivos ya limpios y, donde la lógica vive dentro de un
  Fragment o Activity, se extrae a funciones o clases en `:shared` de forma gradual, una función por cambio,
  con Android compilando y con pruebas en cada paso. No es un gran refactor de una vez.
- **Versión de Kotlin.** Todo el proyecto usa un solo compilador. Si Kotlin 2.4.21 no sirve con Xcode 16.0 en
  `iosX64`, se baja la versión de Kotlin de todo el proyecto (y AGP si hace falta) o se prueba solo en el iPhone
  por cable; se decide con el resultado de la Etapa 0.
- **Mismo correo, otro proveedor.** Firebase se mantiene en "una cuenta por correo". Si alguien entra con Apple y
  ese correo ya existe con Google o contraseña, se le pide entrar con su método original y se vincula Apple a esa
  cuenta (`linkWithCredential`). Con el correo oculto de Apple no hay coincidencia: es una cuenta nueva; desde
  Perfil se puede vincular Apple a una cuenta existente para evitarlo.
- **Publicación por partes.** Las Etapas 1 y 2 se publican en Play por su cuenta. Al agregar Apple como forma de
  entrar se actualiza la política de privacidad (Apple como proveedor de inicio de sesión), se sube
  `VERSION_POLITICAS` y `firestore.rules`, y se regeneran las páginas de `docs/`.
- **Desarrollo en simulador.** iOS usa el proveedor de depuración de App Check con su token registrado en la
  consola de Firebase (como el `firebase-appcheck-debug` de Android); el asistente funciona así en el simulador.

## Etapas

0. **Prueba de viabilidad (desechable):** módulo `:shared` mínimo con Kotlin 2.4.21, framework en un proyecto
   SwiftUI vacío, corre en el simulador `iosX64` con Xcode 16.0. Si falla, decidir: fijar una versión de Kotlin
   que lo soporte para `:shared`, o usar solo el iPhone por cable (`iosArm64`).
1. **Módulo compartido:** mover la lógica pura y sus pruebas; Android usa `:shared`. Android debe compilar, pasar
   pruebas y lint igual que antes. Se puede publicar.
2. **Iniciar sesión con Apple en Android** (y configuración en Apple/Firebase).
3. **App iOS base:** proyecto Xcode, Firebase, App Check, login (correo, Google, Apple), consentimientos,
   bienvenida, bloqueo, textos.
4. **Pantallas iOS** en el orden de uso: inicio, movimientos y recurrentes, metas, presupuestos, análisis, perfil,
   asistente, exportar, importar estados de cuenta, avisos.
5. **Nube y TestFlight:** flujo de build, primera versión de prueba interna.

## Lo que queda al implementador

- Integración de Xcode con Gradle (fase de build vs. XCFramework precompilado) y si se usa SKIE para
  que las `suspend`/`Flow` se vean naturales en Swift.
- Versión mínima de iOS (propuesta: iOS 16, lo que exigen los SDKs actuales de Firebase y SwiftUI moderno).
- Elección entre GitHub Actions y Codemagic para la nube.
- Detalle del dibujo de gráficas en iOS (Swift Charts, propuesto).
