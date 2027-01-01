"""The first use of an installed DocGen, from end to end, as a person at a terminal does it.

    python first_use_test.py LAUNCHER

LAUNCHER is the installed command: bin\\docgen.exe on Windows, docgen-cli on Linux and macOS.

Each step has the number of a use case, U01 to U30, and prints what it saw. The first one that
fails ends the test. DocGen runs with an empty PATH and without JAVA_HOME, so it cannot use a Java
or a Python of the machine, and nothing here starts Ollama: what needs a model gets the fake one of
the packaged engine, or has to fail with a message that helps. The data, the backup and the
repository are temporary, in folders with a space, an accent and Japanese in their names.

With DOCGEN_SMOKE_KEY_PROTECTION set (dpapi, keychain, secret-service or file), the key of the
database must be protected that way. Standard library only.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request
from collections.abc import Callable, Iterator
from contextlib import contextmanager
from dataclasses import dataclass
from pathlib import Path
from typing import Any, NoReturn

ROOT = Path(__file__).resolve().parents[3]
SAMPLE = ROOT / "infrastructure" / "packaging" / "kit" / "sample-project"
WINDOWS = os.name == "nt"
MAC = sys.platform == "darwin"
LIMIT_SECONDS = 180
FAKE_MODEL = "fake-model"
# Built here, so that no scanner takes the source of this test for a leak.
FAKE_TOKEN = "ghp_" + "Ab12Cd34" * 4 + "Ef56"


class StepFailed(Exception):
    """A step saw something else than it should."""


@dataclass
class Answer:
    command: str
    status: int
    out: str
    err: str

    def json(self) -> Any:
        try:
            return json.loads(self.out)
        except ValueError as error:
            raise StepFailed(f"'{self.command}' did not answer in JSON: {error}") from error

    def error_code(self) -> str:
        try:
            return str(json.loads(self.err)["error"]["code"])
        except (ValueError, KeyError) as error:
            raise StepFailed(f"'{self.command}' gave no error in JSON: {error}") from error


def check(condition: object, message: str) -> None:
    if not condition:
        raise StepFailed(message)


def wait_until(what: str, condition: Callable[[], object], seconds: float = 60) -> None:
    end = time.monotonic() + seconds
    while not condition():
        if time.monotonic() > end:
            raise StepFailed(f"waited {seconds:.0f} seconds for {what}")
        time.sleep(0.2)


class Product:
    """The installed DocGen, with its data in one folder."""

    def __init__(self, launcher: Path, work: Path) -> None:
        self.launcher = launcher
        folder = launcher.parent
        if WINDOWS:
            self.home = folder.parent if folder.name == "bin" else folder
            application = self.home / "app"
        elif MAC:
            self.home = folder.parent
            application = self.home / "app"
        else:
            self.home = folder.parent
            application = self.home / "lib" / "app"
        self.engine = application / "engine" / ("docgen-engine.exe" if WINDOWS else "docgen-engine")
        check(self.engine.is_file(), f"no packaged engine at {self.engine}")
        self.data = work / "Dados do DocGen é 日本"
        self.last: Answer | None = None
        self.background: list[Path] = []
        self.commands = 0
        # A DocGen that was already open is somebody's, and this test leaves it alone.
        self.of_others: set[int] = set()
        self.of_others = set(self.processes())

        nowhere = work / "sem programas"
        nowhere.mkdir()
        dropped = ("JAVA", "JDK_", "_JAVA", "DOCGEN_", "PYTHON", "OLLAMA", "VIRTUAL_ENV", "UV_")
        self.environment = {
            name: value
            for name, value in os.environ.items()
            if not name.upper().startswith(dropped) and name.upper() != "PATH"
        }
        self.environment["PATH"] = str(nowhere)
        self.environment["DOCGEN_DATA_DIR"] = str(self.data)
        if not WINDOWS and not MAC:
            # A name with an accent needs a UTF-8 locale on Linux (docs/cli/README.md, section 10).
            self.environment["LC_ALL"] = "C.UTF-8"

    def with_fake_model(self, delay_ms: int = 0) -> dict[str, str]:
        """The variables that give the packaged engine its fake provider, in the place of Ollama."""
        command = f"{self.engine},--fake-provider"
        if delay_ms:
            command += f",--fake-token-delay-ms={delay_ms}"
        return {"DOCGEN_ENGINE_COMMAND": command}

    def run(self, *arguments: str, expect: int = 0, extra: dict[str, str] | None = None) -> Answer:
        self.commands += 1
        done = subprocess.run(  # noqa: S603
            [str(self.launcher), *arguments],
            env=self.environment | (extra or {}),
            stdin=subprocess.DEVNULL,
            capture_output=True,
            timeout=LIMIT_SECONDS,
            check=False,
        )
        self.last = Answer(
            command="docgen " + " ".join(arguments),
            status=done.returncode,
            out=done.stdout.decode("utf-8", "replace"),
            err=done.stderr.decode("utf-8", "replace"),
        )
        check(
            done.returncode == expect,
            f"'{self.last.command}' ended with {done.returncode}, not with {expect}",
        )
        return self.last

    def ask(self, *arguments: str, expect: int = 0, extra: dict[str, str] | None = None) -> Answer:
        return self.run(*arguments, "--output=json", expect=expect, extra=extra)

    def start(
        self, *arguments: str, output: Path, extra: dict[str, str] | None = None
    ) -> subprocess.Popen[bytes]:
        self.commands += 1
        self.background += [output, output.with_suffix(".err")]
        with output.open("wb") as out, output.with_suffix(".err").open("wb") as err:
            return subprocess.Popen(  # noqa: S603
                [str(self.launcher), *arguments],
                env=self.environment | (extra or {}),
                stdin=subprocess.DEVNULL,
                stdout=out,
                stderr=err,
            )

    def processes(self) -> dict[int, Path]:
        """The programs of the installation that this test left running, by process id."""
        return {
            pid: program
            for pid, program in running_programs()
            if self.home in program.parents and pid not in self.of_others
        }

    def kill_all_but_the_engine(self) -> None:
        """What a crash of DocGen leaves behind: nothing told the engine to stop."""
        for pid, program in self.processes().items():
            if program.stem != self.engine.stem:
                if WINDOWS:
                    system("taskkill.exe", "/F", "/PID", str(pid))
                else:
                    os.kill(pid, 9)


def system(program: str, *arguments: str) -> str:
    """Runs a program of the system by its full path and gives back what it wrote."""
    folder = Path(os.environ["SYSTEMROOT"], "System32") if WINDOWS else Path("/bin")
    done = subprocess.run(  # noqa: S603
        [str(folder / program), *arguments], capture_output=True, timeout=60, check=False
    )
    return done.stdout.decode("utf-8", "replace")


def running_programs() -> Iterator[tuple[int, Path]]:
    if WINDOWS:
        listed = system(
            "WindowsPowerShell/v1.0/powershell.exe",
            "-NoProfile",
            "-Command",
            "[Console]::OutputEncoding = [Text.Encoding]::UTF8; Get-CimInstance Win32_Process |"
            " Where-Object ExecutablePath |"
            " ForEach-Object { '{0} {1}' -f $_.ProcessId, $_.ExecutablePath }",
        )
    elif MAC:
        # Without -ww a line that does not go to a terminal ends at 79 characters.
        listed = system("ps", "-axww", "-o", "pid=,comm=")
    else:
        for entry in Path("/proc").iterdir():
            if entry.name.isdigit():
                try:
                    yield int(entry.name), (entry / "exe").readlink()
                except OSError:
                    continue  # It ended meanwhile, or belongs to someone else.
        return
    for line in listed.splitlines():
        pid, _, program = line.strip().partition(" ")
        if pid.isdigit() and program:
            # Windows may know a program by the short names of its folders (RUNNER~1).
            yield int(pid), Path(program).resolve() if WINDOWS else Path(program)


def files_of(folder: Path) -> dict[str, str]:
    """The name and the SHA-256 of every file below the folder."""
    return {
        file.relative_to(folder).as_posix(): hashlib.sha256(file.read_bytes()).hexdigest()
        for file in sorted(folder.rglob("*"))
        if file.is_file()
    }


class FirstUse:
    def __init__(self, product: Product, work: Path) -> None:
        self.product = product
        self.work = work
        self.repository = work / "Meus Projetos é 日本" / "horta da vila"
        self.name = self.repository.name
        self.task = ""

    @contextmanager
    def step(self, numbers: str, title: str) -> Iterator[list[str]]:
        seen: list[str] = []
        started = time.monotonic()
        yield seen
        print(f"{numbers:<12} ok  {title} ({time.monotonic() - started:.1f} s)")
        for text in seen:
            print(f"{'':<16} {text}")
        sys.stdout.flush()

    def prepare_the_repository(self) -> None:
        shutil.copytree(
            SAMPLE, self.repository, ignore=shutil.ignore_patterns("__pycache__", "*.pyc")
        )
        (self.repository / "build").mkdir()
        (self.repository / "build" / "saida.log").write_text("arquivo gerado\n", "utf-8")
        (self.repository / ".env").write_text("HORTA_API_TOKEN=valor-ficticio\n", "utf-8")

    def run(self) -> None:
        self.prepare_the_repository()
        before = files_of(self.repository)
        self.opens()
        self.sets_up()
        self.reads_a_project()
        self.remembers()
        self.serves()
        self.needs_a_model()
        self.keeps_permissions_off()
        self.shares_a_report()
        self.backs_up()
        self.recovers()
        with self.step("U30", "no file of the project changed without permission") as seen:
            check(files_of(self.repository) == before, "a file of the project changed")
            seen.append(f"{len(before)} files with the same SHA-256 as at the start")
        with self.step("U20", "no program of DocGen is left running") as seen:
            self.nothing_runs()
            seen.append(f"{self.product.commands} commands ran")

    # --- One method for each part of the first use.

    def opens(self) -> None:
        product = self.product
        with self.step("U01", "the installed command runs, without Java or Python of the machine"):
            answer = product.run(expect=2)
            check("Usage: docgen" in answer.err, "no usage")
        with self.step("U02", "--version") as seen:
            version = product.run("--version").out.splitlines()[0]
            check(re.fullmatch(r"docgen \d+\.\d+\.\d+\S*", version), f"no version: {version}")
            seen.append(version)
        with self.step("U03", "--help lists the commands"):
            text = product.run("--help").out
            for command in ("init", "doctor", "project", "memory", "plan", "serve", "backup"):
                check(re.search(rf"^\s+{command}\b", text, re.MULTILINE), f"no {command}")
        check(not product.data.exists(), "a command that only informs created the data folder")

    def sets_up(self) -> None:
        product = self.product
        with self.step("U04", "init prepares the data folder") as seen:
            answer = product.ask("init").json()
            check(answer["created"] is True, "init found data where there was none")
            check(Path(answer["dataDirectory"]) == product.data, "another data folder")
            protection = answer["keyProtection"]
            expected = os.environ.get("DOCGEN_SMOKE_KEY_PROTECTION")
            check(expected in (None, "", protection), f"the key is protected by {protection}")
            seen.append(f"key protected by: {protection}")
        with self.step("U05", "status answers") as seen:
            components = {
                entry["name"]: entry["state"]
                for entry in product.ask("status").json()["components"]
            }
            check(components["database"] == "UP", "the database is not up")
            check(components["engine"] == "UP", "the packaged engine is not up")
            seen.append(", ".join(f"{name} {state}" for name, state in components.items()))
        with self.step("U06 U21", "doctor finds the installation whole and no Ollama") as seen:
            report = product.ask("doctor").json()
            checks = {entry["id"]: entry for entry in report["checks"]}
            for name in ("docgen", "installation", "dataDirectory", "database", "engine"):
                state = checks[name]["state"]
                check(state == "OK", f"{name} is {state}: {checks[name]['detail']}")
            check(checks["ollama"]["state"] != "OK", "an Ollama answers on this machine")
            check(checks["ollama"]["action"], "doctor does not say what to do about Ollama")
            seen.append(f"{checks['installation']['detail']}; ollama {checks['ollama']['state']}")

    def reads_a_project(self) -> None:
        product = self.product
        with self.step("U07 U25 U26", "registers a project whose path has spaces and Unicode"):
            project = product.ask("project", "add", str(self.repository)).json()
            check(Path(project["repositoryPath"]) == self.repository, "another path was kept")
        with self.step("U08", "lists it"):
            names = [entry["name"] for entry in product.ask("project", "list").json()["items"]]
            check(names == [self.name], f"the projects are {names}")
        with self.step("U09", "inspects it") as seen:
            found = product.ask("project", "inspect", self.name).json()
            reasons = found["excluded"]["byReason"]
            check(reasons.get("SENSITIVE_FILE") == 1, f"the .env was not left out: {reasons}")
            check(sum(reasons.values()) == 2, f"left out: {reasons}")
            seen.append(f"{found['includedFiles']} files read, left out: {reasons}")
        with self.step("U10", "maps its architecture") as seen:
            modules = {
                entry["name"]: entry["internalDependencies"]
                for entry in product.ask("architecture", self.name).json()["modules"]
            }
            check(
                set(modules) == {"horta", "horta-core", "horta-report", "horta-cli"},
                f"the modules are {sorted(modules)}",
            )
            check(len(modules["horta-cli"]) == 2, "horta-cli depends on two modules")
            seen.append(", ".join(sorted(modules)))
        with self.step("U11", "searches its code") as seen:
            search = product.ask(
                "project", "search", "chuva", "rega", "RF-03", f"--project={self.name}"
            )
            paths = [entry["path"] for entry in search.json()["snippets"]]
            check(any(path.endswith("watering.py") for path in paths), f"found only {paths}")
            check(not any(".env" in path for path in paths), "the .env was searched")
            seen.append(paths[0])

    def remembers(self) -> None:
        product = self.product
        title = "Chuva substitui a rega"
        body = "A partir de 5 mm de chuva, nenhum canteiro é regado — 日本."
        with self.step("U12", "writes a memory"):
            product.ask(
                "memory",
                "add",
                f"--project={self.name}",
                "--category=DECISION",
                f"--title={title}",
                f"--body={body}",
            )
        with self.step("U13", "finds it by a word"):
            hits = product.ask("memory", "search", "chuva").json()["hits"]
            check([hit["note"]["title"] for hit in hits] == [title], "the note was not found")
        with self.step("U14 U15", "everything is there after DocGen closed and opened again"):
            self.nothing_runs()
            note = hits[0]["note"]["id"]
            check(product.ask("memory", "show", note).json()["body"] == body, "another text")
            names = [entry["name"] for entry in product.ask("project", "list").json()["items"]]
            check(names == [self.name], f"the projects are {names}")

    def serves(self) -> None:
        product = self.product
        output = self.work / "serve.out"
        with self.step("U16", "starts the local server") as seen:
            server = product.start("serve", "--port=0", "--output=json", output=output)
            wait_until(
                "the server",
                lambda: output.read_bytes().rstrip().endswith(b"}") or server.poll() is not None,
                seconds=120,
            )
            ready = json.loads(output.read_text("utf-8"))
            check(ready["url"].startswith("http://127.0.0.1:"), f"it listens at {ready['url']}")
            seen.append(ready["url"])
        with self.step("U17", "the server says it is up, by its API and by docgen status"):
            address = ready["url"].removesuffix("/api/v1").rstrip("/") + "/api/v1/system/health"
            opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
            with opener.open(address, timeout=30) as response:
                health = json.load(response)
            check(health == {"status": "UP"}, f"the health is {health}")
            check(ready["url"] in product.run("status").out, "status did not go through the server")
        with self.step("U18", "the other commands work through the server"):
            names = [entry["name"] for entry in product.ask("project", "list").json()["items"]]
            check(names == [self.name], f"the projects are {names}")
            hits = product.ask("memory", "search", "chuva").json()["hits"]
            check(len(hits) == 1, "the note was not found through the server")
        with self.step("U19 U20", "the server stops when asked and leaves no process"):
            answer = product.ask("serve", "--stop").json()
            check(answer["stopped"] is True, "the server was not stopped")
            check(server.wait(timeout=60) == 0, f"the server ended with {server.returncode}")
            self.nothing_runs()

    def needs_a_model(self) -> None:
        product = self.product
        with self.step(
            "U22", "without Ollama, what needs a model says so and how to go on"
        ) as seen:
            asked = product.ask("analyze", self.name, "--model=qualquer", expect=5)
            check(asked.error_code() == "DEPENDENCY_UNAVAILABLE", asked.error_code())
            planned = product.ask(
                "plan", "Mude o README", f"--project={self.name}", "--model=qualquer", expect=5
            )
            check(planned.error_code() == "PROVIDER_UNAVAILABLE", planned.error_code())
            hint = json.loads(planned.err)["error"]["hint"]
            check("Ollama" in hint and "docgen task resume" in hint, f"the hint is: {hint}")
            seen.append(hint)

    def keeps_permissions_off(self) -> None:
        product = self.product
        fake = product.with_fake_model()
        with self.step("U23", "an approved plan does not write without the permission"):
            # The fake model of the packaged engine: this proves the path, not the quality.
            task = product.ask(
                "plan",
                f"Troque o token {FAKE_TOKEN} do README",
                f"--project={self.name}",
                f"--model={FAKE_MODEL}",
                extra=fake,
            ).json()
            check(task["state"] == "WAITING_APPROVAL", f"the task is {task['state']}")
            product.ask("plan", "approve", task["id"], "--version=1", extra=fake)
            refused = product.ask("execute", task["id"], expect=4, extra=fake)
            check(refused.error_code() == "WRITE_NOT_ALLOWED", refused.error_code())
            self.task = task["id"]
        with self.step("U24", "a declared command stays off, and nothing runs it"):
            product.run(
                "project",
                "command",
                "add",
                "testes",
                "--verify",
                f"--project={self.name}",
                "--",
                sys.executable,
                "-c",
                "open('rodou.txt', 'w')",
            )
            declared = product.ask("project", "command", "list", f"--project={self.name}").json()
            check(declared["enabled"] is False, "the commands are on")
            check(not (self.repository / "rodou.txt").exists(), "the command ran")

    def shares_a_report(self) -> None:
        product = self.product
        private = {str(self.work), str(Path.home()), self.name, FAKE_TOKEN, "valor-ficticio"}
        with self.step("U27", "the reports to share have no path, project or secret of the user"):
            for name in ("Diagnóstico é.md", "diagnostico.json"):
                report = self.work / name
                product.run("doctor", f"--export={report}")
                text = report.read_text("utf-8")
                check("DocGen" in text and len(text) > 500, f"{name} has almost nothing")
                for secret in private:
                    escaped = json.dumps(secret)[1:-1]
                    check(secret not in text and escaped not in text, f"{name} has <{secret}>")
            report = self.work / "tarefa.md"
            product.run("task", "report", self.task, f"--export={report}")
            text = report.read_text("utf-8")
            check("REDACTED" in text and FAKE_TOKEN not in text, "the token is in the report")

    def backs_up(self) -> None:
        product = self.product
        with self.step("U28", "a copy is made, checked and restored into another folder") as seen:
            copy = product.ask("backup", "create").json()
            product.ask("backup", "verify", copy["file"])
            restored = self.work / "Dados de volta é"
            product.ask("backup", "restore", copy["file"], f"--into={restored}")
            other = f"--data-dir={restored}"
            names = [
                entry["name"] for entry in product.ask("project", "list", other).json()["items"]
            ]
            check(names == [self.name], f"the projects of the copy are {names}")
            hits = product.ask("memory", "search", "chuva", other).json()["hits"]
            check(len(hits) == 1, "the note is not in the copy")
            seen.append(f"{copy['bytes']} bytes, {copy['tasks']} tasks, {copy['notes']} note")

    def recovers(self) -> None:
        product = self.product
        with self.step("U29", "a task that a crash interrupted is resumed and ends") as seen:
            output = self.work / "plan.out"
            known = {entry["id"] for entry in product.ask("task", "list").json()["items"]}
            working = product.start(
                "plan",
                "Explique o defeito da chuva",
                f"--project={self.name}",
                f"--model={FAKE_MODEL}",
                "--output=json",
                output=output,
                extra=product.with_fake_model(delay_ms=2000),
            )
            wait_until(
                "the engine",
                lambda: self.product.engine in product.processes().values(),
                seconds=90,
            )
            time.sleep(3)
            check(working.poll() is None, "the plan ended before the crash")
            product.kill_all_but_the_engine()
            working.wait(timeout=30)
            self.nothing_runs()
            left = [
                entry
                for entry in product.ask("task", "list").json()["items"]
                if entry["id"] not in known
            ]
            check(len(left) == 1, f"{len(left)} tasks are new after the crash")
            failure = left[0]["failure"]
            check(
                failure is not None and failure["code"] == "INTERRUPTED" and failure["recoverable"],
                f"the task is {left[0]['state']} after the crash, with {failure}",
            )
            again = product.ask("task", "resume", left[0]["id"], extra=product.with_fake_model())
            ended = again.json()["state"]
            check(ended == "WAITING_APPROVAL", f"the task is {ended} after the resume")
            seen.append(f"{failure['code']}, then {ended}")

    def nothing_runs(self) -> None:
        wait_until(
            "the programs of DocGen to end",
            lambda: not self.product.processes(),
            seconds=30,
        )


def explain(product: Product) -> None:
    last = product.last
    if last is not None:
        print(f"--- last command: {last.command} (exit {last.status})", file=sys.stderr)
        print(f"--- stdout\n{last.out[-4000:]}\n--- stderr\n{last.err[-4000:]}", file=sys.stderr)
    for file in product.background:
        print(f"--- {file.name}\n{file.read_text('utf-8', 'replace')[-2000:]}", file=sys.stderr)
    log = product.data / "logs" / "docgen.log"
    if log.is_file():
        lines = log.read_text("utf-8", "replace").splitlines()[-40:]
        print("--- log\n" + "\n".join(lines), file=sys.stderr)


def main(arguments: list[str]) -> NoReturn:
    parser = argparse.ArgumentParser(description="Tests the first use of an installed DocGen.")
    parser.add_argument("launcher", type=Path, help="the installed command")
    launcher = parser.parse_args(arguments).launcher.resolve()
    if not launcher.is_file():
        sys.exit(f"no launcher at {launcher}")
    # A Windows runner writes in its code page, which has no Japanese.
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[union-attr]
    started = time.monotonic()
    print(f"DocGen at {launcher}, on {sys.platform}", flush=True)
    work = Path(tempfile.mkdtemp(prefix="docgen-first-use-")).resolve()
    product: Product | None = None
    try:
        product = Product(launcher, work)
        FirstUse(product, work).run()
    except (StepFailed, OSError, subprocess.TimeoutExpired, ValueError, KeyError) as failure:
        print(f"\nFAILED: {type(failure).__name__}: {failure}", file=sys.stderr)
        if product is not None:
            explain(product)
        sys.exit(1)
    finally:
        if product is not None:
            product.kill_all_but_the_engine()
        shutil.rmtree(work, ignore_errors=True)
    print(f"\nFirst use passed in {time.monotonic() - started:.0f} s: {launcher}")
    sys.exit(0)


if __name__ == "__main__":
    main(sys.argv[1:])
