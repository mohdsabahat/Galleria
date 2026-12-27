"""GeoNames cities500 -> one small file of towns for the app (data/PlaceNames.kt reads it).
usage: make_places.py <cities500.zip> <admin1CodesASCII.txt> <out.gz>
Both from https://download.geonames.org/export/dump/ (CC BY 4.0: name GeoNames in the app).

All numbers big-endian. "GPLC", version byte; u16 number of regions, each: country code (2 letters), u8 length, name;
u32 number of towns; u32[180 * 360 + 1] the first town of each 1 degree cell; u32[180 * 360 + 1] where its names start;
then one column after the other (they shrink better that way), towns in the order of the cells, largest first:
u16 lat, u16 lon (in 1/1000 degree from the south-west corner of the cell), u16 region,
u8 size (population = 1.1 ^ size, 0 = unknown), u8 kind (1 = part of a town), u8 length of the name; then all names."""
import gzip
import math
import struct
import sys
import zipfile

LEFT_OUT = {"PPLH", "PPLQ", "PPLW", "PPLCH"}  # gone or abandoned
MACRONS = set("\u0101\u0113\u012b\u014d\u016b\u0100\u0112\u012a\u014c\u016a\u1e0d\u1e25\u1e47\u1e5b\u1e63\u1e6d")
names = {}
for line in open(sys.argv[2], encoding="utf-8"):
    code, name = line.rstrip("\n").split("\t")[:2]
    names[code] = name

regions, cells = {}, [[] for _ in range(180 * 360)]
for line in zipfile.ZipFile(sys.argv[1]).read("cities500.txt").decode("utf-8").splitlines():
    r = line.split("\t")
    if r[7] in LEFT_OUT:
        continue
    lat, lon, people = float(r[4]), float(r[5]), int(r[14] or 0)
    row, col = min(int(lat + 90), 179), min(int(lon + 180), 359)
    region = regions.setdefault((r[8], names.get(f"{r[8]}.{r[10]}", "")), len(regions))
    size = min(255, round(math.log(people, 1.1))) if people > 0 else 0
    # "Ghaziabad", not "Ghāziābād"; but "Orléans" keeps its accent.
    name = (r[2] if set(r[1]) & MACRONS else r[1]).encode()[:255]
    cells[row * 360 + col].append((
        -people, name, min(999, int((lat + 90 - row) * 1000)), min(999, int((lon + 180 - col) * 1000)), region, size, int(r[7] == "PPLX")))

out = bytearray(b"GPLC\x01") + struct.pack(">H", len(regions))
for country, name in regions:
    b = name.encode()
    out += country.encode().ljust(2)[:2] + bytes([len(b)]) + b
towns, starts, name_starts, at = [], [], [], 0
for cell in cells:
    starts.append(len(towns))
    name_starts.append(at)
    for t in sorted(cell):
        towns.append(t)
        at += len(t[1])
starts.append(len(towns))
name_starts.append(at)
out += struct.pack(">I", len(towns)) + struct.pack(f">{len(starts)}I", *starts) + struct.pack(f">{len(starts)}I", *name_starts)
for column in (2, 3, 4):
    out += struct.pack(f">{len(towns)}H", *(t[column] for t in towns))
out += bytes(t[5] for t in towns) + bytes(t[6] for t in towns) + bytes(len(t[1]) for t in towns) + b"".join(t[1] for t in towns)
small = gzip.compress(bytes(out), 9, mtime=0)
open(sys.argv[3], "wb").write(small)
print(len(towns), "towns,", len(regions), "regions,", len(out), "bytes,", len(small), "to download")
