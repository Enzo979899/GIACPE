package dev.enzo.giacpe.videoanalysis.infrastructure.storage;

import dev.enzo.giacpe.shared.infrastructure.storage.ObjectStorage;
import dev.enzo.giacpe.videoanalysis.application.port.AnalysisJobRepository;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.FilterType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class VideoStorageRepositoryConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(Repositories.class)
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
            .withBean(ObjectStorage.class, () -> mock(ObjectStorage.class));

    @Test
    void objectStorageProvidesBothRepositories() {
        context.withPropertyValues("giacpe.storage.mode=object-storage").run(application -> {
            assertThat(application).hasNotFailed()
                    .hasSingleBean(AnalysisJobRepository.class)
                    .hasSingleBean(UnassociatedEvidenceRepository.class);
            assertThat(application.getBean(AnalysisJobRepository.class)).isInstanceOf(MinioAnalysisJobRepository.class);
            assertThat(application.getBean(UnassociatedEvidenceRepository.class))
                    .isInstanceOf(MinioUnassociatedEvidenceRepository.class);
        });
    }

    @Test
    void postgresProvidesBothRepositoriesExplicitlyAndByDefault() {
        for (String[] properties : new String[][]{{}, {"giacpe.storage.mode=postgres"}}) {
            context.withPropertyValues(properties).run(application -> {
                assertThat(application).hasNotFailed()
                        .hasSingleBean(AnalysisJobRepository.class)
                        .hasSingleBean(UnassociatedEvidenceRepository.class);
                assertThat(application.getBean(AnalysisJobRepository.class).getClass().getSimpleName())
                        .isEqualTo("PostgresAnalysisJobRepository");
                assertThat(application.getBean(UnassociatedEvidenceRepository.class).getClass().getSimpleName())
                        .isEqualTo("PostgresUnassociatedEvidenceRepository");
            });
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ComponentScan(basePackages = "dev.enzo.giacpe.videoanalysis.infrastructure", useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                    classes = {AnalysisJobRepository.class, UnassociatedEvidenceRepository.class}))
    static class Repositories {}
}
