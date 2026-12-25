import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "src"))

import sender


class FakeConnection:
    def __init__(self):
        self.sent = []
        self.closed = False

    def send(self, address, message):
        self.sent.append((address, message))

    def close(self):
        self.closed = True


class SenderTest(unittest.TestCase):
    def setUp(self):
        self.connection = FakeConnection()

    def send(self, *addresses):
        return sender.send_all(addresses, "Hello", lambda *_: self.connection)

    def test_everyone_gets_the_message(self):
        self.send("ana@example.com", "rui@example.com")
        self.assertEqual(
            self.connection.sent, [("ana@example.com", "Hello"), ("rui@example.com", "Hello")]
        )

    def test_closes_the_connection(self):
        self.send()
        self.assertTrue(self.connection.closed)


if __name__ == "__main__":
    unittest.main()
