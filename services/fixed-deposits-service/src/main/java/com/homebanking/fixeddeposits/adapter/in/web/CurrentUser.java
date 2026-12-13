package com.homebanking.fixeddeposits.adapter.in.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The caller: the {@code X-User-Id} header set by the gateway, as a UUID. Missing, blank or not a UUID → 401. Put it
 * first in the handler's parameters so it is resolved before the body (401 wins over 400).
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@interface CurrentUser {
}
