package dev.enzo.giacpe.facility.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

public record FloorPlan(UUID id, String name, UUID floorId, boolean enabled) {

    public record Floor(UUID id, String name, UUID planId, boolean enabled) {}

    public record Image(String contentType, byte[] data) {}

    public record Position(UUID targetId, BigDecimal x, BigDecimal y) {}

    public enum Target {
        CAMERA,
        ZONE
    }
}
