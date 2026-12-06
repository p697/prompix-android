"""Verify release bundle contents and native page alignment before Play upload."""
from argparse import ArgumentParser
from pathlib import Path
import struct
from zipfile import ZipFile


def load_alignments(data):
    if data[:4] != b"\x7fELF" or data[5] != 1:
        raise ValueError("Expected a little-endian Android ELF library")
    if data[4] == 2:
        offset = struct.unpack_from("<Q", data, 32)[0]
        size, count = struct.unpack_from("<HH", data, 54)
        header = struct.Struct("<IIQQQQQQ")
    elif data[4] == 1:
        offset = struct.unpack_from("<I", data, 28)[0]
        size, count = struct.unpack_from("<HH", data, 42)
        header = struct.Struct("<IIIIIIII")
    else:
        raise ValueError("Unknown ELF class")
    for index in range(count):
        fields = header.unpack_from(data, offset + index * size)
        if fields[0] == 1:  # PT_LOAD
            yield fields[-1]


def verify(path):
    with ZipFile(path) as bundle:
        names = bundle.namelist()
        for name in ("baseline.prof", "baseline.profm"):
            data = bundle.read("BUNDLE-METADATA/com.android.tools.build.profiles/" + name)
            if len(data) < 16:
                raise ValueError(f"Missing profile contents in {name}")
        if any("fixture" in name.lower() for name in names):
            raise ValueError("Test fixture found in release bundle")
        for name in names:
            if name.endswith(".so"):
                alignments = list(load_alignments(bundle.read(name)))
                if not alignments or min(alignments) < 16384:
                    raise ValueError(f"ELF alignment below 16 KB in {name}")
                print(f"{name}: {min(alignments)} byte alignment")
    print("Release profiles, fixture exclusion and native libraries verified.")


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("bundle", type=Path)
    verify(parser.parse_args().bundle)
