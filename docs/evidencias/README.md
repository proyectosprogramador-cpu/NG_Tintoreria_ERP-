# Evidencias de la base empresarial

Fecha: 13 de diciembre de 2026.

## Versión y entorno

- Versión funcional examinada: `5bf35bd4ce780951f85aba3d24b28878a98ebbcb`.
- [Ejecución de verificación](https://github.com/proyectosprogramador-cpu/NG_Tintoreria_ERP-/actions/runs/49147346230).
- [Propuesta de cambios #9](https://github.com/proyectosprogramador-cpu/NG_Tintoreria_ERP-/pull/9).

Las capturas se obtienen del frontend real de esta rama mediante pruebas de navegador. La API está sustituida por respuestas de prueba, con textos **FICTICIO QA**. No muestran datos de Qromotex, una sesión productiva ni respuestas reales de SUNAT. Las pruebas de backend se ejecutan por separado contra PostgreSQL 16 temporal.

## Casos de interfaz

| Caso | Comportamiento verificado |
| --- | --- |
| Navegación en escritorio | Áreas de trabajo, búsqueda y ayuda de la sección |
| Navegación móvil | Menú completamente abierto, búsqueda, teclado, cierre y ausencia de desbordamiento de página |
| Rol restringido | Inicio en una vista autorizada, sin consulta al tablero no permitido |
| Alta rápida desde solicitud | Conserva motivo, prioridad, cantidad y fila del insumo |
| Alta rápida desde orden | Conserva proveedor, fecha, condiciones, cantidad, precio e IGV cero |
| Edición de orden existente | Envía el IGV editado, incluido cero |
| Finalización de calidad | Guarda y después finaliza con la versión devuelta por el guardado |
| Error al guardar calidad | No finaliza y muestra el error dentro de la inspección |
| Respuesta tardía de alta | Bloquea el formulario principal y selecciona el insumo únicamente en su fila original |

El script es `frontend/tests/enterprise-ui.spec.py`. Las pruebas tienen aserciones de comportamiento; las capturas son evidencia visual adicional, no comparaciones automáticas de píxeles.

## Capturas

- [Menú de escritorio](menu-escritorio-qa.png).
- [Menú móvil](menu-movil-qa.png).
- [Alta de insumo en solicitud](alta-insumo-solicitud-qa.png).
- [Alta de insumo en orden de compra](alta-insumo-orden-qa.png).
- [Inspección completada y enviada a decisión de Calidad](calidad-finalizada-qa.png). El resultado final sigue pendiente hasta registrar la aprobación, observación o rechazo correspondiente.

## Límites de esta evidencia

No se inició aquí la instalación Docker de planta, no se ensayó un corte real de internet ni se restauró un respaldo empresarial. La suite de interfaz utiliza una API ficticia y no acredita por sí sola un circuito integrado entre el navegador, el backend y servicios externos. Estas comprobaciones permanecen en el piloto de aceptación.

El informe `npm-audit-20261213.json` corresponde a las dependencias npm del frontend en esta revisión. Su resultado no es una auditoría de seguridad de todo el ERP. Se aplicaron los parches Vite 8.2.4 y source-map-js 1.2.2 según sus mantenedores:

- [Aviso de launch-editor y versiones de Vite corregidas](https://github.com/vitejs/launch-editor/security/advisories/GHSA-587h-7wmj-h5pm).
- [Publicación de source-map-js 1.2.2](https://github.com/7rulnik/source-map-js/releases/tag/v1.2.2).
