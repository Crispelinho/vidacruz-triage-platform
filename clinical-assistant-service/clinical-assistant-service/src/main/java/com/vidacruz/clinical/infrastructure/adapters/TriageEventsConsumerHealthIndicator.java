package com.vidacruz.clinical.infrastructure.adapters;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Reports a stopped urgency consumer in {@code /actuator/health}. Without it a consumer stall only shows as lag, and the
 * lag alert filters on the topic label. It is not part of the readiness group, so a stall does not remove the pod from
 * service: the projection stays readable, only stale.
 */
@Component
@ConditionalOnProperty(prefix = "adapters.kafka.patient-events", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class TriageEventsConsumerHealthIndicator implements HealthIndicator {

    private final TriageEventsConsumer consumer;

    public TriageEventsConsumerHealthIndicator(TriageEventsConsumer consumer) {
        this.consumer = consumer;
    }

    @Override
    public Health health() {
        if (consumer.isRunning()) {
            return Health.up().build();
        }
        return Health.down().withDetail("reason", "urgency projection consumer is not running").build();
    }
}
