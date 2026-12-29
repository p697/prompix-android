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
    locales = {"ar", "de-DE", "en-IN", "en-US", "es-419", "es-ES", "es-US", "fr-CA", "fr-FR", "hi-IN", "id", "it-IT",
               "ja-JP", "ko-KR", "pt-BR", "pt-PT", "ru-RU", "th", "tr-TR", "vi", "zh-CN", "zh-HK", "zh-TW"}
    listings = sorted(folder for folder in STORE.iterdir() if folder.is_dir())
    actual = {folder.name for folder in listings}
    if actual != locales:
        raise ValueError(f"Unexpected Play listing locales: {sorted(actual ^ locales)}")
    for listing in listings:
        for name, limit in (("title", 30), ("short_description", 80), ("full_description", 4000)):
            content = (listing / (name + ".txt")).read_text().strip()
            if not 0 < len(content) <= limit:
                raise ValueError(f"Invalid length for {listing.name}/{name}")
    for name, dimensions in (("icon", (512, 512)), ("featureGraphic", (1024, 500))):
        data = (STORE / "en-US/images" / (name + ".png")).read_bytes()
        if data[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", data[16:24]) != dimensions:
            raise ValueError(f"Unexpected Play image format or dimensions: {name}")


def check_phone_screenshots():
    folder = STORE / "en-US/images/phoneScreenshots"
    files = sorted(f for f in folder.iterdir() if f.is_file())
    if not 4 <= len(files) <= 8:
        raise ValueError(f"Expected four to eight English phone screenshots, found {len(files)}")
    for file in files:
        with file.open("rb") as stream:
            header = stream.read(29)
        if (file.suffix != ".png" or header[:16] != bytes.fromhex("89504e470d0a1a0a0000000d49484452")
                or header[16:26] != struct.pack(">IIBB", 1080, 1920, 8, 2)):
            raise ValueError(f"Expected a 1080 × 1920 24-bit RGB PNG: {file.name}")


if __name__ == "__main__":
    check_strings()
    check_listings()
    check_phone_screenshots()
    print("All nine locales, store text limits, graphic dimensions and phone screenshots passed.")
