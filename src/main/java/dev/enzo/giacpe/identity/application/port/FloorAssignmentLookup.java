package dev.enzo.giacpe.identity.application.port;

import java.util.UUID;

public interface FloorAssignmentLookup {

    boolean lockAndExists(UUID floorId);
}
