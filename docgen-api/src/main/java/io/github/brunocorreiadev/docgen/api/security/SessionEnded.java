package io.github.brunocorreiadev.docgen.api.security;

/**
 * Published after a browser session ends (logout), so the requests that outlive a call, such as
 * event streams, can end with it now instead of at their next wake-up.
 */
public record SessionEnded() {}
