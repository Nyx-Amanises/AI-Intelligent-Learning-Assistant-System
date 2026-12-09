"""Render a hosted book's first page at cover-thumbnail resolution."""
from pathlib import Path
import subprocess
import tempfile

from PIL import Image


def render_first_page(pdf_path: Path, destination: Path):
    with tempfile.TemporaryDirectory() as temporary:
        prefix = Path(temporary) / 'cover'
        subprocess.run(['pdftoppm', '-f', '1', '-l', '1', '-singlefile', '-scale-to', '800',
                        '-png', str(pdf_path), str(prefix)], check=True)
        with Image.open(prefix.with_suffix('.png')) as page:
            page.convert('RGB').save(destination, 'WEBP', quality=87, method=6)
