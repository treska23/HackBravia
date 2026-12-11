# Instrucciones permanentes para Codex

- Responder en español; implementar en incrementos pequeños y verificables.
- Priorizar rendimiento en Android 9/API 28, navegación completa con cruceta y mando, legibilidad a distancia, inicio rápido y poco consumo. No añadir IA, publicidad, recomendaciones comerciales ni dependencia obligatoria de PC.
- Mantener Projectivy como respaldo. No hacer root, deshabilitar paquetes del sistema, modificar firmware, tocar la configuración HDMI o cambiar el launcher por defecto sin autorización expresa y plan de recuperación.
- No inventar datos del catálogo, fechas, episodios, historial, resolución, HDR o compatibilidad. Mostrar estados de integración pendientes y distinguir reproducción confirmada de acceso directo.
- Consultar APIs oficiales y licencias; no usar scraping frágil como única solución, ni copiar código de terceros sin auditar su licencia. Mantener tokens OAuth fuera de Git; emparejamiento local y autenticación para DFlix; mínimo acceso y permisos.
- Examinar el código real de DFlix y SonyBraviaControl antes de proponer cambios en ellos; mantener sus repositorios separados. Usar código compartido solo si se acuerda y es compatible.
- Preferir reproducción original y decodificación hardware; no transcodificar silenciosamente ni degradar 4K. Solo ofrecer conversión opcional y claramente identificada para formatos no compatibles.
- No afirmar que los códecs de una app serán globales. HDMI/HDR de PS5 depende de hardware, cable y configuración; no prometer HDMI 2.1, 120 Hz o VRR.
- Ejecutar pruebas y registrar comandos, resultados reales, limitaciones y pasos siguientes. No marcar completado algo no comprobado.
- Primer encargo: inventario no destructivo de la TV, generar Gradle wrapper, compilar el prototipo, pruebas de instalación, foco y navegación sin reemplazar el launcher; después implementar selector de entradas con capacidades verificadas. Si no hay ADB, probar emulador API 28 y dejar hardware pendiente.

- Implementar la fila de Spotify con el mismo criterio cronológico y personal que YouTube. Verificar acceso real al Release Radar; si está restringido, distinguir claramente el radar propio basado en artistas seguidos del oficial.
- Aplicar la dirección visual de docs/DISENO.md: cyberpunk cinematográfico sutil, foco evidente, tipografía legible y efectos ligeros en hardware antiguo.

- El repositorio es público: no publicar secretos, datos de cuenta, capturas, historial ni recursos de terceros sin derechos de redistribución. Rubén aprobó la maqueta Apple TV + Cyberpunk (70/30) el 10/12/2026. La implementación todavía debe compilarse y comprobarse visualmente. No sustituir Projectivy.

## Revisión visual v0.4 (prioritaria sobre documentos antiguos)
Imagen promocional horizontal a pantalla COMPLETA detrás de toda la interfaz. Nunca fotogramas al azar, fondo negro plano, barras rojas o banners opacos blanco/rojo de Netflix. Foco blanco frío discreto. Conservar datos reales y verificar una captura real antes de declarar terminada la interfaz.
