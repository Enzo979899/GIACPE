package dev.enzo.giacpe.operations.infrastructure;

import dev.enzo.giacpe.operations.application.ListActiveAttention;
import dev.enzo.giacpe.operations.application.port.ActiveAttentionQuery;
import dev.enzo.giacpe.operations.application.port.OperationalViewerLookup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ActiveAttentionConfiguration {

    @Bean
    ListActiveAttention listActiveAttention(ActiveAttentionQuery attention, OperationalViewerLookup viewers) {
        return new ListActiveAttention(attention, viewers);
    }
}
