#!/bin/sh
set -eu
# Un disco Render se monta en runtime; los permisos preparados en el Dockerfile
# no bastan si la ruta del volumen sustituye al directorio de la imagen.
: "${DB_HOST:?DB_HOST no configurado}"
: "${DB_NAME:?DB_NAME no configurado}"
: "${DB_USER:?DB_USER no configurado}"
: "${DB_PASSWORD:?DB_PASSWORD no configurado}"
: "${ERP_JWT_SECRET:?ERP_JWT_SECRET no configurado}"
: "${ERP_BOOTSTRAP_ADMIN_EMAIL:?Administrador sin correo}"
: "${ERP_BOOTSTRAP_ADMIN_PASSWORD:?Contraseña inicial requerida}"
: "${ERP_EXPECTED_DB_NAME:?ERP_EXPECTED_DB_NAME no configurado}"
: "${ERP_PUBLIC_BASE_URL:?URL pública del cliente requerida}"
if [ "${SPRING_PROFILES_ACTIVE:-}" != "prod" ]; then
  echo "ERROR: esta instalación no puede iniciar en perfil demo." >&2
  exit 1
fi
if [ "$DB_NAME" != "$ERP_EXPECTED_DB_NAME" ]; then
  echo "ERROR: la base de datos no corresponde a la instalación declarada." >&2
  exit 1
fi
case "$ERP_PUBLIC_BASE_URL" in
  https://*.onrender.com|https://*.*) ;;
  *) echo "ERROR: configure una URL pública HTTPS propia del cliente." >&2; exit 1;;
esac
if [ "$DB_HOST" = "ng_tintoreria_db" ] || [ "$DB_NAME" = "ng_tintoreria" ]; then
  echo "ERROR: se rechazó una configuración que puede apuntar a otra instalación." >&2
  exit 1
fi
umask 077
mkdir -p /app/data/files
chown erp:erp /app/data/files
exec su-exec erp java -XX:+UseContainerSupport -jar /app/app.jar
