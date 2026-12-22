# Despliegue de GIACPE en Dokploy

`dokploy-compose.yaml` mantiene PostgreSQL, MinIO, backend, frontend, IA y
Roboflow en redes privadas. No publica puertos al host; el único servicio que
debe recibir un dominio en Dokploy es `giacpe-frontend`.

Añade las variables de `dokploy.env.example` en Environment de Dokploy y
cambia las claves de ejemplo por valores reales. Mantén
`GIACPE_STORAGE_MODE=minio` y no añadas dominios a backend, MinIO, PostgreSQL,
IA ni Roboflow.
