package dev.enzo.giacpe.integration;

import dev.enzo.giacpe.facility.application.port.PlanRepository;
import dev.enzo.giacpe.identity.application.port.PlanAssignmentLookup;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class FacilityPlanAssignmentLookupAdapter implements PlanAssignmentLookup {

    private final PlanRepository plans;

    FacilityPlanAssignmentLookupAdapter(PlanRepository plans) {
        this.plans = plans;
    }

    @Override
    public boolean lockAndExists(UUID planId) {
        plans.lockConfiguration();
        return plans.plan(planId).isPresent();
    }
}
