package dev.enzo.giacpe.identity.application.port;

import java.util.UUID;

public interface PlanAssignmentLookup {

    boolean lockAndExists(UUID planId);
}
