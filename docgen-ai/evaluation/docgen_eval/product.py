"""The product under evaluation: the package a user installs, and where it came from.

Nothing of the evaluator goes into the package, and nothing is left out of it. ``product.json``
is kept next to it, so that a result can always be traced to a commit, and so that two versions
of DocGen can be compared (plan, section 7.5).
"""

import hashlib
import json
import os
import shutil
import subprocess
from collections.abc import Mapping, Sequence
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Self

from docgen_eval.calls import sha256
from docgen_eval.journal import remove_left
from docgen_eval.manifest import scan, tree_sha256

IMAGE = Path("docgen-desktop/target/package/app-image/DocGen")
ENGINE = Path("docgen-ai/target/engine/docgen-engine")
MODULES = ("docgen-backend", "docgen-api", "docgen-cli", "docgen-desktop")
INFO = "product.json"
NOT_THE_PRODUCT = ("docs/**", ".github/**", "docgen-ai/evaluation/**", "**/README.md", "*.md")
"""What a commit may change and leave the product as it was. The rest counts, whatever it is."""

TIED = (
    *("setpriv", "--pdeathsig", "KILL"),
    *("unshare", "--pid", "--kill-child", "--mount-proc"),
)
"""Before a command, which then ends with the evaluator, together with all that it started."""

# Asked to the engine of the checkout, whose sources are the ones in the package.
ABOUT_ENGINE = """
import json, docgen_ai
from docgen_ai import prompts
print(json.dumps({
    "engine": docgen_ai.ENGINE_VERSION,
    "contract": docgen_ai.CONTRACT_VERSION,
    "prompts": {
        p.id: p.system for p in vars(prompts).values() if isinstance(p, prompts.Prompt)
    },
}))
"""


class ProductError(Exception):
    """There is no package, or it is not what it says it is."""


@dataclass(frozen=True)
class Origin:
    commit: str
    clean: bool
    """Built by the evaluator from that commit alone. Only such a package gives results that are
    published: any other may hold changes that no commit has."""
    engine: str
    contract: str
    prompts: Mapping[str, str]
    """Hash of each prompt, by its identifier."""
    package_sha256: str


@dataclass(frozen=True)
class Product:
    folder: Path
    origin: Origin

    @property
    def id(self) -> str:
        """How the record calls it."""
        origin = self.origin
        return name_of(origin.commit, origin.package_sha256, clean=origin.clean)

    @property
    def package(self) -> Path:
        return self.folder / "package"

    @property
    def prompts(self) -> dict[str, str]:
        """The identifier of each prompt, by its hash: what the relay looks for."""
        return {value: name for name, value in self.origin.prompts.items()}

    @classmethod
    def load(cls, folder: Path) -> Self:
        """The package is read again: what is evaluated is what was added."""
        try:
            origin = Origin(**json.loads((folder / INFO).read_text(encoding="utf-8")))
        except (OSError, ValueError, TypeError) as error:
            raise ProductError(f"{folder.name} is not a product: {error}") from error
        product = cls(folder, origin)
        if tree_sha256(scan(product.package)) != origin.package_sha256:
            raise ProductError(f"{folder.name}: the package changed after it was added")
        return product

    @classmethod
    def add(cls, store: Path, checkout: Path, *, clean: bool = False) -> Self:
        """Copies the package that ``package.sh`` left in a checkout."""
        image = checkout / IMAGE
        if not (image / "bin" / "docgen-cli").is_file():
            raise ProductError(
                "there is no package: run infrastructure/packaging/desktop/package.sh"
            )
        _check_origin(image, checkout)
        about = json.loads(
            _run([str(checkout / "docgen-ai/.venv/bin/python"), "-c", ABOUT_ENGINE], checkout)
        )
        origin = Origin(
            commit=_run(["git", "rev-parse", "HEAD"], checkout),
            clean=clean,
            engine=about["engine"],
            contract=about["contract"],
            prompts={name: sha256(text.encode()) for name, text in about["prompts"].items()},
            package_sha256=tree_sha256(scan(image)),
        )
        product = cls(store / _name(origin), origin)
        if not product.folder.exists():
            # Written under another name first: a folder with the final name is always whole.
            partial = store / f"{_name(origin)}.partial"
            remove_left(partial)
            shutil.copytree(image, partial / "package", symlinks=True)
            (partial / INFO).write_text(json.dumps(asdict(origin), indent=2), encoding="utf-8")
            partial.rename(product.folder)
        added = cls.load(product.folder)
        if (added.origin.commit, added.origin.package_sha256) != (
            origin.commit,
            origin.package_sha256,
        ):
            raise ProductError(f"{product.folder.name}: another product has this name")
        return added

    @classmethod
    def of(cls, store: Path, repository: Path, commit: str) -> Self:
        """The clean package of the product as it is in ``commit``, built unless it is here."""
        commit = last_change(repository, commit)
        for folder in sorted(store.glob(f"{commit[:12]}-{'?' * 12}")):
            product = cls.load(folder)
            if product.origin.clean and product.origin.commit == commit:
                return product
        return cls.build(store, repository, commit)

    @classmethod
    def build(cls, store: Path, repository: Path, commit: str) -> Self:
        """The package of a commit, from a checkout with nothing else in it."""
        source = store / f"source-{commit[:12]}"
        remove_left(source)
        # The second one is for a checkout that was cut: for Git it is locked until it is whole.
        add = ["git", "worktree", "add", "--detach", "--force", "--force", str(source), commit]
        _run(add, repository, tied=True)
        try:
            sync = ["uv", "sync", "--quiet", "--locked", "--project", "docgen-ai"]
            _run(sync, source, tied=True)
            package = str(source / "infrastructure/packaging/desktop/package.sh")
            _run([package], source, tied=True)
            return cls.add(store, source, clean=True)
        finally:
            _run(["git", "worktree", "remove", "--force", str(source)], repository)


def last_change(repository: Path, commit: str) -> str:
    """The last commit that changed the product, up to this one.

    A commit with documents, or with the results of a session, does not make another product. The
    next session has the same configurations then, and goes on from there.
    """
    others = [f":(exclude,glob){path}" for path in NOT_THE_PRODUCT]
    found = _run(["git", "log", "-1", "--format=%H", commit, "--", ".", *others], repository)
    # Where the history was cut, the oldest commit seems to have changed everything.
    cut = repository / _run(["git", "rev-parse", "--git-path", "shallow"], repository)
    if cut.is_file() and found in cut.read_text(encoding="ascii").split():
        raise ProductError("the last change of the product is not here: git fetch --unshallow")
    return found


def name_of(commit: str, package_sha256: str, *, clean: bool) -> str:
    """What tells a product from any other. Two builds of a commit are not the same bytes, so a
    clean one is called by its commit alone: another machine builds it again and goes on from
    there. Any other may hold changes that no commit has, and only its bytes tell."""
    return commit if clean else f"{commit}-{package_sha256}"


def _name(origin: Origin) -> str:
    """Of its folder."""
    return f"{origin.commit[:12]}-{origin.package_sha256[:12]}"


def _check_origin(image: Path, checkout: Path) -> None:
    """The jars come through the local Maven repository, which another checkout may have written."""
    for module in MODULES:
        built = list((checkout / module / "target").glob(f"{module}-[0-9]*.jar"))
        built = [jar for jar in built if not jar.stem.endswith(("-sources", "-javadoc", "-tests"))]
        packed = list((image / "lib/app").glob(f"{module}*.jar"))
        if len(built) != 1 or len(packed) != 1 or _digest(built[0]) != _digest(packed[0]):
            raise ProductError(f"the package does not have the {module} of this checkout")
    if _contents(image / "lib/app/engine") != _contents(checkout / ENGINE):
        raise ProductError("the package does not have the engine of this checkout")


def _digest(path: Path) -> str:
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def _contents(folder: Path) -> dict[str, str]:
    return {path: entry.content for path, entry in scan(folder).items()}


def _run(command: Sequence[str], folder: Path, *, tied: bool = False) -> str:
    """What a program says. Only root can have it ``tied``, and then nothing of it goes on after
    an evaluator that is killed."""
    # The environment of the evaluator's own interpreter would be taken for the checkout's.
    environment = {k: v for k, v in os.environ.items() if k not in ("VIRTUAL_ENV", "PYTHONPATH")}
    result = subprocess.run(  # noqa: S603 - fixed programs, over a checkout of this repository
        [*(TIED if tied else ()), *command],
        cwd=folder,
        env=environment,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        # Maven says what went wrong in its output.
        said = f"{result.stdout[-2000:]}\n{result.stderr[-2000:]}".strip()
        raise ProductError(f"{Path(command[0]).name} failed: {said}")
    return result.stdout.strip()
