"""Reads the files and the arguments, and prints what the other packages answer."""

import argparse
import sys
import tomllib
from datetime import date
from pathlib import Path

from horta_core.beds import InvalidBed, read_beds
from horta_core.watering import Rules, to_water, week
from horta_report.text import day_list, week_list


def main(arguments: list[str], root: Path) -> int:
    """Runs one command on the files of the folder; 2 when a file describes a wrong bed."""
    options = _parser().parse_args(arguments)
    settings = tomllib.loads((root / "config" / "horta.toml").read_text(encoding="utf-8"))
    rules = Rules(enough_rain_mm=settings["chuva"]["suficiente_mm"])
    try:
        beds = read_beds((root / "data" / "canteiros.json").read_text(encoding="utf-8"))
    except InvalidBed as error:
        print(f"data/canteiros.json: {error}", file=sys.stderr)
        return 2
    if options.command == "hoje":
        print(day_list(options.data, to_water(beds, options.data, options.chuva, rules)))
    else:
        print(week_list(week(beds, options.data, rules)))
    return 0


def run() -> None:
    """The installed command, which works on the current folder."""
    sys.exit(main(sys.argv[1:], Path.cwd()))


def _parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="horta", description="Rega da horta comunitária")
    commands = parser.add_subparsers(dest="command", required=True)
    today = commands.add_parser("hoje", help="os canteiros que precisam de água")
    today.add_argument("--chuva", type=float, default=0.0, metavar="MM", help="a chuva do dia")
    seven_days = commands.add_parser("semana", help="os próximos sete dias, sem chuva")
    for command in (today, seven_days):
        command.add_argument(
            "--data", type=date.fromisoformat, default=date.today(), metavar="AAAA-MM-DD"
        )
    return parser
