package com.homebanking.messaging.autoconfigure;

import com.homebanking.messaging.idempotency.ProcessedMessage;
import com.homebanking.messaging.outbox.OutboxMessage;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;

/**
 * Adds the library's JPA entity packages to the auto-configuration packages, next to the service's own package, so
 * entity scanning finds both. (Not {@code @EntityScan}, which would replace the service's packages.)
 */
class MessagingEntityPackages implements ImportBeanDefinitionRegistrar {

    @Override
    public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
        AutoConfigurationPackages.register(registry,
                OutboxMessage.class.getPackageName(), ProcessedMessage.class.getPackageName());
    }
}
