package com.homebanking.users.it;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guard: the JDBC loggers that would print the duplicated email/DNI or SQL with bound values (on a unique-constraint
 * race) stay OFF in the running service and in the production application.yml, so a future edit can't silently
 * reintroduce the leak (users-service CLAUDE.md: DNI never in logs).
 */
class SensitiveLoggersOffIntegrationTest extends UsersIntegrationTestSupport {

    // users-service CLAUDE.md: personal data never in logs; every JDBC logger (and its children) is silent at runtime
    @ParameterizedTest
    @ValueSource(strings = {
            "org.hibernate.orm.jdbc",
            "org.hibernate.orm.jdbc.error",
            "org.hibernate.orm.jdbc.warn",
            "org.hibernate.orm.jdbc.bind",
            "org.hibernate.orm.jdbc.extract",
            "org.hibernate.orm.jdbc.batch",
            "org.hibernate.orm.jdbc.mutation",
            "org.hibernate.engine.jdbc.spi.SqlExceptionHelper"})
    void runningService_jdbcLoggersThatCarryBoundValues_areOff(String loggerName) {
        Logger logger = LoggerFactory.getLogger(loggerName);
        assertThat(logger.isErrorEnabled()).as("%s must be OFF", loggerName).isFalse();
        assertThat(logger.isWarnEnabled()).isFalse();
        assertThat(logger.isInfoEnabled()).isFalse();
        assertThat(logger.isDebugEnabled()).isFalse();
        assertThat(logger.isTraceEnabled()).isFalse();
    }

    // the production configuration itself (not only the test profile) keeps them OFF
    @Test
    void productionApplicationYml_keepsJdbcLoggersOff() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties props = yaml.getObject();

        assertThat(props).isNotNull();
        assertThat(props.getProperty("logging.level.org.hibernate.orm.jdbc")).isEqualToIgnoringCase("OFF");
        assertThat(props.getProperty("logging.level.org.hibernate.engine.jdbc.spi.SqlExceptionHelper"))
                .isEqualToIgnoringCase("OFF");
    }
}
