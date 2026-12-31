package dev.enzo.giacpe.facility.domain.model;

import java.util.UUID;

public record Camera(UUID id, String technicalReference, CameraStatus status, String videoReference,
                     String ingestionTokenHash) {}
