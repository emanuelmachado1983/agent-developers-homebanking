package com.homebanking.messaging.it;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;

/** H-1 with the default threshold (10 consecutive failures of the same row). */
class RelayDefaultFailureThresholdIntegrationTest extends RelayFailureThresholdTestSupport {

    // H-1 (default 10) + AC-000-06 (rows sent when Kafka comes back, in order)
    @Test
    void rowFailingTenTimes_isLoggedOnceAtError_orderKept_andDeliveredWhenKafkaComesBack(CapturedOutput output) {
        assertThresholdScenario(output, 10);
    }
}
