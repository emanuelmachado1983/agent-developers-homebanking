package com.homebanking.messaging.it;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.json.JsonMapper;

/** AC-000-09 with the JsonMapper a service actually gets from Spring Boot. */
class ContractsJsonRoundTripWithBootMapperTest extends MessagingIntegrationTestSupport {

    @Autowired
    JsonMapper jsonMapper;

    // AC-000-09
    @Test
    void everyRecord_roundTripsThroughTheSpringBootJsonMapperUnchanged() {
        ContractSamples.all().forEach(record -> JsonRoundTripAssertions.assertRoundTrip(jsonMapper, record));
    }
}
