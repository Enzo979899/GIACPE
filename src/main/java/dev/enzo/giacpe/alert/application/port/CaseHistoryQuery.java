package dev.enzo.giacpe.alert.application.port;

import dev.enzo.giacpe.alert.application.CaseHistory;

import java.util.UUID;

public interface CaseHistoryQuery {

    CaseHistory findByAlert(UUID alertId);
}
