package com.vidacruz.clinical.application.dto;

/** Field-level error with the same keys as the triage service ({@code campo}, {@code mensaje}). */
public record FieldErrorDTO(String campo, String mensaje) {
}
