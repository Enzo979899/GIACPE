package dev.enzo.giacpe.videoanalysis.application;

import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository.Entry;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository.Metadata;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.UUID;
import static dev.enzo.giacpe.shared.application.ApplicationException.Kind.*;

@Service
public class UnassociatedEvidenceService {
    private final AnalysisJobRepository jobs;
    private final UnassociatedEvidenceRepository evidence;
    public UnassociatedEvidenceService(AnalysisJobRepository jobs, UnassociatedEvidenceRepository evidence) {
        this.jobs = jobs;
        this.evidence = evidence;
    }

    @Transactional
    public void store(UUID authorizedCamera, Entry entry) {
        if (entry == null || entry.id() == null || entry.jobId() == null || entry.cameraId() == null
                || !entry.cameraId().equals(authorizedCamera)
                || !validLabel(entry.type(), 32) || !validLabel(entry.mediaType(), 100)
                || (entry.source() != null && (entry.source().isBlank() || entry.source().length() > 128 || entry.source().indexOf(0) >= 0))
                || entry.content() == null || entry.content().length > 8 * 1024 * 1024) {
            throw new ApplicationException(INVALID_INPUT, "Invalid unassociated evidence");
        }
        var job = jobs.findById(entry.jobId());
        if (job.isEmpty() || !job.get().cameraId().equals(authorizedCamera)) {
            throw new ApplicationException(FORBIDDEN, "Camera is not authorized for this job");
        }
        if (!evidence.insert(entry) && !evidence.matches(entry)) {
            throw new ApplicationException(CONFLICT, "Evidence id is already used by different content");
        }
    }

    private static boolean validLabel(String value, int maximum) {
        return value != null && !value.isBlank() && value.length() <= maximum
                && value.chars().noneMatch(character -> character < 32 || character == 127);
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    public List<Metadata> list(UUID jobId) {
        if (jobs.findById(jobId).isEmpty()) throw new ApplicationException(NOT_FOUND, "Analysis job not found");
        return evidence.list(jobId);
    }

    @PreAuthorize("hasAnyRole('GLOBAL_ADMIN', 'MANAGER')")
    public Entry content(UUID jobId, UUID evidenceId) {
        return evidence.find(jobId, evidenceId)
                .orElseThrow(() -> new ApplicationException(NOT_FOUND, "Evidence not found"));
    }
}
