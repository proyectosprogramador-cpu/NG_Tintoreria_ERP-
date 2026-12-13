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

Los cambios de los PR #2, #3 y #5 se adaptaron a esta base. No se fusionaron esos PR ni se actualizó el servicio académico como parte de esta preparación.

## Navegación preparada

Las 29 vistas existentes se distribuyen entre Inicio, Ventas y clientes, Producción y calidad, Almacén y compras, Entregas y seguimiento, Análisis y control, Configuración y Puesta en marcha. El buscador solo presenta vistas autorizadas; no se agregaron accesos vacíos a módulos futuros.

Las herramientas de soporte y aceptación quedan disponibles para quien las necesita, con un espacio propio. Las nuevas áreas financieras deberán seguir este criterio: cada puesto ve sus tareas y acciones autorizadas, con el documento y el estado claramente identificados.

## Verificación de esta entrega

- Compilación TypeScript/Vite: aprobada localmente. Existe un aviso de tamaño del paquete JavaScript; no es un fallo de compilación.
- Pruebas Node de navegación y protección del borrador: 9 aprobadas localmente.
- Pruebas Java unitarias de la primera ejecución: 77 aprobadas; 22 de PostgreSQL se omitieron por no disponer de base en ese entorno. Se añadió después la prueba integrada de compras.
- Docker Compose: configuración validada con el CLI, sin iniciar contenedores reales; secretos obligatorios y aislamiento comprobados.
- Respaldo: análisis de PowerShell y 5 pruebas con Docker simulado aprobadas. No equivalen a restaurar una base real.
- La automatización de GitHub ejecuta Java con PostgreSQL 16 temporal, frontend, pruebas visuales con API ficticia y pruebas del script de respaldo. El resultado de la ejecución sobre el commit exacto debe revisarse antes de integrar la rama.
- La suite visual local no pudo arrancar porque no había un navegador instalado; se prepara para ejecutarse en CI. Las capturas, cuando se generen, usan datos identificados como ficticios.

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
