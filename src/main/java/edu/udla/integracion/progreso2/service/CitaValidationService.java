package edu.udla.integracion.progreso2.service;

import edu.udla.integracion.progreso2.model.CitaRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

@Service
public class CitaValidationService {

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /**
     * Valida un CitaRequest más allá de Bean Validation.
     * Retorna un ValidationResult con el resultado y el mensaje de error si aplica.
     */
    public ValidationResult validate(CitaRequest cita) {

        // valor > 0
        if (cita.getValor() == null || cita.getValor().compareTo(BigDecimal.ZERO) <= 0) {
            return ValidationResult.invalid("El valor de la cita debe ser mayor a 0");
        }

        // fechaCita con formato yyyy-MM-dd
        try {
            LocalDate.parse(cita.getFechaCita(), DATE_FORMAT);
        } catch (DateTimeParseException e) {
            return ValidationResult.invalid(
                "La fechaCita debe tener formato yyyy-MM-dd, se recibió: " + cita.getFechaCita());
        }

        // correo contiene "@"
        if (cita.getCorreo() == null || !cita.getCorreo().contains("@")) {
            return ValidationResult.invalid("El correo no tiene un formato válido");
        }

        return ValidationResult.valid();
    }

    // ── Clase resultado de validación (inner class) ────────────────────────

    public static class ValidationResult {
        private final boolean valid;
        private final String errorMessage;

        private ValidationResult(boolean valid, String errorMessage) {
            this.valid = valid;
            this.errorMessage = errorMessage;
        }

        public static ValidationResult valid() {
            return new ValidationResult(true, null);
        }

        public static ValidationResult invalid(String errorMessage) {
            return new ValidationResult(false, errorMessage);
        }

        public boolean isValid() { return valid; }
        public String getErrorMessage() { return errorMessage; }
    }
}
