package io.github.brunocorreiadev.docgen.api.web;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;

/**
 * JSON rules of the API (api-conventions, sections 2 and 5).
 *
 * <p>Only the API's mapper changes: the Core keeps its own mappers for the engine and the database.
 */
@Configuration(proxyBeanMethods = false)
class ApiJsonConfiguration {

  @Bean
  JsonMapperBuilderCustomizer strictApiJson() {
    return builder ->
        builder
            // Unknown fields are refused (additionalProperties: false), so a typo in a client's
            // field name fails loudly instead of being silently ignored.
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            // "version": null for a number is an error, not 0.
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            // "version": 1.5 is an error, not version 1: an approval must name exactly the
            // version the user read.
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            // Timestamps are ISO 8601 strings in UTC, never numbers.
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS);
  }
}
