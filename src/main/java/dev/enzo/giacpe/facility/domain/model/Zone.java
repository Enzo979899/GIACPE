package dev.enzo.giacpe.facility.domain.model;

import java.util.UUID;

public record Zone(UUID id, String name, ZoneStatus status) {}
