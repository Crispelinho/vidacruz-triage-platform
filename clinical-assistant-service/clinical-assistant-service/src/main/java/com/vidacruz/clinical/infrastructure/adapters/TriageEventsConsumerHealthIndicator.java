package com.vidacruz.clinical.infrastructure.adapters;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Reports in {@code /actuator/health} that the urgency consumer subscription has ended. A consumer that fails and keeps
 * restarting still reports UP; the consumer lag alert covers that case. It is not part of the readiness group, so it does
 * not remove the pod from service: the projection stays readable, only stale.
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
