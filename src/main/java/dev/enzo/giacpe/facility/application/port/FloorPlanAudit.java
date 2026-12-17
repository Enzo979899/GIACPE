package dev.enzo.giacpe.facility.application.port;

import java.math.BigDecimal;
import java.util.UUID;

public final class FloorPlanAudit {

    private FloorPlanAudit() {}

    public sealed interface FloorEvent permits FloorCreated, FloorPlanPublished, FloorPlanDisabled, FloorArchived, FloorDeleted {}

    public sealed interface PlanEvent permits PlanCreated, PlanArchived, PositionChanged {}

    public record FloorCreated() implements FloorEvent {}

    public record FloorPlanPublished(UUID previousPlanId, UUID planId, boolean positionsReviewed) implements FloorEvent {}

    public record FloorPlanDisabled(UUID planId) implements FloorEvent {}

    public record FloorDeleted(UUID previousPlanId) implements FloorEvent {}

    public record FloorArchived(UUID previousPlanId) implements FloorEvent {}

    public record PlanCreated() implements PlanEvent {}

    public record PlanArchived(UUID previousFloorId) implements PlanEvent {}

    public record PositionChanged(String target, UUID targetId, Coordinates previous, Coordinates position)
            implements PlanEvent {}

    public record Coordinates(BigDecimal x, BigDecimal y) {}
}
