package dev.enzo.giacpe.alert.casehistory.application.port;

import dev.enzo.giacpe.alert.casehistory.application.CaseHistory;

import java.util.UUID;

public interface CaseHistoryQuery {

    CaseHistory findByAlert(UUID alertId);
}
