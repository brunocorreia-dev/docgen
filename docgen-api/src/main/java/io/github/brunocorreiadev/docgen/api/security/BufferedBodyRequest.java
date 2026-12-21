package io.github.brunocorreiadev.docgen.api.security;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * A request whose body was read up front, at most {@link #MAX_BODY_BYTES} bytes (api-conventions,
 * section 7).
 *
 * <p>Reading in the filter covers bodies with and without {@code Content-Length} (chunked) the same
 * way, and a too-large body is refused before Jackson or a controller sees a byte of it. The API
 * only takes small JSON documents, so holding one in memory is cheap.
 */
final class BufferedBodyRequest extends HttpServletRequestWrapper {

  static final int MAX_BODY_BYTES = 1024 * 1024;

  private final byte[] body;

  private BufferedBodyRequest(HttpServletRequest request, byte[] body) {
    super(request);
    this.body = body;
  }

  /**
   * Reads the body of {@code request}.
   *
   * @return the wrapped request, or empty when the body is larger than the limit
   */
  static Optional<HttpServletRequest> read(HttpServletRequest request) throws IOException {
    long declared = request.getContentLengthLong();
    if (declared > MAX_BODY_BYTES) {
      return Optional.empty();
    }
    boolean hasBody = declared > 0 || request.getHeader("Transfer-Encoding") != null;
    if (!hasBody) {
      return Optional.of(request);
    }
    try (InputStream in = request.getInputStream()) {
      // One byte over the limit is enough to know the body is too large.
      byte[] body = in.readNBytes(MAX_BODY_BYTES + 1);
      if (body.length > MAX_BODY_BYTES) {
        return Optional.empty();
      }
      return Optional.of(new BufferedBodyRequest(request, body));
    }
  }

  @Override
  public int getContentLength() {
    return body.length;
  }

  @Override
  public long getContentLengthLong() {
    return body.length;
  }

  @Override
  public ServletInputStream getInputStream() {
    ByteArrayInputStream in = new ByteArrayInputStream(body);
    return new ServletInputStream() {
      @Override
      public int read() {
        return in.read();
      }

      @Override
      public int read(byte[] buffer, int offset, int length) {
        return in.read(buffer, offset, length);
      }

      @Override
      public boolean isFinished() {
        return in.available() == 0;
      }

      @Override
      public boolean isReady() {
        return true;
      }

      @Override
      public void setReadListener(ReadListener listener) {
        throw new UnsupportedOperationException("The API reads request bodies synchronously");
      }
    };
  }

  @Override
  public BufferedReader getReader() {
    return new BufferedReader(new InputStreamReader(getInputStream(), charset()));
  }

  private Charset charset() {
    // The charset comes from the client's Content-Type; an unknown name falls back to UTF-8, the
    // only encoding the API documents, instead of failing with a server error.
    String encoding = getCharacterEncoding();
    try {
      return encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
    } catch (IllegalArgumentException unknownCharset) {
      return StandardCharsets.UTF_8;
    }
  }
}
