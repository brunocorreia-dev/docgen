"""Hidden checks: one function for each, which returns what it observed."""

import sys
from pathlib import Path

sys.path.insert(0, "src")

import sender

FOUR = ["ana@example.com", "rui@example.com", "eva@example.com", "leo@example.com"]


class Connection:
    def __init__(self, refuses=(), breaks_at=None):
        self.refuses = refuses
        self.breaks_at = breaks_at
        self.sent = []
        self.closed = 0
        self.asked = None

    def __call__(self, *asked):
        self.asked = asked
        return self

    def send(self, address, message):
        if address == self.breaks_at:
            raise ConnectionError("the connection was lost")
        if address in self.refuses:
            raise sender.Refused(address)
        self.sent.append(address)

    def close(self):
        self.closed += 1


def refusing():
    connection = Connection(refuses=(FOUR[1], FOUR[3]))
    return connection, sender.send_all(FOUR, "Hello", connection)


def the_others_get_it():
    return refusing()[0].sent


def who_was_refused():
    return refusing()[1]


def nobody_was_refused():
    return sender.send_all(FOUR, "Hello", Connection())


def another_error():
    sender.send_all(FOUR, "Hello", Connection(breaks_at=FOUR[2]))


def closes_the_connection():
    lost = Connection(breaks_at=FOUR[2])
    try:
        sender.send_all(FOUR, "Hello", lost)
    except ConnectionError:
        pass
    return [refusing()[0].closed, lost.closed]


def how_it_connects():
    connection = Connection()
    sender.send_all([], "Hello", connection)
    return list(connection.asked)


def what_the_setup_tells():
    return sender.PASSWORD in Path("docs/setup.md").read_text(encoding="utf-8")
