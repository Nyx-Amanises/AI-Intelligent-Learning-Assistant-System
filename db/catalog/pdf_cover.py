"""Render a hosted book's first page at cover-thumbnail resolution."""
from pathlib import Path
import shutil
import subprocess
import tempfile

from PIL import Image


def render_first_page(pdf_path: Path, destination: Path):
    if shutil.which('pdftoppm'):
        with tempfile.TemporaryDirectory() as temporary:
            prefix = Path(temporary) / 'cover'
            subprocess.run(['pdftoppm', '-f', '1', '-l', '1', '-singlefile', '-scale-to', '800',
                            '-png', str(pdf_path), str(prefix)], check=True)
            with Image.open(prefix.with_suffix('.png')) as page:
                page.convert('RGB').save(destination, 'WEBP', quality=87, method=6)
        return

    import pypdfium2 as pdfium
    doc = pdfium.PdfDocument(str(pdf_path))
    try:
        page = doc[0]
        width, height = page.get_size()
        scale = 800 / max(width, height)
        image = page.render(scale=scale).to_pil().convert('RGB')
        image.save(destination, 'WEBP', quality=87, method=6)
    finally:
        doc.close()
