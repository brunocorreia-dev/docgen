"""Sends a content to the server, in parts."""


class UploadError(Exception):
    """The content did not get to the server."""


class Uploader:
    def __init__(self, settings, send_part):
        """``send_part(server, part, timeout)`` raises ``OSError`` if the part did not arrive."""
        self._settings = settings
        self._send_part = send_part

    def upload(self, content):
        """Returns how many parts it took."""
        size = self._settings.chunk_kb * 1024
        parts = [content[start : start + size] for start in range(0, len(content), size)]
        for part in parts:
            self._send(part)
        return len(parts)

    def _send(self, part):
        """Sends a part, and tries again as many times as the settings say."""
        for retries_left in range(self._settings.retries, -1, -1):
            try:
                self._send_part(self._settings.server, part, self._settings.timeout)
                return
            except OSError as error:
                if not retries_left:
                    raise UploadError(f"a part was not sent: {error}") from error
