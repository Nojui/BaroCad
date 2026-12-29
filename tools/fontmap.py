"""Build searchable PDF width and glyph tables for the embedded NanumGothic TTF."""
from fontTools.ttLib import TTFont
from pathlib import Path
import struct
assets=Path(__file__).resolve().parents[1]/"assets"
f=TTFont(assets/'NanumGothic-Regular.ttf')
data=bytearray(0x40000)
for cp,glyph in f.getBestCmap().items():
    if 0<cp<0x10000:
        struct.pack_into('>H',data,cp*2,f.getGlyphID(glyph))
        width=round(f["hmtx"][glyph][0]*1000/f["head"].unitsPerEm)
        struct.pack_into('>H',data,0x20000+cp*2,width)
(assets/"NanumMap.bin").write_bytes(data)
h=f["head"]
print(f['name'].getDebugName(6),h.unitsPerEm,h.xMin,h.yMin,h.xMax,h.yMax,f['hhea'].ascent,f['hhea'].descent)
