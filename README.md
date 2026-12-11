# HackBravia v0.8.4 — Cuentas e historial

La [revisión v0.8.4](docs/REVISION-V084.md) reúne la preparación de cuentas, la comprobación en la Bravia, el puente de DFlix y las pruebas. `PREPARAR.cmd` compila en el PC. Las nueve portadas originales se incluyen en el APK y rotan cada cinco minutos.

---

Ver [revisión v0.7](docs/REVISION-V07.md). Portadas incluidas y revisadas, rotación automática cada 5 minutos. Ejecuta INSTALAR.cmd y confirma con S; no hay descargas de portadas ni cambio de HOME. PREPARAR.cmd solo compila.

## v0.5 en el PC

La [guía de portadas e historial](docs/COLECCION-Y-HISTORIAL.md) describe la colección, cómo añadir arte sin recompilar y el diagnóstico de reproducción en la Sony. El modo `.\instalar-tv.ps1 -SoloCompilar` genera el APK en el PC.

Launcher y centro multimedia personal para una Sony Bravia con Android TV 9 (API 28). Sin anuncios ni IA. Diseño cyberpunk de carácter futurista, punk, misterioso y agresivo, con navegación de televisión inspirada en la jerarquía de Apple TV y Dispatch.

## Continuar el desarrollo

Leer [AGENTS.md](AGENTS.md), [estado de trabajo](docs/ESTADO.md), [dirección visual](docs/DISENO.md), [plan de integraciones](docs/ROADMAP.md) y [diagnóstico](docs/DIAGNOSTICO.md). Las integraciones de plataformas deben usar datos reales; no simular visionados, episodios, carátulas ni soporte de formatos.

## Compilar

JDK 17 o compatible con AGP 8.7.3, Android SDK 35 y Gradle Wrapper 8.9.

- Windows: gradlew.bat :app:assembleDebug
- Linux/macOS: ./gradlew :app:assembleDebug

APK: app/build/outputs/apk/debug/app-debug.apk. Firma debug local: conservar la misma clave de firma para actualizar una instalación existente. No guardar claves ni credenciales en Git.

Instalar únicamente en la BRAVIA autorizada mediante ADB, tras confirmar el modelo y el destino. Actividad: com.hackbravia.home/.HomeActivity.

Repositorio público. Copia saneada de la revisión 9222629: sin fotogramas de terceros, fuentes empaquetadas ni datos de uso personal. Las imágenes de contenido futuro deberán proceder de fuentes autorizadas. La maqueta visual está aprobada; esta implementación sigue sin compilar ni probar en hardware. Ver docs/REVISION-APPLE-CYBER.md. Para compilar e instalar en Windows: ` .\instalar-tv.ps1 -Tv "IP_DE_LA_TV:5555" ` (solicita confirmación antes de instalar).

## v0.4: instalación local
Descomprimir el ZIP completo en una carpeta nueva. Ejecutar INSTALAR.cmd. Usa Java 17 y el SDK ya instalados, descarga portadas de catálogo, compila y pide confirmación antes de actualizar la TV. No publicar los JPG descargados. Ver docs/DISENO-V04.md.



## v0.8 — integración DFlix

`PREPARAR-TODO.cmd`: actualiza el código local de DFlix con copia de seguridad y compila ambas aplicaciones sin tocar la TV. `INSTALAR-TODO.cmd`: lo mismo, y pide S antes de instalar los dos APK. Puede pedir seleccionar el proyecto actual de DFlix si no lo encuentra. No borra apps ni activa permisos. Tras instalar: Ajustes de HackBravia → Compartir catálogo DFlix → Autorizar. Para Netflix/Movistar+, `AUTORIZAR-HISTORIAL.cmd` es opcional, con consentimiento explícito. No garantiza títulos de plataformas que no publican datos. Véase `docs/REVISION-V08.md`.

## 0.8.1 — Corrección de navegación

Usar `INSTALAR.cmd` únicamente para HackBravia (S para instalar cuando la televisión esté libre). No actualiza DFlix ni concede permisos. `PREPARAR.cmd` compila sin instalar. `DIAGNOSTICO-NAVEGACION.cmd` recoge el registro de fallos sin cambiar la pantalla. `PROBAR-MANDO.cmd` ejecuta la prueba direccional tras confirmación expresa. Véase `docs/REVISION-V081.md`. No se ha compilado Android en el entorno de ChatGPT ni probado en la Bravia.

## 0.8.2 — Cierre confirmado por Logcat

Corrige las tres operaciones de etiqueta de miniaturas de ambientes que usaban `android.R.id.custom`. Ahora usan `R.id.keyart_loading`, declarado en los recursos propios. Añade filas de continuar viendo independientes para las plataformas instaladas reconocidas, sin inventar historial. Conserva la cuadrícula, las nueve portadas y el intervalo de 300.000 ms. Solo instalar HackBravia con `INSTALAR.cmd` (S); DFlix no se modifica. `PROBAR-MANDO.cmd` realiza un recorrido extendido tras consentimiento; no se ha ejecutado en la TV desde ChatGPT. La disponibilidad de títulos sigue dependiendo de los metadatos de cada plataforma y del puente DFlix autorizado. No se han cambiado permisos ni HOME.

## v0.8.5
Recuperación del banner al subir y ampliación de la colección. Consulta `docs/REVISION-V085.md`. Las imágenes externas son de uso local y están excluidas de Git.
