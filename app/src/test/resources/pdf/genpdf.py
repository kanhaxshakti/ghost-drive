#!/usr/bin/env python3
"""Synthetic PDF fixture generator (no deps). Non-linearized by construction.
Usage: genpdf.py OUT PAGES [--image-kb N]  - page size 595x842 (A4) or tall manga strip with --strip."""
import sys, zlib, struct

def make_pdf(path, pages, image_kb=0, strip=False):
    w, h = (595, 842) if not strip else (800, 12000)
    objs = []  # (num, body bytes)
    # 1 catalog, 2 pages tree, then per page: page obj + content obj (+ image obj)
    kids = []
    nxt = 3
    entries = []
    for i in range(pages):
        pnum, cnum = nxt, nxt + 1; nxt += 2
        img = None
        if image_kb:
            inum = nxt; nxt += 1
            # compressible-but-large RGB image
            raw = (bytes((x * 7 + i) % 256 for x in range(4096))) * (image_kb * 1024 // 4096 + 1)
            raw = raw[:image_kb * 1024]
            comp = zlib.compress(raw, 1)
            img = (inum, comp, image_kb * 1024 // 3)  # width approx
        entries.append((pnum, cnum, img))
        kids.append(f"{pnum} 0 R")
    objs.append((1, b"<< /Type /Catalog /Pages 2 0 R >>"))
    objs.append((2, f"<< /Type /Pages /Count {pages} /MediaBox [0 0 {w} {h}] /Kids [{' '.join(kids)}] >>".encode()))
    for i, (pnum, cnum, img) in enumerate(entries):
        xobjs = ""
        if img:
            inum, comp, iw = img
            ih = max(1, (image_kb * 1024) // max(1, iw) // 3)
            objs.append((inum, b"<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode /Length %d >>\nstream\n" % (iw, ih, len(comp)) + comp + b"\nendstream"))
            xobjs = f" /XObject << /Im{inum} {inum} 0 R >>"
        content = f"0.1 0.4 0.9 rg 40 {h-80} 200 60 re f /F1 24 Tf 60 {h-140} Td (Page {i+1}) Tj".encode()
        if img:
            content += f"\nq {w-80} 0 0 {h-300} 40 40 cm /Im{img[0]} Do Q".encode()
        objs.append((cnum, b"<< /Length %d >>\nstream\n" % len(content) + content + b"\nendstream"))
        objs.append((pnum, f"<< /Type /Page /Parent 2 0 R {mb} /Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >>{xobjs} >> /Contents {cnum} 0 R >>".encode()))
    out = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = {}
    for num, body in objs:
        offsets[num] = len(out)
        out += f"{num} 0 obj\n".encode() + body + b"\nendobj\n"
    xref = len(out)
    size = max(offsets) + 1
    out += f"xref\n0 {size}\n".encode() + b"0000000000 65535 f \n"
    for n in range(1, size):
        out += f"{offsets.get(n, 0):010d} 00000 n \n".encode()
    out += f"trailer\n<< /Size {size} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode()
    open(path, "wb").write(bytes(out))
    print(path, len(out), "bytes,", pages, "pages")

if __name__ == "__main__":
    out, pages = sys.argv[1], int(sys.argv[2])
    kb = 0; strip = "--strip" in sys.argv; mb = "" if "--inherit-box" in sys.argv else "/MediaBox [0 0 %d %d]" % (w, h)
    if "--image-kb" in sys.argv: kb = int(sys.argv[sys.argv.index("--image-kb") + 1])
    make_pdf(out, pages, kb, strip)
