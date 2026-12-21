# TapLink · App móvil de reparto

Guía de integración v1 para el equipo o agente que construya la app. El contrato importable está en [repartidor.openapi.yaml](repartidor.openapi.yaml). Implementa solo el acceso, la disponibilidad, las alertas FCM y el envío de posición. El repartidor revisa el precio, acepta el viaje y completa las paradas en el navegador.

## 1. Flujo de pantalla

1. Al abrir la app, si hay un token guardado, consulta `GET /sesion`. Sin token válido, pide correo y contraseña de la cuenta de reparto ya aprobada.
2. Muestra el nombre, un interruptor **Conectarme / Desconectarme**, el estado de notificaciones y ubicación, y la opción **Cerrar sesión**. Usa `repartidor.conectado` para iniciar el interruptor. Ingresar conserva la disponibilidad que tenía la cuenta.
3. Explica el uso de cada permiso y solicita notificaciones y ubicación de manera independiente. Si se deniega un permiso, informa qué función queda pendiente y permite abrir los ajustes. El usuario puede entrar aunque todavía no tenga un token FCM.
4. Tras confirmar la conexión, envía puntos GPS recientes mientras haya permiso. Al tocar una alerta, abre la oferta en el navegador. Al volver a la app, consulta el estado una vez para detectar cambios hechos en la web.
5. Al desconectarse, detén de inmediato la captura y los reintentos de GPS. Si falla el cambio de estado por falta de red, muestra **Desconexión pendiente** y reintenta al recuperar conexión. No muestres una confirmación hasta recibirla del servidor.

## 2. Transporte y sesión

La URL base es el origen HTTPS del dominio configurado en `MARKETPLACE_COURIER_DOMAIN` más `/api/v1`. En el entorno local de referencia es `https://reparto.taplink.test/api/v1`. Configura el origen por entorno. Un teléfono físico necesita resolver el dominio y confiar en su certificado. Para pruebas externas usa un entorno de pruebas accesible por HTTPS, sin desactivar la validación TLS.

| Método | Ruta relativa | Uso | Éxito |
|---|---|---|---|
| POST | `/sesion` | Ingresar y, opcionalmente, registrar FCM | 201 |
| GET | `/sesion` | Recuperar estado y vencimiento | 200 |
| PUT | `/dispositivo` | Registrar, sustituir o retirar FCM | 200 |
| PUT | `/conexion` | Establecer la disponibilidad | 200 |
| PUT | `/ubicacion` | Actualizar la posición privada | 200 |
| DELETE | `/sesion` | Desconectar y revocar el acceso móvil | 204 |

Envía `Accept: application/json` siempre. En POST y PUT usa `Content-Type: application/json`. Todas las rutas salvo el ingreso necesitan `Authorization: Bearer <token>`. La app no necesita cookies, CSRF, Reverb ni un identificador de repartidor en el cuerpo. La cuenta se obtiene del token.

### Ingreso

`POST /sesion` admite el siguiente cuerpo de ejemplo. Omite `fcm_token` si Firebase aún no lo entregó.

```json
{
  "email": "repartidor@example.org",
  "password": "<contraseña>",
  "fcm_token": "<token-de-registro-fcm>"
}
```

Una respuesta 201 tiene esta forma. Los identificadores, fechas y tokens de la guía son ilustrativos.

```json
{
  "token": "<token-opaco-de-64-caracteres>",
  "token_type": "Bearer",
  "expira_en": "2027-01-19T16:30:00-05:00",
  "repartidor": {"id": 17, "name": "Ana Torres", "conectado": false},
  "fcm_registrado": true
}
```

- Guarda únicamente el token de acceso en el almacén seguro del sistema. No persistas la contraseña. Mantén credenciales, GPS y tokens fuera de las URL, registros y analítica.
- La sesión móvil vence a los 30 días, sin renovación automática. Un nuevo ingreso válido reemplaza la sesión móvil anterior, incluso en el mismo equipo. Hay un teléfono activo por repartidor.
- `GET /sesion` devuelve `expira_en`, `repartidor` y `fcm_registrado`. El token se entrega únicamente en el ingreso. Evita iniciar sesión de nuevo en cada apertura.
- `DELETE /sesion` no necesita cuerpo. Detén el GPS y elimina las alertas locales. Tras un 204, borra el token sin intentar leer JSON. Un 401 al salir significa que esa credencial ya no sirve. Si la red falla, la revocación en el servidor queda pendiente.
- La sesión web es independiente. Salir del navegador desconecta la cuenta, pero el teléfono conserva su sesión. Cerrar la sesión móvil desconecta la cuenta y elimina su registro FCM. No cierra las cookies del navegador. Una suspensión revoca el acceso móvil aunque Operación vuelva a aprobar la cuenta.

## 3. Registro y alertas de Firebase Cloud Messaging

Configura la app nativa en el mismo proyecto Firebase que usa el servidor del entorno. El archivo de la cuenta de servicio pertenece exclusivamente al servidor. Para iOS configura también APNs en Firebase. Usa el token de registro FCM nativo, distinto del token Bearer.

| Situación | Cuerpo para `PUT /dispositivo` | Respuesta |
|---|---|---|
| Primer registro o rotación | `{"fcm_token":"<token-vigente>"}` | `{"fcm_registrado":true}` |
| El usuario retira el permiso | `{"fcm_token":null}` | `{"fcm_registrado":false}` |

El campo es obligatorio en PUT. Admite hasta 4096 caracteres sin espacios. Si Firebase renueva el token, vuelve a enviarlo. Si llega antes de iniciar sesión, úsalo en el siguiente ingreso. Si la cuenta cambia en un teléfono compartido, el registro FCM queda asociado a la última cuenta que lo registró. El indicador confirma que el servidor guardó el registro. La entrega real depende también de los permisos y la configuración del dispositivo.

### Mensaje entrante

El servidor publica el aviso al ofrecer o volver a ofrecer un viaje. Antes de enviarlo comprueba que el viaje siga libre y que el repartidor esté aprobado, conectado, con sesión vigente, FCM registrado y sin otro viaje en curso. No hay un listado móvil de ofertas ni una reserva al recibir la alerta.

```json
{
  "notification": {
    "title": "Viaje disponible",
    "body": "Toca para revisar la oferta y aceptarla en la web."
  },
  "data": {
    "type": "oferta_viaje",
    "viaje_id": "42",
    "evento_id": "187",
    "url": "https://reparto.taplink.test?oferta=42"
  }
}
```

Todos los campos de `data` son cadenas. Procesa los siguientes casos.

- **En primer plano.** Muestra un aviso pulsable. Evita duplicar el mismo `evento_id`. Una nueva oferta del mismo `viaje_id` puede reemplazar el aviso anterior.
- **En segundo plano o con la app cerrada.** Maneja tanto el toque que reanuda la app como el que la inicia. Evita crear una segunda notificación si el sistema ya la presentó.
- **Al tocar.** Comprueba `type` y que `viaje_id` sea una cadena decimal positiva. Abre únicamente el origen de reparto configurado y la ruta raíz con `?oferta=<viaje_id>`. Puedes reconstruir la URL con esos valores. No abras dominios arbitrarios ni agregues el Bearer. No ejecutes una aceptación desde la app.
- **En el navegador.** Si falta sesión web, el repartidor ingresa allí con su cuenta. La oferta se destaca al abrir la lista. Si ya se asignó, la página lo indica. El botón de aceptación y la verificación del importe siguen en la web. Si tiene otro viaje activo, la web muestra ese recorrido.

Una alerta ya enviada puede llegar después de una desconexión. Usa el estado local para descartar avisos antiguos cuando sea posible. La disponibilidad definitiva la determina la web. No consultes la API cada pocos segundos buscando ofertas.

## 4. Conexión y GPS

Usa `PUT /conexion` con `{"conectado":true}` o `{"conectado":false}`. Devuelve el mismo estado confirmado. Usa booleanos JSON. Repetir el mismo valor no invierte el estado. Desconectar conserva el token FCM y la sesión para poder volver a conectarse.

Con permiso del usuario y la cuenta conectada, envía `PUT /ubicacion` incluso si todavía no hay un viaje. Sustituye el instante de ejemplo por el de la medición real.

```json
{
  "latitud": -12.0951234,
  "longitud": -76.7705678,
  "instante": 1797802200000
}
```

| Campo | Requisito |
|---|---|
| `latitud` | Número entre −90 y 90 |
| `longitud` | Número entre −180 y 180 |
| `instante` | Entero de 64 bits en milisegundos Unix. Menos de 90 segundos de antigüedad y hasta 10 segundos de adelanto respecto al servidor |

El servidor responde `{"actualizada":true}` al guardar o `{"actualizada":false}` si ya tenía una lectura igual o más reciente. Ambas son respuestas exitosas. No envíes identificadores de cliente, viaje, parada o repartidor.

**Frecuencia sugerida.** Envía un punto al conectar. Después, espera al menos cinco segundos entre envíos y transmite si avanzó unos diez metros o pasaron 25 segundos desde el último envío correcto. Mantén una sola petición de GPS en curso. Con red intermitente conserva solo el punto más reciente. No retransmitas un historial ni cambies la hora de un punto antiguo para que pase la validación.

**Privacidad.** La app debe indicar cuándo usa el GPS y respetar los permisos de segundo plano de cada plataforma. El backend guarda en caché solo la última posición privada, con vigencia máxima de 90 segundos. Se usa en la web del repartidor para ordenar ofertas por cercanía si no hay una posición del navegador. La desconexión borra la posición. El cliente solo ve la ubicación cuando el repartidor la comparte expresamente en la web durante su parada de entrega.

## 5. Errores y recuperación

Lee el código HTTP. No dependas de frases exactas ni del idioma de los mensajes. Los errores de validación incluyen un arreglo por campo, por ejemplo en un 422.

```json
{
  "message": "Envía una posición reciente en milisegundos Unix.",
  "errors": {"instante": ["Envía una posición reciente en milisegundos Unix."]}
}
```

| Código | Comportamiento de la app |
|---|---|
| 401 | Al ingresar, pedir que revise sus credenciales. En rutas protegidas, detener GPS, retirar la credencial local y volver al acceso. |
| 403 | La cuenta no está habilitada para repartir. No insistir automáticamente. |
| 409 | El repartidor está desconectado. Detener GPS y actualizar el interruptor. Nunca reconectar sin acción del usuario. |
| 415 | Enviar el cuerpo con el encabezado JSON correcto. |
| 422 | Mostrar el error del campo o descartar la muestra GPS inválida. Verificar unidades y reloj del equipo. |
| 429 | Respetar `Retry-After` en segundos. El ingreso permite 8 solicitudes por correo y 30 por IP por minuto. Las rutas autenticadas comparten 60 por minuto por cuenta. |
| Red o 5xx | Espaciar los reintentos, por ejemplo 5, 15 y 30 segundos. Verificar la sesión antes de repetir un cambio de estado con resultado incierto. |

## 6. Despliegue y prueba de aceptación

En el servidor confirma `MARKETPLACE_COURIER_DOMAIN`, la configuración de `FIREBASE_CREDENTIALS`, una caché compartida y una cola asíncrona. El trabajador de la cola y la web deben usar el mismo entorno y la misma `APP_KEY`. Mantén el programador existente de Laravel para la limpieza diaria de sesiones vencidas.

Desde la raíz del proyecto, incluye en el despliegue la migración después de crear las tablas base del marketplace, la compilación web y la actualización de la configuración. Si EasyPanel ya ejecuta algún paso, basta con hacerlo una vez.

```bash
php artisan migrate --path=database/migrations/2026_12_20_233610_create_mercado_sesiones_reparto_table.php --force --no-interaction
npm run build
php artisan optimize --no-interaction
php artisan queue:restart --no-interaction
```

Comprueba que EasyPanel mantenga un trabajador `php artisan queue:work --no-interaction`. El reinicio de la cola requiere un supervisor que vuelva a levantar el proceso. No hace falta configurar otro cron si ya se ejecuta `schedule:run` cada minuto.

### Comprobación con un teléfono real en un entorno de pruebas

1. Ingresar y registrar FCM. Reiniciar la app y recuperar la sesión sin escribir de nuevo la contraseña.
2. Conectar y enviar una posición reciente. Abrir el panel web con la misma cuenta y comprobar la ubicación de la app en la sección de ofertas.
3. Publicar una oferta de prueba con la app en segundo plano. Tocar el aviso y comprobar que se abra la oferta correcta. Confirmar que requiere aceptación manual.
4. Repetir con la app abierta y cerrada. Verificar que una oferta ya asignada no se pueda aceptar y que desaparezcan los avisos nuevos cuando hay viaje activo.
5. Desconectar desde la web. Comprobar que el próximo envío GPS devuelva 409 y la app detenga la captura. Volver a conectar, cerrar sesión móvil y comprobar que el token anterior devuelva 401.

Consulta las guías de Firebase sobre [tipos de mensaje FCM](https://firebase.google.com/docs/cloud-messaging/customize-messages/set-message-type) y [renovación de tokens FCM](https://firebase.google.com/docs/cloud-messaging/manage-tokens).
