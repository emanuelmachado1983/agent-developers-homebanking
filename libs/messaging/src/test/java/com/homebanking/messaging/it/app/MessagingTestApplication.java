package com.homebanking.messaging.it.app;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * A minimal servlet service that only adds the messaging library (as a real service would), plus test listeners and a
 * test controller in this package.
 */
@SpringBootApplication
public class MessagingTestApplication {

    public static final String OUTBOX_COMMIT = "test.outbox-commit";
    public static final String OUTBOX_ROLLBACK = "test.outbox-rollback";
    public static final String OUTBOX_ORDER = "test.outbox-order";
    public static final String OUTBOX_COMMAND = "test.outbox-command";
    public static final String OUTBOX_MISC = "test.outbox-misc";
    public static final String HTTP_OUT = "test.http-out";
    public static final String MDC_OUT = "test.mdc-out";
    public static final String INTERCEPTOR = "test.interceptor";
    public static final String CORRELATION_IN = "test.correlation-in";
    public static final String CORRELATION_OUT = "test.correlation-out";
    public static final String IDEMPOTENT = "test.idempotent";
    public static final String ALWAYS_FAILS = "test.always-fails";
    public static final String POISON = "test.poison";
    public static final String INVALID = "test.invalid";
    public static final String INVALID_PLAIN = "test.invalid-plain";
    /** D-13: listeners without any retry annotation (global retry settings). */
    public static final String GLOBAL_FAILS = "test.global-fails";
    public static final String GLOBAL_INVALID = "test.global-invalid";
    public static final String GLOBAL_AMOUNTS = "test.global-amounts";
    /** D-13: a listener with its own @RetryableTopic (different settings). */
    public static final String CUSTOM_RETRY = "test.custom-retry";
}
