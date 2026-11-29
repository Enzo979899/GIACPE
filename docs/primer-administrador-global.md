# Provisión del primer administrador global

En el primer despliegue de GIACPE, el arranque de la aplicación puede crear una cuenta con el rol `GLOBAL_ADMIN`. La cuenta queda en estado `ACTIVATED` y habilitada. PostgreSQL guarda el hash BCrypt de la contraseña. La opción de provisión está desactivada por defecto.

## Preparar el entorno local

Ejecuta los comandos desde la raíz del repositorio con Java 21 y Docker Compose. Configura en el archivo local `.env` las variables de PostgreSQL que usa `compose.yaml` y, para este primer arranque, las credenciales del administrador.

```dotenv
DB_NAME=giacpe_dev
DB_USER=giacpe
DB_PASSWORD=<database-password>

GIACPE_BOOTSTRAP_ADMIN_NAME=Initial Global Admin
GIACPE_BOOTSTRAP_ADMIN_EMAIL=admin@example.com
GIACPE_BOOTSTRAP_ADMIN_PASSWORD=<admin-password>
```

Sustituye el correo de ejemplo y los valores entre ángulos por el correo y las contraseñas reales. El perfil `dev` carga `.env` y usa PostgreSQL en `localhost:5433` por defecto. El repositorio excluye `.env` de Git.

## Crear la cuenta

1. Arranca PostgreSQL y espera a que esté listo.

   ```bash
   docker compose up -d --wait postgres
   ```

2. Arranca GIACPE con el perfil `dev` y habilita la provisión para ese arranque.

   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev \
     -Dspring-boot.run.arguments=--giacpe.bootstrap-admin.enabled=true
   ```

   En IntelliJ IDEA, puedes usar el perfil activo `dev` y añadir `--giacpe.bootstrap-admin.enabled=true` en **Program arguments** de la configuración de `GiacpeApplication`. Usa la raíz del repositorio como directorio de trabajo.

3. Desde otra terminal, comprueba que aparece el correo configurado con `activation_status = ACTIVATED` y `enabled = t`.

   ```bash
   docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "SELECT email, role, activation_status, enabled FROM users WHERE role = '\''GLOBAL_ADMIN'\'';"'
   ```

4. Detén la aplicación, elimina las tres variables `GIACPE_BOOTSTRAP_ADMIN_*` del archivo `.env` y vuelve a arrancar con el perfil `dev`. Si usaste IntelliJ, retira también el argumento de provisión de la configuración de ejecución.

   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```

   La cuenta permanece en PostgreSQL y puede iniciar sesión con el correo y la contraseña configurados.

## Abrir una invitación de activación en local

Abre el `activationUrl` devuelto al preautorizar una cuenta en el navegador del equipo donde se ejecuta GIACPE. Con la configuración predeterminada, el enlace abre `http://localhost:8080/activate` y la persona invitada puede establecer su contraseña desde el formulario.

Si pruebas desde otro equipo o cambias el puerto, arranca la aplicación con `--giacpe.activation-page-url=http://HOST:PUERTO/activate`, usando una dirección accesible desde el navegador de la persona invitada.

## Si falla el arranque

- `An initial global administrator already exists` significa que la base de datos ya contiene una cuenta con el rol `GLOBAL_ADMIN`. Arranca con la provisión desactivada.
- `Email is already registered` significa que el correo ya pertenece a una cuenta. Si todavía no hay un administrador global, usa otro correo para la provisión.
- Si Spring informa de una variable `GIACPE_BOOTSTRAP_ADMIN_*` ausente, comprueba las tres variables de la cuenta. En local, verifica también el perfil `dev` y el directorio de trabajo.

## Pruebas automatizadas

Ejecuta estas pruebas con Docker activo. Cubren el arranque condicional, la persistencia de la cuenta, el rechazo de duplicados y los intentos concurrentes de provisión.

```bash
./mvnw -Dtest=InitialAdminBootstrapRunnerTest,InitialAdminBootstrapServiceTest,InitialAdminBootstrapIntegrationTest test
```
