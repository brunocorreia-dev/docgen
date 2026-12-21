package io.github.brunocorreiadev.docgen.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A bare HTTP/1.1 client over a socket, for security tests.
 *
 * <p>The JDK's {@code HttpClient} always sends its own {@code Host} and refuses to send some
 * headers, and a browser-like attack is exactly a request with the wrong {@code Host}, {@code
 * Origin} or {@code Sec-Fetch-Site}. Every request closes its connection, so the response ends
 * where the stream ends.
 */
public final class RawHttp {

  private final int port;
  private String method = "GET";
  private String target = "/";
  private final Map<String, String> headers = new LinkedHashMap<>();
  private byte[] body = new byte[0];
  private boolean chunked;

  private RawHttp(int port) {
    this.port = port;
    headers.put("Host", "127.0.0.1:" + port);
  }

  /** A request to the server on {@code port}, with the right {@code Host} preset. */
  public static RawHttp to(int port) {
    return new RawHttp(port);
  }

  public RawHttp request(String method, String target) {
    this.method = method;
    this.target = target;
    return this;
  }

  /** Sets a header; {@code null} removes it, including the preset {@code Host}. */
  public RawHttp header(String name, String value) {
    if (value == null) {
      headers.remove(name);
    } else {
      headers.put(name, value);
    }
    return this;
  }

  public RawHttp json(String json) {
    header("Content-Type", "application/json");
    body = json.getBytes(StandardCharsets.UTF_8);
    return this;
  }

  public RawHttp body(byte[] bytes) {
    body = bytes;
    return this;
  }

  /** Sends the body with {@code Transfer-Encoding: chunked} instead of a length. */
  public RawHttp chunked() {
    chunked = true;
    return this;
  }

  public Response send() throws IOException {
    try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
      socket.setSoTimeout(15_000);
      StringBuilder head = new StringBuilder(method + " " + target + " HTTP/1.1\r\n");
      headers.forEach((name, value) -> head.append(name).append(": ").append(value).append("\r\n"));
      if (chunked) {
        head.append("Transfer-Encoding: chunked\r\n");
      } else if (body.length > 0) {
        head.append("Content-Length: ").append(body.length).append("\r\n");
      }
      head.append("Connection: close\r\n\r\n");

      // The server may answer before it reads the whole body (a 413, for example) and close the
      // connection: the body goes out on its own thread, and a failed write is not an error.
      OutputStream out = socket.getOutputStream();
      Thread writer =
          Thread.ofVirtual()
              .start(() -> {
                try {
                  out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
                  if (chunked) {
                    writeChunked(out);
                  } else {
                    out.write(body);
                  }
                  out.flush();
                } catch (IOException e) {
                  // The server stopped reading; its response says why.
                }
              });
      byte[] raw = readAll(socket.getInputStream());
      try {
        writer.join();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return Response.parse(raw);
    }
  }

  private void writeChunked(OutputStream out) throws IOException {
    int chunk = 64 * 1024;
    for (int offset = 0; offset < body.length; offset += chunk) {
      int length = Math.min(chunk, body.length - offset);
      out.write((Integer.toHexString(length) + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
      out.write(body, offset, length);
      out.write("\r\n".getBytes(StandardCharsets.ISO_8859_1));
    }
    out.write("0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
  }

  private static byte[] readAll(InputStream in) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    try {
      for (int read; (read = in.read(buffer)) != -1; ) {
        bytes.write(buffer, 0, read);
      }
    } catch (IOException e) {
      // A reset after a complete response (the server closed with unread input) still leaves
      // the response we already have.
      if (bytes.size() == 0) {
        throw e;
      }
    }
    return bytes.toByteArray();
  }

  /** A response; header names are lower case, and a header may repeat. */
  public record Response(int status, Map<String, List<String>> headers, String body) {

    public Optional<String> header(String name) {
      List<String> values = headers.get(name.toLowerCase(Locale.ROOT));
      return values == null ? Optional.empty() : Optional.of(values.getFirst());
    }

    public List<String> headers(String name) {
      return headers.getOrDefault(name.toLowerCase(Locale.ROOT), List.of());
    }

    static Response parse(byte[] raw) {
      String text = new String(raw, StandardCharsets.ISO_8859_1);
      int end = text.indexOf("\r\n\r\n");
      if (end < 0) {
        throw new IllegalStateException("Incomplete response: " + text);
      }
      String[] lines = text.substring(0, end).split("\r\n");
      int status = Integer.parseInt(lines[0].split(" ")[1]);
      Map<String, List<String>> headers = new LinkedHashMap<>();
      for (int i = 1; i < lines.length; i++) {
        int colon = lines[i].indexOf(':');
        headers
            .computeIfAbsent(
                lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT),
                key -> new ArrayList<>())
            .add(lines[i].substring(colon + 1).trim());
      }
      byte[] rest = text.substring(end + 4).getBytes(StandardCharsets.ISO_8859_1);
      boolean isChunked =
          headers.getOrDefault("transfer-encoding", List.of()).stream()
              .anyMatch(value -> value.equalsIgnoreCase("chunked"));
      byte[] payload = isChunked ? dechunk(rest) : rest;
      return new Response(status, headers, new String(payload, StandardCharsets.UTF_8));
    }

    private static byte[] dechunk(byte[] chunked) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      String text = new String(chunked, StandardCharsets.ISO_8859_1);
      int position = 0;
      while (true) {
        int lineEnd = text.indexOf("\r\n", position);
        if (lineEnd < 0) {
          throw new IllegalStateException("Chunked body without a size line at " + position);
        }
        int size = Integer.parseInt(text.substring(position, lineEnd).split(";")[0].trim(), 16);
        if (size == 0) {
          return out.toByteArray();
        }
        // The size comes from the wire: one larger than what is left (or negative) is a malformed
        // answer, and adding it to the position below could overflow.
        int dataStart = lineEnd + 2;
        if (size < 0 || size > chunked.length - dataStart) {
          throw new IllegalStateException("Chunk of " + size + " bytes past the end of the body");
        }
        out.write(chunked, dataStart, size);
        position = dataStart + size + 2;
      }
    }
  }
}
