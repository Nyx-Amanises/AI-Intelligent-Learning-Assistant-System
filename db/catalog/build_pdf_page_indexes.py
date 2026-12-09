"""Pack the scattered page dictionaries of large hosted PDFs into a small incremental PDF update.

Run with pypdf from the repository root. The original PDF is never modified.
The reader maps offsets in this append-only index after the last byte of the original.
"""
from io import BytesIO
from itertools import groupby
import json
from pathlib import Path
import re

from pypdf import PdfReader
from pypdf.generic import DictionaryObject, NameObject, NumberObject


FRONTEND = Path(__file__).resolve().parents[2] / 'frontend'
CHUNK_SIZE = 256 * 1024


def fingerprint(data):
    result = 2166136261
    for byte in data:
        result = ((result ^ byte) * 16777619) & 0xffffffff
    return result


def page_dictionaries(ref):
    node = ref.get_object()
    yield ref, node
    for child in node.get('/Kids', []):
        yield from page_dictionaries(child)


def build_index(path):
    reader = PdfReader(path)
    nodes = list(page_dictionaries(reader.root_object.raw_get('/Pages')))
    # PDF.js validates the last page on open. Hundreds of siblings in one node
    # force it to read page dictionaries scattered throughout the entire book.
    if max(len(node.get('/Kids', [])) for _, node in nodes) < 128:
        return None
    length = path.stat().st_size
    with path.open('rb') as stream:
        head_hash = fingerprint(stream.read(CHUNK_SIZE))
        stream.seek(-2048, 2)
        prev_xref = int(re.findall(rb'startxref\s+(\d+)\s+%%EOF', stream.read())[-1])
    tail = BytesIO(b'\n')
    tail.seek(1)
    entries = []
    for ref, node in sorted(nodes, key=lambda item: item[0].idnum):
        entries.append((ref.idnum, ref.generation, length + tail.tell()))
        tail.write(f'{ref.idnum} {ref.generation} obj\n'.encode('ascii'))
        node.write_to_stream(tail)
        tail.write(b'\nendobj\n')

    xref_offset = length + tail.tell()
    tail.write(b'xref\n')
    for _, group in groupby(enumerate(entries), key=lambda entry: entry[1][0] - entry[0]):
        rows = [entry for _, entry in group]
        tail.write(f'{rows[0][0]} {len(rows)}\n'.encode('ascii'))
        for _, generation, offset in rows:
            tail.write(f'{offset:010d} {generation:05d} n \n'.encode('ascii'))
    trailer = DictionaryObject()
    for key in ('/Size', '/Root', '/Info', '/ID'):
        if key in reader.trailer:
            trailer[NameObject(key)] = reader.trailer.raw_get(key)
    trailer[NameObject('/Prev')] = NumberObject(prev_xref)
    tail.write(b'trailer\n')
    trailer.write_to_stream(tail)
    tail.write(f'\nstartxref\n{xref_offset}\n%%EOF\n'.encode('ascii'))
    destination = path.parent / 'reading' / 'page-index.bin'
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_bytes(tail.getvalue())
    return {'length': length, 'headHash': head_hash, 'indexHash': fingerprint(tail.getvalue())}


if __name__ == '__main__':
    books = {}
    for pdf in sorted((FRONTEND / 'public/open-books').glob('*/book.pdf')):
        index = build_index(pdf)
        if index:
            books['/open-books/' + pdf.parent.name + '/book.pdf'] = index
    (FRONTEND / 'src/config/pdfPageIndexes.json').write_text(
        json.dumps(books, indent=2) + '\n', encoding='utf-8', newline='\n')
