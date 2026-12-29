# Plantilla Render para instalar NG Tintorería ERP en distintas empresas

**Versión de diseño:** 29/12/2026. **Estado:** propuesta de despliegue aislado; **no crea servicios** hasta que una persona apruebe el Blueprint en Render.

## 1. Regla de aislamiento

Cada tintorería obtiene **tres recursos nuevos y exclusivos**:
- **Web pública:** Nginx + React, con su propio dominio.
- **API privada:** Java 21 / Spring Boot, accesible por la web mediante red privada de Render; no expone directamente la API al público.
- **PostgreSQL 16:** instancia, usuario, contraseña y datos separados; el acceso público de la base se deshabilita con `ipAllowList: []`.

Los archivos se almacenan en un **disco exclusivo** de la API bajo `/app/data/files`. El directorio es persistente; la entrada del contenedor asigna permisos al usuario `erp` y después ejecuta Java sin privilegios de root. Si el disco no es escribible, el piloto debe detenerse y corregirse antes de subir documentos reales.

**No** se compartirá la base de datos, almacenamiento, copias, cuentas de usuario, claves JWT ni contraseñas de otro cliente. El `ERP_EXPECTED_DB_NAME` verifica que el nombre de la base enlazada coincide con el del Blueprint; esto es una defensa adicional, no reemplaza permisos y bases realmente separadas.

La demo actual de Qromotex/NG Tintorería sigue en `https://ng-tintoreria-demo.onrender.com` y no debe administrarse con un Blueprint de cliente nuevo. El backend existente contiene una referencia fija de API en `frontend/nginx.conf`; **el nuevo cliente usa exclusivamente `frontend/nginx.client.conf`** y `Dockerfile.client`, con `ERP_API_HOSTPORT` proporcionado por Render al servicio privado del mismo cliente.

## 2. Crear una plantilla por tintorería en Windows (sin desplegar)

Desde el directorio raíz del repositorio:

```powershell
py scripts/render/generate_client_blueprint.py --slug tintoreria-jadesa --check
py scripts/render/generate_client_blueprint.py --slug tintoreria-jadesa
```

La primera instrucción solo valida y muestra los nombres. La segunda genera:

`deploy/clientes/tintoreria-jadesa/render.yaml`

Los nombres resultantes serán:
- `ng-tintoreria-jadesa-web` (web)
- `ng-tintoreria-jadesa-api` (API privada)
- `ng-tintoreria-jadesa-db` (Postgres privado)
- Base lógica `ng_tintoreria_jadesa`

Se prohíben identificadores reservados y se impide sobrescribir Blueprints existentes sin revisión. **El generador no llama a Render, no crea bases de datos y no modifica servicios existentes.**

También hay una plantilla original: `deploy/cliente-ejemplo/render.yaml`. **No se debe aprobarla con nombres ficticios genéricos** como cliente real; genera siempre un identificador exclusivo.

## 3. Revisar el Blueprint antes de aprobar

1. Revisar nombres y región; la plantilla propone **Virginia** para los tres servicios, pero se debe elegir región según rendimiento, residencia de datos y requisitos del cliente. Cambiar región más adelante puede requerir migración.
2. Revisar los planes: web y API usan `starter`, Postgres propone `0.1c-256mb` y disco persistente de 5 GB. **Estas son opciones de pago y no un presupuesto garantizado**; verificar recursos y precios en Render antes de contratar.
3. Verificar que el archivo solo contiene `ng-<cliente>-api`, `ng-<cliente>-web` y `ng-<cliente>-db` de ese cliente. No debe aparecer ninguna URL o BD de la instalación existente.
4. Verificar `fromDatabase` para las cinco variables `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`. Todas deben apuntar a la base `ng-<cliente>-db` definida en el mismo Blueprint.
5. Verificar que la web lee `ERP_API_HOSTPORT` de `fromService: {type: pserv, name: ng-<cliente>-api, property: hostport}`; no debe apuntar a otra API pública.
6. Confirmar `SPRING_PROFILES_ACTIVE=prod` para evitar cargar datos de semilla de demostración. `autoDeployTrigger: off` evita despliegues futuros no autorizados; las actualizaciones se gestionan por cliente.
7. Los valores `ERP_BOOTSTRAP_ADMIN_EMAIL`, `ERP_BOOTSTRAP_ADMIN_PASSWORD`, `ERP_BOOTSTRAP_ADMIN_NAME` y `ERP_PUBLIC_BASE_URL` aparecen como `sync: false` en la creación del Blueprint. Introducir datos propios del cliente por el panel de Render; **no guardar contraseñas en GitHub**. El secreto JWT se genera con `generateValue: true`.

## 4. Crear los recursos en Render (requiere autorización del responsable)

1. Integrar y etiquetar una **versión del código que haya aprobado las pruebas**. Los Blueprints usan `branch: cloud-full`, por lo que deben estar disponibles allí `Dockerfile.client`, `nginx.client.conf` y `entrypoint.client.sh` antes de aprovisionar.
2. Subir el Blueprint generado a una rama revisada del repositorio. Seleccionar **New → Blueprint** en Render y especificar la ruta del archivo (por ejemplo, `deploy/clientes/tintoreria-jadesa/render.yaml`), ya que no está en el `render.yaml` de la raíz.
3. Revisar el plan de recursos y los campos de secretos que pide Render, completar el correo y contraseña iniciales del administrador y la URL pública HTTPS correspondiente a la web creada. No reutilizar la cuenta ni la contraseña de Qromotex.
4. Aprobar explícitamente la creación. Render aprovisionará **servicios y base nuevos**. La aprobación de este paso puede generar costos; verificar los importes actuales en el panel.
5. Comprobar que los tres recursos se crearon y que `DB_NAME` concuerda con `ERP_EXPECTED_DB_NAME`. El backend es un servicio **privado** (`pserv`), y la web no debe conocer una dirección de API externa.
6. Confirmar que Flyway inicia en **una base vacía**. No copiar clientes, pedidos, trabajadores, facturas o saldos de otra empresa. Registrar la última migración aplicada en el acta de instalación.
7. Acceder por HTTPS, cambiar la contraseña inicial del administrador, validar roles, identidad, archivos y rutas operativas; revisar alertas y notificaciones antes de permitir envíos. En este Blueprint los avisos automáticos y el copiloto externo están apagados.
8. Verificar respaldo y restauración **de la base de datos y del disco de documentos** en un entorno separado. Los snapshots automáticos no sustituyen una prueba documentada de recuperación. Mantener el servicio aislado hasta completar el checklist de Go-Live.

El primer despliegue debe ejecutarse **con datos ficticios de ese cliente**, nunca desde una base productiva de Qromotex.

## 5. Regímenes por empresa, no en el código

En Qromotex se ha informado **Régimen Especial (RER)**, actualmente como **dato declarado pendiente de validación contable**. No se asigna automáticamente ese régimen a otra tintorería y no se incorpora como secreto o valor global al Blueprint.

Cada nueva instalación podrá configurar sus datos fiscales y laborales en la **fase V40**, cuando se libere tras consolidar las fases V32–V39; actualmente el Blueprint se basa en `cloud-full` (versión operativa V31) y el módulo V40 continúa en borrador. Tampoco están activas las funciones de emisión SUNAT, planillas y finanzas pendientes de aprobación.

## 6. Límites y comprobaciones

- El Blueprint no es un SaaS multiempresa compartido: **un backend y una BD por cliente**.
- Aislamiento a nivel de recursos no excluye errores humanos: verificar siempre las referencias de `fromService` y `fromDatabase` antes de crear o modificar servicios.
- Mantener las copias/secretos y acceso del cliente separados en Render; considerar espacio de trabajo/proyecto y privilegios por cliente cuando el servicio comercial crezca.
- Las plantillas no sustituyen evaluaciones de privacidad, seguridad, copia y restauración, cobertura de costos o contratos de servicio.
- El Nginx del cliente bloquea la exposición de `/actuator/` a internet. Verificar `/__health`, login y todas las operaciones de la web en la prueba de aceptación.
- Si se detecta cualquier referencia a la URL o base de otro cliente, **no aprobar** el Blueprint.

Para validar en GitHub sin desplegar: `python -m pip install PyYAML==6.0.2` y `python -m unittest discover -s scripts/render/tests -p 'test_*.py' -v`. También existe el workflow de GitHub Actions de la plantilla.
