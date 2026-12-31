package dev.enzo.giacpe.facility.application.port;

import java.math.BigDecimal;
import java.util.UUID;

public final class PlanAudit {

    private PlanAudit() {}

    public sealed interface PlanEvent permits PlanCreated, PlanActivated, PlanDeactivated, PlanArchived, PositionChanged {}

    public record PlanCreated() implements PlanEvent {}

    public record PlanActivated() implements PlanEvent {}

    public record PlanDeactivated() implements PlanEvent {}

    public record PlanArchived() implements PlanEvent {}

    public record PositionChanged(String target, UUID targetId, Coordinates previous, Coordinates position)
            implements PlanEvent {}

    public record Coordinates(BigDecimal x, BigDecimal y) {}
}
