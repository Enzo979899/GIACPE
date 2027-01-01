package dev.enzo.giacpe.videoanalysis.application;

import dev.enzo.giacpe.facility.application.port.CameraRepository;
import dev.enzo.giacpe.facility.domain.model.Camera;
import dev.enzo.giacpe.facility.domain.model.CameraStatus;
import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VideoAnalysisLifecycleTest {
    private final CameraRepository cameras = mock(CameraRepository.class);
    private final AnalysisJobRepository jobs = mock(AnalysisJobRepository.class);
    private final VideoAnalysisService service = new VideoAnalysisService(cameras, jobs,
            mock(ApplicationEventPublisher.class));
    private final UUID cameraId = UUID.randomUUID();

    @Test
    void creationLocksCameraBeforeSavingJob() throws Exception {
        when(cameras.findByIdForUpdate(cameraId)).thenReturn(Optional.of(camera(CameraStatus.ACTIVE)));
        when(jobs.findById(any())).thenReturn(Optional.of(mock(AnalysisJob.class)));
        service.create(cameraId, video());
        var order = inOrder(cameras, jobs);
        order.verify(cameras).findByIdForUpdate(cameraId);
        order.verify(jobs).save(any(), any(), any());
        verify(cameras, never()).findById(any());
    }

    @Test
    void inactiveCameraCannotCreateOrRecoverJobs() {
        when(cameras.findByIdForUpdate(cameraId)).thenReturn(Optional.of(camera(CameraStatus.INACTIVE)));
        assertThrows(ApplicationException.class, () -> service.create(cameraId, video()));
        assertThrows(ApplicationException.class, () -> service.recover(UUID.randomUUID(), cameraId));
        verifyNoInteractions(jobs);
    }

    private Camera camera(CameraStatus status) {
        return new Camera(cameraId, "camera", status, null, "hash");
    }

    private MockMultipartFile video() {
        return new MockMultipartFile("video", "test.mp4", "video/mp4", new byte[]{0});
    }
}
