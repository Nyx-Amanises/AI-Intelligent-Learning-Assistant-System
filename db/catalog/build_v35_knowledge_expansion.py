#!/usr/bin/env python3
"""Generate covers, extract full PDF text, and emit Flyway V35 migration:
- Remove all LINK_ONLY / CATALOG_ONLY / link-only external stubs.
- Attach crisp covers to the 6 existing OpenStax textbooks.
- Seed 10 newly downloaded complete university/open-source PDF textbooks.
- Seed 12 richly written Chinese full-text structured textbooks & exam review guides.
"""
from pathlib import Path
import re
import subprocess
from PIL import Image, ImageDraw, ImageFont
from pypdf import PdfReader

ROOT = Path(__file__).resolve().parents[2]
OPEN_BOOKS = ROOT / 'frontend/public/open-books'
OUT_SQL = ROOT / 'backend/src/main/resources/db/migration/V35__cleanup_link_only_and_expand_library.sql'

FONT_BOLD = 'C:/Windows/Fonts/msyhbd.ttc'
FONT_REG = 'C:/Windows/Fonts/msyh.ttc'

# Curated editorial palettes per subject (bg_top, accent_band, badge_bg, text_dark)
PALETTES = {
    '操作系统': ((28, 49, 78), (59, 130, 246), (219, 234, 254), (248, 250, 252)),
    '计算机网络': ((15, 76, 92), (14, 165, 233), (224, 242, 254), (248, 250, 252)),
    '人工智能': ((49, 46, 129), (129, 140, 248), (224, 231, 255), (248, 250, 252)),
    '计算机': ((30, 41, 59), (56, 189, 248), (224, 242, 254), (248, 250, 252)),
    '数据库': ((20, 83, 45), (34, 197, 94), (220, 252, 231), (248, 250, 252)),
    '计算机组成原理': ((67, 56, 202), (99, 102, 241), (224, 231, 255), (248, 250, 252)),
    '软件工程': ((17, 94, 89), (20, 184, 166), (204, 251, 241), (248, 250, 252)),
    '离散数学': ((88, 28, 135), (168, 85, 247), (243, 232, 255), (248, 250, 252)),
    '高等数学': ((30, 58, 138), (96, 165, 250), (219, 234, 254), (248, 250, 252)),
    '信号与系统': ((124, 45, 18), (249, 115, 22), (255, 237, 213), (248, 250, 252)),
    '大学物理': ((12, 74, 110), (56, 189, 248), (224, 242, 254), (248, 250, 252)),
    '大学英语': ((127, 29, 29), (248, 113, 113), (254, 226, 226), (248, 250, 252)),
    '心理学': ((112, 26, 117), (217, 70, 239), (250, 232, 255), (248, 250, 252)),
    '经济学': ((113, 63, 18), (234, 179, 8), (254, 249, 195), (248, 250, 252)),
    '电子信息': ((51, 65, 85), (148, 163, 184), (241, 245, 249), (248, 250, 252)),
}


def wrap_text(draw, text, font, max_width):
    tokens = re.findall(r'[A-Za-z0-9_+./-]+|\s+|.', text)
    lines = []
    cur = ''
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


def generate_cover(dest: Path, subject: str, title: str, subtitle: str, author: str, tag: str = '完整教材'):
    dest.parent.mkdir(parents=True, exist_ok=True)
    w, h = 480, 640
    bg, accent, badge_bg, fg = PALETTES.get(subject, PALETTES['计算机'])
    img = Image.new('RGB', (w, h), bg)
    draw = ImageDraw.Draw(img)

    # Subtle modern editorial geometry (no muddy gradients)
    draw.rectangle([0, 0, 18, h], fill=accent)
    draw.rectangle([18, 0, w, 12], fill=accent)
    # Soft geometric circles in bottom-right corner
    c1 = tuple(min(255, int(bg[i] * 0.8 + accent[i] * 0.2)) for i in range(3))
    c2 = tuple(min(255, int(bg[i] * 0.68 + accent[i] * 0.32)) for i in range(3))
    draw.ellipse([260, 390, 560, 690], fill=c1)
    draw.ellipse([330, 460, 540, 670], fill=c2)
    draw.rectangle([48, 520, w - 42, 523], fill=accent)

    font_badge = ImageFont.truetype(FONT_BOLD, 19)
    font_title = ImageFont.truetype(FONT_BOLD, 34)
    font_sub = ImageFont.truetype(FONT_REG, 20)
    font_author = ImageFont.truetype(FONT_REG, 18)
    font_foot = ImageFont.truetype(FONT_REG, 15)

    # Subject pill
    pill_text = f'{subject} · {tag}'
    tw = draw.textlength(pill_text, font=font_badge)
    draw.rounded_rectangle([48, 52, 48 + tw + 28, 90], radius=18, fill=badge_bg)
    draw.text((62, 58), pill_text, fill=bg, font=font_badge)

    # Main title
    y = 134
    for line in wrap_text(draw, title, font_title, w - 92)[:4]:
        draw.text((48, y), line, fill=fg, font=font_title)
        y += 48

    # Subtitle
    y += 14
    sub_color = tuple(min(255, int(fg[i] * 0.82 + accent[i] * 0.18)) for i in range(3))
    for line in wrap_text(draw, subtitle, font_sub, w - 92)[:3]:
        draw.text((48, y), line, fill=sub_color, font=font_sub)
        y += 30

    # Author & footer
    author_text = author if draw.textlength(author, font=font_author) <= w - 92 else author[:24].rstrip('（(、 ') + '…'
    draw.text((48, 542), author_text, fill=fg, font=font_author)
    draw.text((48, 578), '知序 AI 智能学习知识库', fill=sub_color, font=font_foot)

    img.save(dest, format='WEBP', quality=88)


def sql(value):
    if value is None:
        return 'NULL'
    if isinstance(value, int):
        return str(value)
    marker = '__V35_BACKSLASH__'
    assert marker not in value
    escaped = value.replace('\\', marker).replace("'", "''")
    literal = "'" + escaped + "'"
    return f"REPLACE({literal}, '{marker}', CHAR(92))" if '\\' in value else literal


def extract_pdf(pdf_path: Path, max_chars: int = 450000):
    reader = PdfReader(str(pdf_path))
    page_count = len(reader.pages)
    txt = ''
    try:
        proc = subprocess.run(
            ['pdftotext', '-enc', 'UTF-8', str(pdf_path), '-'],
            capture_output=True, text=True, encoding='utf-8', errors='replace', timeout=60
        )
        if proc.returncode == 0 and len(proc.stdout.strip()) > 2000:
            txt = proc.stdout
    except Exception:
        pass
    if len(txt.strip()) <= 2000:
        parts = []
        for p in reader.pages:
            t = p.extract_text() or ''
            parts.append(t)
            if sum(len(x) for x in parts) > max_chars:
                break
        txt = '\n\f\n'.join(parts)
    # Clean null bytes & excessive whitespace
    txt = txt.replace('\x00', '').replace('\r\n', '\n').replace('\r', '\n')
    txt = re.sub(r'\n{4,}', '\n\n\n', txt).strip()
    if len(txt) > max_chars:
        txt = txt[:max_chars].rstrip() + '\n\n（正文过长，后续页码请直接在原版 PDF 中阅读）'
    return page_count, txt


# 1. Existing 6 OpenStax books needing crisp covers
EXISTING_OPENSTAX_COVERS = [
    ('university-physics-volume-1', '大学物理', '大学物理（第 1 卷）', '力学、振动、机械波与声学', 'Samuel J. Ling 等 · OpenStax', 'PDF 原版'),
    ('university-physics-volume-2', '大学物理', '大学物理（第 2 卷）', '热学、静电场、电路与电磁波', 'Samuel J. Ling 等 · OpenStax', 'PDF 原版'),
    ('university-physics-volume-3', '大学物理', '大学物理（第 3 卷）', '光学、相对论、量子与近代物理', 'Samuel J. Ling 等 · OpenStax', 'PDF 原版'),
    ('openstax-writing-guide', '大学英语', 'Writing Guide with Handbook', '大学英语写作与学术论文手册', 'Robinson / Jerskey · OpenStax', 'PDF 原版'),
    ('openstax-psychology-2e', '心理学', 'Psychology 2e（心理学）', '大学心理学导论完整教材第 2 版', 'Spielman / Jenkins · OpenStax', 'PDF 原版'),
    ('openstax-economics-3e', '经济学', 'Principles of Economics 3e', '大学经济学原理第 3 版完整教材', 'Greenlaw / Shapiro · OpenStax', 'PDF 原版'),
]

# 2. 10 Brand-New Downloaded Complete PDF Textbooks
NEW_PDF_BOOKS = [
    {
        'slug': 'xv6-riscv-os',
        'title': 'MIT 6.S081 操作系统：xv6-riscv 权威教材',
        'subtitle': 'Unix-like Teaching Operating System · RISC-V 版',
        'summary': '麻省理工学院经典操作系统课程 6.S081 官方配套教材，深入剖析进程隔离、页表虚拟内存、系统调用中断、并发锁、日志文件系统与调度器源码设计。',
        'subject': '操作系统',
        'knowledge_points': '操作系统接口,进程与线程,页表与虚拟内存,陷阱与系统调用,中断与设备驱动,锁与并发控制,进程调度,文件系统与日志',
        'difficulty_level': 3,
        'author': 'Russ Cox、Frans Kaashoek、Robert Morris（MIT PDOS）',
        'publisher': 'MIT PDOS 实验室',
        'source_name': 'MIT 6.S081 · pdos.csail.mit.edu',
        'source_url': 'https://pdos.csail.mit.edu/6.828/2024/xv6.html',
        'download_url': 'https://pdos.csail.mit.edu/6.828/2024/xv6/book-riscv-rev4.pdf',
        'language_code': 'en',
        'license_code': 'INTERNAL',
        'license_note': 'MIT 6.S081 开源教学操作系统教材（xv6-riscv Rev.4），完整收录原版 PDF 与全文索引，供课程学习与 RAG 检索使用。',
    },
    {
        'slug': 'think-os',
        'title': 'Think OS：操作系统简明导论',
        'subtitle': 'A Brief Introduction to Operating Systems',
        'summary': '从程序员视角通俗讲解编译链接、进程、虚拟内存、文件 I/O、缓存局部性、多线程同步与信号量，适合计算机专业快速建立操作系统底层直觉。',
        'subject': '操作系统',
        'knowledge_points': '编译与链接,进程管理,虚拟内存,文件与I/O,局部性与缓存,POSIX线程,互斥锁与条件变量,信号量',
        'difficulty_level': 2,
        'author': 'Allen B. Downey',
        'publisher': 'Green Tea Press',
        'source_name': 'Green Tea Press · Think OS',
        'source_url': 'https://greenteapress.com/wp/think-os/',
        'download_url': 'https://greenteapress.com/thinkos/thinkos.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'license_note': 'Allen B. Downey《Think OS》，CC BY-NC-SA 4.0，本站完整托管原版 PDF 与全文索引。',
    },
    {
        'slug': 'beej-network-programming',
        'title': "Beej's Guide：网络编程与 Socket 实战指南",
        'subtitle': 'Using Internet Sockets · TCP/UDP/IPv6',
        'summary': '全球最受好评的 Socket 网络编程经典指南，结合完整 C 示例讲解字节序、IPv4/IPv6、TCP/UDP 套接字、poll/select I/O 多路复用与数据序列化。',
        'subject': '计算机网络',
        'knowledge_points': 'Socket编程,TCP协议,UDP协议,IPv4与IPv6,字节序转换,系统调用,I/O多路复用,客户端与服务器模型',
        'difficulty_level': 2,
        'author': 'Brian "Beej Jorgensen" Hall',
        'publisher': 'Beej Open Guides',
        'source_name': 'Beej.us · Network Programming',
        'source_url': 'https://beej.us/guide/bgnet/',
        'download_url': 'https://beej.us/guide/bgnet/pdf/bgnet_a4_c_1.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'license_note': "Beej's Guide to Network Programming，开源完整 PDF，供计算机网络与 Socket 编程课程学习使用。",
    },
    {
        'slug': 'beej-c-programming',
        'title': "Beej's Guide：C 语言现代编程完全指南",
        'subtitle': 'C11 / C17 / C23 指针、内存与系统编程',
        'summary': '系统全面的现代 C 语言完整教材，覆盖指针运算、结构体、动态内存管理、文件流、多文件编译、位运算、预处理宏以及 C11 多线程与原子操作。',
        'subject': '计算机',
        'knowledge_points': 'C语言基础,指针与数组,动态内存管理,结构体与联合体,文件I/O,位运算,预处理器,多线程与原子操作',
        'difficulty_level': 2,
        'author': 'Brian "Beej Jorgensen" Hall',
        'publisher': 'Beej Open Guides',
        'source_name': 'Beej.us · C Programming',
        'source_url': 'https://beej.us/guide/bgc/',
        'download_url': 'https://beej.us/guide/bgc/pdf/bgc_a4_c_1.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'license_note': "Beej's Guide to C Programming，开源完整 PDF，供 C 语言与系统编程学习使用。",
    },
    {
        'slug': 'think-java-2e',
        'title': 'Think Java（第 2 版）：面向对象编程教材',
        'subtitle': 'How to Think Like a Computer Scientist',
        'summary': '经典大学计算机 Java 入门与进阶完整教材，系统讲解数据类型、方法递归、数组与字符串、类与对象、继承多态、集合与单元测试思维。',
        'subject': '计算机',
        'knowledge_points': 'Java语法基础,方法与递归,数组与字符串,面向对象设计,封装与继承,接口与多态,异常与调试,集合框架',
        'difficulty_level': 2,
        'author': 'Allen B. Downey、Chris Mayfield',
        'publisher': 'Green Tea Press',
        'source_name': 'Green Tea Press · Think Java 2e',
        'source_url': 'https://greenteapress.com/wp/think-java-2e/',
        'download_url': 'https://greenteapress.com/thinkjava7/thinkjava2.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'license_note': 'Allen B. Downey & Chris Mayfield《Think Java》第 2 版，完整原版 PDF 与全文索引。',
    },
    {
        'slug': 'cs229-machine-learning',
        'title': 'Stanford CS229：机器学习完整权威讲义',
        'subtitle': '吴恩达（Andrew Ng）斯坦福大学经典课程讲义',
        'summary': '斯坦福大学 CS229 完整官方课程讲义，严格推导线性回归、逻辑回归、广义线性模型、支持向量机、核方法、决策树集成、深度学习反向传播、EM 算法、PCA 与强化学习。',
        'subject': '人工智能',
        'knowledge_points': '监督学习,线性与逻辑回归,支持向量机SVM,核方法,偏差与方差,反向传播与神经网络,K-Means与EM算法,主成分分析PCA,强化学习MDP',
        'difficulty_level': 4,
        'author': 'Andrew Ng、Tengyu Ma（Stanford University）',
        'publisher': 'Stanford CS229',
        'source_name': 'Stanford University · CS229',
        'source_url': 'https://cs229.stanford.edu/',
        'download_url': 'https://cs229.stanford.edu/main_notes.pdf',
        'language_code': 'en',
        'license_code': 'INTERNAL',
        'license_note': 'Stanford CS229 官方公开机器学习讲义完整 PDF，供人工智能与机器学习课程深度学习与检索。',
    },
    {
        'slug': 'discrete-math-open-intro',
        'title': 'Discrete Mathematics：离散数学开放导论',
        'subtitle': 'An Open Introduction · 第 3 版完整教材',
        'summary': '广受欢迎的大学离散数学完整教材，涵盖计数与组合、二项式定理、递推数列、命题与谓词逻辑、数学归纳法证明、图论（平面图/着色/欧拉路径）与初等数论。',
        'subject': '离散数学',
        'knowledge_points': '排列组合与计数,集合与函数,命题逻辑与谓词逻辑,数学归纳法,递推关系,图论与树,欧拉与哈密顿路径,同余与数论基础',
        'difficulty_level': 2,
        'author': 'Oscar Levin',
        'publisher': 'University of Northern Colorado',
        'source_name': 'OpenMathBooks · Discrete Math',
        'source_url': 'https://discrete.openmathbooks.org/',
        'download_url': 'https://discrete.openmathbooks.org/pdfs/dmoi3-tablet.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-sa/4.0/',
        'license_note': 'Oscar Levin《Discrete Mathematics: An Open Introduction》第 3 版，CC BY-SA 4.0，完整原版 PDF。',
    },
    {
        'slug': 'notes-on-diffy-qs',
        'title': 'Notes on Diffy Qs：常微分方程与工程应用',
        'subtitle': 'Differential Equations for Engineers · 完整教材',
        'summary': '面向理工科学生的常微分方程完整教材，覆盖一阶与高阶线性微分方程、特征值方程组、傅里叶级数、偏微分方程（热传导/波动/拉普拉斯方程）、拉普拉斯变换与幂级数解法。',
        'subject': '高等数学',
        'knowledge_points': '一阶微分方程,高阶线性微分方程,微分方程组与相平面,傅里叶级数,偏微分方程,拉普拉斯变换,幂级数解法,非线性系统稳定性',
        'difficulty_level': 3,
        'author': 'Jiří Lebl',
        'publisher': 'Oklahoma State University',
        'source_name': 'Jirka.org · Diffy Qs',
        'source_url': 'https://www.jirka.org/diffyqs/',
        'download_url': 'https://www.jirka.org/diffyqs/diffyqs.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-sa/4.0/',
        'license_note': 'Jiří Lebl《Notes on Diffy Qs》，CC BY-SA 4.0，完整原版 PDF 与全文检索索引。',
    },
    {
        'slug': 'think-dsp',
        'title': 'Think DSP：数字信号处理（Python 实践）',
        'subtitle': 'Digital Signal Processing in Python · 完整教材',
        'summary': '以编程实验和频谱分析为主线讲解周期信号、谐波与混叠、非周期频谱、噪声谱密度、自相关、离散余弦变换 DCT、快速傅里叶变换 FFT 与数字滤波器设计。',
        'subject': '信号与系统',
        'knowledge_points': '周期信号与谐波,采样定理与混叠,频谱与时频分析,自相关函数,离散余弦变换DCT,离散傅里叶变换DFT,快速傅里叶变换FFT,卷积与数字滤波',
        'difficulty_level': 3,
        'author': 'Allen B. Downey',
        'publisher': 'Green Tea Press',
        'source_name': 'Green Tea Press · Think DSP',
        'source_url': 'https://greenteapress.com/wp/think-dsp/',
        'download_url': 'https://greenteapress.com/thinkdsp/thinkdsp.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'license_note': 'Allen B. Downey《Think DSP》，CC BY-NC-SA 4.0，完整原版 PDF。',
    },
    {
        'slug': 'think-complexity-2e',
        'title': 'Think Complexity：复杂性科学与图论算法',
        'subtitle': 'Complexity Science and Computational Modeling · 第 2 版',
        'summary': '结合 Python 网络科学案例深入探讨图论模型、小世界网络、无标度网络、元胞自动机、渗流模型、分形维数与基于主体的复杂系统仿真。',
        'subject': '计算机',
        'knowledge_points': '复杂系统建模,图论与网络科学,小世界网络,无标度网络,元胞自动机,分形与幂律分布,自组织临界性,计算复杂度',
        'difficulty_level': 3,
        'author': 'Allen B. Downey',
        'publisher': 'Green Tea Press',
        'source_name': 'Green Tea Press · Think Complexity 2e',
        'source_url': 'https://greenteapress.com/wp/think-complexity-2e/',
        'download_url': 'https://greenteapress.com/complexity2/thinkcomplexity2.pdf',
        'language_code': 'en',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'license_note': 'Allen B. Downey《Think Complexity》第 2 版，CC BY-NC-SA 4.0，完整原版 PDF。',
    },
]

# 3. 12 Rich Chinese Structured Full-Text Textbooks & Review Guides (covering core university & 408/CS/AI courses)
CHINESE_TEXTBOOKS = [
    {
        'slug': 'zh-operating-systems-guide',
        'title': '计算机操作系统核心精讲',
        'subtitle': '进程调度、同步死锁、虚拟内存与文件系统',
        'subject': '操作系统',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 90,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '进程与线程,CPU调度算法,进程同步与信号量,死锁检测与银行家算法,分页与分段存储,虚拟内存与页面置换,文件系统与inode,磁盘调度与I/O',
        'summary': '系统梳理大学《操作系统》与考研 408 核心章节，涵盖进程状态转换、调度算法对比、PV 信号量同步、银行家算法、虚拟分页与 LRU 置换、文件系统与磁盘调度。',
        'content': """# 计算机操作系统核心精讲

## 第一章 操作系统概述与中断机制
### 1.1 操作系统的核心特征
操作系统（Operating System, OS）是管理计算机硬件与软件资源的系统软件，其四大基本特征为：**并发（Concurrency）**、**共享（Sharing）**、**虚拟（Virtualization）**与**异步（Asynchronism）**。
- **并发与并行**：并发指宏观上多个程序在同一时间间隔内交替推进；并行指多个处理器在同一物理时刻同时执行多条指令。
- **用户态与内核态**：CPU 通过程序状态字（PSW）中的模式位区分特权级。访管指令（Trap/Syscall）、外部中断和异常是用户态切换至内核态的唯一合法入口。

### 1.2 系统调用与中断处理流程
当程序发起 `read()`、`fork()` 等系统调用时，CPU 触发陷入指令，硬件保存断点 PC 与 PSW，查询中断向量表跳转至内核中断服务程序（ISR），完成特权操作后执行中断返回指令恢复现场。

## 第二章 进程、线程与处理机调度
### 2.1 进程控制块（PCB）与状态转换
进程是资源分配的基本单位，由代码段、数据段与 **PCB** 组成。五态模型包括：创建态、就绪态、运行态、阻塞态与终止态。
- 运行 → 阻塞：主动等待 I/O 或申请资源失败；
- 阻塞 → 就绪：等待的 I/O 事件完成（注意：阻塞态绝不能直接跳回运行态）；
- 运行 → 就绪：时间片用完或被更高优先级进程抢占。

### 2.2 进程与线程的本质区别
线程是 **CPU 调度的基本单位**。同一进程内的多个线程共享地址空间、打开文件表和全局变量，但各自拥有独立的**线程 ID、程序计数器（PC）、寄存器集合和运行栈**，因此线程切换无需切换页表与刷新 TLB，开销远小于进程切换。

### 2.3 经典 CPU 调度算法对比
| 调度算法 | 是否抢占 | 优点 | 缺点 / 风险 |
| --- | --- | --- | --- |
| 先来先服务（FCFS） | 非抢占 | 实现简单、无饥饿 | 护航效应，对短作业不友好 |
| 短作业优先（SJF/SRTF） | 可选抢占 | 平均等待时间最优 | 长作业易饥饿，需预估运行时间 |
| 时间片轮转（RR） | 抢占 | 响应时间快，适合分时系统 | 时间片过小切换开销大，过大退化为 FCFS |
| 多级反馈队列（MLFQ） | 抢占 | 兼顾交互响应与批处理吞吐 | 参数调优复杂 |

## 第三章 进程同步、互斥与死锁
### 3.1 临界区互斥的四大准则
1. **空闲让进**：临界区空闲时允许一个请求进程立即进入；
2. **忙则等待**：已有进程在临界区内时，其他进程必须等待；
3. **有限等待**：保证请求进程在有限时间内进入，避免饥饿；
4. **让权等待**：无法进入临界区时应释放处理机（如阻塞而非忙等）。

### 3.2 经典 PV 同步问题（生产者-消费者）
设置三个信号量：`mutex = 1`（互斥访问缓冲区）、`empty = N`（空槽数）、`full = 0`（满槽数）。
- 生产者先 `P(empty)` 再 `P(mutex)`，放入数据后 `V(mutex)`、`V(full)`；
- 消费者先 `P(full)` 再 `P(mutex)`，取出数据后 `V(mutex)`、`V(empty)`。
- **高频易错点**：实现同步的 `P(empty)` / `P(full)` 必须写在互斥 `P(mutex)` 之前，否则缓冲区满/空时会持锁阻塞引发死锁！

### 3.3 死锁的四个必要条件与银行家算法
死锁产生的四个必要条件：**互斥条件、不剥夺条件、请求并保持条件、循环等待条件**。
- **死锁避免（银行家算法）**：在分配资源前模拟分配并执行安全性检测：若存在一个安全序列 `{P1, P2, ..., Pn}` 使所有进程都能依次获得所需最大资源并顺利释放，则系统处于安全状态，允许分配；否则拒绝本次请求。

## 第四章 内存管理与虚拟存储
### 4.1 分页存储与快表（TLB）
逻辑地址由页号 `P` 与页内偏移 `W` 组成。页表将逻辑页号映射为物理块号。
- 引入 **TLB（Translation Lookaside Buffer）** 后，若命中率为 `α`，访问 TLB 耗时 `t`，访问主存耗时 `T`，则有效访问时间 `EAT = α(t + T) + (1 - α)(t + 2T)`。
- **多级页表**：解决大地址空间下单级页表占用连续内存过大的问题（如 64 位 x86-64 采用四级页表）。

### 4.2 虚拟内存与页面置换算法
基于局部性原理（时间局部性与空间局部性），只将当前活跃页面调入主存，访问未调入页时触发缺页中断。
- **OPT（最佳置换）**：淘汰未来最长时间不再使用的页面，理论最优但不可实现，用作基准；
- **FIFO（先进先出）**：可能出现 **Belady 异常**（分配物理块增多反而缺页率升高）；
- **LRU（最近最久未使用）**：利用过去预测未来，性能接近 OPT，无 Belady 异常；
- **Clock（时钟/二次机会置换）**：通过访问位与修改位近似 LRU，硬件开销低。
- **抖动（Thrashing）**：频繁换页导致 CPU 大部分时间耗在磁盘 I/O 上，可通过**工作集模型**限制并发度来缓解。

## 第五章 文件系统与 I/O 管理
### 5.1 UNIX inode 混合索引结构
目录项仅存放「文件名 + inode 编号」，实现文件名与文件控制块分离（支持硬链接与软链接）。典型 inode 包含 10 个直接块指针、1 个一级间接块、1 个二级间接块与 1 个三级间接块，兼顾小文件快速访问与大文件容量扩展。

### 5.2 磁盘调度算法
磁盘访问时间 = 寻道时间 + 旋转延迟 + 传输时间，其中寻道时间占主导。常见调度算法包括 **FCFS、SSTF（最短寻道时间优先，可能饥饿）、SCAN（电梯算法）与 C-SCAN（循环扫描）**。
"""
    },
    {
        'slug': 'zh-computer-networks-guide',
        'title': '计算机网络自顶向下核心教程',
        'subtitle': 'TCP/IP 协议栈、路由转发、HTTP/3 与网络安全',
        'subject': '计算机网络',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 85,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': 'OSI与TCP/IP模型,HTTP/HTTPS与HTTP3,DNS解析,TCP三次握手与四次挥手,拥塞控制与流量控制,IP与子网划分CIDR,路由算法OSPF与BGP,ARP与以太网交换机',
        'summary': '以自顶向下主线精讲计算机网络五层体系结构，深度解析 HTTP/TLS、DNS、TCP 可靠传输与拥塞控制、IPv4/CIDR 子网划分、路由协议与链路层交换机制。',
        'content': """# 计算机网络自顶向下核心教程

## 第一章 体系结构与性能指标
### 1.1 五层协议体系结构
从上到下依次为：**应用层（HTTP/DNS/SMTP）→ 传输层（TCP/UDP）→ 网络层（IP/ICMP/OSPF）→ 数据链路层（Ethernet/PPP）→ 物理层**。
- 端到端总时延 = 发送时延（`L/R`）+ 传播时延（`d/v`）+ 处理时延 + 排队时延。
- **时延带宽积** = 传播时延 × 带宽，代表链路管道中最多可容纳的比特数。

## 第二章 应用层：HTTP、HTTPS 与 DNS
### 2.1 HTTP 演进：HTTP/1.1 → HTTP/2 → HTTP/3
- **HTTP/1.1**：引入持久连接（Keep-Alive）与管道化，但存在应用层队头阻塞。
- **HTTP/2**：二进制分帧、多路复用、头部压缩（HPACK）与服务端推送，但底层仍基于单条 TCP 连接，丢包会引发传输层队头阻塞。
- **HTTP/3**：基于 UDP 之上的 **QUIC** 协议，内置 TLS 1.3（0-RTT/1-RTT 建连）、独立流级无队头阻塞与连接迁移。

### 2.2 DNS 域名解析与 HTTPS/TLS 握手
DNS 采用分布式层次数据库（根域名服务器 → 顶级域 TLD → 权威域名服务器），本地 DNS 服务器通常采用递归查询，对外采用迭代查询并利用 TTL 缓存结果。
HTTPS 在 TCP 与 HTTP 之间增加 TLS 加密层：通过非对称加密（ECDHE 密钥交换 + X.509 数字证书验签）安全协商会话密钥，随后采用高效的对称加密（AES-GCM / ChaCha20-Poly1305）加密应用数据。

## 第三章 传输层：TCP 与 UDP 核心机制
### 3.1 TCP 三次握手与四次挥手
- **三次握手**：`SYN(seq=x)` → `SYN+ACK(seq=y, ack=x+1)` → `ACK(ack=y+1)`。核心目的：确认双方收发能力正常，并防止已失效的历史连接请求突然到达服务器造成资源浪费。
- **四次挥手**：`FIN` → `ACK` → `FIN` → `ACK`。由于 TCP 是全双工通信，被动关闭方收到 FIN 后可能还有未发完的数据，因此 ACK 与 FIN 分开发送。
- **TIME_WAIT 等待 2MSL 的原因**：1）确保最后一个 ACK 能到达对端，若丢失可重传；2）让本连接生命周期内产生的所有报文段从网络中彻底消逝，避免干扰后续新连接。

### 3.2 流量控制与拥塞控制
- **流量控制（端到端）**：通过接收窗口 `rwnd` 限制发送方发送速率，防止接收方缓冲区溢出。
- **拥塞控制（全局网络）**：维护拥塞窗口 `cwnd`，实际发送窗口取 `min(rwnd, cwnd)`：
  1. **慢开始（Slow Start）**：`cwnd` 从 1 MSS 起每 RTT 翻倍增长，直至达到慢开始门限 `ssthresh`；
  2. **拥塞避免**：`cwnd` 每 RTT 线性加 1；
  3. **超时重传**：判定网络严重拥塞，`ssthresh = cwnd / 2`，`cwnd` 重置为 1；
  4. **快重传与快恢复（3 个冗余 ACK）**：`ssthresh = cwnd / 2`，`cwnd = ssthresh`（NewReno），直接进入拥塞避免阶段。

## 第四章 网络层：IP、CIDR 与路由协议
### 4.1 无分类编址 CIDR 与最长前缀匹配
CIDR 用 `IP地址/前缀长度`（如 `192.168.10.0/24`）取代传统 A/B/C 类划分，极大缓解 IPv4 地址枯竭。路由器查转发表时遵循**最长前缀匹配原则**。

### 4.2 内部网关协议与外部网关协议
- **RIP**：基于距离向量（Bellman-Ford 算法），以跳数为度量（最大 15 跳），适合小型网络。
- **OSPF**：基于链路状态（Dijkstra 最短路径优先算法），洪泛 LSA 同步全网拓扑，收敛快、无环路。
- **BGP**：自治系统（AS）之间的路径向量协议，基于策略而非单纯最短跳数选择路由。

## 第五章 数据链路层：ARP、CSMA/CD 与交换机
- **ARP 协议**：在局域网内通过广播 ARP 请求、单播 ARP 响应，将已知的 IP 地址解析为对应的 MAC 物理地址。
- **以太网交换机**：工作在数据链路层，具备**自学习**（根据源 MAC 与入端口构建转发表）与**隔离冲突域**的能力；路由器则同时隔离冲突域与广播域。
"""
    },
    {
        'slug': 'zh-database-mysql-guide',
        'title': '数据库系统原理与 MySQL/InnoDB 实战指南',
        'subtitle': '关系代数、范式分解、B+树索引、MVCC 与事务锁',
        'subject': '数据库',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 85,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '关系代数与SQL,数据库范式1NF-BCNF,B+树索引与回表,事务ACID特性,事务隔离级别,MVCC多版本并发控制,Redo与Undo日志,锁机制与死锁排查',
        'summary': '打通《数据库系统概论》理论与 MySQL InnoDB 底层实现，精讲关系代数与范式分解、B+树聚簇索引优化、ACID 事务、Redo/Undo/Binlog 三大日志、MVCC 快照读与间隙锁。',
        'content': """# 数据库系统原理与 MySQL/InnoDB 实战指南

## 第一章 关系模型与范式设计
### 1.1 关系代数核心运算
关系代数包含五种基本运算：**选择（σ）**、**投影（π）**、**并（∪）**、**差（−）**、**笛卡尔积（×）**，以及由此派生的**自然连接（⋈）**、**除运算（÷）**。

### 1.2 函数依赖与范式演进
- **1NF（第一范式）**：所有属性都是不可再分的原子值；
- **2NF（第二范式）**：满足 1NF 且消除非主属性对候选码的**部分函数依赖**；
- **3NF（第三范式）**：满足 2NF 且消除非主属性对候选码的**传递函数依赖**；
- **BCNF**：每一个决定因素都包含候选码，彻底消除主属性对候选码的部分与传递依赖。
- **工程权衡**：OLTP 核心表通常设计到 3NF 保证一致性，报表/高频查询表可适度反范式冗余以减少 JOIN 开销。

## 第二章 B+树索引与 SQL 性能调优
### 2.1 为什么 InnoDB 选择 B+树而非红黑树或哈希表？
- **相比红黑树**：B+树是多路平衡查找树（单页 16KB 可存上千个键指针），千万级数据树高仅 3–4 层，极大减少磁盘随机 I/O；
- **相比哈希表**：B+树叶子节点通过双向链表有序相连，天然支持范围查询（`BETWEEN`、`>`、`<`）与 `ORDER BY` 排序；
- **相比 B 树**：B+树非叶子节点不存行数据，扇出更高、树更矮，查询效率更稳定。

### 2.2 聚簇索引、回表与最左前缀原则
InnoDB 主键索引即聚簇索引（叶子节点存完整数据行）；二级索引叶子节点存主键值，查询非索引列时需再查一次主键索引，称为**回表**。
- **覆盖索引**：查询列全部包含在二级索引中，无需回表（`EXPLAIN` 显示 `Using index`）。
- **联合索引 `(a, b, c)` 最左前缀原则**：条件必须从最左列开始连续匹配；遇到范围查询（`>` / `<`）后其右侧索引列无法继续用于索引查找。

## 第三章 事务 ACID、日志与 MVCC 机制
### 3.1 ACID 特性与三大日志协同
- **原子性（Atomicity）**：由 **Undo Log** 保证（事务回滚时反向恢复旧版本）；
- **持久性（Durability）**：由 **Redo Log** 配合 **WAL（Write-Ahead Logging，先写日志再刷盘）** 保证；
- **隔离性（Isolation）**：由 **锁机制 + MVCC** 共同保证；
- **一致性（Consistency）**：是最终目标，由前三者与业务约束共同达成。
- **两阶段提交（2PC）**：协调 Redo Log（InnoDB 引擎层）与 Binlog（Server 层）写入，保证主从复制与崩溃恢复数据一致。

### 3.2 四种隔离级别与并发异常
| 隔离级别 | 脏读 | 不可重复读 | 幻读 |
| --- | --- | --- | --- |
| Read Uncommitted | 可能 | 可能 | 可能 |
| Read Committed（RC） | 解决 | 可能 | 可能 |
| Repeatable Read（RR，MySQL默认） | 解决 | 解决 | 快照读解决，当前读靠临键锁解决 |
| Serializable | 解决 | 解决 | 解决 |

### 3.3 MVCC 多版本并发控制原理
InnoDB 每行记录包含隐藏字段 `trx_id`（最近修改事务 ID）与 `roll_pointer`（指向 Undo Log 历史版本链）。
- 查询时生成 **ReadView**（包含当前活跃事务列表 `m_ids`、最小活跃事务 `min_trx_id`、下一个分配事务 `max_trx_id`）。
- **RC 与 RR 的本质区别**：RC 在**每次 SELECT** 时重新生成 ReadView；RR 仅在**事务第一次 SELECT** 时生成 ReadView 并全程复用！
- **锁类型**：记录锁（Record Lock）、间隙锁（Gap Lock，防止范围插入幻读）、临键锁（Next-Key Lock = 记录锁 + 间隙锁，左开右闭区间）。
"""
    },
    {
        'slug': 'zh-computer-organization-guide',
        'title': '计算机组成原理精讲',
        'subtitle': '数据表示、指令系统、CPU 流水线与多级 Cache',
        'subject': '计算机组成原理',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 80,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '补码与定点数运算,IEEE754浮点数,存储层次与Cache映射,指令格式与寻址方式,CPU数据通路,五级指令流水线与冒险,总线与DMA传输',
        'summary': '紧扣大学《计算机组成原理》与 408 重点，清晰讲解补码溢出判定、IEEE 754 浮点编码、Cache 三种地址映射与写策略、五级流水线冒险消解及 DMA/中断 I/O。',
        'content': """# 计算机组成原理精讲

## 第一章 数据的机器级表示与运算
### 1.1 原码、反码与补码
计算机采用**补码**表示带符号整数，使减法可统一转为加法运算，且零的表示唯一。
- `n` 位补码表示范围：`[-2^(n-1), 2^(n-1) - 1]`（例如 8 位补码范围 `-128 ~ +127`）。
- **溢出判定方法**：1）双符号位法（变形补码）：两符号位 `01` 表示正溢出，`10` 表示负溢出；2）进位异或法：符号位进位 `Cs` 与最高数值位进位 `C1` 相异（`Cs ⊕ C1 = 1`）时溢出。

### 1.2 IEEE 754 浮点数标准
单精度 `float`（32 位）：1 位符号 `S` + 8 位阶码 `E`（偏置值 `127`）+ 23 位尾数 `M`（规格化数隐含前导 `1.`），值 = `(-1)^S × (1.M) × 2^(E-127)`。
双精度 `double`（64 位）：1 位符号 + 11 位阶码（偏置 `1023`）+ 52 位尾数。

## 第二章 存储系统与 Cache 映射
### 2.1 三级存储层次
寄存器 → 高速缓存（SRAM，速度极快）→ 主存（DRAM，需定时刷新）→ 辅存（SSD/HDD）。利用时间局部性与空间局部性兼顾速度、容量与成本。

### 2.2 Cache 地址映射方式对比
- **直接映射**：主存块只能放入固定 Cache 行（`行号 = 块号 mod Cache总行数`）。硬件最简、命中快，但冲突率高。
- **全相联映射**：主存块可放入任意空行。冲突率最低，但需并行比较全部标记（Tag），电路开销大。
- **组相联映射（k 路组相联）**：组间直接映射、组内全相联，是现代 CPU（L1/L2/L3 Cache）的主流方案。
- **写策略**：写直达（Write-Through，同时写 Cache 和主存）vs 写回法（Write-Back，仅修改 Cache 并置脏位，被替换时才写回主存）。

## 第三章 指令系统与 CPU 五级流水线
### 3.1 常见寻址方式
立即寻址、直接寻址、间接寻址、寄存器寻址、基址寻址（利于多道程序重定位）、变址寻址（利于数组遍历）、相对寻址（`PC + 偏移量`，支持位置无关代码与分支跳转）。

### 3.2 经典五级流水线与三大冒险
五级阶段：**IF（取指）→ ID（译码）→ EX（执行）→ MEM（访存）→ WB（写回）**。理想吞吐率为每周期完成 1 条指令。
1. **结构冒险**：硬件资源冲突（如指令和数据争用同一存储器）→ 采用哈佛架构分离指令 Cache 与数据 Cache。
2. **数据冒险**：RAW（写后读）真相关 → 采用**数据旁路（Forwarding/定向转发）**直接把 EX/MEM 结果送回 ALU 输入；Load-Use 冒险需插入 1 个气泡（Stall）或编译器重排指令。
3. **控制冒险**：条件分支导致下一条指令地址未知 → 采用**动态分支预测（2 位饱和计数器 / BTB）**与提前计算跳转目标。

## 第四章 总线与 I/O 方式
- **程序查询**：CPU 轮询状态位，效率最低；
- **程序中断**：设备就绪后发中断，适合低速字符设备；
- **DMA（直接存储器访问）**：DMA 控制器接管总线直接完成外设与主存的整块数据传送，仅在块传输前后向 CPU 申请一次初始化与结束中断，大幅解放 CPU。
"""
    },
    {
        'slug': 'zh-java-springboot3-guide',
        'title': 'Java 核心技术与 Spring Boot 3 工程实践教程',
        'subtitle': 'JVM 内存与 GC、并发编程、IoC/AOP 与 REST API 架构',
        'subject': '软件工程',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 90,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': 'Java集合与HashMap,JVM内存模型与垃圾回收,多线程与JUC线程池,Spring IoC与Bean生命周期,AOP动态代理,Spring Boot自动装配,MyBatis-Plus与事务管理,JWT鉴权与安全防护',
        'summary': '结合现代 Java 17+ 与 Spring Boot 3 实战，系统覆盖 HashMap 源码、JVM 运行时数据区与 G1 GC、JUC 并发工具、Spring IoC/AOP 原理、声明式事务与高可靠 Web 工程实践。',
        'content': """# Java 核心技术与 Spring Boot 3 工程实践教程

## 第一章 Java 核心集合与泛型
### 1.1 HashMap 底层实现（JDK 8+）
JDK 8 中 `HashMap` 采用 **数组 + 链表 + 红黑树** 结构：
- 当单个桶的链表长度 ≥ 8 且数组容量 ≥ 64 时转为红黑树（将最坏查找复杂度从 O(n) 降至 O(log n)）；节点数 ≤ 6 时退化回链表。
- 容量始终为 `2^n`，定位桶索引可用位运算 `(n - 1) & hash` 替代取模，且扩容时节点要么留在原位，要么迁移至 `原索引 + oldCap`。
- 高并发场景应使用 `ConcurrentHashMap`（CAS + 桶首节点 `synchronized` 细粒度锁）。

## 第二章 JVM 运行时数据区与垃圾回收
### 2.1 内存区域划分
- **线程私有**：程序计数器、虚拟机栈（局部变量表/操作数栈/栈帧）、本地方法栈；
- **线程共享**：**堆（Heap）**（存放对象实例，GC 主战场）与 **元空间（Metaspace）**（存放类元信息，使用本地内存）。

### 2.2 垃圾回收算法与 G1 收集器
对象存活判定采用 **可达性分析算法**（从 GC Roots 如栈帧局部变量、静态变量、常量池引用出发标记）。
- 常见收集策略：标记-清除（有碎片）、复制算法（新生代 Eden + From/To Survivor）、标记-整理（老年代）。
- **G1（Garbage-First）**：将堆划分为等大 Region，维护 Remembered Set 避免全堆扫描，按用户期望的最大停顿时间（`-XX:MaxGCPauseMillis`）优先回收价值最高的 Region。

## 第三章 Java 并发编程与线程池
### 3.1 volatile、synchronized 与 AQS
- `volatile` 保证可见性与禁止指令重排（内存屏障），但不保证复合操作原子性；
- `synchronized` 经历无锁 → 偏向锁 → 轻量级锁（CAS 自旋）→ 重量级锁的升级优化；
- **AQS（AbstractQueuedSynchronizer）** 是 `ReentrantLock`、`Semaphore`、`CountDownLatch` 的基石，内部通过 `volatile int state` 与 CLH 双向等待队列管理线程排队。

### 3.2 ThreadPoolExecutor 核心参数
7 大参数：`corePoolSize`、`maximumPoolSize`、`keepAliveTime`、`unit`、`workQueue`、`threadFactory`、`handler`（拒绝策略）。
**生产最佳实践**：避免使用 `Executors.newFixedThreadPool`（无界队列可能 OOM），应显式指定有界队列与业务命名线程工厂，如异步 AI 流式任务使用独立有界线程池隔离 Web 请求线程。

## 第四章 Spring Boot 3 核心原理与工程架构
### 4.1 IoC 容器与 Bean 生命周期
实例化（反射构造）→ 属性注入（`@Autowired` / 构造器注入，推荐构造器注入保证不可变性与易测性）→ `Aware` 回调 → `BeanPostProcessor.postProcessBeforeInitialization` → `@PostConstruct` / `afterPropertiesSet` → `postProcessAfterInitialization`（AOP 代理生成点）→ 就绪使用 → `@PreDestroy` 销毁。

### 4.2 声明式事务 `@Transactional` 常见失效陷阱
1. 方法非 `public`；
2. 同类内部自调用（绕过了 Spring AOP 代理对象）；
3. 默认仅对 `RuntimeException` 与 `Error` 回滚，检查型异常需显式声明 `rollbackFor = Exception.class`；
4. 异常在方法内被 `try-catch` 吞掉未重新抛出。

### 4.3 REST API 安全与工程规范
- 统一响应信封 `ApiResponse<T>` 与全局异常拦截器 `@RestControllerAdvice`；
- 参数校验（`@Valid` + Bean Validation）与接口限流；
- 无状态 JWT 认证配合 Token Version 实现登出/改密即刻失效；
- Flyway 版本化数据库迁移确保多环境表结构与测试严格一致。
"""
    },
    {
        'slug': 'zh-llm-rag-engineering-guide',
        'title': '大语言模型与 RAG 检索增强生成系统实战讲义',
        'subtitle': 'Transformer、向量检索、混合召回、Function Calling 与评测体系',
        'subject': '人工智能',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 95,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': 'Transformer与自注意力,文本分块策略,稠密向量与余弦相似度,BM25词法检索,混合检索与RRF融合,重排序Rerank,Function Calling与Agent编排,RAG评测指标HitRate与MRR',
        'summary': '聚焦大语言模型应用与 RAG 架构设计，详解文档解析分块、语义向量与 BM25 混合召回、引用溯源防幻觉、Function Calling Agent 编排以及 Recall/MRR/NDCG 离线评测方法。',
        'content': """# 大语言模型与 RAG 检索增强生成系统实战讲义

## 第一章 为什么需要 RAG（检索增强生成）？
大语言模型（LLM）存在三大固有局限：**知识截止时效性**、**私有领域知识缺失**以及**事实性幻觉（Hallucination）**。
**RAG（Retrieval-Augmented Generation）** 在推理前从外部知识库动态检索最相关的证据片段，与用户问题一同注入上下文，让模型“有据可依”地作答，并输出可点击核对的 `[1][2]` 原文出处。

## 第二章 文档解析、智能分块与向量化
### 2.1 文档分块（Chunking）设计原则
分块过长会引入噪声并挤占上下文窗口，过短则会割裂语义完整性。
- **结构感知切分**：优先按章节标题、自然段与句号边界切分，并保留 `10%~15%` 的相邻重叠窗口（Overlap）；
- **元数据保留**：为每个切片（Segment）记录所属资料 ID、页码 `pageNo`、章节标题 `sectionTitle` 与序号，支撑精准引用溯源。

### 2.2 稠密向量与余弦相似度
Embedding 模型将文本映射至高维语义空间（如 1024 或 1536 维向量）。两段语义相近但措辞不同的文本（如“死锁条件”与“进程互相等待资源”）在向量空间中夹角极小，其相似度以余弦相似度衡量：
`cos(u, v) = (u · v) / (||u|| · ||v||)`。

## 第三章 混合检索（Hybrid Search）与重排序
单一向量检索在面对精确专有名词、公式编号、代码标识符时容易召回漂移；单一关键词检索（BM25 / 倒排索引）则难以捕捉同义改写。
- **双路混合召回**：并行执行**语义向量检索**与**词法关键词检索**，通过归一化加权融合或 **RRF（Reciprocal Rank Fusion）** 合并排序：`score(d) = Σ 1 / (k + rank_i(d))`。
- **降级兜底设计**：当外部 Embedding 接口波动或不可用时，系统应平滑降级至词法检索，并在 UI 中如实提示检索模式，确保问答链路高可用。

## 第四章 Function Calling 与 Agent 智能体编排
### 4.1 从单轮问答到系统级 Agent
现代 AI 助手不再只是纯文本聊天框，而是通过 **Function Calling（工具调用）** 与业务系统深度融合：
1. 服务端向模型声明结构化 JSON Schema 工具集（如资料检索、错题分析、学习计划、每日打卡、`ask_user_clarification` 反问求证工具）；
2. 模型根据对话历史自主决定调用哪些工具或向用户发起多选求证；
3. 服务端在严格权限校验与安全边界下执行工具（禁止未授权的删除、改密、配置篡改等高危操作），将结构化结果返回前端渲染为 **Generative UI 交互卡片**。

## 第五章 RAG 系统离线评测指标体系
科学的检索对比实验通常对比「纯词法基线」与「语义/混合检索」，核心指标包括：
- **Hit@K（命中率）**：前 K 条召回片段中至少包含 1 条标准答案证据的样本比例；
- **Recall@K（召回率）**：前 K 条召回片段覆盖全部标注相关片段的比例；
- **MRR（平均倒数排名）**：衡量第一条正确答案排在多靠前的位置，`MRR = (1/N) Σ (1 / rank_i)`；
- **NDCG@K**：兼顾相关性分档与排序位置折损的综合排序质量指标。
"""
    },
    {
        'slug': 'zh-deep-learning-transformer-guide',
        'title': '深度学习核心原理：CNN、RNN 与 Transformer 精讲',
        'subtitle': '反向传播、优化器、残差网络与自注意力机制',
        'subject': '人工智能',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 3,
        'estimated_minutes': 85,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '前向传播与反向传播,激活函数与梯度消失,SGD与Adam优化器,批归一化与LayerNorm,卷积神经网络CNN与ResNet,循环神经网络LSTM,自注意力与Multi-Head Attention,位置编码与预训练微调',
        'summary': '系统讲解深度学习从多层感知机到现代 Transformer 大模型的核心数学直觉与架构演进，覆盖反向传播、正则化与归一化、ResNet、多头自注意力机制与 LoRA 微调。',
        'content': """# 深度学习核心原理：CNN、RNN 与 Transformer 精讲

## 第一章 神经网络基础与训练优化
### 1.1 反向传播与链式法则
神经网络训练的核心是通过前向传播计算损失函数 `L`，再利用微积分链式法则自输出层向输入层逐层求梯度 `∂L/∂W`，并按优化器规则更新参数。
- **梯度消失与激活函数**：Sigmoid 与 Tanh 在饱和区导数趋近于 0，深层网络易出现梯度消失。现代网络广泛采用 **ReLU**、**GELU** 与 **SwiGLU** 缓解饱和问题。

### 1.2 优化器与正则化技术
- **SGD + Momentum**：引入历史梯度指数滑动平均，加速鞍点逃逸并减少震荡；
- **Adam / AdamW**：结合一阶动量与二阶自适应学习率，AdamW 将权重衰减与梯度更新解耦，是 Transformer 训练的标准选择；
- **防过拟合手段**：Dropout、权重衰减（L2）、早停（Early Stopping）、数据增强与标签平滑（Label Smoothing）。

## 第二章 卷积神经网络（CNN）与残差连接
### 2.1 局部感受野与参数共享
卷积核在二维特征图上滑动提取边缘、纹理到高层语义特征，相比全连接层大幅减少参数量并赋予模型平移等变性。
### 2.2 ResNet 残差块为什么能训练上百层网络？
深层普通网络面临“退化问题”。ResNet 引入恒等跳跃连接 `y = F(x) + x`，使梯度反向传播时可通过 `+1` 支路无损直达浅层，彻底突破深度瓶颈。

## 第三章 Transformer 与多头自注意力机制
### 3.1 缩放点积注意力（Scaled Dot-Product Attention）
给定查询矩阵 `Q`、键矩阵 `K` 与值矩阵 `V`：
`Attention(Q, K, V) = softmax(Q · K^T / √d_k) · V`。
- **为什么除以 `√d_k`？** 当维度 `d_k` 较大时，点积方差线性增大，导致 Softmax 进入梯度极小的饱和区；缩放 `1/√d_k` 可保持方差为 1，稳定梯度流。
- **Multi-Head Attention**：将特征投影到多个子空间并行计算注意力，让模型同时捕捉句法依存、指代消解与语义主题等不同维度的关联。

### 3.2 位置编码与 Normalization 演进
- 自注意力本身对序列顺序不敏感，需注入位置信息：早期采用正弦余弦绝对位置编码，现代大语言模型普遍采用 **RoPE（旋转位置编码）** 具备更优的外推长度表现。
- Transformer 使用 **LayerNorm / RMSNorm**（对单样本特征维度归一化），且现代主流采用 Pre-LN 架构显著提升训练稳定性。

### 3.3 预训练与高效微调（PEFT / LoRA）
大语言模型经历「海量无监督自回归预训练 → 监督微调（SFT）→ 人类反馈对齐（RLHF / DPO）」三阶段。在显存受限场景下，**LoRA** 冻结原权重矩阵 `W`，仅训练低秩旁路矩阵 `ΔW = B · A`（秩 `r << d`），可将可训练参数压缩至 1% 以下而几乎不损效果。
"""
    },
    {
        'slug': 'zh-software-engineering-patterns',
        'title': '软件工程与面向对象设计模式精要',
        'subtitle': '需求工程、敏捷开发、UML 建模、SOLID 原则与设计模式',
        'subject': '软件工程',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 2,
        'estimated_minutes': 75,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '软件生命周期与敏捷开发,需求分析与用例图,UML类图与时序图,高内聚低耦合,SOLID设计原则,创建型结构型行为型设计模式,白盒与黑盒测试,持续集成CI/CD',
        'summary': '覆盖大学《软件工程》核心考点与毕设系统设计方法论：生命周期模型对比、UML 核心视图、SOLID 原则、10 种高频设计模式及等价类/路径覆盖测试策略。',
        'content': """# 软件工程与面向对象设计模式精要

## 第一章 软件过程模型与需求工程
### 1.1 经典开发模型对比
- **瀑布模型**：阶段清晰、文档完备，但难以适应中途需求变更；
- **增量/迭代模型**：分批交付可用版本，降低风险；
- **敏捷开发（Scrum）**：以 1–4 周 Sprint 短迭代推进，强调可工作软件、客户协作与响应变化。
### 1.2 需求分类与 UML 建模
需求分为**功能性需求**（系统要做什么）与**非功能性需求**（性能、并发、安全、可维护性、可用性）。
核心 UML 图：**用例图**（参与者与业务边界）、**类图**（静态结构与关联/组合/继承关系）、**时序图**（对象间按时间顺序的消息调用）与**状态图**。

## 第二章 面向对象设计原则（SOLID）
1. **单一职责原则（SRP）**：一个类只应有一个引起它变化的原因；
2. **开闭原则（OCP）**：对扩展开放，对修改关闭；
3. **里氏替换原则（LSP）**：子类必须能够无缝替换父类而不破坏程序正确性；
4. **接口隔离原则（ISP）**：将庞大臃肿接口拆分为精细专用接口；
5. **依赖倒置原则（DIP）**：高层模块不应依赖低层实现，双方都应依赖抽象接口。

## 第三章 高频设计模式实战速查
- **策略模式（Strategy）**：将算法族封装为独立策略类并可互换（如不同 AI 模型路由与检索策略）；
- **工厂方法 / 抽象工厂**：解耦对象创建与使用，便于扩展新类型；
- **代理模式（Proxy）**：在不修改目标类前提下增强权限校验、缓存、事务与日志（Spring AOP 核心）；
- **模板方法（Template Method）**：父类定义算法骨架，子类覆写特定步骤；
- **观察者模式（Observer）**：定义一对多事件通知机制，解耦发布者与订阅者；
- **责任链模式（Chain of Responsibility）**：将拦截校验串成链条逐级处理（如 Servlet Filter / 鉴权拦截器）。

## 第四章 软件测试与质量保障
### 4.1 黑盒测试与白盒测试
- **黑盒测试**：关注输入输出规格，常用方法为**等价类划分**、**边界值分析**（高频发现临界缺陷）与因果图/判定表；
- **白盒测试**：关注内部代码逻辑，覆盖强度由弱到强依次为：语句覆盖 < 判定（分支）覆盖 < 条件覆盖 < 判定-条件覆盖 < 条件组合覆盖 < 路径覆盖。
- **测试金字塔**：大量快速单元测试（JUnit / Vitest）为底座 + 适量接口集成测试 + 关键路径端到端测试，并接入 GitHub Actions CI 自动执行。
"""
    },
    {
        'slug': 'zh-discrete-math-essentials',
        'title': '离散数学核心精讲：数理逻辑、集合关系与图论',
        'subtitle': '命题推理、等价关系、偏序格、图论定理与群环域基础',
        'subject': '离散数学',
        'resource_kind': 'TEXTBOOK',
        'difficulty_level': 2,
        'estimated_minutes': 75,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '命题逻辑与真值表,主析取与主合取范式,谓词逻辑与量词推理,集合与二元关系,等价关系与划分,偏序关系与哈斯图,欧拉图与哈密顿图,树与最小生成树,代数系统与群',
        'summary': '针对计算机专业必修课《离散数学》，系统凝练数理逻辑、二元关系与闭包、偏序哈斯图、图论经典充要条件、平面图欧拉公式及群论基础，附典型证明思路。',
        'content': """# 离散数学核心精讲

## 第一章 命题逻辑与谓词逻辑
### 1.1 逻辑联结词与等值演算
五大联结词：`¬`（否定）、`∧`（合取）、`∨`（析取）、`→`（蕴含，`P → Q ⇔ ¬P ∨ Q`）、`↔`（等价）。
- **德摩根律**：`¬(P ∧ Q) ⇔ ¬P ∨ ¬Q`；`¬(P ∨ Q) ⇔ ¬P ∧ ¬Q`。
- **主析取范式（极小项之析取）与主合取范式（极大项之合取）**：任何命题公式的主范式唯一，可用于判定永真式、永假式与逻辑等价。

### 1.2 一阶谓词逻辑与量词否定
全称量词 `∀x P(x)` 与存在量词 `∃x P(x)` 满足量词否定等值式：
`¬(∀x P(x)) ⇔ ∃x ¬P(x)`；`¬(∃x P(x)) ⇔ ∀x ¬P(x)`。

## 第二章 集合、二元关系与偏序
### 2.1 二元关系的五大性质
设 `R` 是集合 `A` 上的二元关系：自反性、反自反性、对称性、反对称性、传递性。
- **等价关系**：同时满足**自反、对称、传递**。等价关系与集合的划分一一对应，商集 `A/R` 为全部等价类之集合。
- **偏序关系**：同时满足**自反、反对称、传递**，可用**哈斯图**直观表示；由此定义极小/极大元、最小/最大元、上界/下界与最小上界（上确界）。
- **关系闭包**：自反闭包 `r(R) = R ∪ I_A`，对称闭包 `s(R) = R ∪ R^(-1)`，传递闭包 `t(R)` 可用 **Warshall 算法**在 `O(n^3)` 内求解。

## 第三章 图论核心定理
### 3.1 握手定理与度数
任意无向图中，所有顶点的度数之和等于边数的 2 倍（`Σ deg(v) = 2|E|`），因此度数为奇数的顶点必有偶数个。

### 3.2 欧拉图与哈密顿图
- **欧拉回路（经过每条边恰好一次）**：无向连通图存在欧拉回路的充要条件是**所有顶点度数均为偶数**；存在欧拉通路的充要条件是恰有 0 个或 2 个奇度顶点。
- **哈密顿回路（经过每个顶点恰好一次）**：目前无简明充要条件；**Dirac 充分条件**：`n ≥ 3` 的简单无向图中，若每个顶点度数 `≥ n/2`，则必为哈密顿图。

### 3.3 平面图与树
- **欧拉公式**：连通平面图满足 `v - e + f = 2`（顶点数 − 边数 + 面数 = 2）；简单连通平面图满足 `e ≤ 3v - 6`。
- **树**：连通无环图，`n` 个顶点的树恰有 `n - 1` 条边，任意两点间存在唯一简单路径；二部图的充要条件是不含奇数长度回路。

## 第四章 代数系统与群论基础
设 `<G, *>` 满足封闭性、结合律、存在单位元 `e`、且每个元素均有逆元，则称其为**群（Group）**；若还满足交换律，称为阿贝尔群（交换群）。**拉格朗日定理**：有限群 `G` 的任意子群 `H` 的阶必整除 `G` 的阶（`|H| | |G|`）。
"""
    },
    {
        'slug': 'zh-dsa-408-exam-review',
        'title': '数据结构与算法 408 考研高频考点精解',
        'subtitle': '线性表、树与二叉树、图算法、B/B+树、排序与动态规划',
        'subject': '计算机',
        'resource_kind': 'REVIEW_PACK',
        'difficulty_level': 3,
        'estimated_minutes': 80,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '时间与空间复杂度,KMP字符串匹配,二叉树遍历与线索树,哈夫曼树与并查集,AVL与红黑树,Dijkstra与Floyd最短路径,拓扑排序与关键路径,八大排序算法稳定性对比',
        'summary': '浓缩计算机专业期末与考研 408 数据结构核心大题与选择题必考点：KMP next 数组、二叉树性质、红黑树插入调整、图最短路径与关键路径、八大排序时间空间与稳定性全景对比。',
        'content': """# 数据结构与算法 408 考研高频考点精解

## 第一章 线性表、栈队列与 KMP 算法
### 1.1 卡特兰数与出栈序列
`n` 个元素依次入栈，合法出栈序列总数为卡特兰数：`C(2n, n) / (n + 1)`。栈在表达式求值（中缀转后缀）、递归消除与括号匹配中应用广泛。
### 1.2 KMP 字符串匹配
核心在于利用模式串自身的**最长相等前后缀**构造 `next` 数组，失配时主串指针不回溯，将时间复杂度从朴素的 `O(mn)` 降至 `O(m + n)`。

## 第二章 树、二叉树、平衡树与红黑树
### 2.1 二叉树核心公式
- 非空二叉树叶子节点数 `n0 = n2 + 1`；
- 已知**中序 + 前序**或**中序 + 后序**或**中序 + 层序**可唯一确定一棵二叉树（仅前序 + 后序无法唯一确定！）。
- **哈夫曼树**：带权路径长度（WPL）最小的二叉树，用于最优前缀编码；`n` 个叶子的哈夫曼树共有 `2n - 1` 个节点。

### 2.2 AVL 树 vs 红黑树
- **AVL 树**：任意节点左右子树高度差绝对值 ≤ 1，查找极快但插入删除旋转频繁，适合读多写少；
- **红黑树五大性质**：根黑、叶黑（NIL）、不红红（红节点子节点必黑）、黑路同（任一节点到所有后代叶子的黑节点数相同）。红黑树最长路径不超过最短路径 2 倍，插入最多旋转 2 次、删除最多旋转 3 次，综合增删改查性能优异。

## 第三章 图论经典算法
- **最小生成树（MST）**：**Prim 算法**（加点法，适合稠密图 `O(V^2)`）与 **Kruskal 算法**（加边法 + 并查集，适合稀疏图 `O(E log E)`）；
- **单源最短路径**：**Dijkstra 算法**（贪心，要求边权非负，堆优化 `O(E log V)`）；存在负权边时改用 **Bellman-Ford / SPFA**；
- **全源最短路径**：**Floyd-Warshall 算法**（动态规划 `O(V^3)`，允许负权边但不能有负权环）；
- **AOV 网拓扑排序**（检测有向图是否有环）与 **AOE 网关键路径**（最早发生时间 `ve` 等于最迟发生时间 `vl` 的关键活动构成最长路径，决定工程最短工期）。

## 第四章 八大排序算法全景速查表
| 排序算法 | 平均时间 | 最坏时间 | 空间复杂度 | 稳定性 |
| --- | --- | --- | --- | --- |
| 直接插入排序 | O(n²) | O(n²) | O(1) | 稳定 |
| 希尔排序 | O(n^1.3) | O(n²) | O(1) | 不稳定 |
| 冒泡排序 | O(n²) | O(n²) | O(1) | 稳定 |
| 快速排序 | O(n log n) | O(n²) | O(log n) | 不稳定 |
| 简单选择排序 | O(n²) | O(n²) | O(1) | 不稳定 |
| 堆排序 | O(n log n) | O(n log n) | O(1) | 不稳定 |
| 二路归并排序 | O(n log n) | O(n log n) | O(n) | 稳定 |
| 基数排序 | O(d(n+r)) | O(d(n+r)) | O(r) | 稳定 |
"""
    },
    {
        'slug': 'zh-cet46-english-guide',
        'title': '大学英语四六级高频语法、翻译与写作高分指南',
        'subtitle': '长难句拆解、段落翻译技巧、议论文高分句型与阅读定位策略',
        'subject': '大学英语',
        'resource_kind': 'REVIEW_PACK',
        'difficulty_level': 2,
        'estimated_minutes': 65,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '长难句结构分析,定语从句与状语从句,非谓语动词,虚拟语气与倒装,仔细阅读同义替换,段落信息匹配技巧,中国文化高频翻译词库,议论文三段式高分模板',
        'summary': '面向大学英语四、六级考试的实战提分讲义，系统梳理核心语法与长难句拆分法、阅读定位与同义替换规律、中国特色文化段落翻译高分策略以及议论文写作万能框架。',
        'content': """# 大学英语四六级高频语法、翻译与写作高分指南

## 第一章 长难句三步拆解法
阅读与翻译失分往往源于长难句主干模糊。拆解步骤：
1. **找谓语定主干**：识别真正的时态谓语动词，剥离非谓语动词（`doing / done / to do`）；
2. **括修饰去枝叶**：用括号标出介词短语、定语从句（`which/that/who`）、同位语与插入语；
3. **理逻辑顺语序**：辨别并列连词（`and/but/yet`）与从属连词（`although/whereas/provided that`）的逻辑关系。

## 第二章 阅读理解核心提分技巧
### 2.1 仔细阅读（Careful Reading）黄金规律
- **题文同序**：题目顺序与文章段落推进顺序高度一致，先读题干划出专有名词、数字、年代与核心名词回原文定位；
- **正确选项特征**：高度依赖**同义替换**（词性转换、上下义替换、正话反说）与高度概括；
- **干扰项特征**：偷换概念、范围扩大/缩小、无中生有、过度绝对（出现 `always/never/only/exclusively` 需格外警惕）。

### 2.2 段落信息匹配（长篇阅读）
切忌通篇精读！先读 10 道题目划出 2–3 个不易被替换的定位词，再快速扫读各段首尾句及转折句（`however / nevertheless / in contrast`）完成匹配。

## 第三章 汉译英段落翻译高分策略
1. **无主句补主语**：中文常见无主句（如“越来越多地使用移动支付”），英文可转化为被动语态（`Mobile payment is increasingly adopted`）或用 `people / it / there be` 作主语；
2. **流水句分主从**：中文动词连用，英文须选定一个核心动作作主句谓语，其余动作降格为非谓语动词、介词短语或定语从句；
3. **中国文化与科技高频词汇**：高质量发展（`high-quality development`）、绿色低碳（`green and low-carbon`）、文化遗产（`cultural heritage`）、人工智能赋能（`empowered by artificial intelligence`）、乡村振兴（`rural revitalization`）。

## 第四章 议论文高分写作三段式框架
- **第一段（引出话题 + 明确立场）**：`With the rapid advancement of ..., an increasing number of people have come to realize the profound significance of ... From my perspective, ...`
- **第二段（双论点 + 因果/举例论证）**：用 `First and foremost / To begin with` 与 `Furthermore / What is equally noteworthy is that` 清晰分层，搭配定语从句与 `Not only does it ..., but it also ...` 倒装句提升句式丰富度。
- **第三段（总结重申 + 呼吁展望）**：`In conclusion / Taking all these factors into account, it is imperative that we ... Only by doing so can we ...`
"""
    },
    {
        'slug': 'zh-digital-circuit-embedded-guide',
        'title': '数字逻辑电路与嵌入式微机原理核心讲义',
        'subtitle': '卡诺图化简、触发器与时序逻辑、中断串口与 ADC/PWM',
        'subject': '电子信息',
        'resource_kind': 'COURSE_PACK',
        'difficulty_level': 2,
        'estimated_minutes': 70,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '逻辑代数与卡诺图化简,组合逻辑电路与译码器,触发器JK与D触发器,同步时序逻辑与状态机,单片机GPIO与中断系统,UART/SPI/I2C通信总线,定时器与PWM调制,ADC模数转换',
        'summary': '打通电子信息与计算机硬件基础，系统讲解布尔代数与卡诺图、组合/时序电路设计、有限状态机，以及嵌入式开发中 GPIO、外部中断、UART/SPI/I2C 总线与定时器 PWM 原理。',
        'content': """# 数字逻辑电路与嵌入式微机原理核心讲义

## 第一章 逻辑代数与组合逻辑电路
### 1.1 卡诺图化简法则
卡诺图利用格雷码排列使几何相邻的最小项逻辑上仅相差一个变量。化简原则：**画大不画小（圈内个数为 2^k）、画少不画多、每个 1 至少被圈一次、充分利用无关项（×）**。
### 1.2 常见组合逻辑器件
- **编码器 / 译码器**（如 3-8 译码器 74LS138，可用于地址片选与任意三变量逻辑函数实现）；
- **数据选择器（MUX）**、**全加器**与**超前进位加法器（CLA）**（消除串行进位延迟）。

## 第二章 触发器与时序逻辑电路
### 2.1 四大触发器特性方程
- **D 触发器**：`Q^(n+1) = D`（结构最简，构成寄存器与流水线寄存器的主力）；
- **JK 触发器**：`Q^(n+1) = J·Q' + K'·Q`（`J=K=1` 时翻转，功能最全）；
- **T 触发器**：`Q^(n+1) = T ⊕ Q`（常用于二分频与计数器）。
### 2.2 同步时序电路与有限状态机（FSM）
- **Moore 型状态机**：输出仅取决于当前状态；
- **Mealy 型状态机**：输出取决于当前状态与当前输入，状态数通常更少但对输入毛刺更敏感。

## 第三章 嵌入式外设与常用串行通信总线
### 3.1 UART、SPI 与 I2C 三大总线对比
| 总线协议 | 同步/异步 | 信号线 | 拓扑与特点 |
| --- | --- | --- | --- |
| UART | 异步 | TX、RX（2 线） | 点对点全双工，需约定波特率、数据位与停止位 |
| SPI | 同步 | SCLK、MOSI、MISO、CS（4 线） | 一主多从全双工，速率极高，片选线区分从机 |
| I2C | 同步 | SDA、SCL（2 线） | 开漏输出需上拉电阻，半双工，7/10 位从机地址寻址 |

### 3.2 定时器 PWM 与 ADC 采样
- **PWM（脉宽调制）**：通过配置自动重装寄存器（ARR）决定周期频率，比较寄存器（CCR）决定占空比，广泛用于电机调速与 LED 调光。
- **ADC（模数转换）**：经历采样、保持、量化与编码四步，采样频率须满足奈奎斯特采样定理 `f_s ≥ 2 f_max`；分辨率 `n` 位对应的量化步长为 `V_ref / (2^n - 1)`。
"""
    },
    {
        'slug': 'zh-linear-prob-exam-guide',
        'title': '线性代数与概率统计期末/考研高频题型精讲',
        'subtitle': '秩与方程组、相似对角化、二次型、随机变量分布与参数估计',
        'subject': '线性代数',
        'resource_kind': 'REVIEW_PACK',
        'difficulty_level': 2,
        'estimated_minutes': 80,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': '行列式计算技巧,矩阵的秩与初等变换,线性方程组通解结构,特征值与相似对角化,实对称矩阵正交对角化,二次型标准化与正定性,全概率与贝叶斯公式,常见分布期望方差,最大似然估计',
        'summary': '紧扣工科期末考与考研数学高频计算大题，浓缩线性代数六大核心模块与概率统计五大经典题型，附标准化解题模板与易错辨析。',
        'content': """# 线性代数与概率统计期末/考研高频题型精讲

## 上篇：线性代数高频核心题型

### 1. 矩阵的秩与线性方程组解的判定
对增广矩阵 `[A | b]` 施行初等行变换化为行阶梯形：
- 无解 ⇔ `r(A) < r(A | b)`；
- 唯一解 ⇔ `r(A) = r(A | b) = n`；
- 无穷多解 ⇔ `r(A) = r(A | b) = r < n`，基础解系包含 `n - r` 个线性无关解向量，通解 = 齐次通解 + 非齐次特解。

### 2. 特征值、特征向量与相似对角化
- 特征方程 `|λE - A| = 0`；核心性质：`Σ λ_i = tr(A)`（迹），`Π λ_i = |A|`（行列式）。
- `n` 阶矩阵 `A` 可相似对角化 ⇔ `A` 有 `n` 个线性无关的特征向量 ⇔ 每个 `k` 重特征值对应的几何重数 `n - r(λE - A) = k`。
- **实对称矩阵必可正交对角化**：不同特征值对应的特征向量天然正交，重特征值只需对同一特征空间做 **施密特正交化** 与单位化，即可拼出正交矩阵 `Q` 满足 `Q^T A Q = Λ`。

### 3. 二次型正定性的五大等价判定
实二次型 `f(x) = x^T A x` 正定 ⇔ 1）所有特征值全大于 0；2）正惯性指数 `p = n`；3）各阶**顺序主子式**全大于 0；4）存在可逆矩阵 `C` 使 `A = C^T C`；5）与单位矩阵合同。

---

## 下篇：概率论与数理统计高频核心题型

### 4. 全概率公式与贝叶斯公式
设 `B1, B2, ..., Bn` 为样本空间的完备事件组（两两互斥且并集为全集）：
- **全概率公式**（由因推果）：`P(A) = Σ P(B_i) P(A | B_i)`；
- **贝叶斯公式**（由果溯因）：`P(B_k | A) = P(B_k) P(A | B_k) / Σ P(B_i) P(A | B_i)`。

### 5. 六大常见分布的数字特征速查
| 分布 | 记号 | 期望 E(X) | 方差 D(X) |
| --- | --- | --- | --- |
| 二项分布 | B(n, p) | np | np(1-p) |
| 泊松分布 | P(λ) | λ | λ |
| 均匀分布 | U(a, b) | (a+b)/2 | (b-a)²/12 |
| 指数分布 | E(λ) | 1/λ | 1/λ² |
| 正态分布 | N(μ, σ²) | μ | σ² |
| 卡方分布 | χ²(n) | n | 2n |

### 6. 矩估计与最大似然估计（MLE）三步法
1. 写出样本联合概率分布（离散型）或联合概率密度（连续型）构成似然函数 `L(θ)`；
2. 两边取自然对数得 `ln L(θ)`（将连乘化为连加）；
3. 对未知参数求导并令导数为 0 解出极大值点 `θ̂`（若单调无驻点，直接取参数允许范围的边界极值点！）。
"""
    },
    {
        'slug': 'zh-git-linux-devops-guide',
        'title': 'Linux 命令行、Git 版本控制与 Docker 部署实战手册',
        'subtitle': 'Shell 文本处理、权限进程、Git 分支变基与容器化 CI/CD',
        'subject': '软件工程',
        'resource_kind': 'COURSE_PACK',
        'difficulty_level': 2,
        'estimated_minutes': 65,
        'author': '知序课程教研组',
        'publisher': '知序公开知识库',
        'knowledge_points': 'Linux文件系统与权限,Shell管道与grep/awk/sed,进程管理与systemd,SSH密钥与防火墙,Git提交分支与Rebase,冲突解决与回滚,Docker镜像与Compose,Nginx反向代理与HTTPS',
        'summary': '覆盖大学生课程项目、毕设上线与后端开发最常用的工程基础设施：Linux 常用命令、进程服务管理、Git 协作流、Docker 容器编排与 Nginx 反向代理 HTTPS 部署。',
        'content': """# Linux 命令行、Git 版本控制与 Docker 部署实战手册

## 第一章 Linux 核心操作与系统运维
### 1.1 文件权限与用户模型
`r=4, w=2, x=1`，例如 `chmod 755 script.sh` 表示所有者可读可写可执行，同组及其他用户可读可执行。
### 1.2 管道与文本处理三剑客
- `grep -rn "keyword" src/`：递归检索文本并输出行号；
- `sed -i 's/old/new/g' file`：流式替换编辑；
- `awk '{print $1, $4}' access.log`：按列切分统计日志。
### 1.3 进程、端口与服务排查
- `ss -tulpn` 查看监听端口；`ps aux | grep java` 定位进程；
- `journalctl -u my-app.service -n 100 -f` 实时追踪 systemd 后台服务日志；
- `df -h` 与 `free -h` 快速检查磁盘和内存水位。

## 第二章 Git 高效版本控制与协作规范
### 2.1 工作区、暂存区与版本库
- `git status` / `git diff` 核对修改；`git add` 放入暂存区；`git commit` 生成不可变快照；
- **Merge vs Rebase**：`git merge` 保留完整分叉历史；`git rebase` 将当前分支提交重放至目标分支顶端，保持线性整洁（注意：不要对已推送公共分支的历史提交做强制 rebase）。
- **安全撤销**：`git revert <commit>` 新增一条逆向提交撤销变更（适合已推送分支）；`git reset --soft HEAD~1` 仅撤销本地提交保留代码改动。

## 第三章 Docker 容器化与 Nginx 反向代理
### 3.1 多阶段构建 Dockerfile
在构建阶段使用 Maven / Node 镜像编译打包，在运行阶段切换至精简的 JRE Alpine / Nginx 镜像，可将最终镜像体积缩小 70% 以上并减少攻击面。
### 3.2 Nginx 反向代理与 SSE 流式配置要点
部署前后端分离 + AI 流式对话系统时，Nginx 代理 `/api/` 须配置：
- `proxy_http_version 1.1;`
- `proxy_buffering off;`（**关键！否则 SSE 逐字流式输出会被 Nginx 缓冲卡住**）
- `proxy_read_timeout 300s;`（避免大模型长推理超时断连）
- 前端 Vue History 路由配置 `try_files $uri $uri/ /index.html;` 防止刷新子路径出现 404。
"""
    },
]


def main():
    statements = [
        '-- V35: 清理仅提供外链的残缺条目，为全部教材补齐封面，并大幅扩充完整开源 PDF 教材与中文全栈课程资料库。',
        '-- 保留历史迁移不可变性；所有新增条目均幂等写入（WHERE NOT EXISTS）。',
        '',
        '-- 1. 清理所有仅提供外链/无正文/未登记全文授权的条目及其未导入收藏记录',
        'DELETE FROM study_resource_user',
        'WHERE material_id IS NULL',
        '  AND resource_id IN (',
        '    SELECT id FROM study_resource',
        "    WHERE resource_type = 'EXTERNAL'",
        "       OR license_code = 'LINK_ONLY'",
        "       OR access_mode = 'CATALOG_ONLY'",
        '       OR content_text IS NULL',
        "       OR license_note LIKE '%未登记全文再分发授权%'",
        "       OR license_note LIKE '%仅提供官方链接%'",
        "       OR license_note LIKE '%不镜像正文%'",
        '  );',
        '',
        'DELETE FROM study_resource',
        "WHERE resource_type = 'EXTERNAL'",
        "   OR license_code = 'LINK_ONLY'",
        "   OR access_mode = 'CATALOG_ONLY'",
        '   OR content_text IS NULL',
        "   OR license_note LIKE '%未登记全文再分发授权%'",
        "   OR license_note LIKE '%仅提供官方链接%'",
        "   OR license_note LIKE '%不镜像正文%';",
        '',
        '-- 2. 为已有的 6 本 OpenStax 完整 PDF 教材补齐统一高清封面',
    ]

    for slug, subject, title, subtitle, author, tag in EXISTING_OPENSTAX_COVERS:
        cover_path = OPEN_BOOKS / slug / 'cover.webp'
        generate_cover(cover_path, subject, title, subtitle, author, tag)
        doc_url = f'/open-books/{slug}/book.pdf'
        cov_url = f'/open-books/{slug}/cover.webp'
        statements.append(
            f"UPDATE study_resource SET cover_url = {sql(cov_url)} WHERE document_url = {sql(doc_url)} AND (cover_url IS NULL OR cover_url = '');"
        )

    statements.append('\n-- 3. 新增 10 本完整开源大学/经典 PDF 教材（含原版 PDF、高清封面与全文检索索引）')
    for book in NEW_PDF_BOOKS:
        slug = book['slug']
        folder = OPEN_BOOKS / slug
        pdf_path = folder / 'book.pdf'
        assert pdf_path.is_file(), f'Missing PDF: {pdf_path}'
        page_count, body = extract_pdf(pdf_path)
        (folder / 'body.txt').write_text(body, encoding='utf-8')
        generate_cover(folder / 'cover.webp', book['subject'], book['title'], book['subtitle'], book['author'], f'{page_count}页 PDF')

        doc_url = f'/open-books/{slug}/book.pdf'
        cov_url = f'/open-books/{slug}/cover.webp'
        coverage = f"完整 {page_count} 页 · {book['subtitle']}。{book['summary']}"
        fields = {
            'title': book['title'],
            'summary': book['summary'],
            'subject': book['subject'],
            'knowledge_points': book['knowledge_points'],
            'difficulty_level': book['difficulty_level'],
            'estimated_minutes': 0,
            'resource_type': 'INTERNAL',
            'source_name': book['source_name'],
            'source_url': book['source_url'],
            'author': book['author'],
            'license_code': book['license_code'],
            'license_url': book.get('license_url'),
            'license_note': book['license_note'],
            'content_text': body,
            'status': 'PUBLISHED',
            'review_note': '完整原版 PDF 与全文检索索引已核验入库。',
            'resource_kind': 'TEXTBOOK',
            'language_code': book['language_code'],
            'coverage_note': coverage,
            'download_url': book['download_url'],
            'cover_url': cov_url,
            'access_mode': 'OPEN_RESOURCE',
            'publisher': book['publisher'],
            'education_level': '大学学习',
            'document_url': doc_url,
            'page_count': page_count,
        }
        statements.append(f"\n-- {book['title']} ({page_count} pages, {len(body)} chars)")
        statements.append(
            'INSERT INTO study_resource (' + ', '.join(fields.keys()) + ')\nSELECT\n  '
            + ',\n  '.join(sql(v) for v in fields.values())
            + f"\nWHERE NOT EXISTS (SELECT 1 FROM study_resource WHERE document_url = {sql(doc_url)});"
        )
        print(f"[PDF] {slug:28s} pages={page_count:4d} chars={len(body):7d}")

    statements.append('\n-- 4. 新增 12 份中文核心课程完整教材与复习精讲（全文可读、可一键导入资料库做 RAG 与出题）')
    for item in CHINESE_TEXTBOOKS:
        slug = item['slug']
        folder = OPEN_BOOKS / slug
        kind_tag = {'TEXTBOOK': '中文教材', 'COURSE_PACK': '课程讲义', 'REVIEW_PACK': '考前精讲'}[item['resource_kind']]
        generate_cover(folder / 'cover.webp', item['subject'], item['title'], item['subtitle'], item['author'], kind_tag)
        cov_url = f'/open-books/{slug}/cover.webp'
        body = item['content'].strip()
        coverage = f"中文完整结构化教材 · {item['subtitle']}。可直接在线精读、导入个人资料库生成总结与 AI 出题。"
        fields = {
            'title': item['title'],
            'summary': item['summary'],
            'subject': item['subject'],
            'knowledge_points': item['knowledge_points'],
            'difficulty_level': item['difficulty_level'],
            'estimated_minutes': item['estimated_minutes'],
            'resource_type': 'INTERNAL',
            'source_name': '知序公开课程知识库',
            'source_url': None,
            'author': item['author'],
            'license_code': 'INTERNAL',
            'license_url': None,
            'license_note': '知序公开课程知识库完整中文精编教材，支持全文在线阅读、一键导入个人资料库及 RAG 溯源问答。',
            'content_text': body,
            'status': 'PUBLISHED',
            'review_note': '中文核心课程精编教材已入库。',
            'resource_kind': item['resource_kind'],
            'language_code': 'zh',
            'coverage_note': coverage,
            'download_url': None,
            'cover_url': cov_url,
            'access_mode': 'OPEN_RESOURCE',
            'publisher': item['publisher'],
            'education_level': '大学学习',
            'document_url': None,
            'page_count': None,
        }
        statements.append(f"\n-- {item['title']} (ZH full-text, {len(body)} chars)")
        statements.append(
            'INSERT INTO study_resource (' + ', '.join(fields.keys()) + ')\nSELECT\n  '
            + ',\n  '.join(sql(v) for v in fields.values())
            + f"\nWHERE NOT EXISTS (SELECT 1 FROM study_resource WHERE title = {sql(item['title'])} AND resource_type = 'INTERNAL');"
        )
        print(f"[ZH ] {slug:28s} chars={len(body):6d}")

    OUT_SQL.write_text('\n'.join(statements) + '\n', encoding='utf-8', newline='\n')
    print(f"\nGenerated {OUT_SQL} ({OUT_SQL.stat().st_size / 1048576:.2f} MB)")


if __name__ == '__main__':
    main()
