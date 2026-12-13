# Base empresarial: cambios y condiciones de aceptación

Fecha de revisión: 13 de diciembre de 2026.

Base de código: `cloud-full`, commit `06b5e19e6dffc094ff3a14c7a26fdea3e98f1ecc`.
Rama de preparación: `feature/erp-empresarial-base-20261213`.

## Objetivo y estado

Preparar la versión sustentada para una operación empresarial ordenada. El requisito confirmado es continuar trabajando en la planta por LAN cuando se interrumpa internet, con acceso remoto y envío de documentos externos cuando exista conexión.

Esta entrega es una base para ensayo. No acredita que el ERP completo esté listo para producción, que los 15 casos de uso hayan sido aceptados nuevamente ni que existan ya contabilidad integral, bancos, cajas, letras, planillas o emisión electrónica integrada.

La aprobación académica es un hito del proyecto. La aceptación empresarial requiere pruebas con la instalación, los datos, los responsables y los procedimientos reales.

## Cambios incluidos

| Área | Problema encontrado | Resultado preparado |
| --- | --- | --- |
| Instalación local | El frontend de la rama cloud apuntaba a la API académica | Proxy local a `backend:8080`, puerto interno coherente y configuración empresarial independiente |
| Entornos | La instalación anterior usaba nombres fijos y podía iniciar con perfil demo | Nuevo Compose con proyecto, volúmenes y secretos propios; perfil productivo y demo desactivada |
| Compras | Registrar un insumo exigía abandonar el documento | Alta rápida en solicitud/OC, stock inicial cero y permiso específico |
| Integridad del formulario | Una respuesta tardía podía seleccionar el insumo en otra fila o acceder a un borrador cerrado | Formulario principal bloqueado durante el alta y comprobación de identidad de la fila original |
| Campos de OC | Un IGV editado podía ser sustituido por el valor anterior; la fecha esperada de alta manual no se guardaba | Se conserva el dato editado, incluido cero, y la fecha esperada llega a la cabecera |
| Importes de OC | Un descuento excesivo se recortaba silenciosamente | Validación explícita de descuentos y rango del porcentaje; cálculos con precisión histórica |
| Calidad | Finalizar sin guardar antes dejaba pruebas pendientes en el servidor | Guardar y finalizar en secuencia, con versión confirmada y errores visibles en la ficha |
| Edición de calidad | Era posible editar durante una petición o perder cambios al adjuntar evidencias | Controles bloqueados durante la operación; se requiere guardar antes de modificar evidencias |
| Permisos | Algunos controles de documentos/laboratorio no reflejaban su autorización funcional | Se incorporan los ajustes por tipo de documento y permiso de aprobación |
| Navegación | Muchas vistas y herramientas técnicas compartían un menú extenso | Áreas plegables, búsqueda, ayuda por sección y acceso inicial según permisos |
| Preparación productiva | Piloto y salud técnica contaban distinto los puntos validados | Evaluación común, evidencia y responsable requeridos, sin redondear un avance incompleto al 100 % |
| Información técnica | El frontend comparaba el esquema con una versión fija antigua | Muestra el resultado de la comprobación real de migraciones |
| Recuperación | Los scripts anteriores estaban asociados a contenedores fijos | Respaldo por instancia explícita y procedimiento de restauración aislada |
| Herramientas del frontend | La instalación npm detectó dos dependencias con alertas altas | Parches compatibles Vite 8.2.4 y source-map-js 1.2.2; auditoría npm final sin alertas conocidas |

Los cambios de los PR #2, #3 y #5 se adaptaron a esta base. No se fusionaron esos PR ni se actualizó el servicio académico como parte de esta preparación.

## Navegación preparada

Las 29 vistas existentes se distribuyen entre Inicio, Ventas y clientes, Producción y calidad, Almacén y compras, Entregas y seguimiento, Análisis y control, Configuración y Puesta en marcha. El buscador solo presenta vistas autorizadas; no se agregaron accesos vacíos a módulos futuros.

Las herramientas de soporte y aceptación quedan disponibles para quien las necesita, con un espacio propio. Las nuevas áreas financieras deberán seguir este criterio: cada puesto ve sus tareas y acciones autorizadas, con el documento y el estado claramente identificados.

## Verificación de esta entrega

Versión funcional verificada: `5bf35bd4ce780951f85aba3d24b28878a98ebbcb`. [Resultados de GitHub Actions](https://github.com/proyectosprogramador-cpu/NG_Tintoreria_ERP-/actions/runs/49147346230). Las incorporaciones posteriores de documentación y capturas no modifican esa versión funcional.

| Comprobación | Resultado | Alcance |
| --- | --- | --- |
| Backend Java 21 | 108 pruebas aprobadas, 0 fallidas, 0 errores, 0 omitidas | Incluye integración contra PostgreSQL 16 temporal y migraciones reales |
| Frontend TypeScript/Vite | Compilación aprobada | Existe un aviso de tamaño del paquete JavaScript; no es un fallo de compilación |
| Navegación y protección del borrador | 9 pruebas Node aprobadas | Permisos, ruta inicial, búsqueda y selección de la fila original ante respuesta tardía |
| Interfaz en navegador | 9 pruebas aprobadas | Escritorio, móvil, compra, permisos y finalización de calidad con API ficticia |
| Docker Compose | Configuración aprobada con el CLI | Secretos obligatorios y aislamiento; no se iniciaron contenedores empresariales reales |
| Respaldo por instancia | 5 pruebas de control aprobadas y sintaxis PowerShell válida | Docker simulado; no equivale a una restauración real |
| Dependencias npm del frontend | 0 vulnerabilidades reportadas en la revisión | Resultado del registro al 13 de diciembre de 2026; no es una auditoría completa del ERP |

La integración de compras comprobó una OC de 25 kg, el cambio del IGV de 18 a 0 y de vuelta a 18, la persistencia de la fecha esperada, recepciones de 10 + 15 kg, lotes/Kardex y rechazo de una recepción superior al saldo sin dejar movimientos parciales.

Las [capturas y el detalle de las pruebas de interfaz](evidencias/README.md) utilizan datos identificados como ficticios. Se comprobó visualmente la distribución de escritorio, el menú móvil abierto y los formularios capturados. La suite de navegador usa respuestas simuladas; el backend y su base se verifican por separado.

Las pruebas automáticas verifican reglas concretas. No sustituyen la revisión visual del usuario ni el piloto en planta.

## Pendientes antes del uso empresarial

### Operación y datos

1. Ejecutar nuevamente los 15 casos de uso con evidencia: usuario, datos de entrada, resultado esperado, resultado obtenido, fecha y responsable.
2. Comprobar tres máquinas en paralelo, cruces de programación, inicio real fuera del horario previsto, paradas y reproceso con sus consumos y costos.
3. Completar compra, recepción parcial 10 + 15 kg, devolución/ajuste y Kardex; probar sesiones concurrentes y reintentos tras una respuesta perdida.
4. Definir y validar conversiones entre unidad de compra y unidad de almacén. La cantidad de sacos no puede interpretarse directamente como kilogramos.
5. Resolver la moneda y valoración del ingreso de insumos en USD, el tipo de cambio y el tratamiento de descuentos/costos asociados antes de utilizar esos valores como contabilidad real.
6. Añadir control de edición concurrente e idempotencia donde aún no exista, especialmente borradores de compra y recepción de insumos. La corrección de versión de Calidad no cubre todos los documentos del ERP.
7. Revisar la unicidad del nombre del insumo ante altas simultáneas. La consulta previa detecta duplicados existentes, pero no es una restricción única de base de datos sobre el nombre.
8. Revisar todos los formularios por etapa, incluyendo validación del backend, precisión, mensajes, campos requeridos y límites. Los cambios de esta entrega corrigen los casos identificados; no certifican una revisión exhaustiva de cada campo.
9. Cargar catálogos y saldos iniciales aprobados; separar telas del cliente en custodia de insumos propios y conservar la trazabilidad de cada lote.

### Instalación y continuidad

1. Construir y arrancar la instancia de ensayo en el equipo previsto, verificando versiones y almacenamiento persistente.
2. Probar corte de internet con sesión nueva, recarga de página y operación completa por LAN; documentar qué acciones externas quedan pendientes.
3. Configurar y probar acceso remoto y HTTPS. Si se corta el enlace de planta, el acceso externo a ese servidor también se interrumpe; la continuidad remota adicional requiere otra solución.
4. Restaurar una copia integral en una instancia aislada; comprobar datos, documentos, evidencias, logo y tiempos de recuperación.
5. Programar respaldos, copia externa, retención y supervisión de fallos. Un ZIP local no es una política completa de continuidad.
6. Revisar cuentas, contraseñas temporales, permisos reales por puesto, auditoría y procedimiento de actualización/reversión con migraciones de base de datos.

### Finanzas y fiscalidad

El alcance detallado está en `ALCANCE_FINANCIERO.md`. Se confirmó que la emisión actual se realiza desde el portal SUNAT con el RUC utilizado por Qromotex; faltan el número exacto, razón social legal, régimen tributario/laboral, contador responsable, series y saldos de partida.

La integración futura necesita un registro persistente de envíos, reintentos sin duplicar documentos, estados fiscales separados de los comerciales y control de plazos. El mecanismo actual del portal no se automatiza simplemente recuperando la conexión a internet.

## Criterio de salida

La puesta en marcha debe basarse en una versión identificada, sin incidencias críticas o altas abiertas, con flujos aceptados por sus responsables, datos iniciales conciliados, acceso por puesto, recuperación probada y acompañamiento de la primera operación real. Cada módulo financiero se habilitará después de comprobar su propio circuito y su relación con los demás.

El porcentaje del checklist mide sus puntos documentados. No mide por sí solo el porcentaje de avance del ERP empresarial ampliado.
