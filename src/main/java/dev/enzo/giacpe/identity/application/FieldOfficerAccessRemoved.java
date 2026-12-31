package dev.enzo.giacpe.identity.application;

import java.time.Instant;
import java.util.UUID;

public record FieldOfficerAccessRemoved(UUID officerId, UUID administratorId, Instant occurredAt) {}
