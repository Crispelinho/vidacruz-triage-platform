package com.vidacruz.clinical.infrastructure.adapters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.Status;

class TriageEventsConsumerHealthIndicatorTest {

    @Test
    void reportsUpWhileTheConsumerRuns() {
        TriageEventsConsumer consumer = mock(TriageEventsConsumer.class);
        when(consumer.isRunning()).thenReturn(true);

        assertThat(new TriageEventsConsumerHealthIndicator(consumer).health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void reportsDownWhenTheConsumerStopped() {
        TriageEventsConsumer consumer = mock(TriageEventsConsumer.class);
        when(consumer.isRunning()).thenReturn(false);

        var health = new TriageEventsConsumerHealthIndicator(consumer).health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails()).containsKey("reason");
    }
}
