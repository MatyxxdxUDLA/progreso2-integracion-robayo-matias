package edu.udla.integracion.progreso2.controller;

import edu.udla.integracion.progreso2.model.CitaRequest;
import edu.udla.integracion.progreso2.service.CitaValidationService;
import jakarta.validation.Valid;
import org.apache.camel.ProducerTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@RestController
@RequestMapping("/api/citas")
public class CitaController {

    private static final Logger log = LoggerFactory.getLogger(CitaController.class);
    private static final DateTimeFormatter TIMESTAMP_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private CitaValidationService validationService;

    @Autowired
    private ProducerTemplate producerTemplate;

    @Value("${app.errors.path}")
    private String errorsPath;

    // ── POST /api/citas ────────────────────────────────────────────────────

    @PostMapping
    public ResponseEntity<Map<String, String>> crearCita(@Valid @RequestBody CitaRequest cita) {

        CitaValidationService.ValidationResult result = validationService.validate(cita);

        if (!result.isValid()) {
            registrarError(cita.getIdCita(), result.getErrorMessage(), cita.toJson());
            return ResponseEntity.badRequest().body(Map.of(
                    "status", "RECHAZADA",
                    "idCita", cita.getIdCita(),
                    "motivo", result.getErrorMessage()
            ));
        }

        // Enviar a la ruta Camel para orquestación del flujo de integración
        producerTemplate.sendBody("direct:procesarCita", cita);

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of(
                "status",  "ACEPTADA",
                "idCita",  cita.getIdCita(),
                "mensaje", "Cita en proceso"
        ));
    }

    // ── Manejo de errores de Bean Validation (@Valid) ──────────────────────

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidationException(
            MethodArgumentNotValidException ex) {

        String motivo = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .findFirst()
                .orElse("Datos de entrada inválidos");

        // Intentar extraer idCita del objeto parcialmente vinculado
        String idCita = "DESCONOCIDO";
        try {
            CitaRequest cita = (CitaRequest) ex.getBindingResult().getTarget();
            if (cita != null && cita.getIdCita() != null) {
                idCita = cita.getIdCita();
            }
        } catch (Exception ignored) {}

        registrarError(idCita, motivo, "payload inválido");

        return ResponseEntity.badRequest().body(Map.of(
                "status", "RECHAZADA",
                "idCita", idCita,
                "motivo", motivo
        ));
    }

    // ── Manejo de errores inesperados ──────────────────────────────────────

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleGenericException(Exception ex) {
        log.error("Error inesperado en CitaController", ex);
        registrarError("DESCONOCIDO", ex.getMessage(), "error interno");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                "status", "ERROR",
                "idCita", "DESCONOCIDO",
                "motivo", "Error interno del servidor: " + ex.getMessage()
        ));
    }

    // ── Utilidad: escribe una línea en el log de errores ──────────────────

    private void registrarError(String idCita, String mensaje, String payload) {
        String timestamp = LocalDateTime.now().format(TIMESTAMP_FMT);
        String linea = String.format("[%s] | idCita: %s | Error: %s | Payload: %s",
                timestamp, idCita, mensaje, payload);
        log.warn("Cita rechazada — {}", linea);
        try (PrintWriter pw = new PrintWriter(new FileWriter(errorsPath, true))) {
            pw.println(linea);
        } catch (IOException e) {
            log.error("No se pudo escribir en el log de errores: {}", errorsPath, e);
        }
    }
}
