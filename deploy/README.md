# Despliegue de GIACPE en Dokploy

`dokploy-compose.yaml` mantiene PostgreSQL, MinIO, backend, frontend, IA y
Roboflow en redes privadas. PostgreSQL conserva los datos relacionales y MinIO
es el almacenamiento S3-compatible separado para vídeos y evidencias.
Ambos servicios se ejecutan en el mismo servidor y MinIO usa un volumen
persistente propio.

Añade las variables de `dokploy.env.example` en Environment de Dokploy y
cambia `MINIO_IMAGE`, las claves y el bucket por valores reales. El backend usa
el modo abstracto `object-storage` y se conecta internamente a
`http://minio:9000`. MinIO queda aislado como adaptador de infraestructura;
si mañana se cambia de proveedor, no hay que modificar el dominio ni los
casos de uso. No añadas dominios a backend, MinIO, PostgreSQL, IA ni Roboflow.
