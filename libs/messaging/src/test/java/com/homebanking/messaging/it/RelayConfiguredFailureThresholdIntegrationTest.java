package com.homebanking.messaging.it;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.test.context.TestPropertySource;

/** H-1 with the threshold overridden by configuration. */
@TestPropertySource(properties = "homebanking.messaging.outbox.relay.failure-threshold=3")
class RelayConfiguredFailureThresholdIntegrationTest extends RelayFailureThresholdTestSupport {

    // H-1 (configurable threshold)
    @Test
    void rowFailingThreeTimes_withThresholdThree_isLoggedOnceAtError_andDeliveredWhenKafkaComesBack(
            CapturedOutput output) {
        assertThresholdScenario(output, 3);
    }
}
