"""Pack the scattered page dictionaries of hosted PDFs into a small incremental PDF update.

Run with PyMuPDF (fitz) from the repository root. Original book.pdf files are NEVER modified.
The frontend reader maps offsets in reading/page-index.bin after the last byte of book.pdf so
PDF.js receives the trailer, catalog, /Pages tree, and every /Page dictionary in one parallel
request instead of dozens of scattered HTTP Range round-trips.
"""
from io import BytesIO
from itertools import groupby
import json
from pathlib import Path
import re

import fitz


FRONTEND = Path(__file__).resolve().parents[2] / 'frontend'
CHUNK_SIZE = 256 * 1024
FLAT_KIDS_THRESHOLD = 128

REF_RE = re.compile(r'(\d+)\s+(\d+)\s+R')
KIDS_RE = re.compile(r'/Kids\s*\[([^\]]*)\]', re.S)


def fingerprint(data: bytes) -> int:
    result = 2166136261
    for byte in data:
        result = ((result ^ byte) * 16777619) & 0xFFFFFFFF
    return result


def collect_page_tree_refs(doc: fitz.Document, xref: int, gen: int, visited: set[int]) -> tuple[list[tuple[int, int]], int]:
    if xref in visited or xref <= 0 or xref >= doc.xref_length():
        return [], 0
    visited.add(xref)
    obj = doc.xref_object(xref, compressed=False)
    refs: list[tuple[int, int]] = [(xref, gen)]
    max_kids = 0
    if '/Type /Pages' in obj or '/Type/Pages' in obj or '/Kids' in obj:
        match = KIDS_RE.search(obj)
        if match:
            kids = [(int(num), int(g)) for num, g in REF_RE.findall(match.group(1))]
            max_kids = len(kids)
            for child_xref, child_gen in kids:
                child_refs, child_max = collect_page_tree_refs(doc, child_xref, child_gen, visited)
                refs.extend(child_refs)
                if child_max > max_kids:
                    max_kids = child_max
    return refs, max_kids


def format_trailer_dict(doc: fitz.Document, prev_xref: int) -> bytes:
    lines = ['<<', f'/Size {doc.xref_length()}']
    for key in ('Root', 'Info', 'ID'):
        kind, value = doc.xref_get_key(-1, key)
        if kind != 'null' and value and value != 'null':
            lines.append(f'/{key} {value}')
    lines.append(f'/Prev {prev_xref}')
    lines.append('>>')
    return '\n'.join(lines).encode('latin1')


def build_index(path: Path, preserve_existing: bool = True) -> dict | None:
    length = path.stat().st_size
    if length <= CHUNK_SIZE:
        return None

    with path.open('rb') as stream:
        head = stream.read(CHUNK_SIZE)
        head_hash = fingerprint(head)
        stream.seek(max(0, length - 4096))
        tail_sample = stream.read()

    is_linearized = b'/Linearized' in head[:2048]
    startxref_matches = re.findall(rb'startxref\s+(\d+)\s+%%EOF', tail_sample)
    if not startxref_matches:
        return None
    prev_xref = int(startxref_matches[-1])

    destination = path.parent / 'reading' / 'page-index.bin'
    if preserve_existing and destination.exists():
        existing_bytes = destination.read_bytes()
        if existing_bytes:
            return {'length': length, 'headHash': head_hash, 'indexHash': fingerprint(existing_bytes)}

    doc = fitz.open(path)
    try:
        if doc.is_encrypted or doc.xref_get_key(-1, 'Encrypt')[0] != 'null':
            return None
        root_kind, root_val = doc.xref_get_key(-1, 'Root')
        root_match = REF_RE.match(root_val or '')
        if root_kind != 'xref' or not root_match:
            return None
        root_xref, root_gen = int(root_match.group(1)), int(root_match.group(2))

        pages_kind, pages_val = doc.xref_get_key(root_xref, 'Pages')
        pages_match = REF_RE.match(pages_val or '')
        if pages_kind != 'xref' or not pages_match:
            return None
        pages_xref, pages_gen = int(pages_match.group(1)), int(pages_match.group(2))

        visited: set[int] = set()
        nodes, max_kids = collect_page_tree_refs(doc, pages_xref, pages_gen, visited)
        if not nodes:
            return None

        # Already linearized PDFs with balanced page trees (<128 siblings) already open in one range request.
        if is_linearized and max_kids < FLAT_KIDS_THRESHOLD:
            return None

        # Include /Root catalog as well so PDF.js doesn't need an extra range request for the catalog.
        if root_xref not in visited:
            nodes.append((root_xref, root_gen))

        tail = BytesIO(b'\n')
        tail.seek(1)
        entries: list[tuple[int, int, int]] = []
        for xref, gen in sorted(nodes, key=lambda item: item[0]):
            obj_str = doc.xref_object(xref, compressed=False)
            if not obj_str:
                return None
            # Never emit stream objects into the dictionary-only incremental index.
            if doc.xref_is_stream(xref):
                return None
            obj_bytes = obj_str.encode('latin1')
            entries.append((xref, gen, length + tail.tell()))
            tail.write(f'{xref} {gen} obj\n'.encode('ascii'))
            tail.write(obj_bytes)
            tail.write(b'\nendobj\n')

        xref_offset = length + tail.tell()
        tail.write(b'xref\n')
        for _, group in groupby(enumerate(entries), key=lambda entry: entry[1][0] - entry[0]):
            rows = [entry for _, entry in group]
            tail.write(f'{rows[0][0]} {len(rows)}\n'.encode('ascii'))
            for _, generation, offset in rows:
                tail.write(f'{offset:010d} {generation:05d} n \n'.encode('ascii'))

        trailer_bytes = format_trailer_dict(doc, prev_xref)
        tail.write(b'trailer\n')
        tail.write(trailer_bytes)
        tail.write(f'\nstartxref\n{xref_offset}\n%%EOF\n'.encode('ascii'))
    finally:
        doc.close()

    data = tail.getvalue()
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(data)
    return {'length': length, 'headHash': head_hash, 'indexHash': fingerprint(data)}


if __name__ == '__main__':
    books: dict[str, dict] = {}
    built = 0
    preserved = 0
    skipped = 0
    errors: list[tuple[str, str]] = []
    for pdf in sorted((FRONTEND / 'public/open-books').glob('*/book.pdf')):
        dest = pdf.parent / 'reading' / 'page-index.bin'
        had_existing = dest.exists()
        try:
            index = build_index(pdf, preserve_existing=True)
            if index:
                books['/open-books/' + pdf.parent.name + '/book.pdf'] = index
                if had_existing:
                    preserved += 1
                else:
                    built += 1
            else:
                skipped += 1
        except Exception as exc:
            errors.append((pdf.parent.name, str(exc)))
    (FRONTEND / 'src/config/pdfPageIndexes.json').write_text(
        json.dumps(books, indent=2) + '\n', encoding='utf-8', newline='\n'
    )
    total_bytes = sum((FRONTEND / 'public' / k.lstrip('/')).parent.joinpath('reading/page-index.bin').stat().st_size for k in books)
    print(f'Indexed: {len(books)} (preserved={preserved}, newly_built={built}, skipped={skipped}, errors={len(errors)})')
    print(f'Total page-index.bin size: {total_bytes / 1024 / 1024:.2f} MB')
    for name, err in errors[:10]:
        print(f'  ERROR {name}: {err}')
