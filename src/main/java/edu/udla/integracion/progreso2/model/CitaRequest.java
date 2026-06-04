package edu.udla.integracion.progreso2.model;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.math.BigDecimal;

public class CitaRequest {

    @NotBlank(message = "El idCita no puede estar vacío")
    private String idCita;

    @NotBlank(message = "El paciente no puede estar vacío")
    private String paciente;

    @NotBlank(message = "El correo no puede estar vacío")
    @Email(message = "El correo no tiene un formato válido")
    private String correo;

    @NotBlank(message = "La especialidad no puede estar vacía")
    private String especialidad;

    @NotBlank(message = "La fechaCita no puede estar vacía")
    private String fechaCita;

    @NotBlank(message = "La sede no puede estar vacía")
    private String sede;

    @DecimalMin(value = "0.01", message = "El valor debe ser mayor a 0")
    private BigDecimal valor;

    // ── Getters y Setters ──────────────────────────────────────────────────

    public String getIdCita() { return idCita; }
    public void setIdCita(String idCita) { this.idCita = idCita; }

    public String getPaciente() { return paciente; }
    public void setPaciente(String paciente) { this.paciente = paciente; }

    public String getCorreo() { return correo; }
    public void setCorreo(String correo) { this.correo = correo; }

    public String getEspecialidad() { return especialidad; }
    public void setEspecialidad(String especialidad) { this.especialidad = especialidad; }

    public String getFechaCita() { return fechaCita; }
    public void setFechaCita(String fechaCita) { this.fechaCita = fechaCita; }

    public String getSede() { return sede; }
    public void setSede(String sede) { this.sede = sede; }

    public BigDecimal getValor() { return valor; }
    public void setValor(BigDecimal valor) { this.valor = valor; }

    // ── Representación CSV: idCita,paciente,correo,especialidad,fechaCita,sede,valor ──

    public String toCsvLine() {
        return String.join(",",
                idCita, paciente, correo, especialidad, fechaCita, sede, valor.toPlainString());
    }

    // ── Serialización JSON usando Jackson ──────────────────────────────────

    public String toJson() {
        try {
            return new ObjectMapper().writeValueAsString(this);
        } catch (JsonProcessingException e) {
            // Fallback a serialización manual si ObjectMapper falla
            return String.format(
                "{\"idCita\":\"%s\",\"paciente\":\"%s\",\"correo\":\"%s\"," +
                "\"especialidad\":\"%s\",\"fechaCita\":\"%s\",\"sede\":\"%s\",\"valor\":%s}",
                idCita, paciente, correo, especialidad, fechaCita, sede, valor.toPlainString());
        }
    }
}
