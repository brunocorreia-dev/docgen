package io.github.brunocorreiadev.docgen.api.security;

import io.github.brunocorreiadev.docgen.api.error.ProblemWriter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** Registers the API's own security filter (D-31: no Spring Security). */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

  @Bean
  FilterRegistrationBean<ApiSecurityFilter> apiSecurityFilter(
      ApiCredentials credentials, ProblemWriter problems) {
    ApiSecurityFilter filter =
        new ApiSecurityFilter(credentials, new RateLimiter(System::nanoTime), problems);
    FilterRegistrationBean<ApiSecurityFilter> registration = new FilterRegistrationBean<>(filter);
    registration.addUrlPatterns("/*");
    // First of all filters: nothing may parse or route a request before the Host check.
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
    return registration;
  }
}
