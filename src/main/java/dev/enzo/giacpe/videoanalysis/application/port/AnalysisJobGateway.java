package dev.enzo.giacpe.videoanalysis.application.port;

import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;

public interface AnalysisJobGateway {

    void submit(AnalysisJob job);
}
