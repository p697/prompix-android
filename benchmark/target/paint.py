"""Regenerate the original geometric PNG fixtures with the Python standard library."""
from pathlib import Path
import struct
import zlib

OUT = Path(__file__).parent / "assets" / "performance"
RATIOS = [.8, 1.5, 1, .67, 1.777, 1.25]

def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

def poster(index, width):
    height = round(width / RATIOS[index])
    palette = bytes(value for color in [(242,237,221), (33,38,42), (184,82,55),
        (76,106,109), (168,143,88), (112,95,110), (116,134,93)] for value in color)
    rows = bytearray()
    for y in range(height):
        rows.append(0)
        for x in range(width):
            oval = ((x/width-.43)**2/.09 + (y/height-.50)**2/.15) <= 1
            slash = .1 < x/width - .48*y/height < .24
            rows.append(1 if slash else 2 + index % 5 if oval else 0)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB",width,height,8,3,0,0,0)) +
        chunk(b"PLTE", palette) + chunk(b"IDAT",zlib.compress(rows,9)) + chunk(b"IEND", b""))

if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for index in range(len(RATIOS)):
        for name, width in [("thumb",480),("full",800)]:
            (OUT/f"{name}-{index}.png").write_bytes(poster(index,width))
