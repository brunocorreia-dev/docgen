"""The results of an evaluation, as a page that can be published (plan, sections 7.3, 8 and 9).

It only reads the record, so it can be made again at any time and in any machine. The page is in
Portuguese, as the documents of the project. It gives no class to a model: B8.1 does not have the
evidence for one (plan, section 8.5).
"""

from collections import Counter
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import dataclass
from fractions import Fraction
from itertools import combinations
from typing import Any

from docgen_eval.evaluation import Executions, Key
from docgen_eval.facts import Facts
from docgen_eval.frozen import Frozen, summary
from docgen_eval.phases import PHASES, Candidates, PhaseError, Phases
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

type Row = Sequence[object]


@dataclass(frozen=True)
class Run:
    """An execution with a result, and the facts that hold for it."""

    key: Key
    end: Mapping[str, Any]
    facts: Mapping[str, Any]

    @property
    def model(self) -> str:
        return str(self.facts["model"]["name"])

    @property
    def source(self) -> str:
        """The task that it shows: its own case or, for a step, the one it was taken from."""
        return str(self.end.get("source", self.key.case))


type Runs = dict[str, list[Run]]
"""By model."""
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
    ) -> None:
        self._executions = executions
        self._evaluation = evaluation
        self._frozen = frozen
        self._candidates = candidates
        runs = [
            Run(key, end, facts[end["facts"]])
            for key, end in executions.concluded().items()
            if key.evaluation == evaluation
        ]
        shown = set(frozen.shown(facts.of_real_models(executions)))
        self.runs = [run for run in runs if run.key not in shown]
        self._not_valid = {run.key: run for run in runs if run.key in shown}
        """What showed a reserved case before the last phase. It is in no table."""

    def page(self) -> str:
        parts = (
            self._identity(),
            self._too_early(),
            self._f0(),
            self._phases(),
            self._rates("Triagem", self._of("baseline", 1)),
            self._rates("Linha de base do produto", self._reference()),
            self._rates("Linha de base controlada", self._of("controlled", steps=False)),
            self._cases(),
            self._compared(),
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
        """By model, the executions of a set."""
        found: dict[str, list[Run]] = {}
        for run in self.runs:
            if (
                run.key.set == name
                and repetition in (None, run.key.repetition)
                and steps in (None, _is_step(run))
            ):
                found.setdefault(run.model, []).append(run)
        return found

    def _reference(self) -> Runs:
        """Only of the models that ran more than the triage: the others do not compare."""
        more = {run.model for run in self.runs if run.key.repetition > 1}
        return {model: runs for model, runs in self._of("baseline").items() if model in more}

    # ---------- the parts ----------

    def _identity(self) -> str:
        products = {run.facts["product"]["id"]: run.facts["product"] for run in self.runs}
        providers = {
            f"{p['version']}{' (simulado)' if p['simulated'] else ''}"
            for p in (run.facts["provider"] for run in self.runs)
        }
        rows: list[Row] = [
            ("Avaliação", f"`{self._evaluation}`"),
            ("DocGen", _listed(f"`{name}`, engine {p['engine']}" for name, p in products.items())),
            ("Avaliador", _listed(f"`{run.facts['evaluator'][:12]}`" for run in self.runs)),
            ("Ollama", _listed(providers)),
            ("Máquinas", _listed(_machine(run.facts["machine"]) for run in self.runs)),
            ("Execuções com resultado", len(self.runs)),
        ]
        rows.append(("Casos reservados, por grupo", self._reserved()))
        return "\n\n".join(("## O que foi avaliado", _table(("", ""), rows)))

    def _reserved(self) -> str:
        """How many there are, and whether a real model saw one. Never which ones they are."""
        kept = ", ".join(f"{g}: {about['reserved']}" for g, about in summary(self._frozen).items())
        opened = {
            run.source
            for run in (*self.runs, *self._not_valid.values())
            if run.source in self._frozen.reserved and not run.facts["provider"]["simulated"]
        }
        seen = f"**{len(opened)} já abertos**" if opened else "nenhum rodou com modelo real"
        return f"{kept}; {seen}"

    def _too_early(self) -> str:
        """The list says now that these cases are reserved, and a real model already had them."""
        if not self._not_valid:
            return ""
        return (
            "## Resultados que não valem\n\n"
            "Execuções com modelo real que mostraram um caso reservado antes da última fase, "
            f"direto ou por um passo tirado dele: **{len(self._not_valid)}**. A lista dos casos "
            "mudou depois delas. Não entram em nenhuma tabela, e esses casos não servem mais de "
            "reserva (plano, 5.3)."
        )

    def _f0(self) -> str:
        """Each case with a model that knows the answer and with one that makes the mistake. It
        measures the evaluator, and no model (plan, 5.2 and 11.2)."""
        of = self._of("smoke")
        if not of:
            return ""
        tasks = {model: _by_case(runs, steps=False) for model, runs in of.items()}
        rows: list[Row] = []
        for case in sorted({case for found in tasks.values() for case in found}):
            ends = [found.get(case) for found in tasks.values()]
            first = {end["firstRequest"] for end in ends if end}
            shown = (SITUATIONS[end["situation"]] if end else NOTHING for end in ends)
            rows.append((f"`{case}`", *shown, "igual" if len(first) == 1 else "**diferente**"))
        models = [f"`{model}`" for model in of]
        text = ["## F0, com o provedor simulado"]
        if rows:
            text.append(_table(("Tarefa", *models, "Primeiro pedido"), rows))
        steps = {model: _by_agent(filter(_is_step, runs)) for model, runs in of.items()}
        rows = [
            (agent, *(_accepted(found.get(agent, ())) for found in steps.values()))
            for agent in AGENTS
            if any(agent in found for found in steps.values())
        ]
        if rows:
            text.append(_table(("Casos de um passo", *models), rows))
        return "\n\n".join(text)

    def _phases(self) -> str:
        """Where each phase is. It is only for the phases with models, and not for F0."""
        names = {
            (run.model, run.facts["inference"]["controlled"]): run.key.configuration
            for run in self.runs
            if run.key.set in ("baseline", "controlled")
        }
        if not names:
            return ""
        plan = Phases(
            evaluation=self._evaluation,
            executions=self._executions,
            frozen=self._frozen,
            steps=tuple(self._frozen.steps),
            candidates=self._candidates,
            configuration=lambda model, controlled: names.get(
                (model, controlled), f"{model}: not measured"
            ),
        )
        rows: list[Row] = []
        for phase in PHASES:
            try:
                keys = plan.keys(phase)
            except PhaseError:
                rows.append((phase, NOTHING, NOTHING, NOTHING))
                continue
            done = f"{len(plan.ends(keys).keys() - self._not_valid.keys())} de {len(keys)}"
            hours = f"{_decimal(plan.hours(phase))} de {_decimal(plan.limit(phase))}"
            rows.append((phase, done, len(plan.pending(phase)), hours))
        text = ["## Fases", _table(("Fase", "Com resultado", "Por rodar", "Horas"), rows)]
        out = {model: plan.eliminated(model) for model in self._models(plan)}
        text += [f"- `{model}` não segue: {why}." for model, why in out.items() if why]
        if not plan.pending("F1") and not plan.pending("F2"):
            text.append(f"Modelo de referência: `{plan.reference()}`.")
        return "\n\n".join(text)

    def _models(self, plan: Phases) -> list[str]:
        return [*plan.candidates.small, *plan.candidates.medium]

    def _rates(self, title: str, of: Runs) -> str:
        if not of:
            return ""
        rows = []
        for model, runs in of.items():
            results = _results(runs)
            rate = mean(by_case(results).values())
            assert rate is not None  # noqa: S101 - there is at least one result
            low, high = wilson(rate, len(results))
            rows.append(
                (
                    f"`{model}`",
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
        of = self._of("baseline") | {
            f"{model}, controlada": runs
            for model, runs in self._of("controlled", steps=False).items()
        }
        if not of:
            return ""
        results = {model: _results(runs) for model, runs in of.items()}
        rows = [
            (f"`{case}`", *(_of_case(result.get(case)) for result in results.values()))
            for case in self._frozen.development
        ]
        table = _table(("Caso", *(f"`{model}`" for model in of)), rows)
        return f"## Certas em cada caso\n\n{table}"

    def _compared(self) -> str:
        """Between two models, by the cases that both have (plan, 8.4)."""
        results = {model: _results(runs) for model, runs in self._of("baseline").items()}
        rows = []
        for one, other in combinations(results, 2):
            changes = differences(results[one], results[other])
            if len(changes) < len(self._frozen.development):
                continue
            gained = mean(changes.values()) or Fraction()
            signs = Counter((change > 0) - (change < 0) for change in changes.values())
            rows.append(
                (
                    f"`{one}` → `{other}`",
                    f"{float(gained) * 100:+.0f} pontos",
                    *(signs[sign] for sign in (1, -1, 0)),
                    _decimal(float(sign_flip(changes.values())), 2),
                )
            )
        if not rows:
            return ""
        head = ("De → para", "Diferença", "Casos melhores", "Piores", "Iguais", "p")
        note = "Uma diferença que não aparece não prova que os modelos são iguais (plano, 8.4)."
        return f"## Comparações\n\n{_table(head, rows)}\n\n{note}"

    def _failures(self) -> str:
        found: Counter[tuple[str, ...]] = Counter()
        cases: dict[tuple[str, ...], set[str]] = {}
        for run in self.runs:
            if run.end["success"] is not False or _is_step(run) or run.key.set == "smoke":
                continue
            end = run.end
            failure = (
                *(f"`{run.model}`", _mode(run), SITUATIONS[end["situation"]]),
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
        for model, runs in self._of("baseline").items():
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
                            *(f"`{model}`", agent, total["steps"], total["timedOut"]),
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
        for model, runs in self._of("controlled", steps=True).items():
            for agent, about in _by_agent(runs).items():
                graded = [run.end["success"] for run in about if run.end["success"] is not None]
                rate, interval = NOTHING, NOTHING
                if graded:
                    low, high = wilson(Fraction(sum(graded), len(graded)), len(graded))
                    rate = f"{sum(graded)} de {len(graded)}"
                    interval = f"{_percent(low)} a {_percent(high)}"
                rows.append(
                    (f"`{model}`", agent, len(about), rate, interval, _graded(agent, about))
                )
        if not rows:
            return ""
        head = ("Modelo", "Agente", "Casos", "Certos", "95%", "Outras medidas")
        return f"## Casos de um passo, linha controlada\n\n{_table(head, rows)}"

    def _scope(self) -> str:
        rows = []
        for name in ("baseline", "controlled"):
            for model, runs in self._of(name, steps=False).items():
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
                        *(f"`{model}`", _mode(runs[0])),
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
            if run.key.configuration in seen or not calls:
                continue
            seen.add(run.key.configuration)
            rows += _in_force(run, calls[0])
        if not rows:
            return ""
        head = ("Modelo", "Linha", "Parâmetro", "Pedido pelo Java", "Enviado", "Em vigor")
        return f"## Parâmetros\n\n{_table(head, rows)}"

    def _times(self) -> str:
        """By processor, because the time of one does not hold for another."""
        rows = []
        groups: dict[tuple[str, str, str], list[Run]] = {}
        for run in self.runs:
            if not _is_step(run) and "seconds" in run.end and run.key.set != "smoke":
                where = str(run.facts["machine"]["processor"])
                groups.setdefault((run.model, _mode(run), where), []).append(run)
        for (model, mode, where), runs in groups.items():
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
                    *(f"`{model}`", mode, where, len(runs), _summary_of(totals), most),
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
            (attempt.state, "; ".join(attempt.causes))
            for key, attempt in self._executions.all()
            if key.evaluation == self._evaluation and attempt.state != "concluded"
        )
        if not found:
            return "## Sem resultado\n\nNenhuma tentativa foi interrompida ou anulada."
        names = {"interrupted": "interrompida", "invalid": "inválida", "void": "anulada"}
        rows = [(names.get(state, state), why, times) for (state, why), times in found.items()]
        return f"## Sem resultado\n\n{_table(('Tentativa', 'Causa', 'Vezes'), rows)}"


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


def _in_force(run: Run, call: Mapping[str, Any]) -> Iterable[Row]:
    inference, model = run.facts["inference"], run.facts["model"]
    options = call.get("options") or {}
    name, line = f"`{run.model}`", _mode(run)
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
