package io.github.brunocorreiadev.docgen.api;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring configuration of the local API (ADR 0012): the Core's services plus the API's own beans.
 *
 * <p>Started only in {@link io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode#SERVER}
 * by {@code docgen serve}. Controllers translate between the public contract
 * (docs/api/openapi.yaml) and the Core's application services; no business rule lives here, so the
 * CLI in process and the API always behave the same.
 */
@SpringBootApplication(
    scanBasePackages = {
      "io.github.brunocorreiadev.docgen.backend",
      "io.github.brunocorreiadev.docgen.api"
    })
public class ApiApplication {}
