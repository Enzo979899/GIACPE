# Supervisión de comunicación de detecciones

El análisis de vídeos pregrabados no requiere un flujo continuo de heartbeat.
Por defecto, `giacpe.detection-communication.enabled` es `false`: no se inicia
la supervisión temporal ni se bloquea la ingesta por una conexión caducada.

Si se necesita supervisar productores continuos, establecer la propiedad en
`true` y configurar `giacpe.detection-communication.timeout` y
`giacpe.detection-communication.check-interval`. En ese modo el productor debe
enviar heartbeats y se aplican las reglas de interrupción y recuperación.
La opción es global; no debe desactivarse si se depende de la detección de
pérdidas de comunicación de productores continuos.
