package edu.udla.integracion.progreso2.routes;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.udla.integracion.progreso2.model.CitaRequest;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.camel.builder.RouteBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.FileWriter;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Ruta principal de integración Camel para el sistema Salud360.
 *
 * Implementa los patrones:
 *   RF2 — Point-to-Point  → billing.queue  (RabbitTemplate, default exchange)
 *   RF3 — Pub/Sub         → appointments.events (fanout) → notifications + analytics
 *   RF4 — File Transfer   → auditoria-citas.csv (componente file: de Camel)
 *   RF5 — Error Handling  → citas-rechazadas.log
 */
@Component
public class CitaIntegrationRoute extends RouteBuilder {

    private static final Logger LOG = LoggerFactory.getLogger(CitaIntegrationRoute.class);
    private static final DateTimeFormatter TIMESTAMP_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Value("${app.csv.path}")
    private String csvPath;

    @Value("${app.errors.path}")
    private String errorsPath;

    @Value("${app.rabbitmq.billing-queue}")
    private String billingQueue;

    @Value("${app.rabbitmq.exchange}")
    private String exchange;

    // Spring AMQP RabbitTemplate: envía mensajes a RabbitMQ de forma directa y confiable.
    // Se usa en lugar del componente camel-rabbitmq para mayor compatibilidad con Spring Boot 3.x.
    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Override
    public void configure() {

        // ── RF5: Manejo de errores en la ruta ─────────────────────────────
        onException(Exception.class)
            .handled(true)
            .log(LoggingLevel.ERROR, "CitaIntegrationRoute",
                 "Error en ruta Camel — idCita: ${header.idCita} | ${exception.message}")
            .process(this::registrarErrorEnLog);

        // ── Ruta principal: direct:procesarCita ───────────────────────────
        from("direct:procesarCita")
            .routeId("ruta-procesar-cita")
            .log("Procesando cita entrante: ${header.idCita}")

            // Almacenar CitaRequest original en propiedad de intercambio para reutilizar
            .process(exch -> {
                CitaRequest cita = exch.getIn().getBody(CitaRequest.class);
                exch.setProperty("cita", cita);
                exch.getIn().setHeader("idCita", cita.getIdCita());
            })

            // RF2 — Point-to-Point: enviar comando de facturación a billing.queue
            // Usa el exchange por defecto ("") con routingKey = nombre de la cola
            .process(this::enviarComandoFacturacion)
            .log("RF2 ✓ — Comando enviado a billing.queue para idCita: ${header.idCita}")

            // RF3 — Publish/Subscribe: publicar evento al exchange fanout
            // El exchange appointments.events distribuye el mensaje a notifications y analytics
            .process(this::publicarEventoConfirmacion)
            .log("RF3 ✓ — Evento publicado a appointments.events para idCita: ${header.idCita}")

            // RF4 — Archivo CSV: agregar línea a auditoria-citas.csv
            .process(this::buildCsvLine)
            .toD("file:" + resolveCsvDir()
                + "?fileName=" + resolveCsvFileName()
                + "&fileExist=Append")
            .log("RF4 ✓ — Línea CSV escrita para idCita: ${header.idCita}");
    }

    // ── RF2: construye JSON y lo envía a billing.queue (Point-to-Point) ───

    private void enviarComandoFacturacion(Exchange exchange) throws Exception {
        CitaRequest cita = exchange.getProperty("cita", CitaRequest.class);
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode node = mapper.createObjectNode();
        node.put("idCita",       cita.getIdCita());
        node.put("paciente",     cita.getPaciente());
        node.put("especialidad", cita.getEspecialidad());
        node.put("valor",        cita.getValor().toPlainString());
        node.put("tipoMensaje",  "COMANDO_FACTURAR_CITA");
        String json = mapper.writeValueAsString(node);

        // Exchange por defecto ("") con routingKey = nombre de la cola → Point-to-Point
        rabbitTemplate.convertAndSend("", billingQueue, json);
    }

    // ── RF3: construye JSON y lo publica al exchange fanout ───────────────

    private void publicarEventoConfirmacion(Exchange exchange) throws Exception {
        CitaRequest cita = exchange.getProperty("cita", CitaRequest.class);
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode node = mapper.createObjectNode();
        node.put("idCita",       cita.getIdCita());
        node.put("paciente",     cita.getPaciente());
        node.put("correo",       cita.getCorreo());
        node.put("especialidad", cita.getEspecialidad());
        node.put("fechaCita",    cita.getFechaCita());
        node.put("sede",         cita.getSede());
        node.put("tipoEvento",   "CITA_CONFIRMADA");
        String json = mapper.writeValueAsString(node);

        // Fanout exchange: el mismo mensaje llega a notifications.queue y analytics.queue
        rabbitTemplate.convertAndSend(this.exchange, "", json);
    }

    // ── RF4: prepara la línea CSV (con salto de línea) para el componente file: ─

    private void buildCsvLine(Exchange exchange) {
        CitaRequest cita = exchange.getProperty("cita", CitaRequest.class);
        // Se incluye el salto de línea en el body para que fileExist=Append
        // funcione correctamente en Windows (appendChars no interpola \n en URIs).
        exchange.getIn().setBody(cita.toCsvLine() + System.lineSeparator());
    }

    // ── RF5: escribe el error en el log de rechazos ────────────────────────

    private void registrarErrorEnLog(Exchange exchange) {
        String idCita = exchange.getIn().getHeader("idCita", "DESCONOCIDO", String.class);
        Exception ex  = exchange.getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        String mensaje = ex != null ? ex.getMessage() : "Error desconocido";

        CitaRequest cita = exchange.getProperty("cita", CitaRequest.class);
        String payload = cita != null ? cita.toJson() : "payload no disponible";

        String timestamp = LocalDateTime.now().format(TIMESTAMP_FMT);
        String linea = String.format("[%s] | idCita: %s | Error: %s | Payload: %s",
                timestamp, idCita, mensaje, payload);

        try (PrintWriter pw = new PrintWriter(new FileWriter(errorsPath, true))) {
            pw.println(linea);
        } catch (Exception e) {
            LOG.error("No se pudo escribir en el log de errores: {}", errorsPath);
        }
    }

    // ── Helpers para descomponer la ruta del CSV ───────────────────────────

    private String resolveCsvDir() {
        int last = csvPath.lastIndexOf('/');
        return last >= 0 ? csvPath.substring(0, last) : ".";
    }

    private String resolveCsvFileName() {
        int last = csvPath.lastIndexOf('/');
        return last >= 0 ? csvPath.substring(last + 1) : csvPath;
    }
}
