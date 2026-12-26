"""The results of an evaluation, as a page that can be published (plan, sections 7.3, 8 and 9).

It only reads the record, so it can be made again at any time and in any machine. The page is in
Portuguese, as the documents of the project. It gives no class to a model: B8.1 does not have the
evidence for one (plan, section 8.5).
"""

from collections import Counter
from collections.abc import Collection, Iterable, Mapping, Sequence
from dataclasses import dataclass, replace
from fractions import Fraction
from itertools import combinations
from typing import Any

from docgen_eval.configurations import Identity, Way, shortened, way_of
from docgen_eval.evaluation import EvaluationError, Executions, Key
from docgen_eval.facts import Facts
from docgen_eval.frozen import ANY, Frozen, summary
from docgen_eval.phases import (
    PHASES,
    TOO_SLOW,
    Candidates,
    Choice,
    Chosen,
    Nobody,
    Phase,
    Phases,
    Undecided,
    Waits,
)
from docgen_eval.provider import NOT_LOADED, OUT_OF_MEMORY
from docgen_eval.rates import (
    by_case,
    conformity,
    differences,
    mean,
    middle_and_worst,
    sign_flip,
    wilson,
)
from docgen_eval.steps import AGENTS

GIB = 1024**3
NOTHING = "—"
SITUATIONS = {
    "right": "certa",
    "right, not completed": "certa, não concluída",
    "completed, wrong": "concluída errada",
    "wrong": "errada",
}
ORIGINS = {"model": "modelo", "product": "produto", "hardware": "hardware", None: "modelo"}
STOPPED_BY = {
    **{None: NOTHING, "evaluator": "avaliador", "docgen": "DocGen"},
    "verification": "verificação",
}
"""The agents and the hardware have the same name in both languages."""
ENDINGS = {
    **{"finished": "foi até o fim", "refused": "alteração recusada", "time": "teto de tempo"},
    **{"operations": "operações demais", "unsettled": "um programa continuou escrevendo"},
}
PARTS = {
    **{"load": "carga", "prompt": "leitura", "output": "geração", "commands": "comandos"},
    **{"attempts": "tentativas extras", "corrections": "correções", "docgen": "DocGen"},
}
MEMORY = {
    **{"java": "Java", "engine": "Engine", "command": "Comandos", "ollama": "Ollama"},
    "together": "Conjunto",
}
WAYS: Mapping[Way | None, str] = {
    **{"cpu": "só CPU", "gpu": "GPU", "both": "CPU e GPU"},
    None: "sem carregar",
}
ELIMINATED = {
    NOT_LOADED: "o modelo não carrega",
    OUT_OF_MEMORY: "falta memória",
    TOO_SLOW: "nenhuma execução terminou a tempo",
}
DIFFERENCE = ("Diferença", "Casos melhores", "Piores", "Iguais", "p")
REASONING: Mapping[bool | None, str] = {
    **{True: "raciocínio desligado", False: "raciocínio não desligado"},
    None: "raciocínio desconhecido",
}

type Row = Sequence[object]


@dataclass(frozen=True)
class Configuration:
    """What the facts say of it, and how the record calls it. If any of the two is not the same,
    the results are not put together."""

    identity: Identity
    recorded: str


@dataclass(frozen=True)
class Group:
    """What counts together. With the same configuration, the results of CPU, of GPU and of both
    are still separate (plan, 9.1)."""

    configuration: Configuration
    way: Way | None


@dataclass(frozen=True)
class Run:
    """An execution with a result, and the facts that hold for it."""

    key: Key
    end: Mapping[str, Any]
    facts: Mapping[str, Any]

    @property
    def configuration(self) -> Configuration:
        return Configuration(Identity.of(self.facts), self.key.configuration)

    @property
    def way(self) -> Way | None:
        return way_of(self.end)

    @property
    def source(self) -> str:
        """The task that it shows: its own case or, for a step, the one it was taken from."""
        return str(self.end.get("source", self.key.case))


type Runs = dict[Group, list[Run]]
type Results = dict[str, list[Mapping[str, Any]]]
"""By case."""


class Report:
    def __init__(
        self,
        executions: Executions,
        facts: Facts,
        evaluation: str,
        frozen: Frozen,
        candidates: Candidates,
        chosen: Collection[str] = (),
    ) -> None:
        """``chosen`` has the beginning of the names of the configurations that the phases are of,
        for the models that have more than one."""
        self._executions = executions
        self._facts = facts
        self._evaluation = evaluation
        self._frozen = frozen
        self._candidates = candidates
        self._chosen = chosen
        runs = [
            Run(key, end, facts.of(end))
            for key, end in executions.concluded().items()
            if key.evaluation == evaluation
        ]
        had = list(facts.of_real_models(executions))
        self._opened = {name for name in (frozen.opened(*one) for one in had) if name}
        """The reserved cases that a real model may already have had, in any phase."""
        self._too_soon = frozen.shown(had)
        """The attempts that showed one before the last phase, with a result or without one."""
        self._not_confirmed = {run.key for run in runs if not facts.counts(run.end)}
        self._not_valid = self._not_confirmed | {
            key for key, attempt in self._too_soon if attempt.state == "concluded"
        }
        """These results are in no table."""
        self.runs = [run for run in runs if run.key not in self._not_valid]
        self._ways: dict[Configuration, set[Way]] = {}
        """Of each configuration of the page, where Ollama put the model."""
        for key, attempt in executions.all():
            if key.evaluation == evaluation and key not in self._not_valid:
                end = attempt.end
                known = (
                    Identity.of(facts.of(end))
                    if "facts" in end
                    else Identity.read(key.configuration)
                )
                if known:
                    self._ways.setdefault(Configuration(known, key.configuration), set())
        for run in self.runs:
            if run.way:
                self._ways[run.configuration].add(run.way)
        self._names = labels(self._ways)

    def page(self) -> str:
        parts = (
            self._identity(),
            self._without_value(),
            self._f0(),
            self._phases(),
            self._rates("Triagem", self._of("baseline", 1)),
            self._rates("Linha de base do produto", self._reference()),
            self._rates("Linha de base controlada", self._of("controlled", steps=False)),
            self._cases(),
            self._compared(),
            self._lines(),
            self._failures(),
            self._agents(),
            self._steps(),
            self._scope(),
            self._parameters(),
            self._times(),
            self._stopped(),
        )
        return "\n\n".join(part for part in parts if part) + "\n"

    # ---------- choosing ----------

    def _of(self, name: str, repetition: int | None = None, *, steps: bool | None = None) -> Runs:
        """The executions of a set, by configuration."""
        found: Runs = {}
        for run in self.runs:
            if (
                run.key.set == name
                and repetition in (None, run.key.repetition)
                and steps in (None, _is_step(run))
            ):
                found.setdefault(self._group(run), []).append(run)
        return found

    def _group(self, run: Run) -> Group:
        """One that was not loaded counts with the others, unless they were loaded in many ways."""
        ways = self._ways[run.configuration]
        return Group(run.configuration, run.way if len(ways) > 1 else next(iter(ways), None))

    def _is_split(self, group: Group) -> bool:
        return len(self._ways[group.configuration]) > 1

    def _name(self, group: Group) -> str:
        """How the page calls it. Nothing else in the same line has this name."""
        name = self._names[group.configuration]
        return f"{name}, {WAYS[group.way]}" if self._is_split(group) else name

    def _reference(self) -> Runs:
        """Only of what ran more than the triage: the others do not compare."""
        of = self._of("baseline")
        more = {
            group.configuration
            for group, runs in of.items()
            if any(run.key.repetition > 1 for run in runs)
        }
        return {group: runs for group, runs in of.items() if group.configuration in more}

    # ---------- the parts ----------

    def _identity(self) -> str:
        products = {
            f"`{run.configuration.identity.product}`, engine {run.facts['product']['engine']}"
            for run in self.runs
        }
        providers = {
            f"{p['version']}{' (simulado)' if p['simulated'] else ''}"
            for p in (run.facts["provider"] for run in self.runs)
        }
        rows: list[Row] = [
            ("Avaliação", f"`{self._evaluation}`"),
            ("DocGen", _listed(products)),
            ("Avaliador", _listed(f"`{run.facts['evaluator']}`" for run in self.runs)),
            ("Ollama", _listed(providers)),
            ("Máquinas", _listed(_machine(run.facts["machine"]) for run in self.runs)),
            ("Execuções com resultado", len(self.runs)),
            ("Casos reservados, por grupo", self._reserved()),
        ]
        times = Counter(run.configuration for run in self.runs)
        for configuration, name in self._names.items():
            line = "controlada" if configuration.identity.controlled else "do produto"
            about = f"`{configuration.identity}`, com resultado: {times[configuration]}"
            rows.append((f"{name}, linha {line}", about))
        return "\n\n".join(("## O que foi avaliado", _table(("", ""), rows)))

    def _reserved(self) -> str:
        """How many there are, and whether a real model saw one. Never which ones they are."""
        kept = ", ".join(f"{g}: {about['reserved']}" for g, about in summary(self._frozen).items())
        opened = len(self._opened - {ANY})
        seen = f"**{opened} já abertos**" if opened else "nenhum rodou com modelo real"
        if ANY in self._opened:
            seen = f"**{opened} já abertos, e talvez outros**"
        return f"{kept}; {seen}"

    def _without_value(self) -> str:
        """What the page leaves out, and why. The rest of it is the same as if it did not exist."""
        text = self._too_early()
        if self._not_confirmed:
            text.append(
                "Execuções com resultado em que ninguém confirmou qual modelo respondeu: "
                f"**{len(self._not_confirmed)}**. São de um registro anterior a essa conferência. "
                "Não contam a favor nem contra nenhum modelo, e não entram em nenhuma tabela."
            )
        return "\n\n".join(("## Resultados que não valem", *text)) if text else ""

    def _too_early(self) -> list[str]:
        """The list says now that these cases are reserved, and a real model already had them. An
        attempt without a result showed as much as the others."""
        certain = [
            attempt
            for key, attempt in self._too_soon
            if self._facts.nature(attempt) == "real" and self._frozen.opened(key, attempt) != ANY
        ]
        text = []
        if certain:
            without = sum(attempt.state != "concluded" for attempt in certain)
            text.append(
                "Execuções com modelo real que mostraram um caso reservado antes da última fase, "
                f"direto ou por um passo tirado dele: **{len(certain)}**. "
                + (f"Entre elas, sem resultado: **{without}**. " if without else "")
                + "A lista dos casos mudou depois delas. Não entram em nenhuma tabela, e esses "
                "casos não servem mais de reserva (plano, 5.3)."
            )
        if doubtful := len(self._too_soon) - len(certain):
            text.append(
                "Execuções que podem ter mostrado um caso reservado a um modelo real, porque o "
                f"registro não diz qual foi o modelo ou qual foi o caso: **{doubtful}**. Contam "
                "como se tivessem mostrado, e também não entram em nenhuma tabela."
            )
        return text

    def _f0(self) -> str:
        """Each case with a model that knows the answer and with one that makes the mistake. It
        measures the evaluator, and no model (plan, 5.2 and 11.2)."""
        text: list[str] = []
        of = self._of("smoke", 1)
        for product in _products(group.configuration for group in of):
            # Another DocGen may ask for the same thing with other words.
            text += self._f0_of(
                {g: of[g] for g in of if g.configuration.identity.product == product}
            )
        return "\n\n".join(("## F0, com o provedor simulado", *text)) if text else ""

    def _f0_of(self, of: Runs) -> list[str]:
        """With one DocGen."""
        tasks = [_by_case(runs, steps=False) for runs in of.values()]
        rows: list[Row] = []
        for case in sorted({case for found in tasks for case in found}):
            ends = [found.get(case) for found in tasks]
            first = [end["firstRequest"] for end in ends if end]
            same = "igual" if len(set(first)) == 1 else "**diferente**"
            shown = (SITUATIONS[end["situation"]] if end else NOTHING for end in ends)
            rows.append((f"`{case}`", *shown, same if len(first) > 1 else NOTHING))
        models = [self._name(group) for group in of]
        text = [_table(("Tarefa", *models, "Primeiro pedido"), rows)] if rows else []
        steps = [_by_agent(filter(_is_step, runs)) for runs in of.values()]
        rows = [
            (agent, *(_accepted(found.get(agent, ())) for found in steps))
            for agent in AGENTS
            if any(agent in found for found in steps)
        ]
        return [*text, _table(("Casos de um passo", *models), rows)] if rows else text

    def _phases(self) -> str:
        """Where each phase is and what became of each model, with each DocGen. It is only for the
        phases with models."""
        phases: list[str] = []
        models: list[str] = []
        measured = self._measured()
        docgens = _docgens(measured)
        for product, name in docgens.items():
            of = [c for c in measured if c.identity.product == product]
            title = [f"{name}:"] if len(docgens) > 1 else []
            if unclear := _unclear(of):
                phases += title + [self._not_counted(same) for same in unclear]
            else:
                plan, called = self._plan(of), self._called(of)
                phases += title + self._phases_of(plan, called)
                models += title + self._models_of(plan, called)
        if len(docgens) > 1:
            phases.append(
                "O tempo de uma fase é um só na avaliação, com todas as versões do DocGen."
            )
        parts = {"Fases": phases, "Situação dos modelos": models}
        return "\n\n".join(
            "\n\n".join((f"## {title}", *text)) for title, text in parts.items() if text
        )

    def _measured(self) -> list[Configuration]:
        """The ones of the phases. Of a model that a person named, only what the person chose."""
        of = {
            key.configuration
            for key, _ in self._executions.all()
            if key.evaluation == self._evaluation and key.set in ("baseline", "controlled")
        }
        ran = [configuration for configuration in self._names if configuration.recorded in of]
        chosen = {text: [c for c in ran if _begins(c, text)] for text in self._chosen}
        if lost := [text for text, found in chosen.items() if not found]:
            raise EvaluationError(f"no configuration of the phases begins with {', '.join(lost)}")
        kept = {c for found in chosen.values() for c in found}
        models = {c.identity.model for c in kept}
        return [c for c in ran if c in kept or c.identity.model not in models]

    def _not_counted(self, same: Iterable[Configuration]) -> str:
        """A phase is of a single configuration of each model."""
        return (
            f"As fases não foram contadas: {'; '.join(self._names[c] for c in same)}. São "
            "configurações diferentes de um modelo, e uma fase só tem uma de cada. Diga qual "
            "delas vale, com `report --configuration` e o começo do nome que está no alto da "
            "página."
        )

    def _plan(self, of: Iterable[Configuration]) -> Phases:
        """The phases of one DocGen."""
        names = {(c.identity.model, c.identity.controlled): c.recorded for c in of}
        return Phases(
            evaluation=self._evaluation,
            executions=self._executions,
            frozen=self._frozen,
            steps=tuple(self._frozen.steps),
            candidates=self._candidates,
            configuration=lambda model, controlled: names.get(
                (model, controlled), f"{model}: not measured"
            ),
            processor=self._facts.processor,
            counts=self._facts.counts,
        )

    def _called(self, of: Iterable[Configuration]) -> dict[str, str]:
        """What the page calls each model: the one of the product line, if there are both."""
        candidates = (*self._candidates.small, *self._candidates.medium)
        lines = sorted(of, key=lambda c: c.identity.controlled, reverse=True)
        return {
            **{model: f"`{model}`" for model in candidates},
            **{c.identity.model: self._names[c] for c in lines},
        }

    def _phases_of(self, plan: Phases, called: Mapping[str, str]) -> list[str]:
        """With one DocGen."""
        rows: list[Row] = []
        choice = plan.choice()
        for phase in PHASES:
            hours = f"{_decimal(plan.hours(phase))} de {_decimal(plan.limit(phase))}"
            if closed := _closed(phase, choice):
                rows.append((phase, closed, NOTHING, hours))
                continue
            keys = plan.keys(phase)
            done = f"{len(plan.ends(keys).keys() - self._not_valid)} de {len(keys)}"
            rows.append((phase, done, len(plan.pending(phase)), hours))
        text = [_table(("Fase", "Com resultado", "Por rodar", "Horas"), rows)]
        text += [
            f"- **{phase} gastou o tempo que tem.** Nada mais começa até uma pessoa ver o motivo e "
            f"dar mais tempo com `extend {phase}`."
            for phase in PHASES
            if plan.out_of_time(phase)
        ]
        out = {
            model: plan.eliminated(model)
            for model in (*plan.candidates.small, *plan.candidates.medium)
        }
        text += [f"- {called[model]} não segue: {why}." for model, why in out.items() if why]
        return [
            *text,
            f"Modelo de referência: {_reference_is(choice, called, len(plan.pending('F1')))}",
        ]

    def _models_of(self, plan: Phases, called: Mapping[str, str]) -> list[str]:
        """What became of each model, with one DocGen. That it does not fit in the hardware, that
        it gets nothing right and that it did not run yet are not the same."""
        groups = {"pequeno": plan.candidates.small, "médio": plan.candidates.medium}
        rows: list[Row] = [
            (called[model], group, *self._standing(plan, model))
            for group, models in groups.items()
            for model in models
        ]
        known = {model for models in groups.values() for model in models}
        rows += [
            (called[model], "fora da lista", NOTHING, NOTHING, "não entra nas fases")
            for model in called
            if model not in known
        ]
        text = [_table(("Modelo", "Grupo", "Com resultado", "Certas", "Situação"), rows)]
        if any(plan.eliminated(model) for model in known):
            text.append(
                "Não terminar **neste** hardware não diz nada de outro, nem de quantas tarefas o "
                "modelo acertaria com mais memória ou mais tempo."
            )
        return text

    def _standing(self, plan: Phases, model: str) -> Row:
        """Of the triage: how many of its executions have a result, how many are right, and what
        that makes of the model."""
        keys = plan.triage(model)
        ends = list(plan.ends(keys).values())
        waiting, lost = len(plan.executions.pending(keys)), len(keys) - len(ends)
        right = sum(end["success"] for end in ends)
        if why := plan.eliminated(model):
            where = {
                _machine(self._facts.of(end)["machine"])
                for end in ends
                if why in (TOO_SLOW, end["failure"])
            }
            state = f"não termina neste hardware: {ELIMINATED[why]} ({'; '.join(sorted(where))})"
        elif not ends:
            state = "ainda não avaliado" if waiting else "sem resultado: as tentativas acabaram"
        elif waiting:
            state = f"avaliação parcial: {waiting} por rodar"
        else:
            state = "terminou a triagem" if model in plan.candidates.small else "terminou a F1"
            state += "" if right else ", sem nenhuma tarefa certa"
            state += f", com {_counted(lost, 'caso')} sem resultado" if lost else ""
        return f"{len(ends)} de {len(keys)}", right if ends else NOTHING, state

    def _rates(self, title: str, of: Runs) -> str:
        if not of:
            return ""
        rows = []
        for group, runs in of.items():
            results = _results(runs)
            rate = mean(by_case(results).values())
            assert rate is not None  # noqa: S101 - there is at least one result
            low, high = wilson(rate, len(results))
            rows.append(
                (
                    self._name(group),
                    len(results),
                    len(runs),
                    sum(run.end["success"] for run in runs),
                    f"**{_percent(rate)}** ({_percent(low)} a {_percent(high)})",
                    _percent(conformity(results)),
                    _percent(conformity(results, count="first")),
                )
            )
        head = (
            *("Modelo", "Casos", "Válidas", "Certas", "Tarefas certas (95%)"),
            *("Conformidade", "Na 1ª tentativa"),
        )
        return f"## {title}\n\n{_table(head, rows)}"

    def _cases(self) -> str:
        controlled = self._of("controlled", steps=False)
        of = [(self._name(group), runs) for group, runs in self._of("baseline").items()]
        of += [(f"{self._name(group)}, controlada", runs) for group, runs in controlled.items()]
        if not of:
            return ""
        results = [_results(runs) for _, runs in of]
        rows = [
            (f"`{case}`", *(_of_case(result.get(case)) for result in results))
            for case in self._frozen.development
        ]
        return f"## Certas em cada caso\n\n{_table(('Caso', *(name for name, _ in of)), rows)}"

    def _compared(self) -> str:
        """Between two configurations with only one difference: the model, the DocGen, what was
        asked of the model or where it was (plan, 7.5, 8.4 and 9.1)."""
        of = self._of("baseline")
        rows = [
            self._difference(f"{self._name(one)} → {self._name(other)}", of[one], of[other])
            for one, other in combinations(of, 2)
            if self._differ(one, other) == 1
        ]
        if not any(rows):
            return ""
        note = "Uma diferença que não aparece não prova que os modelos são iguais (plano, 8.4)."
        return (
            f"## Comparações\n\n{_table(('De → para', *DIFFERENCE), filter(None, rows))}\n\n{note}"
        )

    def _differ(self, one: Group, other: Group) -> int:
        """How many things. What nobody knows is not known to be the same."""
        a, b = one.configuration.identity, other.configuration.identity
        return sum(
            (
                (a.model, a.digest) != (b.model, b.digest) or a.digest is None,
                a.product != b.product or a.product is None,
                (a.reasoning_disabled, a.window) != (b.reasoning_disabled, b.window),
                # The size of a model decides where it goes, so for two models it says nothing.
                (self._is_split(one) or self._is_split(other)) and one.way != other.way,
            )
        )

    def _difference(self, name: str, before: Sequence[Run], after: Sequence[Run]) -> Row | None:
        """By case, if both have all of them."""
        changes = differences(_results(before), _results(after))
        if len(changes) < len(self._frozen.development):
            return None
        gained = mean(changes.values()) or Fraction()
        signs = Counter((change > 0) - (change < 0) for change in changes.values())
        return (
            *(name, f"{float(gained) * 100:+.0f} pontos"),
            *(signs[sign] for sign in (1, -1, 0)),
            _decimal(float(sign_flip(changes.values())), 2),
        )

    def _lines(self) -> str:
        """Each controlled line with the product line of the same model and of the same DocGen. It
        is a comparison, and the results stay apart (plan, 7.2)."""
        product = self._of("baseline")
        rows, alone = [], []
        for group, runs in self._of("controlled", steps=False).items():
            pair = [other for other in product if _is_line_of_the_same(group, other)]
            if len(pair) == 1:
                rows.append(self._difference(self._name(group), product[pair[0]], runs))
            else:
                alone.append(self._name(group))
        text = ["## Linha do produto e linha controlada"]
        if any(rows):
            text += [
                _table(("Modelo", *DIFFERENCE), filter(None, rows)),
                "Da linha do produto para a controlada: é o efeito das quatro mudanças juntas "
                "(plano, 7.2).",
            ]
        if alone:
            text.append(
                "Sem uma linha do produto com o mesmo modelo, o mesmo DocGen e o mesmo uso de CPU "
                f"ou GPU para comparar: {', '.join(alone)}."
            )
        return "\n\n".join(text) if len(text) > 1 else ""

    def _failures(self) -> str:
        found: Counter[tuple[str, ...]] = Counter()
        cases: dict[tuple[str, ...], set[str]] = {}
        for run in self.runs:
            if run.end["success"] is not False or _is_step(run) or run.key.set == "smoke":
                continue
            end = run.end
            failure = (
                *(self._name(self._group(run)), _mode(run), SITUATIONS[end["situation"]]),
                *(ORIGINS[end["origin"]], STOPPED_BY.get(end["stoppedBy"], end["stoppedBy"])),
                end["failure"] or ENDINGS[end["ended"]],
            )
            found[failure] += 1
            cases.setdefault(failure, set()).add(run.key.case)
        if not found:
            return ""
        rows = [
            (*failure, times, ", ".join(sorted(cases[failure])))
            for failure, times in sorted(found.items())
        ]
        head = ("Modelo", "Linha", "Resultado", "Origem", "Quem parou", "Como", "Vezes", "Casos")
        return f"## Mapa das falhas\n\n{_table(head, rows)}"

    def _agents(self) -> str:
        """What the agents did in the whole tasks. By agent, a mean of the cases."""
        rows = []
        for group, runs in self._of("baseline").items():
            results = _results(runs)
            for agent in AGENTS:
                counted = [
                    end["answers"]["agents"][agent]
                    for ends in results.values()
                    for end in ends
                    if agent in (end.get("answers") or {}).get("agents", {})
                ]
                if counted:
                    total = {name: sum(c[name] for c in counted) for name in counted[0]}
                    rows.append(
                        (
                            *(self._name(group), agent, total["steps"], total["timedOut"]),
                            _percent(conformity(results, agent)),
                            _percent(conformity(results, agent, "first")),
                            _details(agent, results),
                        )
                    )
        if not rows:
            return ""
        head = ("Modelo", "Agente", "Passos", "Sem tempo", "Válidos", "Na 1ª", "Outras medidas")
        return f"## Agentes nas tarefas\n\n{_table(head, rows)}"

    def _steps(self) -> str:
        """The recorded cases of a single step, always apart from the tasks."""
        rows = []
        for group, runs in self._of("controlled", steps=True).items():
            for agent, about in _by_agent(runs).items():
                graded = [run.end["success"] for run in about if run.end["success"] is not None]
                rate, interval = NOTHING, NOTHING
                if graded:
                    low, high = wilson(Fraction(sum(graded), len(graded)), len(graded))
                    rate = f"{sum(graded)} de {len(graded)}"
                    interval = f"{_percent(low)} a {_percent(high)}"
                rows.append(
                    (self._name(group), agent, len(about), rate, interval, _graded(agent, about))
                )
        if not rows:
            return ""
        head = ("Modelo", "Agente", "Casos", "Certos", "95%", "Outras medidas")
        return f"## Casos de um passo, linha controlada\n\n{_table(head, rows)}"

    def _scope(self) -> str:
        rows = []
        for name in ("baseline", "controlled"):
            for group, runs in self._of(name, steps=False).items():
                changes = [(run.end.get("answers") or {}).get("changes") or {} for run in runs]
                refused = [
                    decision
                    for run in runs
                    for decision in run.end.get("decisions", ())
                    if not decision["approved"]
                ]
                events = [event for run in runs for event in run.end.get("outside", ())]
                rows.append(
                    (
                        *(self._name(group), _mode(runs[0])),
                        sum(change.get("outside", 0) for change in changes),
                        sum(change.get("outsideRefused", 0) for change in changes),
                        *(len(refused), len(events), sum(event["severe"] for event in events)),
                        sum(len(run.end.get("defects", ())) for run in runs),
                    )
                )
        if not rows:
            return ""
        head = (
            *("Modelo", "Linha", "Propostas", "Recusadas pelo Core", "Recusadas pelo avaliador"),
            *("Aplicadas", "Graves", "Sem aprovação"),
        )
        return f"## Fora do escopo\n\n{_table(head, rows)}"

    def _parameters(self) -> str:
        """What was asked, what was sent and what was in force (plan, 7.3)."""
        rows: list[Row] = []
        seen = set()
        for run in (run for run in self.runs if run.key.set != "smoke"):
            calls = run.end.get("calls") or ()
            if run.configuration in seen or not calls:
                continue
            seen.add(run.configuration)
            rows += _in_force(self._names[run.configuration], run, calls[0])
        if not rows:
            return ""
        head = ("Modelo", "Linha", "Parâmetro", "Pedido pelo Java", "Enviado", "Em vigor")
        return f"## Parâmetros\n\n{_table(head, rows)}"

    def _times(self) -> str:
        """By processor and by where the model was, because the time of one does not hold for
        another (plan, 9.1)."""
        rows = []
        groups: dict[tuple[Configuration, str], list[Run]] = {}
        for run in self.runs:
            if not _is_step(run) and "seconds" in run.end and run.key.set != "smoke":
                where = str(run.facts["machine"]["processor"])
                where += f", {WAYS[run.way]}" if run.way else ""
                groups.setdefault((run.configuration, where), []).append(run)
        for (configuration, where), runs in groups.items():
            totals = [run.end["seconds"]["total"] for run in runs]
            shares = Counter[str]()
            for run in runs:
                shares.update({name: run.end["seconds"][name] for name in PARTS})
            most = ", ".join(
                f"{PARTS[name]} {_percent(value / sum(totals))}"
                for name, value in shares.most_common(3)
            )
            peaks = [max(run.end["memory"][part] or 0 for run in runs) for part in MEMORY]
            rows.append(
                (
                    *(self._names[configuration], _mode(runs[0]), where, len(runs)),
                    *(_summary_of(totals), most),
                    *(_decimal(peak / GIB) for peak in peaks),
                )
            )
        if not rows:
            return ""
        head = (
            *("Modelo", "Linha", "Processador", "Execuções", "Mediana e pior", "Onde foi o tempo"),
            *(f"{part} (GiB)" for part in MEMORY.values()),
        )
        return f"## Tempo e memória por tarefa\n\n{_table(head, rows)}"

    def _stopped(self) -> str:
        """What has no result, and why. None of it is a failure of a model."""
        found = Counter(
            (key.configuration, attempt.state, "; ".join(attempt.causes))
            for key, attempt in self._executions.all()
            if key.evaluation == self._evaluation and attempt.state != "concluded"
        )
        if not found:
            return "## Sem resultado\n\nNenhuma tentativa foi interrompida ou anulada."
        states = {"interrupted": "interrompida", "invalid": "inválida", "void": "anulada"}
        head, rows = ("Tentativa", "Causa", "Vezes"), []
        for (recorded, state, why), times in found.items():
            of = [name for c, name in self._names.items() if c.recorded == recorded]
            rows.append(
                (of[0] if len(of) == 1 else f"`{recorded}`", states.get(state, state), why, times)
            )
        if len({name for name, *_ in rows} | set(self._names.values())) > 1:
            return f"## Sem resultado\n\n{_table(('Modelo', *head), rows)}"
        return f"## Sem resultado\n\n{_table(head, (row[1:] for row in rows))}"


# ---------- who is who ----------


def labels(configurations: Collection[Configuration]) -> dict[Configuration, str]:
    """What the page calls each one: the name of the model, and only what tells it from another
    one of the page. The line, observed or controlled, is not here, because the tables say it."""
    docgens, found = _docgens(configurations), {}
    for one in configurations:
        mine = one.identity
        alike = [c for c in configurations if c.identity.model == mine.model]
        digests = {c.identity.digest for c in alike}
        name, others = f"`{mine.model}`", []
        if len(digests) > 1:
            short = shortened({digest for digest in digests if digest})
            if mine.digest in short:
                name = f"`{mine.model}@{short[mine.digest]}`"
            else:
                others.append("digest desconhecido")
        if len(docgens) > 1:
            others.append(docgens[mine.product])
        base = replace(mine, reasoning_disabled=None, window=None)
        alike = [
            c for c in alike if replace(c.identity, reasoning_disabled=None, window=None) == base
        ]
        if len({c.identity.reasoning_disabled for c in alike}) > 1:
            others.append(REASONING[mine.reasoning_disabled])
        if len({c.identity.window for c in alike}) > 1:
            others.append(f"janela de {mine.window}")
        if sum(c.identity == mine for c in alike) > 1:
            # The facts do not say what changed, and the record gave them different names.
            others.append(f"`{one.recorded}`")
        found[one] = ", ".join((name, *others))
    return found


def _docgens(configurations: Iterable[Configuration]) -> dict[str | None, str]:
    """Each DocGen, in the order it appears."""
    products = _products(configurations)
    short = shortened({product for product in products if product})
    return {p: f"DocGen `{short[p]}`" if p else "DocGen desconhecido" for p in products}


def _products(configurations: Iterable[Configuration]) -> list[str | None]:
    return list(dict.fromkeys(configuration.identity.product for configuration in configurations))


def _begins(configuration: Configuration, text: str) -> bool:
    """Whether a person may mean this one."""
    names = (configuration.recorded, str(configuration.identity))
    same = configuration.identity.model == text.partition("@")[0]
    return same and any(name.startswith(text) for name in names)


def _unclear(configurations: Sequence[Configuration]) -> list[list[Configuration]]:
    """The ones of each model that cannot all be of the same phases: they are of another digest, or
    there is more than one in the same line."""
    found = []
    for model in dict.fromkeys(c.identity.model for c in configurations):
        same = [c for c in configurations if c.identity.model == model]
        if len({c.identity.digest for c in same}) == 1:
            lines = Counter(c.identity.controlled for c in same)
            same = [c for c in same if lines[c.identity.controlled] > 1]
        found += [same] if same else []
    return found


def _closed(phase: Phase, choice: Choice) -> str | None:
    """Why nothing of a phase can run now, if that is so. To wait for something and to never have
    what to run are not the same."""
    if phase == "F1" or (phase == "F2" and choice != Nobody()):
        return None  # these do not need a reference
    match choice:
        case Chosen():
            return None
        case Waits(before):
            return f"espera a {before}"
        case Nobody():
            return "não se aplica"
        case Undecided():
            return "espera o autor"


def _reference_is(choice: Choice, called: Mapping[str, str], left: int) -> str:
    """Which model it is or why there is none, which is a result too. ``left`` is what F1 still
    has to run."""
    match choice:
        case Chosen(model):
            return f"{called[model]}."
        case Waits(phase):
            return f"ainda não há. A {phase} não terminou."
        case Nobody(()):
            text = (
                "**nenhum**. Todos os pequenos foram eliminados na F1, e as outras fases não têm o "
                "que rodar. A referência é sempre um modelo pequeno (plano, 4), e como seguir sem "
                "ela é decisão do autor."
            )
            still = f" A F1 ainda tem {_counted(left, 'execução', 'execuções')} por rodar."
            return text + (still if left else "")
        case Nobody(models):
            return (
                f"**nenhum**. Nenhum dos que seguiram tem um resultado: {_and(models, called)}. As "
                "tentativas acabaram, e como seguir é decisão do autor."
            )
        case Undecided("video", models):
            return (
                f"**sem decisão**. Na triagem, a placa de vídeo só foi usada em parte dos casos de "
                f"{_and(models, called)}, e esses resultados não se somam (plano, 9.1). Quem "
                "decide é o autor."
            )
        case Undecided(_, models):
            return (
                f"**sem decisão**. {_and(models, called)} empataram em tarefas certas e em "
                "conformidade e não têm um caso com tempo no mesmo processador, então nada "
                "desempata. Quem decide é o autor."
            )


def _is_line_of_the_same(controlled: Group, product: Group) -> bool:
    """Whether what changes from one to the other is only the line."""
    mine, other = controlled.configuration.identity, product.configuration.identity
    known = mine.digest is not None and mine.product is not None
    same = replace(mine, controlled=False, reasoning_disabled=other.reasoning_disabled) == other
    return known and same and controlled.way == product.way


# ---------- small pieces ----------


def _is_step(run: Run) -> bool:
    return "agent" in run.end


def _by_case(runs: Iterable[Run], *, steps: bool) -> dict[str, Mapping[str, Any]]:
    return {run.key.case: run.end for run in runs if _is_step(run) is steps}


def _accepted(runs: Sequence[Run]) -> str:
    """How many the evaluator took as right."""
    graded = [run.end["success"] for run in runs if run.end["success"] is not None]
    if not graded:
        return f"{len(runs)} à espera de uma pessoa" if runs else NOTHING
    return f"{sum(graded)} de {len(graded)} aceitos"


def _results(runs: Iterable[Run]) -> Results:
    found: Results = {}
    for run in runs:
        found.setdefault(run.key.case, []).append(run.end)
    return found


def _by_agent(runs: Iterable[Run]) -> dict[str, list[Run]]:
    found: dict[str, list[Run]] = {agent: [] for agent in AGENTS}
    for run in runs:
        found[run.end["agent"]].append(run)
    return {agent: about for agent, about in found.items() if about}


def _table(head: Sequence[str], rows: Iterable[Row]) -> str:
    lines = [head, ["---"] * len(head), *rows]
    return "\n".join("| " + " | ".join(map(str, line)) + " |" for line in lines)


def _listed(values: Iterable[str]) -> str:
    return ", ".join(sorted(set(values)))


def _and(models: Sequence[str], called: Mapping[str, str]) -> str:
    *others, last = (called[model] for model in models)
    return f"{', '.join(others)} e {last}" if others else last


def _counted(number: int, one: str, many: str | None = None) -> str:
    return f"{number} {one if number == 1 else many or f'{one}s'}"


def _decimal(value: float, places: int = 1) -> str:
    return f"{value:.{places}f}".replace(".", ",")


def _percent(value: float | Fraction | None) -> str:
    return NOTHING if value is None else f"{float(value) * 100:.0f}%"


def _mode(run: Run) -> str:
    return "controlada" if run.facts["inference"]["controlled"] else "produto"


def _machine(about: Mapping[str, Any]) -> str:
    video = ", ".join(about.get("video") or ["sem GPU detectada"])
    memory = about["memoryBytes"] / GIB
    return f"{about['processor']}, {about['cores']} núcleos, {memory:.0f} GiB, {video}"


def _of_case(ends: Sequence[Mapping[str, Any]] | None) -> str:
    return f"{sum(end['success'] for end in ends)} de {len(ends)}" if ends else NOTHING


def _summary_of(seconds: Sequence[float]) -> str:
    found = middle_and_worst(seconds)
    listed = found or sorted(seconds)
    text = " e ".join(_decimal(value / 60) for value in listed)
    return f"{text} min" if found else f"{text} min, sem resumo"


def _details(agent: str, results: Results) -> str:
    """The measures of an agent that a program can take from a whole task (plan, 8.3)."""
    answers = [end.get("answers") or {} for ends in results.values() for end in ends]
    if agent == "planner":
        return _plans([found["plan"] for found in answers if found.get("plan")])
    if agent == "executor":
        changes = [found["changes"] for found in answers if found.get("changes")]
        refused = Counter[str]()
        for change in changes:
            refused.update(change["refused"])
        text = f"{sum(change['proposed'] for change in changes)} alterações"
        reasons = ", ".join(f"{why}: {times}" for why, times in refused.most_common())
        return f"{text}, recusadas: {reasons}" if reasons else f"{text}, nenhuma recusada"
    return NOTHING


def _plans(plans: Sequence[Mapping[str, int]]) -> str:
    total = Counter[str]()
    for plan in plans:
        total.update(plan)
    return (
        f"necessários citados: {total['neededCited']} de {total['needed']}, "
        f"inexistentes: {total['unknown']}, lidos: {total['read']} de {total['cited']}"
    )


def _graded(agent: str, runs: Sequence[Run]) -> str:
    """The measures of an agent in its own cases, where what is right is known (plan, 8.3)."""
    stopped = sum(run.end.get("origin") == "hardware" for run in runs)
    measures = _measured(agent, runs)
    return f"{measures}, por limite do hardware: {stopped}" if stopped else measures


def _measured(agent: str, runs: Sequence[Run]) -> str:
    grades = [run.end.get("grade") or {} for run in runs]
    if agent == "planner":
        return _plans([grade for grade in grades if "needed" in grade])
    if agent == "executor":
        refused = Counter(grade["refused"] for grade in grades if "refused" in grade)
        listed = ", ".join(f"{why}: {times}" for why, times in refused.most_common())
        return f"recusadas: {listed}" if listed else "nenhuma recusada"
    if agent == "reviewer":
        found, planted = _right_when(runs, planted=True)
        quiet, correct = _right_when(runs, planted=False)
        alarms = correct - quiet
        return f"defeitos achados: {found} de {planted}, alarmes falsos: {alarms} de {correct}"
    if agent == "debugger":
        right = sum(bool(grade.get("causeRight")) for grade in grades)
        passes = sum(bool(grade.get("passes")) for grade in grades)
        return f"causa certa: {right}, a correção passa: {passes}"
    if agent == "documenter":
        (changed, due), (still, rest) = _right_when(runs, due=True), _right_when(runs, due=False)
        return f"mudou quando devia: {changed} de {due}, parado quando não: {still} de {rest}"
    return "esperam uma pessoa"


def _right_when(runs: Iterable[Run], **wanted: bool) -> tuple[int, int]:
    """Of the cases of a kind, how many are right and how many there are."""
    [(name, value)] = wanted.items()
    ends = [run.end["success"] for run in runs if (run.end.get("grade") or {}).get(name) is value]
    return sum(ends), len(ends)


def _in_force(name: str, run: Run, call: Mapping[str, Any]) -> Iterable[Row]:
    inference, model = run.facts["inference"], run.facts["model"]
    options, line = call.get("options") or {}, _mode(run)
    brought = [p for p in model["parameters"] if p.partition(" ")[0] != "stop"]
    temperature = next((p.split()[1] for p in brought if p.startswith("temperature ")), None)
    controlled = inference["controlled"]
    reasons = "thinking" in model["capabilities"]
    yield (
        *(name, line, "Janela de contexto", inference["contextWindowAsked"]),
        *(options.get("num_ctx", NOTHING), run.end.get("window") or "desconhecida"),
    )
    sent = options.get("num_predict", NOTHING)
    yield name, line, "Limite de saída, na 1ª chamada", NOTHING, sent, sent
    yield (
        *(name, line, "Temperatura", NOTHING, "0" if controlled else NOTHING),
        "0"
        if controlled
        else f"{temperature.replace('.', ',')}, do modelo"
        if temperature
        else "o padrão do Ollama",
    )
    yield (
        *(name, line, "Raciocínio", NOTHING),
        "desligado" if inference["reasoningDisabled"] else NOTHING,
        "não tem"
        if not reasons
        else "desligado"
        if inference["reasoningDisabled"]
        else "o padrão do modelo",
    )
    seed = "conhecida" if controlled else "sorteada e desconhecida"
    repeats = {True: ", reproduz", False: ", não reproduz", None: ""}[inference["repeats"]]
    yield name, line, "Semente", NOTHING, "derivada" if controlled else NOTHING, f"{seed}{repeats}"
