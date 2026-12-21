package io.github.brunocorreiadev.docgen.api.security;

import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.error.LogValues;
import io.github.brunocorreiadev.docgen.api.error.Problem;
import io.github.brunocorreiadev.docgen.api.error.ProblemWriter;
import io.github.brunocorreiadev.docgen.api.error.TraceIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Guards every request to the local server (D-31, ADR 0012, api-conventions section 8).
 *
 * <p>Checks run in this order, cheapest and least revealing first, and the first failure answers
 * with a Problem Details body:
 *
 * <ol>
 *   <li>{@code Host} is a loopback name with the server's port, else 403 {@code FORBIDDEN_ORIGIN}
 *       (DNS rebinding).
 *   <li>{@code Sec-Fetch-Site}, when a browser sends it, is {@code same-origin} or {@code none};
 *       CORS preflights are refused: the API has no CORS (403).
 *   <li>{@code Origin}, when present, is this server's origin. A cookie-authenticated request that
 *       changes state must carry it (403): browsers always do, so its absence means a forged or
 *       very old client.
 *   <li>Rate limit per client, {@code 429 RATE_LIMITED} with {@code Retry-After}.
 *   <li>Authentication by bearer token or session cookie, else 401 {@code UNAUTHENTICATED}; only
 *       {@code GET /api/v1/system/health} and {@code POST /api/v1/session} are open.
 *   <li>Body of at most 1 MiB, else 413 {@code PAYLOAD_TOO_LARGE}.
 * </ol>
 *
 * <p>No secret is logged: rejections log the code, method, path and trace id only.
 */
final class ApiSecurityFilter extends OncePerRequestFilter {

  static final String API_PREFIX = "/api/v1/";

  private static final Logger log = LoggerFactory.getLogger(ApiSecurityFilter.class);

  private static final Set<String> UNSAFE_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");
  private static final Set<String> ACCEPTED_FETCH_SITES = Set.of("same-origin", "none");
  private static final String BEARER_PREFIX = "Bearer ";

  private final ApiCredentials credentials;
  private final RateLimiter rateLimiter;
  private final ProblemWriter problems;

  ApiSecurityFilter(ApiCredentials credentials, RateLimiter rateLimiter, ProblemWriter problems) {
    this.credentials = credentials;
    this.rateLimiter = rateLimiter;
    this.problems = problems;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String traceId = TraceIds.next();
    request.setAttribute(TraceIds.ATTRIBUTE, traceId);
    MDC.put(TraceIds.MDC_KEY, traceId);
    try {
      addSecurityHeaders(response);
      filter(request, response, chain, traceId);
    } finally {
      MDC.remove(TraceIds.MDC_KEY);
    }
  }

  private void filter(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain, String traceId)
      throws ServletException, IOException {
    int port = request.getLocalPort();
    if (!LoopbackOrigins.isAllowedHost(request.getHeader("Host"), port)) {
      reject(request, response, ErrorCode.FORBIDDEN_ORIGIN, "Host not allowed.", traceId);
      return;
    }
    String fetchSite = request.getHeader("Sec-Fetch-Site");
    if (fetchSite != null && !ACCEPTED_FETCH_SITES.contains(fetchSite)) {
      reject(request, response, ErrorCode.FORBIDDEN_ORIGIN, "Cross-site request.", traceId);
      return;
    }
    if ("OPTIONS".equals(request.getMethod())
        && request.getHeader("Access-Control-Request-Method") != null) {
      reject(request, response, ErrorCode.FORBIDDEN_ORIGIN, "CORS is not supported.", traceId);
      return;
    }

    Credentials presented = credentialsOf(request);
    String origin = request.getHeader("Origin");
    boolean unsafe = UNSAFE_METHODS.contains(request.getMethod());
    if (origin != null && !LoopbackOrigins.isAllowedOrigin(origin, port)
        || origin == null && unsafe && presented.usesCookie()) {
      reject(request, response, ErrorCode.FORBIDDEN_ORIGIN, "Origin not allowed.", traceId);
      return;
    }

    Optional<ApiPrincipal> principal = presented.principal();
    String bucket = principal.map(ApiPrincipal::key).orElse("anonymous");
    if (!rateLimiter.tryAcquire(bucket)) {
      response.setHeader("Retry-After", "1");
      reject(request, response, ErrorCode.RATE_LIMITED, "Slow down and retry.", traceId);
      return;
    }

    if (principal.isEmpty() && requiresAuthentication(request)) {
      response.setHeader("WWW-Authenticate", "Bearer realm=\"docgen\"");
      String detail =
          presented.any()
              ? "The token or session is not valid for this server."
              : "Send the token or the session cookie.";
      reject(request, response, ErrorCode.UNAUTHENTICATED, detail, traceId);
      return;
    }
    principal.ifPresent(p -> request.setAttribute(ApiPrincipal.ATTRIBUTE, p));

    Optional<HttpServletRequest> bounded = BufferedBodyRequest.read(request);
    if (bounded.isEmpty()) {
      // The rest of the body is not read; Tomcat closes the connection after the response.
      response.setHeader("Connection", "close");
      reject(
          request, response, ErrorCode.PAYLOAD_TOO_LARGE, "The limit is 1 MiB per body.", traceId);
      return;
    }
    chain.doFilter(bounded.get(), response);
  }

  /**
   * Every route needs a principal except the two open routes of the contract.
   *
   * <p>Fails closed: a path that matches no exception, including one the server does not serve,
   * answers 401 before anything else can run. The comparison uses the path Tomcat already decoded
   * and normalized, the one Spring MVC routes on; the raw URI would let {@code /%61pi/...} or
   * {@code //api/...} look like a path outside the API while still reaching a controller.
   */
  static boolean requiresAuthentication(HttpServletRequest request) {
    String path = pathOf(request);
    String method = request.getMethod();
    return !("GET".equals(method) && path.equals(API_PREFIX + "system/health")
        || "POST".equals(method) && path.equals(API_PREFIX + "session"));
  }

  /** The decoded, normalized path within the application, without path parameters. */
  static String pathOf(HttpServletRequest request) {
    String servletPath = request.getServletPath();
    String pathInfo = request.getPathInfo();
    return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
  }

  private Credentials credentialsOf(HttpServletRequest request) {
    String authorization = request.getHeader("Authorization");
    if (authorization != null) {
      // A wrong token never falls back to the cookie: one request, one identity.
      boolean valid =
          authorization.startsWith(BEARER_PREFIX)
              && credentials.isServerToken(authorization.substring(BEARER_PREFIX.length()));
      return new Credentials(
          valid
              ? Optional.of(new ApiPrincipal(ApiPrincipal.Kind.TOKEN, "token"))
              : Optional.empty(),
          false,
          true);
    }
    String cookie = sessionCookie(request);
    if (cookie != null) {
      return new Credentials(credentials.session(cookie), true, true);
    }
    return new Credentials(Optional.empty(), false, false);
  }

  static String sessionCookie(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    for (Cookie cookie : cookies) {
      if (ApiCredentials.SESSION_COOKIE.equals(cookie.getName())) {
        return cookie.getValue();
      }
    }
    return null;
  }

  private static void addSecurityHeaders(HttpServletResponse response) {
    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("Referrer-Policy", "no-referrer");
    response.setHeader("X-Frame-Options", "DENY");
    // Answers are personal and change all the time: no browser or proxy may keep them. The GUI's
    // static files (B9) may relax this for their own paths.
    response.setHeader("Cache-Control", "no-store");
  }

  private void reject(
      HttpServletRequest request,
      HttpServletResponse response,
      ErrorCode code,
      String detail,
      String traceId)
      throws IOException {
    // The request line comes from a client not yet authenticated: written through LogValues.
    log.warn("Rejected {}: {} (traceId {})", LogValues.requestLine(request), code, traceId);
    problems.write(response, Problem.of(code, detail, traceId));
  }

  /**
   * What the request presented.
   *
   * @param usesCookie the session cookie, not a bearer token, is the credential
   * @param any some credential was sent, valid or not
   */
  private record Credentials(Optional<ApiPrincipal> principal, boolean usesCookie, boolean any) {}
}
