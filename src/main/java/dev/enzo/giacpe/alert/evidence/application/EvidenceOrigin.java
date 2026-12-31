package dev.enzo.giacpe.alert.evidence.application;

import java.time.Instant;
import java.util.UUID;

public record EvidenceOrigin(UUID eventId, UUID situationId, UUID cameraId, Instant detectedAt) {}
