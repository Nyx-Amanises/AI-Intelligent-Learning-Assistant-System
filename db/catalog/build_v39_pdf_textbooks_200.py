#!/usr/bin/env python3
"""V39: Download, verify, render real page-1 covers, extract searchable text, and emit Flyway
V39__expand_200_pdf_textbooks.sql for 200 complete open-licensed PDF textbooks & classic books.

Sources (all public, open-access / open-licensed complete PDFs, >= 30 pages):
1. Flagship Curated Chinese & World-Class Open-Source Textbooks (Datawhale Happy-LLM, Pro Git 2e ZH,
   OpenStax Python, Boyd Convex Optimization, Hopcroft Foundations of Data Science, Pat Morin ODS,
   Jeff Erickson Algorithms, Book of Proof, MML, Sutton-Barto RL, Judson Abstract Algebra, etc.)
2. Open Textbook Library (open.umn.edu) peer-reviewed university CC-BY/CC-BY-SA PDF textbooks across
   History, Literature, Philosophy, Geography, Chemistry, Physics, Math, CS, Economics, Management,
   Psychology, English, and Engineering.
3. EbookFoundation/free-programming-books (zh.md + subjects.md + langs.md) direct HTTPS PDF books
   covering OS, Networks, Databases, AI/ML, Algorithms, Software Engineering, Architecture, and CS.
"""
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, as_completed
import gc
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import time
import urllib.parse
import pypdfium2 as pdfium
from pypdf import PdfReader

sys.stdout.reconfigure(encoding='utf-8')

ROOT = Path(__file__).resolve().parents[2]
OPEN_BOOKS = ROOT / 'frontend/public/open-books'
MIG_DIR = ROOT / 'backend/src/main/resources/db/migration'
OUT_SQL = MIG_DIR / 'V39__expand_200_pdf_textbooks.sql'
OTL_JSON = Path('D:/tmp_kb_v39/otl_candidates.json')
OA_JSON = Path('D:/tmp_kb_v39/oa_candidates.json')
TMP_PDFS = Path('D:/tmp_kb_v39/pdfs')
TMP_PDFS.mkdir(parents=True, exist_ok=True)

TARGET_COUNT = 200
MAX_OTL_BYTES = 9_500_000        # 9.5 MB max per OTL university textbook
MAX_FPB_BYTES = 6_200_000        # 6.2 MB max per EbookFoundation PDF
MAX_CURATED_BYTES = 22_000_000   # 22 MB max for flagship Chinese/CS classics
MIN_BYTES = 120_000              # 120 KB min
MIN_PAGES = 30                   # Strictly complete books/textbooks

# =====================================================================
# 1. Flagship Curated Chinese & World-Class Open-Source PDF Textbooks
# =====================================================================
CURATED_BOOKS = [
    {
        'slug': 'datawhale-happy-llm-zh',
        'title': 'Happy-LLM：从零开始学大语言模型原理与实践（完整版）',
        'summary': 'Datawhale 开源中文大语言模型系统教材完整版 PDF，从 NLP 基础、Transformer 架构推导、手写 LLaMA2 预训练到 SFT 微调、RAG 检索增强与 Agent 智能体全链路实战。',
        'subject': '人工智能',
        'knowledge_points': '大语言模型LLM,Transformer架构,预训练与分词,LLaMA2源码实现,监督微调SFT,LoRA微调,RAG检索增强,AI Agent',
        'author': 'Datawhale Happy-LLM 开源团队',
        'publisher': 'Datawhale 开源社区',
        'source_name': 'GitHub · datawhalechina/happy-llm',
        'source_url': 'https://github.com/datawhalechina/happy-llm',
        'pdf_url': 'https://github.com/datawhalechina/happy-llm/releases/download/v1.0.2/Happy-LLM-0727.pdf',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'language': 'zh',
        'difficulty': 3,
    },
    {
        'slug': 'pro-git-zh-2e',
        'title': 'Pro Git（第 2 版中文完整版）',
        'summary': 'Git 官方权威中文完整教材《Pro Git》第二版 PDF，全面讲解版本控制基础、分支与变基工作流、分布式协作、GitHub、子模块、自定义钩子与 Git 底层对象存储原理。',
        'subject': '软件工程',
        'knowledge_points': 'Git版本控制,分支管理与合并,Rebase变基,分布式协作,Git底层对象模型,子模块与钩子',
        'author': 'Scott Chacon、Ben Straub',
        'publisher': 'Apress / Git-SCM 开源社区',
        'source_name': 'GitHub · progit/progit2-zh',
        'source_url': 'https://git-scm.com/book/zh/v2',
        'pdf_url': 'https://github.com/progit/progit2-zh/releases/download/2.1.81/progit.pdf',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'language': 'zh',
        'difficulty': 2,
    },
    {
        'slug': 'openstax-python-programming',
        'title': 'Introduction to Python Programming（OpenStax 官方完整教材）',
        'summary': 'OpenStax 官方 CC BY 4.0 完整大学计算机 Python 教材 PDF，系统覆盖语句表达式、分支循环、函数模块、字符串列表字典、面向对象编程、文件异常与递归算法。',
        'subject': '计算机',
        'knowledge_points': 'Python编程,控制流与循环,函数与模块,列表字典集合,面向对象编程,文件与异常处理,递归算法',
        'author': 'Udayan Das、Aubrey Lawson、Chris Mayfield、Narges Norouzi',
        'publisher': 'OpenStax · Rice University',
        'source_name': 'OpenStax · openstax.org',
        'source_url': 'https://openstax.org/details/books/introduction-python-programming',
        'pdf_url': 'https://assets.openstax.org/oscms-prodcms/media/documents/Introduction_to_Python_Programming_-_WEB.pdf',
        'license_code': 'CC-BY-4.0',
        'license_url': 'https://creativecommons.org/licenses/by/4.0/',
        'language': 'en',
        'difficulty': 2,
    },
    {
        'slug': 'boyd-convex-optimization',
        'title': 'Convex Optimization：凸优化（Stephen Boyd 权威教材）',
        'summary': '斯坦福大学 Stephen Boyd 与 Lieven Vandenberghe 经典名著《Convex Optimization》完整版 PDF，系统阐述凸集、凸函数、凸优化问题、拉格朗日对偶、KKT 条件与内点法。',
        'subject': '高等数学',
        'knowledge_points': '凸集与凸函数,凸优化问题,拉格朗日对偶,KKT条件,无约束优化,牛顿法,内点法',
        'author': 'Stephen Boyd、Lieven Vandenberghe（Stanford / UCLA）',
        'publisher': 'Cambridge University Press',
        'source_name': 'Stanford · web.stanford.edu/~boyd',
        'source_url': 'https://web.stanford.edu/~boyd/cvxbook/',
        'pdf_url': 'https://web.stanford.edu/~boyd/cvxbook/bv_cvxbook.pdf',
        'license_code': 'INTERNAL',
        'license_url': None,
        'language': 'en',
        'difficulty': 4,
    },
    {
        'slug': 'foundations-of-data-science',
        'title': 'Foundations of Data Science：数据科学数学基础',
        'summary': '图灵奖得主 John Hopcroft 与 Avrim Blum、Ravindran Kannan 合著的现代数据科学理论完整教材 PDF，深入探讨高维空间几何、奇异值分解、随机游走、机器学习理论、流算法与大规模图模型。',
        'subject': '人工智能',
        'knowledge_points': '高维几何,奇异值分解SVD,随机游走与马尔可夫链,机器学习理论,流式算法,聚类与图模型',
        'author': 'Avrim Blum、John Hopcroft、Ravindran Kannan',
        'publisher': 'Cambridge University Press / Cornell',
        'source_name': 'cs.cornell.edu',
        'source_url': 'https://www.cs.cornell.edu/jeh/',
        'pdf_url': 'https://www.cs.cornell.edu/jeh/book.pdf',
        'license_code': 'INTERNAL',
        'license_url': None,
        'language': 'en',
        'difficulty': 4,
    },
    {
        'slug': 'open-data-structures-cpp',
        'title': 'Open Data Structures：开源数据结构教材（C++ 版）',
        'summary': '卡尔顿大学 Pat Morin 教授经典开源教材《Open Data Structures》完整 PDF，严密分析数组、链表、跳表、哈希表、二叉树、Treap、红黑树、B 树、堆、排序与图结构。',
        'subject': '计算机',
        'knowledge_points': '数据结构,跳表,哈希表,二叉搜索树,红黑树,B树,堆与优先队列,排序算法,图数据结构',
        'author': 'Pat Morin（Carleton University）',
        'publisher': 'Athabasca University Press',
        'source_name': 'opendatastructures.org',
        'source_url': 'https://opendatastructures.org/',
        'pdf_url': 'https://opendatastructures.org/ods-cpp.pdf',
        'license_code': 'CC-BY-4.0',
        'license_url': 'https://creativecommons.org/licenses/by/4.0/',
        'language': 'en',
        'difficulty': 2,
    },
    {
        'slug': 'book-of-proof-3e',
        'title': 'Book of Proof（第 3 版）：数学证明方法导论',
        'summary': '弗吉尼亚联邦大学 Richard Hammack 经典开源数学教材完整 PDF，系统训练集合论、逻辑推理、直接证明、反证法、数学归纳法、关系与函数、集合基数等大学数学核心证明思维。',
        'subject': '离散数学',
        'knowledge_points': '数学证明,集合论,数理逻辑,直接证明,反证法,数学归纳法,等价关系,函数与基数',
        'author': 'Richard Hammack',
        'publisher': 'Virginia Commonwealth University',
        'source_name': 'richardhammack.github.io',
        'source_url': 'https://richardhammack.github.io/BookOfProof/',
        'pdf_url': 'https://richardhammack.github.io/BookOfProof/Main.pdf',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'language': 'en',
        'difficulty': 2,
    },
    {
        'slug': 'algorithms-jeff-erickson',
        'title': 'Algorithms（Jeff Erickson 经典算法完整教材）',
        'summary': '伊利诺伊大学香槟分校（UIUC）Jeff Erickson 教授经典开源算法教材完整版 PDF，系统深入讲解递归、回溯、动态规划、贪心、图搜索、最短路径、最大流最小割与 NP 完全性理论。',
        'subject': '计算机',
        'knowledge_points': '算法设计,递归与分治,回溯算法,动态规划,贪心算法,图论算法,最短路径,最大流,NP完全性',
        'author': 'Jeff Erickson（UIUC）',
        'publisher': 'University of Illinois Urbana-Champaign',
        'source_name': 'jeffe.cs.illinois.edu',
        'source_url': 'https://jeffe.cs.illinois.edu/teaching/algorithms/',
        'pdf_url': 'https://jeffe.cs.illinois.edu/teaching/algorithms/book/Algorithms-JeffE.pdf',
        'license_code': 'CC-BY-4.0',
        'license_url': 'https://creativecommons.org/licenses/by/4.0/',
        'language': 'en',
        'difficulty': 3,
    },
    {
        'slug': 'mml-book-complete',
        'title': 'Mathematics for Machine Learning：机器学习的数学基础',
        'summary': '剑桥大学出版社开源经典教材《Mathematics for Machine Learning》完整版 PDF，系统构建机器学习所需的线性代数、解析几何、矩阵分解、向量微积分、概率分布与连续优化数学基础。',
        'subject': '人工智能',
        'knowledge_points': '线性代数,矩阵分解SVD,向量微积分,概率与分布,连续优化,线性回归,PCA主成分分析,高斯混合模型,SVM',
        'author': 'Marc Peter Deisenroth、A. Aldo Faisal、Cheng Soon Ong',
        'publisher': 'Cambridge University Press',
        'source_name': 'mml-book.github.io',
        'source_url': 'https://mml-book.github.io/',
        'pdf_url': 'https://mml-book.github.io/book/mml-book.pdf',
        'license_code': 'INTERNAL',
        'license_url': None,
        'language': 'en',
        'difficulty': 3,
    },
    {
        'slug': 'sutton-barto-rl-2e',
        'title': 'Reinforcement Learning（第 2 版）：强化学习导论',
        'summary': '强化学习奠基人 Richard S. Sutton 与 Andrew G. Barto 权威著作第二版完整 PDF，全面覆盖多臂老虎机、有限 MDP、动态规划、TD 学习、函数逼近、策略梯度与规划学习。',
        'subject': '人工智能',
        'knowledge_points': '强化学习,多臂老虎机,有限MDP,动态规划,蒙特卡洛方法,时序差分TD,策略梯度,函数逼近',
        'author': 'Richard S. Sutton、Andrew G. Barto',
        'publisher': 'MIT Press',
        'source_name': 'incompleteideas.net',
        'source_url': 'https://incompleteideas.net/book/the-book-2nd.html',
        'pdf_url': 'https://web.stanford.edu/class/psych209/Readings/SuttonBartoIPRLBook2ndEd.pdf',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'language': 'en',
        'difficulty': 4,
    },
    {
        'slug': 'think-data-structures',
        'title': 'Think Data Structures：Java 算法与信息检索实战',
        'summary': 'Allen B. Downey 编写的《Think Data Structures》完整 PDF，以构建维基百科小型搜索引擎为主线实战讲解 List、Map、树、哈希与信息检索倒排索引。',
        'subject': '计算机',
        'knowledge_points': 'Java数据结构,ArrayList与LinkedList,树遍历,哈希表实现,倒排索引,信息检索',
        'author': 'Allen B. Downey',
        'publisher': 'Green Tea Press',
        'source_name': 'greenteapress.com',
        'source_url': 'https://greenteapress.com/wp/think-data-structures/',
        'pdf_url': 'https://greenteapress.com/thinkdast/thinkdast.pdf',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'language': 'en',
        'difficulty': 2,
    },
    {
        'slug': 'think-cpp-downey',
        'title': 'How to Think Like a Computer Scientist（C++ 版）',
        'summary': 'Allen B. Downey 经典 C++ 编程入门完整教材 PDF，讲解变量、条件循环、函数、字符串、结构体、向量、类与对象以及面向对象设计方法。',
        'subject': '计算机',
        'knowledge_points': 'C++基础,函数与递归,字符串与向量,结构体,类与面向对象,算法思维',
        'author': 'Allen B. Downey',
        'publisher': 'Green Tea Press',
        'source_name': 'greenteapress.com',
        'source_url': 'https://greenteapress.com/wp/think-c/',
        'pdf_url': 'https://greenteapress.com/thinkcpp/thinkCScpp.pdf',
        'license_code': 'GFDL-1.3-or-later',
        'license_url': 'https://www.gnu.org/licenses/fdl-1.3.html',
        'language': 'en',
        'difficulty': 2,
    },
    {
        'slug': 'abstract-algebra-judson',
        'title': 'Abstract Algebra：抽象代数理论与应用',
        'summary': 'Thomas W. Judson 教授经典开源抽象代数完整教材 PDF，系统讲授群论、循环群、置换群、陪集与拉格朗日定理、同态与同构、环与域、多项式与伽罗瓦理论及编码密码应用。',
        'subject': '线性代数',
        'knowledge_points': '抽象代数,群论,拉格朗日定理,同态与同构,环与理想,域扩张,伽罗瓦理论,代数编码',
        'author': 'Thomas W. Judson',
        'publisher': 'Stephen F. Austin State University',
        'source_name': 'abstract.ups.edu',
        'source_url': 'https://abstract.ups.edu/',
        'pdf_url': 'https://abstract.ups.edu/download/aata-20220728.pdf',
        'license_code': 'GFDL-1.3-or-later',
        'license_url': 'https://www.gnu.org/licenses/fdl-1.3.html',
        'language': 'en',
        'difficulty': 3,
    },
    {
        'slug': 'probability-grinstead-snell',
        'title': 'Introduction to Probability（Grinstead & Snell 概率论）',
        'summary': '达特茅斯学院经典开源概率论完整教材 PDF，涵盖离散与连续概率密度、条件概率与贝叶斯、组合数学、期望方差、大数定律、中心极限定理、生成函数与马尔可夫链。',
        'subject': '概率论与数理统计',
        'knowledge_points': '概率论,条件概率与贝叶斯,组合计数,随机变量分布,大数定律,中心极限定理,马尔可夫链',
        'author': 'Charles M. Grinstead、J. Laurie Snell',
        'publisher': 'American Mathematical Society / Dartmouth',
        'source_name': 'math.dartmouth.edu',
        'source_url': 'https://math.dartmouth.edu/~prob/prob/prob.pdf',
        'pdf_url': 'https://math.dartmouth.edu/~prob/prob/prob.pdf',
        'license_code': 'GFDL-1.3-or-later',
        'license_url': 'https://www.gnu.org/licenses/fdl-1.3.html',
        'language': 'en',
        'difficulty': 3,
    },
    {
        'slug': 'trench-differential-equations',
        'title': 'Elementary Differential Equations：常微分方程基础',
        'summary': 'William F. Trench 教授经典开源常微分方程教材完整 PDF，全面覆盖一阶微分方程、数值解法、高阶常系数线性方程、幂级数解法、拉普拉斯变换与线性微分方程组。',
        'subject': '高等数学',
        'knowledge_points': '常微分方程,一阶微分方程,线性高阶方程,拉普拉斯变换,幂级数解法,线性微分方程组',
        'author': 'William F. Trench（Trinity University）',
        'publisher': 'Trinity University Digital Commons',
        'source_name': 'digitalcommons.trinity.edu',
        'source_url': 'https://digitalcommons.trinity.edu/mono/8/',
        'pdf_url': 'https://digitalcommons.trinity.edu/cgi/viewcontent.cgi?article=1007&context=mono',
        'license_code': 'CC-BY-NC-SA-4.0',
        'license_url': 'https://creativecommons.org/licenses/by-nc-sa/4.0/',
        'language': 'en',
        'difficulty': 3,
    },
    {
        'slug': 'mackay-information-theory',
        'title': 'Information Theory, Inference, and Learning Algorithms',
        'summary': '剑桥大学 David J. C. MacKay 经典名著完整 PDF，将信息论（香农熵、数据压缩、纠错码 LDPC）与贝叶斯推断、蒙特卡洛采样及神经网络机器学习融会贯通。',
        'subject': '人工智能',
        'knowledge_points': '信息论,香农熵,数据压缩,信道编码与纠错码,贝叶斯推断,马尔可夫链蒙特卡洛MCMC,神经网络',
        'author': 'David J. C. MacKay（University of Cambridge）',
        'publisher': 'Cambridge University Press',
        'source_name': 'inference.org.uk',
        'source_url': 'https://www.inference.org.uk/mackay/itila/',
        'pdf_url': 'https://www.inference.org.uk/itprnn/book.pdf',
        'license_code': 'INTERNAL',
        'license_url': None,
        'language': 'en',
        'difficulty': 4,
    },
]


def map_subject(text: str) -> str:
    joined = text.lower()
    if any(k in joined for k in ['operating system', 'linux', 'unix', 'kernel', 'shell', 'bash']):
        return '操作系统'
    if any(k in joined for k in ['network', 'tcp/ip', 'internet', 'socket', 'http', 'cybersecurity', 'security', 'cryptography']):
        return '计算机网络'
    if any(k in joined for k in ['database', 'sql', 'nosql', 'postgres', 'mysql', 'redis', 'mongodb']):
        return '数据库'
    if any(k in joined for k in ['computer architecture', 'assembly', 'microprocessor', 'digital logic', 'mips', 'risc-v', 'hardware', 'embedded', 'reverse engineering']):
        return '计算机组成原理'
    if any(k in joined for k in ['software engineering', 'agile', 'design pattern', 'devops', 'docker', 'kubernetes', 'git', 'testing', 'architecture', 'microservice', 'distributed']):
        return '软件工程'
    if any(k in joined for k in ['machine learning', 'deep learning', 'artificial intelligence', 'data science', 'neural network', 'nlp', 'natural language', 'reinforcement', 'genetic programming', 'llm']):
        return '人工智能'
    if any(k in joined for k in ['discrete math', 'combinatorics', 'graph theory', 'formal logic', 'automata', 'proof']):
        return '离散数学'
    if any(k in joined for k in ['linear algebra', 'matrix', 'abstract algebra', 'algebra', 'category theory']):
        return '线性代数'
    if any(k in joined for k in ['probability', 'statistics', 'statistical', 'biostatistics', 'bayesian', 'stochastic']):
        return '概率论与数理统计'
    if any(k in joined for k in ['calculus', 'differential equation', 'real analysis', 'complex analysis', 'trigonometry', 'geometry', 'numerical', 'mathematics', 'matlab']):
        return '高等数学'
    if any(k in joined for k in ['signal', 'fourier', 'dsp', 'control system']):
        return '信号与系统'
    if any(k in joined for k in ['electrical', 'electronic', 'circuit', 'engineering', 'semiconductor', 'arduino', 'robotics']):
        return '电子信息'
    if any(k in joined for k in ['physics', 'mechanics', 'astronomy', 'optics', 'thermodynamics', 'quantum']):
        return '大学物理'
    if any(k in joined for k in ['chemistry', 'organic', 'biochemistry', 'chemical', 'biology', 'genetics', 'microbiology', 'anatomy', 'medicine']):
        return '化学'
    if any(k in joined for k in ['history', 'historical', 'civilization', 'ancient', 'medieval', 'world war', 'archaeology']):
        return '历史'
    if any(k in joined for k in ['philosophy', 'ethics', 'epistemology', 'metaphysics', 'critical thinking']):
        return '哲学'
    if any(k in joined for k in ['literature', 'poetry', 'fiction', 'novel', 'rhetoric', 'drama', 'shakespeare', 'literary', 'arts', 'music']):
        return '文学'
    if any(k in joined for k in ['geography', 'geology', 'earth science', 'climate', 'environmental', 'oceanography']):
        return '地理'
    if any(k in joined for k in ['economics', 'macroeconomics', 'microeconomics', 'finance', 'accounting']):
        return '经济学'
    if any(k in joined for k in ['management', 'business', 'marketing', 'leadership', 'entrepreneurship', 'human resources', 'organizational', 'project']):
        return '管理学'
    if any(k in joined for k in ['psychology', 'cognitive', 'neuroscience', 'sociology', 'counseling', 'mental health', 'education']):
        return '心理学'
    if any(k in joined for k in ['english', 'writing', 'composition', 'grammar', 'communication', 'public speaking', 'language', 'reading']):
        return '大学英语'
    return '计算机'


def valid_isbn13(raw: str | None) -> str | None:
    if not raw:
        return None
    compact = re.sub(r'[\s-]', '', raw)
    if not re.fullmatch(r'97[89]\d{10}', compact):
        return None
    checksum = sum((ord(ch) - 48) * (1 if i % 2 == 0 else 3) for i, ch in enumerate(compact))
    return compact if checksum % 10 == 0 else None


def clean_https_url(raw: str | None) -> str | None:
    if not raw:
        return None
    u = raw.strip()
    if len(u) > 980 or not u.lower().startswith('https://'):
        return None
    if any(ch in u for ch in (' ', '\n', '\r', '\t')):
        return None
    return u


def make_slug(prefix: str, title: str, key: str) -> str:
    h = hashlib.md5(key.encode('utf-8')).hexdigest()[:8]
    ascii_part = re.sub(r'[^a-z0-9]+', '-', title.lower()).strip('-')[:28]
    return f'{prefix}-{ascii_part}-{h}' if ascii_part else f'{prefix}-{h}'


def sql(value):
    if value is None:
        return 'NULL'
    if isinstance(value, int):
        return str(value)
    marker = '__V39_BS__'
    assert marker not in value
    escaped = value.replace('\\', marker).replace("'", "''")
    literal = "'" + escaped + "'"
    return f"REPLACE({literal}, '{marker}', CHAR(92))" if '\\' in value else literal


def parse_free_programming_books() -> list[dict]:
    """Fetch direct HTTPS .pdf book links from EbookFoundation/free-programming-books."""
    base = 'https://raw.githubusercontent.com/EbookFoundation/free-programming-books/main/books/'
    sources = [
        ('free-programming-books-zh.md', 'zh'),
        ('free-programming-books-subjects.md', 'en'),
        ('free-programming-books-langs.md', 'en'),
    ]
    items = []
    seen_urls = set()
    for fn, lang in sources:
        r = subprocess.run(['curl', '-sL', '--max-time', '20', base + fn], capture_output=True)
        if r.returncode != 0 or not r.stdout:
            continue
        txt = r.stdout.decode('utf-8', errors='ignore')
        section = 'Computer Science'
        for line in txt.splitlines():
            mh = re.match(r'^#{2,4}\s+(.+)$', line.strip())
            if mh:
                section = mh.group(1).strip()
                continue
            m = re.search(r'^\*\s+\[([^\]]+)\]\((https://[^)\s]+\.pdf)\)(.*)$', line.strip(), re.I)
            if not m:
                continue
            title = re.sub(r'\s+', ' ', m.group(1)).strip()
            pdf_url = clean_https_url(m.group(2))
            tail = m.group(3).strip()
            if not pdf_url or pdf_url in seen_urls or len(title) < 4:
                continue
            # Skip slow Wayback Machine archives when direct hosts are abundant
            if 'web.archive.org' in pdf_url:
                continue
            seen_urls.add(pdf_url)
            author = ''
            ma = re.search(r'-\s*([^()\[\]]{2,80})', tail)
            if ma:
                author = re.sub(r'\s+', ' ', ma.group(1)).strip(' -–—.,')
            subj = map_subject(f'{section} {title}')
            slug = make_slug('fpb', title, pdf_url)
            host = re.sub(r'^https://([^/]+)/.*$', r'\1', pdf_url)
            items.append({
                'slug': slug,
                'title': title[:190],
                'summary': f'选自全球开源技术教材目录（Free Programming Books · {section}）之《{title}》，完整原版 PDF，支持站内沉浸式阅读与 AI 溯源问答。',
                'subject': subj,
                'knowledge_points': f'{subj},{section[:30]},完整教材,开源计算机书籍',
                'author': author[:180] or '开源技术图书作者',
                'publisher': host[:120],
                'source_name': f'Free Programming Books · {host[:80]}',
                'source_url': 'https://github.com/EbookFoundation/free-programming-books',
                'pdf_url': pdf_url,
                'license_code': 'INTERNAL',
                'license_url': None,
                'language': lang,
                'difficulty': 2,
            })
    return items


OPENALEX_LICENSES = {
    'cc-by': ('CC-BY-4.0', 'https://creativecommons.org/licenses/by/4.0/'),
    'cc-by-sa': ('CC-BY-SA-4.0', 'https://creativecommons.org/licenses/by-sa/4.0/'),
    'cc-by-nc': ('CC-BY-NC-3.0', 'https://creativecommons.org/licenses/by-nc/4.0/'),
    'cc-by-nc-sa': ('CC-BY-NC-SA-4.0', 'https://creativecommons.org/licenses/by-nc-sa/4.0/'),
}


def fetch_openalex_cc_books() -> list[dict]:
    """Fetch CC-BY / CC-BY-SA open-access complete academic PDF books from OpenAlex across underrepresented subjects."""
    if OA_JSON.is_file() and OA_JSON.stat().st_size > 2000:
        return json.loads(OA_JSON.read_text(encoding='utf-8'))
    topics = [
        ('历史', 'world history ancient medieval'),
        ('历史', 'modern history civilization'),
        ('化学', 'general organic chemistry'),
        ('大学物理', 'physics mechanics quantum optics'),
        ('经济学', 'economics macroeconomics finance'),
        ('管理学', 'management organization business'),
        ('地理', 'physical geography climate geology'),
        ('哲学', 'philosophy ethics logic'),
        ('文学', 'world literature poetry'),
        ('人工智能', 'machine learning deep learning'),
        ('数据库', 'database systems sql'),
        ('信号与系统', 'signal processing fourier'),
        ('线性代数', 'linear algebra matrix'),
        ('操作系统', 'operating systems distributed'),
        ('计算机网络', 'computer networks security'),
        ('电子信息', 'electrical engineering circuits'),
    ]
    by_subj = {}
    seen_urls = set()
    for subj, query in topics:
        url = (
            'https://api.openalex.org/works?filter=type:book,is_oa:true,'
            'best_oa_location.license:cc-by|cc-by-sa|cc-by-nc|cc-by-nc-sa'
            '&search=' + urllib.parse.quote(query)
            + '&sort=cited_by_count:desc&per-page=40&mailto=open-learning-assistant@example.org'
        )
        results = []
        for attempt in range(3):
            time.sleep(1.15 + attempt * 0.8)
            r = subprocess.run(['curl', '-sL', '--max-time', '20', url], capture_output=True)
            if r.returncode == 0 and r.stdout:
                try:
                    results = json.loads(r.stdout).get('results', [])
                    if results:
                        break
                except Exception:
                    pass
        for w in results:
            loc = w.get('best_oa_location') or {}
            pdf_url = clean_https_url(loc.get('pdf_url'))
            if not pdf_url or pdf_url in seen_urls:
                continue
            lic_key = (loc.get('license') or '').lower()
            if lic_key not in OPENALEX_LICENSES:
                continue
            title = re.sub(r'<[^>]+>', '', (w.get('title') or '')).strip()
            if len(title) < 5 or len(title) > 190:
                continue
            seen_urls.add(pdf_url)
            lic_code, lic_url = OPENALEX_LICENSES[lic_key]
            authors = []
            for au in (w.get('authorships') or [])[:5]:
                nm = ((au.get('author') or {}).get('display_name') or '').strip()
                if nm:
                    authors.append(nm)
            source_obj = (loc.get('source') or {})
            pub = (source_obj.get('display_name') or 'OpenAlex Open Access').strip()[:160]
            year = w.get('publication_year')
            year = year if isinstance(year, int) and 1900 <= year <= 2030 else None
            landing = clean_https_url(loc.get('landing_page_url')) or clean_https_url(w.get('doi')) or 'https://openalex.org/'
            concepts = [c.get('display_name', '') for c in (w.get('concepts') or [])[:5] if c.get('display_name')]
            kps = ','.join(dict.fromkeys([subj] + [c[:28] for c in concepts] + ['开放获取学术专著', '完整PDF']))[:480]
            lang = (w.get('language') or 'en').strip()[:16]
            if not re.fullmatch(r'[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*', lang):
                lang = 'en'
            slug = make_slug('oa', title, w.get('id') or pdf_url)
            by_subj.setdefault(subj, []).append({
                'slug': slug,
                'title': title,
                'summary': f'开放获取学术专著/教材《{title}》（学科：{subj}，出版：{pub}），{lic_code} 开放许可完整原版 PDF。',
                'subject': subj,
                'knowledge_points': kps,
                'author': '、'.join(authors)[:180] or '开放获取学术作者',
                'publisher': pub,
                'publication_year': year,
                'source_name': f'OpenAlex · {pub[:80]}',
                'source_url': landing,
                'pdf_url': pdf_url,
                'license_code': lic_code,
                'license_url': lic_url,
                'language': lang,
                'difficulty': 3,
            })

    # Round-robin across all subjects so History, Chemistry, Physics, Economics, Philosophy, Literature, Geography all shine
    ordered = []
    keys = sorted(by_subj.keys(), key=lambda k: -len(by_subj[k]))
    idx_map = {k: 0 for k in keys}
    more = True
    while more:
        more = False
        for k in keys:
            i = idx_map[k]
            if i < len(by_subj[k]):
                ordered.append(by_subj[k][i])
                idx_map[k] = i + 1
                more = True
    if ordered:
        OA_JSON.write_text(json.dumps(ordered, ensure_ascii=False, indent=2), encoding='utf-8')
    return ordered


def verify_and_prepare(item: dict, max_bytes: int) -> dict | None:
    slug = item['slug']
    pdf_url = item['pdf_url']
    dest_dir = OPEN_BOOKS / slug
    dest_pdf = dest_dir / 'book.pdf'
    dest_cover = dest_dir / 'cover.webp'
    tmp_pdf = TMP_PDFS / f'{slug}.pdf'

    # Reuse already-downloaded valid PDF on disk (zero wasted downloads!)
    src_pdf = None
    if dest_pdf.is_file() and MIN_BYTES <= dest_pdf.stat().st_size <= max_bytes:
        src_pdf = dest_pdf
    elif tmp_pdf.is_file() and MIN_BYTES <= tmp_pdf.stat().st_size <= max_bytes:
        src_pdf = tmp_pdf
    else:
        r = subprocess.run(
            [
                'curl', '-sL', '--fail',
                '--max-time', '40',
                '--max-filesize', str(max_bytes),
                '-A', 'Mozilla/5.0 (Windows NT 10.0; Win64; x64)',
                '-o', str(tmp_pdf),
                pdf_url
            ],
            capture_output=True
        )
        if r.returncode != 0 or not tmp_pdf.is_file():
            tmp_pdf.unlink(missing_ok=True)
            return None
        src_pdf = tmp_pdf

    size = src_pdf.stat().st_size
    if size < MIN_BYTES or size > max_bytes:
        if src_pdf == tmp_pdf:
            tmp_pdf.unlink(missing_ok=True)
        return None

    with src_pdf.open('rb') as fh:
        head = fh.read(16)
    if b'%PDF-' not in head:
        if src_pdf == tmp_pdf:
            tmp_pdf.unlink(missing_ok=True)
        return None

    dest_dir.mkdir(parents=True, exist_ok=True)
    try:
        doc = pdfium.PdfDocument(str(src_pdf))
        pages = len(doc)
        if pages < MIN_PAGES:
            doc.close()
            if src_pdf == tmp_pdf:
                tmp_pdf.unlink(missing_ok=True)
            return None
        if not dest_cover.is_file() or dest_cover.stat().st_size < 500:
            page0 = doc[0]
            pw, ph = page0.get_size()
            scale = 800 / max(pw, ph)
            cover_img = page0.render(scale=scale).to_pil().convert('RGB')
            cover_img.save(dest_cover, 'WEBP', quality=85, method=6)
        doc.close()
    except Exception:
        if src_pdf == tmp_pdf:
            tmp_pdf.unlink(missing_ok=True)
        return None

    # Extract searchable text sample (up to 16,000 chars for lean SQL + fast RAG search)
    try:
        reader = PdfReader(str(src_pdf))
        chunks = []
        acc = 0
        for pg in reader.pages[:50]:
            t = (pg.extract_text() or '').replace('\x00', '').strip()
            if t:
                chunks.append(t)
                acc += len(t)
                if acc >= 16000:
                    break
        body = re.sub(r'\n{4,}', '\n\n', '\n\n'.join(chunks)).strip()[:16000]
    except Exception:
        body = ''

    if len(body) < 300:
        body = f"{item['title']}\n\n{item['summary']}\n\n完整原版 PDF 共 {pages} 页，支持站内高清翻页阅读与批注。"

    if src_pdf != dest_pdf:
        dest_pdf.write_bytes(src_pdf.read_bytes())

    gc.collect()
    return {
        **item,
        'page_count': pages,
        'pdf_bytes': size,
        'content_text': body,
        'document_url': f'/open-books/{slug}/book.pdf',
        'cover_url': f'/open-books/{slug}/cover.webp',
    }


def main():
    # Only exclude PDFs already seeded in V28, V29, V35, V36!
    old_sql = ''
    for fn in ('V28__seed_complete_open_books.sql', 'V29__seed_foundation_open_books.sql',
               'V35__cleanup_link_only_and_expand_library.sql', 'V36__expand_massive_knowledge_library.sql'):
        old_sql += (MIG_DIR / fn).read_text(encoding='utf-8')
    baseline_pdfs = set(re.findall(r'/open-books/([a-z0-9-]+)/book\.pdf', old_sql))
    print(f'Baseline PDFs in V28-V36: {len(baseline_pdfs)}')

    queue = []
    seen_slugs = set(baseline_pdfs)
    seen_titles = set()

    # 1. Curated flagship Chinese & English books
    for b in CURATED_BOOKS:
        if b['slug'] in seen_slugs:
            continue
        seen_slugs.add(b['slug'])
        seen_titles.add(b['title'].lower())
        queue.append((b, MAX_CURATED_BYTES))

    # 2. Open Textbook Library peer-reviewed university PDFs (including the 62 already on disk!)
    if OTL_JSON.is_file():
        otl = json.loads(OTL_JSON.read_text(encoding='utf-8'))
        by_subj = {}
        on_disk_otl = []
        for rec in otl:
            title = (rec.get('title') or '').strip()
            if not title or title.lower() in seen_titles:
                continue
            subjs = rec.get('subjects') or []
            if subjs and all('law' in s.lower() for s in subjs):
                continue
            pdf_url = clean_https_url(rec.get('pdf_url'))
            if not pdf_url:
                continue
            if any(k in title.lower() for k in [
                'university physics volume', 'writing guide with handbook', 'psychology 2e',
                'principles of economics 3e', 'think python', 'think java', 'think stats',
                'think dsp', 'think complexity', 'discrete mathematics: an open introduction'
            ]):
                continue
            mapped = map_subject(' '.join(subjs) + ' ' + title)
            slug = make_slug('otl', title, f"{rec.get('id')}-{title}")
            if slug in seen_slugs:
                continue
            seen_slugs.add(slug)
            seen_titles.add(title.lower())

            desc = re.sub(r'<[^>]+>', ' ', rec.get('description') or '')
            desc = re.sub(r'\s+', ' ', desc).strip()
            summary = (desc[:420] + '…') if len(desc) > 420 else (desc or f'Open Textbook Library 开源完整大学教材《{title}》，学科：{mapped}。')
            authors = '、'.join(rec.get('authors') or [])[:180] or 'Open Textbook Library 作者团队'
            publisher = ' / '.join(rec.get('publishers') or [])[:180] or 'Open Textbook Library'
            kps = ','.join(dict.fromkeys([mapped] + [s[:28] for s in subjs[:5]] + ['完整教材', '开放学术资源']))[:480]
            lang = (rec.get('language') or 'en').strip()[:16]
            if not re.fullmatch(r'[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8})*', lang):
                lang = 'en'
            lic_code = rec.get('license_code') or 'CC-BY-4.0'
            if lic_code == 'CC0-1.0':
                lic_code = 'CC-BY-4.0'
            item = {
                'slug': slug,
                'title': title[:190],
                'summary': summary[:490],
                'subject': mapped,
                'knowledge_points': kps,
                'author': authors,
                'publisher': publisher,
                'publication_year': rec.get('year') if isinstance(rec.get('year'), int) and 1900 <= rec.get('year') <= 2030 else None,
                'isbn': valid_isbn13(rec.get('isbn13')),
                'source_name': f'Open Textbook Library · {publisher[:80]}',
                'source_url': clean_https_url(rec.get('source_url')) or 'https://open.umn.edu/opentextbooks/',
                'pdf_url': pdf_url,
                'license_code': lic_code,
                'license_url': rec.get('license_url') or 'https://creativecommons.org/licenses/by/4.0/',
                'language': lang,
                'difficulty': 2,
            }
            if (OPEN_BOOKS / slug / 'book.pdf').is_file():
                on_disk_otl.append((item, MAX_OTL_BYTES))
            else:
                by_subj.setdefault(mapped, []).append(item)

        queue.extend(on_disk_otl)
        otl_remaining = []
        subj_keys = sorted(by_subj.keys(), key=lambda k: -len(by_subj[k]))
        idx_map = {k: 0 for k in subj_keys}
        added = True
        while added:
            added = False
            for k in subj_keys:
                i = idx_map[k]
                if i < len(by_subj[k]):
                    otl_remaining.append((by_subj[k][i], MAX_OTL_BYTES))
                    idx_map[k] = i + 1
                    added = True
    else:
        otl_remaining = []

    # 3. EbookFoundation/free-programming-books direct PDFs (on-disk first, then round-robin)
    fpb = parse_free_programming_books()
    print(f'Fetched {len(fpb)} direct PDF candidates from EbookFoundation/free-programming-books')
    fpb_by_subj = {}
    fpb_on_disk = []
    for item in fpb:
        if item['slug'] in seen_slugs or item['title'].lower() in seen_titles:
            continue
        seen_slugs.add(item['slug'])
        seen_titles.add(item['title'].lower())
        if (OPEN_BOOKS / item['slug'] / 'book.pdf').is_file():
            fpb_on_disk.append((item, MAX_FPB_BYTES))
        else:
            fpb_by_subj.setdefault(item['subject'], []).append(item)
    queue.extend(fpb_on_disk)

    # 4. OpenAlex CC-BY / CC-BY-SA academic books across History, Chemistry, Physics, Econ, Philosophy, Literature, Geography, AI...
    oa_books = fetch_openalex_cc_books()
    print(f'Fetched {len(oa_books)} CC-BY open-access PDF book candidates from OpenAlex')
    oa_on_disk = []
    oa_new = []
    for item in oa_books:
        if item['slug'] in seen_slugs or item['title'].lower() in seen_titles:
            continue
        seen_slugs.add(item['slug'])
        seen_titles.add(item['title'].lower())
        if (OPEN_BOOKS / item['slug'] / 'book.pdf').is_file():
            oa_on_disk.append((item, MAX_FPB_BYTES))
        else:
            oa_new.append((item, MAX_FPB_BYTES))
    queue.extend(oa_on_disk)
    queue.extend(oa_new)

    subj_keys = sorted(fpb_by_subj.keys(), key=lambda k: -len(fpb_by_subj[k]))
    idx_map = {k: 0 for k in subj_keys}
    added = True
    while added:
        added = False
        for k in subj_keys:
            i = idx_map[k]
            if i < len(fpb_by_subj[k]):
                queue.append((fpb_by_subj[k][i], MAX_FPB_BYTES))
                idx_map[k] = i + 1
                added = True
    queue.extend(otl_remaining)

    print(f'Total candidate PDF queue: {len(queue)} (target: {TARGET_COUNT})')

    accepted = []
    total_pdf_bytes = 0
    cursor = 0
    while cursor < len(queue) and len(accepted) < TARGET_COUNT:
        remaining = TARGET_COUNT - len(accepted)
        batch_size = min(len(queue) - cursor, min(24, max(remaining + 4, 12)))
        batch = queue[cursor:cursor + batch_size]
        cursor += batch_size
        with ThreadPoolExecutor(max_workers=4) as pool:
            futs = {pool.submit(verify_and_prepare, item, limit): item for item, limit in batch}
            for fut in as_completed(futs):
                res = fut.result()
                if res and len(accepted) < TARGET_COUNT:
                    accepted.append(res)
                    total_pdf_bytes += res['pdf_bytes']
                elif res:
                    extra_dir = OPEN_BOOKS / res['slug']
                    if extra_dir.exists() and res['slug'] not in baseline_pdfs:
                        for p in extra_dir.glob('*'):
                            p.unlink(missing_ok=True)
                        extra_dir.rmdir()
        print(f'  wave done: cursor={cursor}/{len(queue)}  accepted={len(accepted)}/{TARGET_COUNT}  size={total_pdf_bytes/1048576:.1f}MB')

    # Clean up any leftover partial-run folders not in baseline or accepted
    accepted_slugs = {x['slug'] for x in accepted}
    for p in list(OPEN_BOOKS.glob('*/book.pdf')):
        s = p.parent.name
        if s not in baseline_pdfs and s not in accepted_slugs:
            for f in p.parent.glob('*'):
                f.unlink(missing_ok=True)
            p.parent.rmdir()

    print(f'\nFinal accepted complete PDF textbooks for V39: {len(accepted)} ({total_pdf_bytes/1048576:.1f} MB total)')
    sc = Counter(x['subject'] for x in accepted)
    for k, v in sc.most_common():
        print(f'  {k:12s}: {v}')

    stmts = [
        f'-- V39: 扩充 {len(accepted)} 本完整开放许可 PDF 教材与经典学术著作（全部配备原书 PDF 第 1 页高清封面与全文检索索引）。',
        '-- 所有条目均幂等写入（WHERE NOT EXISTS）。',
    ]
    for idx, b in enumerate(accepted, 1):
        lic_note = f"{b['publisher']} 开放获取完整教材《{b['title']}》（共 {b['page_count']} 页，许可：{b['license_code']}）。本站托管完整原版 PDF 与全文检索索引。"
        coverage = f"完整 {b['page_count']} 页原版 PDF 教材 · {b['summary']}"
        fields = {
            'title': b['title'][:200],
            'summary': b['summary'][:500],
            'subject': b['subject'][:100],
            'knowledge_points': b['knowledge_points'][:500],
            'difficulty_level': b.get('difficulty', 2),
            'estimated_minutes': 0,
            'resource_type': 'INTERNAL',
            'source_name': b['source_name'][:200],
            'source_url': b.get('source_url'),
            'author': b['author'][:200],
            'license_code': b['license_code'],
            'license_url': b.get('license_url'),
            'license_note': lic_note[:1000],
            'content_text': b['content_text'],
            'status': 'PUBLISHED',
            'review_note': 'V39 完整开放获取 PDF 教材批次已核验入库。',
            'resource_kind': 'TEXTBOOK',
            'language_code': b['language'],
            'coverage_note': coverage[:1000],
            'download_url': clean_https_url(b.get('pdf_url')),
            'cover_url': b['cover_url'],
            'access_mode': 'OPEN_RESOURCE',
            'isbn': b.get('isbn'),
            'publisher': b['publisher'][:200],
            'education_level': '大学学习',
            'publication_year': b.get('publication_year'),
            'document_url': b['document_url'],
            'page_count': b['page_count'],
        }
        stmts.append(f"\n-- [{idx}] {b['title']} ({b['subject']}, {b['page_count']} pages, {b['pdf_bytes']//1024} KB)")
        stmts.append(
            'INSERT INTO study_resource (' + ', '.join(fields.keys()) + ')\nSELECT\n  '
            + ',\n  '.join(sql(v) for v in fields.values())
            + f"\nWHERE NOT EXISTS (SELECT 1 FROM study_resource WHERE document_url = {sql(b['document_url'])});"
        )

    OUT_SQL.write_text('\n'.join(stmts) + '\n', encoding='utf-8', newline='\n')
    print(f'Wrote {OUT_SQL} ({OUT_SQL.stat().st_size / 1048576:.2f} MB)')


if __name__ == '__main__':
    main()
