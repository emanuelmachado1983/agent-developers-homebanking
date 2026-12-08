package com.homebanking.archfixture.appweb.application;

public class AppUsingWebAndKafka {
    org.springframework.web.bind.annotation.RequestMethod method;
    org.springframework.kafka.core.KafkaTemplate<String, String> template;
}
