import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "src"))

from settings import Settings
from uploader import Uploader, UploadError


class UploaderTest(unittest.TestCase):
    def test_sends_every_part(self):
        sent = []
        settings = Settings("example", chunk_kb=1)
        uploader = Uploader(settings, lambda server, part, timeout: sent.append(len(part)))
        self.assertEqual(uploader.upload(b"x" * 2500), 3)
        self.assertEqual(sent, [1024, 1024, 452])

    def test_a_failure_is_an_upload_error(self):
        calls = []

        def fail(server, part, timeout):
            calls.append(part)
            raise OSError("no answer")

        with self.assertRaises(UploadError):
            Uploader(Settings("example"), fail).upload(b"x")
        self.assertEqual(len(calls), 2)


if __name__ == "__main__":
    unittest.main()
