# Despliegue de GIACPE en Dokploy

Configura una aplicación por repositorio con tipo de compilación **Dockerfile**,
ruta `Dockerfile` y contexto `.`. Comprueba qué rama quieres desplegar y
desactiva el despliegue automático durante las primeras pruebas.

## Backend y PostgreSQL

- El backend escucha en **8080**. Déjalo sin dominio público y conéctalo a la
  red privada que comparte con el frontend.
- PostgreSQL necesita almacenamiento persistente, copias de seguridad y acceso
  privado desde el backend. El `compose.yaml` del repositorio es para desarrollo local.
- Configura las variables de entorno de ejecución en Dokploy. Usa
  `SPRING_DATASOURCE_URL=jdbc:postgresql://<servicio-postgres>:5432/<base>`,
  `SPRING_DATASOURCE_USERNAME` y `SPRING_DATASOURCE_PASSWORD`.
- Configura `GIACPE_ACTIVATION_PAGE_URL=https://<dominio-web>/activate` para
  que las invitaciones abran el dominio público del frontend.
- Con el dominio HTTPS activo, configura `SERVER_SERVLET_SESSION_COOKIE_SECURE=true`.
  Si el proxy del frontend es la única entrada al backend, configura
  `SERVER_FORWARD_HEADERS_STRATEGY=framework` para usar el esquema y el host
  que reenvía el proxy.
- Spring aplica Flyway al arrancar. Haz una copia de seguridad antes de apuntar
  el contenedor a una base existente. La ruta de salud interna es
  `/actuator/health`.

## Frontend

Asigna el dominio HTTPS a la aplicación del frontend y apunta al puerto **8080**.
Define `GIACPE_BACKEND_URL=http://<servicio-backend>:8080` con el nombre
interno del backend en la red compartida. Nginx sirve React y reenvía
las rutas de la API, activación y Swagger usando el mismo dominio.
La salud del frontend se comprueba en `/healthz`.

El procesador de IA queda en Windows. Envía peticiones salientes por HTTPS al
dominio público de GIACPE con las credenciales de su cámara. Guarda las
credenciales en el entorno de ejecución correspondiente.
