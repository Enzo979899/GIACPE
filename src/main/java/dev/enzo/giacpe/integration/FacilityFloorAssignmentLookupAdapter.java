package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.facility.application.port.FloorPlanRepository;
import dev.enzo.giacpe.identity.application.port.FloorAssignmentLookup;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class FacilityFloorAssignmentLookupAdapter implements FloorAssignmentLookup {

    private final FloorPlanRepository floors;

    FacilityFloorAssignmentLookupAdapter(FloorPlanRepository floors) {
        this.floors = floors;
    }

    @Override
    public boolean lockAndExists(UUID floorId) {
        floors.lockConfiguration();
        return floors.floor(floorId).isPresent();
    }
}
