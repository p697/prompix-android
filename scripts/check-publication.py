"""Check localized resources and Play assets without contacting a service."""
from collections import Counter
from pathlib import Path
import re
import struct
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
STORE = ROOT / "fastlane/metadata/android"


def strings(folder):
    result = {}
    for source in folder.glob("*.xml"):
        for node in ET.parse(source).getroot().findall("string"):
            if node.get("translatable") == "false":
                continue
            key = node.attrib["name"]
            if key in result:
                raise ValueError(f"Duplicate resource {key} in {source}")
            result[key] = "".join(node.itertext())
    return result


def formats(text):
    return Counter(re.findall(r"%(?:\d+\$)?[dsf]", text))


def check_strings():
    expected = strings(RES / "values")
    for language in ("de", "es", "fr", "ja", "ko", "pt-rBR", "zh-rCN", "zh-rTW"):
        actual = strings(RES / ("values-" + language))
        if expected.keys() != actual.keys():
            raise ValueError(f"{language} differs: {sorted(expected.keys() ^ actual.keys())}")
        for key, value in actual.items():
            if not value.strip() or formats(value) != formats(expected[key]):
                raise ValueError(f"{language}: invalid text or format parameters in {key}")


def check_listings():
    for listing in STORE.iterdir():
        for name, limit in (("title", 30), ("short_description", 80), ("full_description", 4000)):
            content = (listing / (name + ".txt")).read_text().strip()
            if not 0 < len(content) <= limit:
                raise ValueError(f"Invalid length for {listing.name}/{name}")
    for name, dimensions in (("icon", (512, 512)), ("featureGraphic", (1024, 500))):
        data = (STORE / "en-US/images" / (name + ".png")).read_bytes()
        if data[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", data[16:24]) != dimensions:
            raise ValueError(f"Unexpected Play image format or dimensions: {name}")


if __name__ == "__main__":
    check_strings()
    check_listings()
    print("All nine locales, store text limits and graphic dimensions passed.")
