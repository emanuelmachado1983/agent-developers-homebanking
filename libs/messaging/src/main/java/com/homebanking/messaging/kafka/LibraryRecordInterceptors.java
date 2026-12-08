package com.homebanking.messaging.kafka;

import org.springframework.kafka.listener.CompositeRecordInterceptor;
import org.springframework.kafka.listener.RecordInterceptor;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.List;

/**
 * H-7: every listener container must run {@link CorrelationRecordInterceptor} (correlation/MDC, tombstones, messageId
 * validation). A service that has its own {@link RecordInterceptor} gets it chained with the library's one
 * ({@link CompositeRecordInterceptor}, the library's first) instead of replacing it.
 */
public final class LibraryRecordInterceptors {

    /** Composite interceptors are walked to this depth at most (they can nest). */
    private static final int MAX_DEPTH = 16;

    private LibraryRecordInterceptors() {
    }

    /**
     * @return {@code true} if the interceptor is the library's or a {@link CompositeRecordInterceptor} (possibly nested)
     * that contains it
     */
    public static boolean includesLibrary(RecordInterceptor<?, ?> interceptor) {
        return includesLibrary(interceptor, 0);
    }

    /**
     * @param existing the interceptor configured so far (may be {@code null})
     * @return {@code existing} if it already includes the library's interceptor; otherwise the library's interceptor
     * alone (when {@code existing} is {@code null}) or a composite that runs the library's interceptor first and then
     * {@code existing}
     */
    public static RecordInterceptor<Object, Object> withLibrary(RecordInterceptor<Object, Object> existing) {
        if (existing == null) {
            return new CorrelationRecordInterceptor();
        }
        if (includesLibrary(existing)) {
            return existing;
        }
        return new CompositeRecordInterceptor<>(new CorrelationRecordInterceptor(), existing);
    }

    private static boolean includesLibrary(RecordInterceptor<?, ?> interceptor, int depth) {
        if (interceptor == null || depth > MAX_DEPTH) {
            return false;
        }
        if (interceptor instanceof CorrelationRecordInterceptor) {
            return true;
        }
        if (interceptor instanceof CompositeRecordInterceptor<?, ?> composite) {
            for (Object delegate : delegatesOf(composite)) {
                if (delegate instanceof RecordInterceptor<?, ?> nested && includesLibrary(nested, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Spring Kafka has no public accessor for the delegates; if the field cannot be read, nothing is found. */
    private static Collection<?> delegatesOf(CompositeRecordInterceptor<?, ?> composite) {
        Field field = ReflectionUtils.findField(CompositeRecordInterceptor.class, "delegates");
        if (field == null) {
            return List.of();
        }
        try {
            ReflectionUtils.makeAccessible(field);
            Object value = ReflectionUtils.getField(field, composite);
            return value instanceof Collection<?> delegates ? delegates : List.of();
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}
