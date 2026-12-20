package dev.enzo.giacpe.videoanalysis.application;

import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobGateway;
import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class AnalysisJobDispatchListener {

    private final AnalysisJobGateway gateway;
    private final AnalysisJobRepository jobs;

    AnalysisJobDispatchListener(AnalysisJobGateway gateway, AnalysisJobRepository jobs) {
        this.gateway = gateway;
        this.jobs = jobs;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void dispatch(AnalysisJobCreated event) {
        var job = event.job();
        try {
            gateway.submit(job);
            jobs.markDispatched(job.id());
        } catch (RuntimeException exception) {
            jobs.markStatus(job.id(), AnalysisJob.Status.FAILED, null, errorMessage(exception));
        }
    }

    private static String errorMessage(RuntimeException exception) {
        String message = exception.getMessage();
        return message == null ? "Could not submit analysis job to Python" : message.substring(0, Math.min(message.length(), 500));
    }
}
