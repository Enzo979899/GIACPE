package dev.enzo.giacpe.alert.infrastructure;

import dev.enzo.giacpe.alert.application.ListActiveAttention;
import dev.enzo.giacpe.alert.application.port.ActiveAttentionQuery;
import dev.enzo.giacpe.alert.application.port.ActiveCentralOperatorLookup;
import dev.enzo.giacpe.alert.application.port.FieldOfficerLookup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ActiveAttentionConfiguration {

    @Bean
    ListActiveAttention listActiveAttention(ActiveAttentionQuery attention, ActiveCentralOperatorLookup operators,
                                            FieldOfficerLookup officers) {
        return new ListActiveAttention(attention, operators, officers);
    }
}
