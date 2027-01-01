package dev.enzo.giacpe.facility.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

public record Plan(UUID id, String name, boolean enabled) {

    public record Image(String contentType, byte[] data) {}

    public record Position(UUID targetId, BigDecimal x, BigDecimal y) {}
}
