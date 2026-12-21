package io.github.brunocorreiadev.docgen.api.security;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The GUI session (contract: {@code createSession}, {@code deleteSession}; D-31).
 *
 * <p>{@code docgen ui} opens the GUI with a one-time code in the URL fragment, which never reaches
 * a server log or the {@code Referer} header. The GUI posts the code here and gets a cookie that
 * scripts cannot read ({@code HttpOnly}) and that the browser sends only from this origin's own
 * pages ({@code SameSite=Strict}). No {@code Secure} flag: the server speaks plain HTTP on the
 * loopback interface, where nothing travels over a network.
 */
@RestController
@RequestMapping("/api/v1/session")
class SessionController {

  private final ApiCredentials credentials;
  private final ApplicationEventPublisher publisher;

  SessionController(ApiCredentials credentials, ApplicationEventPublisher publisher) {
    this.credentials = credentials;
    this.publisher = publisher;
  }

  @PostMapping
  ResponseEntity<Void> create(@Valid @RequestBody SessionRequest request) {
    String session =
        credentials
            .redeemLaunchCode(request.code())
            .orElseThrow(() ->
                new ApiException(
                    ErrorCode.UNAUTHENTICATED,
                    "The launch code is unknown, already used or expired. Run docgen ui"
                        + " again."));
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookie(session, null).toString())
        .build();
  }

  @DeleteMapping
  ResponseEntity<Void> delete(HttpServletRequest request) {
    credentials.endSession(ApiSecurityFilter.sessionCookie(request));
    publisher.publishEvent(new SessionEnded());
    return ResponseEntity.noContent()
        .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
        .build();
  }

  private static ResponseCookie cookie(String value, Duration maxAge) {
    ResponseCookie.ResponseCookieBuilder cookie =
        ResponseCookie.from(ApiCredentials.SESSION_COOKIE, value)
            .httpOnly(true)
            .sameSite("Strict")
            .path("/");
    // No Max-Age while the session lives: the cookie ends with the browser, the session with the
    // server. Max-Age=0 tells the browser to drop it.
    return maxAge == null ? cookie.build() : cookie.maxAge(maxAge).build();
  }

  /** Body of {@code POST /session} (contract schema {@code SessionRequest}). */
  record SessionRequest(@NotNull @Size(min = 16, max = 64) String code) {}
}
