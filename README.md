# Progreso 2 — Integración de Sistemas: Salud360

**Estudiante:** Matías Robayo  
**Materia:** Integración de Sistemas  
**Repositorio:** progreso2-integracion-robayo-matias

---

## 1. Descripción breve de la solución

Aplicación Spring Boot + Apache Camel que actúa como hub de integración para el sistema Salud360. Expone un endpoint REST para registrar citas médicas y orquesta el flujo hacia múltiples sistemas mediante patrones de integración: Point-to-Point (facturación), Publish/Subscribe (notificaciones y analítica) y transferencia de archivos (auditoría CSV para el sistema legado). Los errores se capturan en la ruta Camel con `onException()` y en el controller con `@ExceptionHandler`, registrándolos en un log de rechazos.

---

## 2. Tecnologías utilizadas

| Tecnología              | Versión      |
|-------------------------|--------------|
| Java                    | 17           |
| Spring Boot             | 3.2.5        |
| Apache Camel            | 4.4.0        |
| Spring AMQP             | (incluido en Boot) |
| RabbitMQ (Docker)       | 3-management |
| Maven                   | 3.x          |
| Docker / Docker Compose | 20.x+        |
| Jackson (JSON)          | 2.x (transitivo) |

---

## 3. Instrucciones para levantar RabbitMQ

### Requisito previo
Tener Docker Desktop instalado y en ejecución.

### Comando
```bash
docker-compose up -d
```

### Verificar que está corriendo
```bash
docker ps
```

### Management UI
- URL: [http://localhost:15672](http://localhost:15672)
- Usuario: `guest`
- Contraseña: `guest`

---

## 4. Instrucciones para ejecutar la aplicación

```bash
mvn spring-boot:run
```

La aplicación arranca en el puerto **8082**.

> Asegúrese de que RabbitMQ esté corriendo **antes** de iniciar la aplicación.  
> Al arrancar, la app declara automáticamente las colas, el exchange y los bindings en RabbitMQ vía la Management API.

---

## 5. Endpoint disponible

| Método | URL                             | Descripción               |
|--------|---------------------------------|---------------------------|
| POST   | http://localhost:8082/api/citas | Registrar nueva cita médica |

---

## 6. Ejemplo de request válido

### curl
```bash
curl -X POST http://localhost:8082/api/citas \
  -H "Content-Type: application/json" \
  -d '{
    "idCita":      "CITA-1001",
    "paciente":    "Ana Torres",
    "correo":      "ana.torres@email.com",
    "especialidad":"Cardiologia",
    "fechaCita":   "2025-07-15",
    "sede":        "Norte",
    "valor":       150.00
  }'
```

### Postman
- Método: `POST`
- URL: `http://localhost:8082/api/citas`
- Header: `Content-Type: application/json`
- Body (raw → JSON):
```json
{
  "idCita":      "CITA-1001",
  "paciente":    "Ana Torres",
  "correo":      "ana.torres@email.com",
  "especialidad":"Cardiologia",
  "fechaCita":   "2025-07-15",
  "sede":        "Norte",
  "valor":       150.00
}
```

**Respuesta esperada — HTTP 202 Accepted:**
```json
{
  "status":  "ACEPTADA",
  "idCita":  "CITA-1001",
  "mensaje": "Cita en proceso"
}
```

---

## 7. Ejemplos de request inválido

### Caso 1 — idCita vacío
```json
{
  "idCita":      "",
  "paciente":    "Juan Perez",
  "correo":      "juan@email.com",
  "especialidad":"Pediatria",
  "fechaCita":   "2025-08-01",
  "sede":        "Sur",
  "valor":       80.00
}
```

### Caso 2 — valor negativo
```json
{
  "idCita":      "CITA-1002",
  "paciente":    "Luis Gomez",
  "correo":      "luis@email.com",
  "especialidad":"Neurologia",
  "fechaCita":   "2025-08-10",
  "sede":        "Centro",
  "valor":       -50.00
}
```

**Respuesta esperada — HTTP 400 Bad Request:**
```json
{
  "status": "RECHAZADA",
  "idCita": "CITA-1002",
  "motivo": "valor: El valor debe ser mayor a 0"
}
```

---

## 8. Explicación de patrones aplicados

### RF2 — Point-to-Point (`billing.queue`)
- **Dónde:** `CitaIntegrationRoute.java` → método `enviarComandoFacturacion()`.
- **Cómo:** Se construye un JSON con `tipoMensaje: "COMANDO_FACTURAR_CITA"` y se envía directamente a `billing.queue` mediante `RabbitTemplate.convertAndSend("", billingQueue, json)`. Solo el sistema de facturación consume ese mensaje (un único receptor garantizado).

### RF3 — Publish/Subscribe (`appointments.events` → notifications + analytics)
- **Dónde:** `CitaIntegrationRoute.java` → método `publicarEventoConfirmacion()`.
- **Cómo:** Se construye un evento JSON con `tipoEvento: "CITA_CONFIRMADA"` y se publica al exchange `appointments.events` de tipo **FANOUT**. Ese exchange tiene bindings a `notifications.queue` y `analytics.queue`, por lo que ambas colas reciben una copia del evento de forma simultánea e independiente.

### RF4 — Transferencia de archivos (`auditoria-citas.csv`)
- **Dónde:** `CitaIntegrationRoute.java` → componente `file:` de Camel con `fileExist=Append`.
- **Cómo:** Cada cita válida agrega una línea al archivo `data/outbox/auditoria-citas.csv` en formato CSV (`idCita,paciente,correo,especialidad,fechaCita,sede,valor`), compatible con el sistema legado que lo procesa en batch.

### RF5 — Manejo de errores
- **En el Controller:** Bean Validation (`@Valid`) rechaza payloads malformados → HTTP 400. `@ExceptionHandler` captura errores inesperados → HTTP 500.
- **En la ruta Camel:** `onException()` captura cualquier excepción dentro del flujo, escribe una entrada en `data/errors/citas-rechazadas.log` con formato `[timestamp] | idCita: X | Error: ... | Payload: ...` y marca la excepción como manejada.

---

## 9. Evidencia para verificar el funcionamiento

| Verificación | Cómo comprobarla |
|---|---|
| **Cita aceptada** | POST con datos válidos → respuesta `202 ACEPTADA` |
| **Cita rechazada** | POST con campo vacío o valor negativo → respuesta `400 RECHAZADA` |
| **billing.queue** | RabbitMQ UI → Queues → `billing.queue` → Get Message → ver `"tipoMensaje":"COMANDO_FACTURAR_CITA"` |
| **notifications.queue** | RabbitMQ UI → Queues → `notifications.queue` → Get Message → ver `"tipoEvento":"CITA_CONFIRMADA"` |
| **analytics.queue** | RabbitMQ UI → Queues → `analytics.queue` → Get Message → ver `"tipoEvento":"CITA_CONFIRMADA"` |
| **Exchange fanout** | RabbitMQ UI → Exchanges → `appointments.events` → tipo `fanout` con 2 bindings |
| **CSV generado** | Abrir `data/outbox/auditoria-citas.csv` → ver filas con datos de citas aceptadas |
| **Log de errores** | Abrir `data/errors/citas-rechazadas.log` → ver registros de citas rechazadas |

---

## 10. Estructura del proyecto

```
progreso2-integracion-robayo-matias/
├── docker-compose.yml
├── pom.xml
├── src/main/java/edu/udla/integracion/progreso2/
│   ├── Progreso2Application.java
│   ├── config/RabbitMQConfig.java
│   ├── controller/CitaController.java
│   ├── model/CitaRequest.java
│   ├── routes/CitaIntegrationRoute.java
│   └── service/CitaValidationService.java
├── src/main/resources/application.properties
├── data/
│   ├── outbox/auditoria-citas.csv
│   └── errors/citas-rechazadas.log
└── docs/capturas/
```
