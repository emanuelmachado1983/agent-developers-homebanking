package com.homebanking.messaging.it.outage;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;

/** A non-web service with only the messaging library: no listeners, no topics declared. */
@SpringBootConfiguration
@EnableAutoConfiguration
public class RelayOutageTestApplication {

    public static final String TOPIC = "test.relay-outage";
}
