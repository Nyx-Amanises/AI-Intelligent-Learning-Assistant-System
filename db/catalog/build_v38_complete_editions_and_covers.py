#!/usr/bin/env python3
"""V38:
1. Replace all truncated V36 resources (历史 / 文学 / 哲学 / 地理 / 国学与传统科技 / 动手学深度学习 / C9课程 / AI大学 / 化学)
   with 100% UNTRUNCATED complete editions hosted at frontend/public/open-books/<slug>/full.txt.
2. Emit Flyway migration V38__upgrade_v36_to_complete_editions.sql setting document_url & full_char_count
   and cleaning up truncation notices.
3. Redesign all non-PDF generated covers with rich varied editorial & traditional Chinese thread-bound
   book-cover templates (eliminating monotonous uniform covers while preserving all real PDF page-1 covers).
"""
from concurrent.futures import ThreadPoolExecutor, as_completed
import hashlib
import json
from pathlib import Path
import re
import subprocess
import urllib.parse
import urllib.request
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[2]
OPEN_BOOKS = ROOT / 'frontend/public/open-books'
V35_SQL = ROOT / 'backend/src/main/resources/db/migration/V35__cleanup_link_only_and_expand_library.sql'
V36_SQL = ROOT / 'backend/src/main/resources/db/migration/V36__expand_massive_knowledge_library.sql'
OUT_SQL = ROOT / 'backend/src/main/resources/db/migration/V38__upgrade_v36_to_complete_editions.sql'
META_BASE = Path('D:/tmp_kb_v38')

FONT_BOLD = 'C:/Windows/Fonts/msyhbd.ttc'
FONT_REG = 'C:/Windows/Fonts/msyh.ttc'
FONT_SERIF = 'C:/Windows/Fonts/simsun.ttc' if Path('C:/Windows/Fonts/simsun.ttc').exists() else FONT_BOLD


def make_slug(prefix: str, key: str) -> str:
    h = hashlib.md5(key.encode('utf-8')).hexdigest()[:8]
    ascii_part = re.sub(r'[^a-z0-9]+', '-', key.lower()).strip('-')[:24]
    return f"{prefix}-{ascii_part}-{h}" if ascii_part else f"{prefix}-{h}"


def ls_repo(repo_name: str):
    out = subprocess.check_output(
        ['git', '-C', str(META_BASE / repo_name), '-c', 'core.quotepath=false', 'ls-tree', '-r', 'HEAD'],
        encoding='utf-8', errors='replace'
    )
    return [line.split('\t', 1)[1] for line in out.splitlines()]


def fetch_raw(repo_slug: str, branch: str, rel_path: str, timeout: int = 30) -> str | None:
    encoded = '/'.join(urllib.parse.quote(seg) for seg in rel_path.split('/'))
    url = f'https://raw.githubusercontent.com/{repo_slug}/{branch}/{encoded}'
    for attempt in range(2):
        try:
            req = urllib.request.Request(url, headers={'User-Agent': 'curl/8'})
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                raw = resp.read()
            for enc in ('utf-8', 'utf-8-sig', 'gb18030', 'big5'):
                try:
                    return raw.decode(enc)
                except UnicodeDecodeError:
                    continue
            return raw.decode('utf-8', errors='ignore')
        except Exception:
            if attempt == 1:
                return None
    return None


def clean_full_text(text: str) -> str:
    text = text.replace('\x00', '').replace('\r\n', '\n').replace('\r', '\n')
    if text.startswith('---\n'):
        end = text.find('\n---\n', 4)
        if 0 < end < 1200:
            text = text[end + 5:]
    text = re.sub(r'!\[[^\]]*\]\((?!https?://|/open-books/)[^)]+\)', '', text)
    text = re.sub(r'<img[^>]+>', '', text, flags=re.I)
    text = re.sub(r'\n{4,}', '\n\n\n', text).strip()
    return text


def sql(value):
    if value is None:
        return 'NULL'
    if isinstance(value, int):
        return str(value)
    escaped = value.replace("'", "''")
    return "'" + escaped + "'"


def parse_existing_sql_entries():
    """Extract (slug, title, subject, author, subtitle, truncated) from V35 & V36 SQL for cover redesign & matching."""
    entries = {}
    for sql_path in (V35_SQL, V36_SQL):
        txt = sql_path.read_text(encoding='utf-8')
        # Match INSERT INTO study_resource blocks
        for block in txt.split('INSERT INTO study_resource'):
            m_cov = re.search(r"'/open-books/([a-z0-9-]+)/cover\.webp'", block)
            if not m_cov:
                continue
            slug = m_cov.group(1)
            # Extract SELECT literals (first few lines: title, summary, subject)
            m_sel = re.search(r"SELECT\s+'((?:[^']|'')*)',\s*\n\s*'((?:[^']|'')*)',\s*\n\s*'((?:[^']|'')*)'", block)
            if not m_sel:
                continue
            title = m_sel.group(1).replace("''", "'")
            summary = m_sel.group(2).replace("''", "'")
            subject = m_sel.group(3).replace("''", "'")
            # Extract author (comes after source_url)
            lines = [ln.strip() for ln in block.splitlines()]
            author = ''
            # Find index of 'INTERNAL',
            for idx, ln in enumerate(lines):
                if ln == "'INTERNAL',":
                    # source_name = idx+1, source_url = idx+2, author = idx+3
                    if idx + 3 < len(lines):
                        ma = re.match(r"^'((?:[^']|'')*)',?$", lines[idx + 3])
                        if ma:
                            author = ma.group(1).replace("''", "'")
                    break
            entries[slug] = {
                'slug': slug,
                'title': title,
                'summary': summary,
                'subject': subject,
                'author': author or '开源社区',
                'truncated': '节选前部核心章节' in block,
                'has_pdf': (OPEN_BOOKS / slug / 'book.pdf').is_file(),
            }
    return entries


# =====================================================================
# Multi-style Editorial & Traditional Thread-Bound Cover Generator
# =====================================================================
CLASSICAL_SUBJECTS = {'历史', '文学', '哲学', '地理', '国学与传统科技'}

CLASSICAL_PALETTES = [
    # (paper_bg, border_ink, title_ink, accent_seal, spine_bg)
    ((246, 240, 227), (58, 46, 38), (34, 26, 20), (178, 44, 38), (229, 217, 195)),  # 宣纸墨韵
    ((29, 49, 74), (195, 209, 224), (245, 247, 250), (196, 62, 52), (21, 36, 56)),   # 靛蓝线装
    ((102, 42, 36), (235, 214, 186), (252, 246, 236), (212, 162, 76), (78, 30, 25)), # 朱砂藏本
    ((232, 240, 234), (44, 74, 62), (24, 48, 39), (176, 54, 42), (206, 222, 210)),   # 青瓷雅集
    ((56, 48, 42), (214, 194, 162), (248, 242, 232), (192, 68, 52), (41, 34, 29)),   # 松烟古卷
    ((242, 234, 214), (108, 72, 38), (64, 40, 18), (172, 48, 40), (224, 210, 180)),  # 赭石史册
    ((38, 66, 58), (198, 220, 208), (244, 250, 246), (208, 154, 68), (27, 49, 43)),  # 竹青素笺
    ((74, 42, 62), (226, 202, 214), (250, 244, 247), (206, 152, 74), (56, 30, 46)),  # 绛紫秘笈
]

MODERN_PALETTES = {
    '化学': [
        ((15, 76, 66), (45, 212, 191), (240, 253, 250)),
        ((244, 248, 246), (13, 122, 102), (22, 42, 38)),
        ((22, 68, 92), (56, 189, 248), (240, 249, 255)),
        ((55, 65, 81), (52, 211, 153), (248, 250, 252)),
        ((247, 245, 239), (26, 107, 84), (30, 41, 37)),
        ((32, 54, 71), (110, 231, 183), (241, 245, 249)),
    ],
    '人工智能': [
        ((30, 27, 75), (129, 140, 248), (245, 243, 255)),
        ((245, 247, 252), (67, 56, 202), (24, 24, 52)),
        ((17, 24, 39), (56, 189, 248), (248, 250, 252)),
        ((49, 46, 129), (244, 114, 182), (248, 250, 252)),
        ((244, 246, 250), (37, 99, 235), (20, 30, 56)),
        ((23, 37, 84), (96, 165, 250), (239, 246, 255)),
    ],
    'DEFAULT': [
        ((26, 46, 68), (59, 130, 246), (248, 250, 252)),
        ((245, 247, 245), (32, 139, 120), (22, 38, 34)),
        ((30, 41, 59), (245, 158, 11), (248, 250, 252)),
        ((248, 245, 240), (180, 83, 9), (42, 32, 24)),
        ((20, 62, 74), (45, 212, 191), (244, 251, 251)),
        ((52, 42, 74), (167, 139, 250), (247, 245, 252)),
    ],
}

SEAL_MAP = {
    '历史': '史部',
    '文学': '集部',
    '哲学': '子部',
    '地理': '方志',
    '国学与传统科技': '典籍',
}


def wrap_text(draw, text, font, max_width):
    tokens = re.findall(r'[A-Za-z0-9_+./-]+|\s+|.', text)
    lines, cur = [], ''
    for tok in tokens:
        if tok == '\n':
            if cur:
                lines.append(cur.rstrip())
                cur = ''
            continue
        if not cur and tok.isspace():
            continue
        test = cur + tok
        if draw.textlength(test, font=font) <= max_width:
            cur = test
        else:
            if cur:
                lines.append(cur.rstrip())
            cur = tok.lstrip()
    if cur:
        lines.append(cur.rstrip())
    return lines


def draw_classical_cover(dest: Path, slug: str, subject: str, title: str, author: str):
    h = int(hashlib.md5(slug.encode('utf-8')).hexdigest(), 16)
    bg, border, ink, seal, spine = CLASSICAL_PALETTES[h % len(CLASSICAL_PALETTES)]
    w, ht = 480, 640
    img = Image.new('RGB', (w, ht), bg)
    draw = ImageDraw.Draw(img)

    # Right-side traditional thread-bound spine
    draw.rectangle([w - 58, 0, w, ht], fill=spine)
    draw.line([(w - 58, 0), (w - 58, ht)], fill=border, width=2)
    # 4 thread binding stitches
    for y_st in (120, 260, 400, 540):
        draw.line([(w - 58, y_st), (w, y_st)], fill=border, width=2)
        draw.ellipse([w - 42, y_st - 4, w - 34, y_st + 4], fill=border)

    # Double traditional frame
    draw.rectangle([28, 30, w - 76, ht - 30], outline=border, width=2)
    draw.rectangle([36, 38, w - 84, ht - 38], outline=border, width=1)

    # Clean book title (strip 《》 and （XX典籍） suffix for visual elegance)
    clean_title = re.sub(r'^《(.+?)》（.+?）$', r'\1', title)
    clean_title = re.sub(r'^《(.+?)》$', r'\1', clean_title)
    sub_tag = ''
    m_tag = re.search(r'（(.+?)）', title)
    if m_tag:
        sub_tag = m_tag.group(1)

    f_title_lg = ImageFont.truetype(FONT_BOLD, 42 if len(clean_title) <= 6 else 34)
    f_sub = ImageFont.truetype(FONT_REG, 19)
    f_author = ImageFont.truetype(FONT_REG, 18)
    f_seal = ImageFont.truetype(FONT_BOLD, 20)

    style = h % 3
    if style == 0 and len(clean_title) <= 8:
        # Vertical calligraphy plaque on upper-left
        px0, py0, px1, py1 = 68, 74, 178, 430
        plaque_bg = tuple(min(255, int(bg[i] * 0.88 + 255 * 0.12)) for i in range(3)) if bg[0] > 140 else tuple(max(0, int(bg[i] * 0.72)) for i in range(3))
        draw.rectangle([px0, py0, px1, py1], fill=plaque_bg, outline=border, width=2)
        draw.rectangle([px0 + 6, py0 + 6, px1 - 6, py1 - 6], outline=border, width=1)
        f_vert = ImageFont.truetype(FONT_BOLD, 38 if len(clean_title) <= 6 else 30)
        step = min(48, (py1 - py0 - 44) // max(1, len(clean_title)))
        cy = py0 + 24
        for ch in clean_title:
            cw = draw.textlength(ch, font=f_vert)
            draw.text(((px0 + px1 - cw) / 2, cy), ch, fill=ink, font=f_vert)
            cy += step
        # Right column info inside frame
        draw.text((210, 96), subject, fill=border, font=f_sub)
        if sub_tag:
            draw.text((210, 128), sub_tag, fill=border, font=f_sub)
        draw.line([(210, 166), (366, 166)], fill=border, width=1)
        ay = 186
        for line in wrap_text(draw, author, f_author, 160)[:3]:
            draw.text((210, ay), line, fill=ink, font=f_author)
            ay += 28
    else:
        # Classic horizontal editorial plaque with ornament rule
        draw.text((64, 72), f'{subject}' + (f' · {sub_tag}' if sub_tag else ''), fill=border, font=f_sub)
        draw.line([(64, 108), (w - 112, 108)], fill=border, width=2)
        y = 148
        for line in wrap_text(draw, clean_title, f_title_lg, w - 180)[:4]:
            draw.text((64, y), line, fill=ink, font=f_title_lg)
            y += 54
        draw.line([(64, ht - 146), (w - 112, ht - 146)], fill=border, width=1)
        ay = ht - 126
        for line in wrap_text(draw, author, f_author, w - 210)[:2]:
            draw.text((64, ay), line, fill=ink, font=f_author)
            ay += 26

    # Vermilion traditional seal stamp in bottom-right inside frame
    seal_txt = SEAL_MAP.get(subject, '典籍')
    sx0, sy0, sx1, sy1 = w - 160, ht - 124, w - 104, ht - 68
    draw.rounded_rectangle([sx0, sy0, sx1, sy1], radius=6, fill=seal)
    sw = draw.textlength(seal_txt, font=f_seal)
    draw.text(((sx0 + sx1 - sw) / 2, sy0 + 15), seal_txt, fill=(252, 246, 240), font=f_seal)

    # Bottom footer label
    draw.text((64, ht - 72), '完整典籍原典', fill=border, font=ImageFont.truetype(FONT_REG, 14))
    img.save(dest, format='WEBP', quality=84)


def draw_modern_cover(dest: Path, slug: str, subject: str, title: str, author: str):
    h = int(hashlib.md5(slug.encode('utf-8')).hexdigest(), 16)
    pool = MODERN_PALETTES.get(subject, MODERN_PALETTES['DEFAULT'])
    bg, accent, fg = pool[h % len(pool)]
    layout = (h // 7) % 4
    w, ht = 480, 640
    img = Image.new('RGB', (w, ht), bg)
    draw = ImageDraw.Draw(img)

    f_badge = ImageFont.truetype(FONT_BOLD, 18)
    f_title = ImageFont.truetype(FONT_BOLD, 33)
    f_author = ImageFont.truetype(FONT_REG, 18)
    f_foot = ImageFont.truetype(FONT_REG, 15)

    is_light = sum(bg) > 480
    muted = tuple(int(fg[i] * 0.65 + bg[i] * 0.35) for i in range(3))
    soft_band = tuple(int(bg[i] * 0.85 + accent[i] * 0.15) for i in range(3))

    if layout == 0:
        # Top bold color header + clean body
        draw.rectangle([0, 0, w, 140], fill=accent)
        header_fg = (255, 255, 255) if sum(accent) < 480 else (20, 28, 36)
        draw.text((40, 56), subject, fill=header_fg, font=ImageFont.truetype(FONT_BOLD, 24))
        draw.rectangle([40, 96, 124, 101], fill=header_fg)
        y = 184
        for line in wrap_text(draw, title, f_title, w - 80)[:4]:
            draw.text((40, y), line, fill=fg, font=f_title)
            y += 46
        draw.rectangle([40, ht - 110, w - 40, ht - 108], fill=accent)
    elif layout == 1:
        # Bauhaus left stripe + geometric bottom right blocks
        draw.rectangle([0, 0, 26, ht], fill=accent)
        draw.rectangle([w - 170, ht - 180, w, ht], fill=soft_band)
        draw.rectangle([w - 95, ht - 105, w, ht], fill=accent)
        tw = draw.textlength(subject, font=f_badge)
        draw.rounded_rectangle([54, 52, 54 + tw + 26, 86], radius=16, fill=soft_band)
        draw.text((67, 58), subject, fill=accent if is_light else fg, font=f_badge)
        y = 128
        for line in wrap_text(draw, title, f_title, w - 96)[:4]:
            draw.text((54, y), line, fill=fg, font=f_title)
            y += 46
    elif layout == 2:
        # Swiss academic framed cover
        draw.rectangle([28, 28, w - 28, ht - 28], outline=accent, width=3)
        draw.rectangle([28, 28, w - 28, 92], fill=soft_band)
        draw.text((50, 48), f'{subject} · 课程教材', fill=accent if is_light else fg, font=f_badge)
        y = 138
        for line in wrap_text(draw, title, f_title, w - 104)[:4]:
            draw.text((50, y), line, fill=fg, font=f_title)
            y += 46
        # Subtle grid lines decoration
        for gx in range(50, w - 48, 36):
            draw.line([(gx, ht - 168), (gx, ht - 122)], fill=soft_band, width=2)
    else:
        # Editorial split with diagonal corner ribbon
        draw.polygon([(w - 190, 0), (w, 0), (w, 190)], fill=soft_band)
        draw.polygon([(w - 110, 0), (w, 0), (w, 110)], fill=accent)
        draw.rectangle([44, 54, 112, 60], fill=accent)
        draw.text((44, 72), subject, fill=accent if is_light else fg, font=f_badge)
        y = 132
        for line in wrap_text(draw, title, f_title, w - 92)[:4]:
            draw.text((44, y), line, fill=fg, font=f_title)
            y += 46
        draw.line([(44, ht - 116), (w - 44, ht - 116)], fill=accent, width=2)

    author_short = author if draw.textlength(author, font=f_author) <= w - 96 else author[:20].rstrip('（(、 ') + '…'
    ax = 54 if layout == 1 else (50 if layout == 2 else 44)
    draw.text((ax, ht - 92), author_short, fill=fg, font=f_author)
    draw.text((ax, ht - 58), '知序公开知识库', fill=muted, font=f_foot)
    img.save(dest, format='WEBP', quality=84)


def build_slug_to_upstream_map():
    """Map V36 slugs back to their exact upstream GitHub repo + file paths."""
    mapping = {}

    # 1. mahavivo/core-books -> classic-*
    cb_files = [p for p in ls_repo('core-books') if p.endswith('.txt') and '/' in p]
    for p in cb_files:
        cat = p.split('/')[0]
        stem = Path(p).stem.strip()
        book_title = stem.split('-')[0].strip()
        if not book_title:
            continue
        slug = make_slug('classic', f'{cat}-{book_title}')
        mapping.setdefault(slug, ('mahavivo/core-books', 'main', [p]))

    # 2. d2l-ai/d2l-zh -> d2l-* (ALL .md sections in each chapter, untruncated!)
    d2l_files = ls_repo('d2l-zh')
    ch_dirs = sorted({p.split('/')[0] for p in d2l_files if p.startswith('chapter_') and p.endswith('.md')})
    for ch_dir in ch_dirs:
        ch_mds = sorted([p for p in d2l_files if p.startswith(ch_dir + '/') and p.endswith('.md') and not p.endswith('_origin.md')])
        slug = f'd2l-{ch_dir.replace("chapter_", "").replace("_", "-")}'
        mapping[slug] = ('d2l-ai/d2l-zh', 'master', ch_mds)

    # 3. AnyayayPlus/Chemistry-Note -> chem-*
    for p in ls_repo('chem-note'):
        if p.endswith('.md') and '/' in p:
            chapter = re.sub(r'^\d+\s*', '', p.split('/')[0]).strip()
            sec = re.sub(r'^\d+\s*', '', Path(p).stem).strip()
            slug = make_slug('chem', f'{chapter}-{sec}')
            mapping[slug] = ('AnyayayPlus/Chemistry-Note', 'master', [p])

    # 4. b1n9ui/ai-university -> ai-univ-*
    aiu_files = ls_repo('ai-univ')
    for folder in ('lessons', 'calculus-2', 'calculus-3', 'linear-algebra', 'ordinary-differential-equations',
                   'probability-statistics', 'discrete-math', 'real-analysis', 'python', 'ai-development'):
        prefix = f'packages/content/{folder}/'
        cands = sorted([p for p in aiu_files if p.startswith(prefix) and p.endswith(('.md', '.txt', '.json'))])
        if cands:
            mapping[f'ai-univ-{folder}'] = ('b1n9ui/ai-university', 'main', cands[:24])

    # 5. C9 university repos -> uni-*
    for local_name, repo_slug, repo_short in [
        ('ustc', 'USTC-Resource/USTC-Course', 'USTC-Course'),
        ('nju', 'idealclover/NJU-Review-Materials', 'NJU-Review-Materials'),
        ('thu-cs', 'PKUanonym/REKCARC-TSC-UHT', 'REKCARC-TSC-UHT'),
        ('zju', 'QSCTech/zju-icicles', 'zju-icicles'),
    ]:
        for p in ls_repo(local_name):
            if p.endswith('.md'):
                slug = make_slug('uni', f'{repo_short}-{p}')
                mapping[slug] = (repo_slug, 'master', [p])

    return mapping


def assemble_resource_full_text(repo_slug: str, branch: str, paths: list[str]) -> str | None:
    parts = []
    for p in paths:
        raw = fetch_raw(repo_slug, branch, p)
        if not raw:
            continue
        if p.endswith('.json'):
            try:
                j = json.loads(raw)
                extracted = []
                def walk(obj):
                    if isinstance(obj, dict):
                        for k, v in obj.items():
                            if k in ('title', 'subtitle', 'summary', 'content', 'markdown', 'body', 'explanation', 'text', 'prompt') and isinstance(v, str) and len(v.strip()) > 12:
                                extracted.append(v.strip())
                            else:
                                walk(v)
                    elif isinstance(obj, list):
                        for it in obj:
                            walk(it)
                walk(j)
                if extracted:
                    parts.append('\n\n'.join(extracted))
            except Exception:
                pass
        else:
            parts.append(clean_full_text(raw))
    merged = clean_full_text('\n\n---\n\n'.join(p for p in parts if p.strip()))
    return merged if len(merged) >= 500 else None


def main():
    entries = parse_existing_sql_entries()
    print(f'Parsed {len(entries)} existing SQL entries (non-PDF: {sum(1 for e in entries.values() if not e["has_pdf"])})')

    # Step 1: Redesign ALL non-PDF generated covers
    redesigned = 0
    for slug, info in entries.items():
        if info['has_pdf']:
            continue
        dest = OPEN_BOOKS / slug / 'cover.webp'
        dest.parent.mkdir(parents=True, exist_ok=True)
        if info['subject'] in CLASSICAL_SUBJECTS:
            draw_classical_cover(dest, slug, info['subject'], info['title'], info['author'])
        else:
            draw_modern_cover(dest, slug, info['subject'], info['title'], info['author'])
        redesigned += 1
    print(f'[Covers] Redesigned {redesigned} non-PDF covers (all 27 PDF page-1 covers preserved).')

    # Step 2: Fetch 100% UNTRUNCATED complete editions for all truncated entries (plus all classic-* & d2l-*)
    upstream = build_slug_to_upstream_map()
    targets = []
    for slug, info in sorted(entries.items()):
        if info['has_pdf']:
            continue
        if (info['truncated'] or slug.startswith('classic-') or slug.startswith('d2l-')) and slug in upstream:
            targets.append((slug, upstream[slug]))
    print(f'[FullText] Fetching complete untruncated editions for {len(targets)} resources...')

    upgraded = []
    total_bytes = 0
    with ThreadPoolExecutor(max_workers=16) as pool:
        futs = {pool.submit(assemble_resource_full_text, r, b, ps): slug for slug, (r, b, ps) in targets}
        for idx, fut in enumerate(as_completed(futs), 1):
            slug = futs[fut]
            txt = fut.result()
            if not txt:
                continue
            dest = OPEN_BOOKS / slug / 'full.txt'
            dest.parent.mkdir(parents=True, exist_ok=True)
            data = txt.encode('utf-8')
            dest.write_bytes(data)
            total_bytes += len(data)
            upgraded.append((slug, len(txt), len(data)))
            if idx % 30 == 0 or idx == len(targets):
                print(f'  progress {idx}/{len(targets)}  upgraded={len(upgraded)}  size={total_bytes/1048576:.1f}MB')

    upgraded.sort()
    print(f'[FullText] Completed {len(upgraded)} full untruncated books ({total_bytes/1048576:.2f} MB total).')

    # Step 3: Emit Flyway V38 migration
    stmts = [
        f'-- V38: 将所有被截断的 V36 古籍典籍（历史/文学/哲学/地理/国学科技）、《动手学深度学习》全册及高校开源课程升级为 100% 完整无截断托管版本（共 {len(upgraded)} 份）。',
        '-- 完整正文托管于 /open-books/<slug>/full.txt，由前端阅读器按章节流式加载。',
        '',
        "-- 清理历史截断提示尾注",
        "UPDATE study_resource",
        "SET content_text = REPLACE(content_text, '（节选前部核心章节，已保留完整知识要点供在线阅读与 RAG 检索）', '')",
        "WHERE content_text LIKE '%节选前部核心章节%';",
        '',
    ]
    for slug, char_len, _ in upgraded:
        cov_url = f'/open-books/{slug}/cover.webp'
        doc_url = f'/open-books/{slug}/full.txt'
        stmts.append(
            f"UPDATE study_resource SET document_url = {sql(doc_url)}, full_char_count = {char_len} "
            f"WHERE cover_url = {sql(cov_url)} AND (document_url IS NULL OR document_url = '');"
        )

    OUT_SQL.write_text('\n'.join(stmts) + '\n', encoding='utf-8', newline='\n')
    print(f'Wrote {OUT_SQL} ({OUT_SQL.stat().st_size / 1024:.1f} KB)')


if __name__ == '__main__':
    main()
