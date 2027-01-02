# Guardian IA · GIACPE — Backend

Backend de **Guardian IA**, una plataforma de apoyo a la gestión de alertas e incidencias mediante análisis de vídeo por inteligencia artificial y supervisión humana.

Este repositorio contiene la API REST, las reglas de negocio, la seguridad, la persistencia y la integración con el servicio de IA. La IA aporta detecciones y contexto; la validación de alertas y la resolución de incidencias corresponden a los operadores autorizados.

> Estado: MVP en desarrollo. Documentación inicial, pendiente de completar a medida que se consolide el despliegue.

## Repositorios del proyecto

| Componente | Repositorio | Responsabilidad |
| --- | --- | --- |
| Backend (este repositorio) | [GIACPE](https://github.com/Enzo979899/GIACPE) | API, dominio, seguridad, datos e integración |
| Frontend | [GIACPE-Frontend](https://github.com/Enzo979899/GIACPE-Frontend) | Consola web de operaciones |
| IA | [GIACPE-IA](https://github.com/Enzo979899/GIACPE-IA) | Análisis de vídeo y entrega de detecciones |

## Alcance del MVP

- Autenticación mediante sesión, control de acceso por roles e invitaciones de activación de usuarios.
- Administración de usuarios, efectivos, planos independientes y cámaras.
- Ingesta, seguimiento y revisión de alertas; confirmación o descarte humano.
- Incidencias, asignación de efectivos, solicitudes de resolución, cierre excepcional e informe humano.
- Evidencias multimedia, historial, archivo de casos y notificaciones internas.
- Atención activa, indicadores y actividad por cámara.
- Análisis de vídeos MP4 pregrabados, integración con IA y gestión del resultado y del informe automático.

Los roles del código son `GLOBAL_ADMIN`, `MANAGER` y `FIELD_OFFICER`. El servidor valida los permisos y conserva la prioridad histórica del caso. Una detección no equivale por sí sola a una incidencia confirmada.

## Tecnologías

- Java 21 y Spring Boot 4.1.3.
- Maven Wrapper, Spring MVC, Spring Security, JPA/Hibernate.
- PostgreSQL 17 y Flyway.
- MinIO como opción de almacenamiento de vídeos y evidencias.
- Spring Mail (SMTP), Actuator y Springdoc OpenAPI.
- JUnit, Testcontainers y JaCoCo.
- Docker y Docker Compose.

## Estructura

El código se organiza por funcionalidades (vertical slices), separando dominio, aplicación e infraestructura cuando corresponde.

```text
src/main/java/dev/enzo/giacpe/
├── identity/       # Identidad, sesión, acceso y activación
├── facility/       # Recinto, planos y cámaras
├── alert/          # Detecciones, alertas, incidencias, evidencias e historial
├── operations/     # Atención activa y consultas operativas
├── notification/   # Notificaciones internas
├── videoanalysis/  # Trabajos de análisis e integración con Python
├── integration/    # Integraciones
└── shared/         # Infraestructura y elementos compartidos
src/main/resources/ # Configuración y migraciones Flyway
src/test/           # Pruebas unitarias y de integración
docs/               # Guías operativas
deploy/             # Ejemplo de configuración SMTP
```

## Arranque en local

### Requisitos

JDK 21, Git y Docker con Compose v2. Maven no necesita una instalación independiente si se utiliza el wrapper incluido.

```bash
git clone https://github.com/Enzo979899/GIACPE.git
cd GIACPE
# Para trabajar sobre la rama de desarrollo:
git switch dev
```

Crea un archivo `.env` en la raíz y sustituye los valores de ejemplo por valores locales propios:

```dotenv
DB_NAME=giacpe_dev
DB_USER=giacpe
DB_PASSWORD=<contraseña-local>
GIACPE_ACTIVATION_PAGE_URL=http://localhost:8080/activate
```

Arranca la base de datos:

```bash
docker compose up -d --wait postgres
```

El Compose de este repositorio proporciona PostgreSQL y MinIO; **no inicia el backend**. PostgreSQL escucha en `127.0.0.1:5433` desde el host y los datos quedan en el volumen de Docker.

Flyway mantiene V41 con su checksum aplicado `1545937666`. El callback
`beforeMigrate__preserve_plan_activation_history.sql` guarda los eventos históricos
de activación antes de V41 y V43 los restaura como `PLAN_ACTIVATED` y
`PLAN_DEACTIVATED`, conservando identificadores, actores, fechas y detalles. La
tabla de respaldo persiste si la actualización se interrumpe y se elimina al
completar V43. Deben distribuirse ambos archivos y ejecutarse las migraciones con
las instancias antiguas del backend detenidas. Si V41 ya se ejecutó sin este
callback, el historial que borró solo puede recuperarse desde un respaldo previo;
V43 no inventa eventos. Una instalación nueva ejecuta toda la cadena normalmente.

Inicia Spring con el perfil `dev`, que carga el archivo `.env`.

**macOS / Linux**

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

**Windows (PowerShell)**

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

También puede ejecutarse `GiacpeApplication` desde IntelliJ IDEA con el perfil activo `dev` y la raíz del repositorio como directorio de trabajo.

- Servicio: <http://localhost:8080>
- Salud: <http://localhost:8080/actuator/health>
- Swagger UI: <http://localhost:8080/swagger-ui/index.html> (requiere una sesión de administrador global).

### Primer administrador

La provisión inicial está deshabilitada por defecto. Consulta la [guía del primer administrador global](docs/primer-administrador-global.md) para crear una cuenta `GLOBAL_ADMIN` habilitando temporalmente `giacpe.bootstrap-admin.enabled` y proporcionando las tres variables `GIACPE_BOOTSTRAP_ADMIN_*`. Tras el primer arranque, deshabilita la provisión y retira sus credenciales de la configuración.

## Configuración

Las variables se suministran como entorno del proceso o del contenedor. El perfil local `dev` también carga `.env`.

| Variable | Uso / valor local por defecto |
| --- | --- |
| `DB_HOST`, `DB_PORT` | `localhost`, `5433` (en Docker, servicio PostgreSQL y `5432`) |
| `DB_NAME`, `DB_USER`, `DB_PASSWORD` | Base, usuario y contraseña; configurar explícitamente |
| `GIACPE_ACTIVATION_PAGE_URL` | URL accesible para las invitaciones; en producción debe ser HTTPS y terminar en `/activate` |
| `SMTP_HOST`, `SMTP_PORT` | Servidor de correo; puerto por defecto `587` |
| `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_FROM` | Identidad, credenciales y remitente del correo |
| `SMTP_AUTH`, `SMTP_STARTTLS` | Autenticación y STARTTLS, activados por defecto |
| `GIACPE_AI_BASE_URL` | URL privada del receptor Python; local: `http://localhost:8090` |
| `GIACPE_VIDEO_DOWNLOAD_BASE_URL` | URL de Spring accesible desde Python; local: `http://host.docker.internal:8080` |
| `GIACPE_MAX_VIDEO_SIZE`, `GIACPE_MAX_REQUEST_SIZE` | Límites multipart: `1GB` y `1025MB` respectivamente |
| `GIACPE_STORAGE_MODE` | `postgres` por defecto; `object-storage` para vídeos en MinIO |
| `GIACPE_OBJECT_STORAGE_ENABLED` | `false` por defecto; habilita almacenamiento de evidencias en objetos |
| `GIACPE_OBJECT_STORAGE_ENDPOINT`, `GIACPE_OBJECT_STORAGE_BUCKET` | Endpoint y bucket de MinIO; local: `http://localhost:9000`, `giacpe-media` |
| `GIACPE_OBJECT_STORAGE_ACCESS_KEY`, `GIACPE_OBJECT_STORAGE_SECRET_KEY` | Credenciales privadas de almacenamiento; sustituir los valores de desarrollo |
| `GIACPE_OBJECT_STORAGE_AUTO_CREATE_BUCKET` | Creación automática del bucket de vídeos; `true` por defecto |

Para utilizar MinIO en local, arranca también `docker compose up -d minio`. Para almacenar tanto vídeos como evidencias en MinIO configura `GIACPE_STORAGE_MODE=object-storage` y `GIACPE_OBJECT_STORAGE_ENABLED=true`, además de sus credenciales y endpoint. Conserva los volúmenes de PostgreSQL y MinIO. No cambies el modo de almacenamiento de un entorno con datos sin verificar su migración y acceso.

Hay un ejemplo específico para SMTP en [deploy/smtp.env.example](deploy/smtp.env.example) y una guía de [supervisión de comunicación](docs/supervision-detecciones.md).

## API e integración con IA

La API de aplicación se agrupa bajo `/api`. Las escrituras de la consola web usan sesión y protección CSRF. Las llamadas internas de IA se autentican mediante tokens de trabajo o de cámara según el flujo.

Los planos son independientes entre sí: se crean desactivados, pueden coexistir varios planos activos y se activan o desactivan individualmente mediante `PUT /api/plans/{planId}/activation` y `PUT /api/plans/{planId}/deactivation`. La consulta `GET /api/plans?activeOnly=true` devuelve únicamente los activos. Los efectivos se asignan directamente con `GET|PUT|DELETE /api/users/{userId}/plan`; el campo de respuesta es `planId`.

Una cámara puede tener posición en un solo plano, aunque esté desactivado o archivado. `GET /api/cameras?unassigned=true` devuelve las cámaras libres. Para trasladar una cámara, retira primero su posición del plano de origen. El editor recibe HTTP 409 si otra operación la vinculó entretanto.

`DELETE /api/cameras/{id}` siempre elimina definitivamente la cámara y ya no acepta el parámetro `permanent`. Las cámaras eliminadas dejan de autenticarse, pero sus alertas, detecciones, incidencias, evidencias, trabajos de vídeo, interrupciones de comunicación y auditoría conservan el identificador histórico.

Spring recibe el vídeo desde el frontend, conserva el original, envía el trabajo al servicio Python y recibe estados, eventos, evidencias e informes. Los tokens de ingestión de cámara se generan al crear cámaras; no deben incluirse en la interfaz de usuario, logs ni ficheros versionados.

La visualización de detecciones conserva el MP4 original. La IA entrega lotes de recuadros normalizados mediante `PUT /api/video-analysis/jobs/{id}/detections/{sequence}` con token de trabajo. Los usuarios autorizados consultan los lotes con `GET /api/video-analysis/jobs/{id}/detections?fromMs=0&toMs=5000` y reproducen el original con `GET /api/video-analysis/jobs/{id}/playback`, que admite rangos HTTP. Estos recuadros son observaciones del detector y no equivalen a incidencias confirmadas.

Durante el análisis, Python envía `PUT /api/video-analysis/jobs/{id}/progress` con el token del trabajo. `GET /api/video-analysis/jobs/{id}/events` usa la sesión de administrador global o gestor y emite eventos SSE `progress` con identificador reanudable, modelo, fase y segundo procesado, y `complete` al finalizar. Los lotes y eventos persisten en PostgreSQL mediante las migraciones V44 y V45. La consulta de detecciones sin intervalo sigue disponible para clientes anteriores.

`GET /api/video-analysis/jobs/{id}/detections/status` distingue los trabajos anteriores sin datos visuales de los trabajos completados sin recuadros. `available` indica que se recibieron datos visuales o de progreso y `complete` requiere además que el trabajo haya terminado correctamente.

Para desplegarlo, aplica primero las migraciones y el backend, luego la IA y finalmente el frontend. Verifica las rutas de reproducción y SSE a través del proxy. Los trabajos anteriores sin datos visuales siguen pudiendo reproducir el MP4 si el archivo continúa disponible.

Consulta los [contratos Python–Spring](https://github.com/Enzo979899/GIACPE-IA/tree/dev/docs/contracts). La URL de descarga configurada en Spring debe coincidir con `SPRING_BASE_URL` de Python (sin barra final). La supervisión por heartbeat está desactivada por defecto para análisis de vídeos pregrabados.

## Pruebas y compilación

Con Docker activo para las pruebas de integración:

```bash
./mvnw clean verify
```

En PowerShell:

```powershell
.\mvnw.cmd clean verify
```

El informe de JaCoCo se genera en `target/site/jacoco/index.html`. Las migraciones se ejecutan mediante Flyway; no se recomienda editar manualmente el esquema ni las migraciones ya aplicadas.

Para generar una imagen del backend:

```bash
docker build -t giacpe-backend:local .
```

El Dockerfile genera el JAR y utiliza una imagen Java 21 con usuario no root. Expone el puerto interno `8080`. La compilación de la imagen omite los tests, por lo que deben ejecutarse antes de construirla en CI.

## Despliegue

El objetivo es publicar la aplicación a través del frontend Nginx y un punto de entrada HTTPS. El backend, PostgreSQL, MinIO y el canal de IA deben permanecer en redes privadas o accesibles mediante un enlace privado autorizado.

```text
Navegador → HTTPS / proxy inverso → Nginx (Frontend) → Spring (8080)
                                                        ├─ PostgreSQL (5432)
                                                        ├─ MinIO (9000, opcional)
                                                        └─ Python IA (8090, GPU)
```

El Compose actual es de dependencias locales, no un manifiesto de producción completo. Para desplegar el backend hay que proporcionar las variables anteriores, conectar los servicios a las redes adecuadas y usar nombres DNS de servicio en lugar de `localhost` entre contenedores.

Antes de automatizar el despliegue:

- Verificar las pruebas de los tres repositorios y su compatibilidad.
- Definir el Compose/manifiesto de producción, HTTPS, cookies seguras y tratamiento de cabeceras del proxy.
- Alinear los límites de subida de Nginx, proxy inverso y Spring: el Nginx actual tiene `client_max_body_size 11m`.
- Probar conectividad privada bidireccional Spring ↔ IA, incluidas las credenciales de recuperación.
- Configurar secretos, copias de seguridad y comprobaciones de salud; validar restauración de PostgreSQL y MinIO.
- Crear el flujo de CI/CD de GitHub para construir, probar y desplegar versiones de `main`.

## Flujo de trabajo

- `feature/*`: desarrollo de funcionalidades y correcciones.
- `dev`: integración y validación del MVP.
- `main`: versiones estables destinadas a despliegue.

Los cambios se integran mediante pull requests. No se incluyen credenciales, tokens, datos personales ni material multimedia real en Git. La automatización de producción está pendiente de definición.
