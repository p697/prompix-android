#!/usr/bin/env python3
"""Import reviewed human-readable AndroidX profile outputs from real startup and journey collections."""
from argparse import ArgumentParser
from pathlib import Path
import re

def merge(paths):
    flags = {}
    for path in paths:
        from_app = False
        for raw in path.read_text().splitlines():
            rule = raw.strip()
            if not rule or rule.startswith("#"):
                continue
            match = re.fullmatch(r"([HSP]*)(?:((?:\[)*L[^\s]+|(?:\[)+[ZBSCIJFD]))", rule)
            if not match or "Lai/prompix/android/perf/fixture/" in rule or "FixtureCatalogueTransportKt" in rule:
                raise ValueError(f"Invalid or fixture-only rule in {path}: {rule[:100]}")
            prefix, body = match.groups()
            from_app |= body.startswith("Lai/prompix/android/")
            flags.setdefault(body, set()).update(prefix)
        if not from_app:
            raise ValueError(f"{path} contains no Prompix classes")
    return "".join("".join(f for f in "HSP" if f in flags[body]) + body + "\n" for body in sorted(flags))

if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--journey-baseline", type=Path, required=True)
    parser.add_argument("--startup-profile", type=Path, required=True)
    args = parser.parse_args()
    if args.startup_profile.samefile(args.journey_baseline):
        parser.error("Provide both the startup and the journey collection outputs.")
    baseline = merge([args.startup_profile, args.journey_baseline])
    startup = merge([args.startup_profile])
    out = Path(__file__).resolve().parents[1] / "app/src/main/generated/baselineProfiles"
    out.mkdir(parents=True, exist_ok=True)
    for name, text in [("baseline-prof.txt", baseline), ("startup-prof.txt", startup)]:
        target = out / name
        target.write_text(text)
        print(f"{name}: {len(text.splitlines())} rules")
