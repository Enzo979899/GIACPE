package dev.enzo.giacpe.facility.domain.model;

import java.util.UUID;

public record Camera(UUID id, String technicalReference, CameraStatus status, UUID zoneId, String videoReference) {}
