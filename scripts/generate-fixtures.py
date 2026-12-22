"""Generate synthetic book fixtures; no third-party books or application code."""
from pathlib import Path
from xml.sax.saxutils import escape
import json
import zipfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1] / 'test-data' / 'books'
NS = 'http://www.gribuser.ru/xml/fictionbook/2.0'


def book(title, paragraphs, encoding='utf-8'):
    body = ''.join(f'<p>{escape(p)}</p>' for p in paragraphs)
    text = f'''<?xml version="1.0" encoding="{encoding}"?>
<FictionBook xmlns="{NS}" xmlns:l="http://www.w3.org/1999/xlink">
<description><title-info><genre>other</genre><author><first-name>Тест</first-name><last-name>FB2Player</last-name></author><book-title>{escape(title)}</book-title><lang>ru</lang></title-info></description>
<body><section id="chapter-1"><title><p>Первая глава</p></title>{body}
<section id="nested"><title><p>Вложенный раздел</p></title><p>Порядок: начало, середина, конец.</p></section></section>
<section id="chapter-2"><title><p>Вторая глава</p></title><p>Это вторая глава. Примечание<a l:href="#note1" type="note">1</a>.</p></section></body>
<body name="notes"><section id="note1"><title><p>1</p></title><p>Тестовая сноска.</p></section></body>
</FictionBook>'''
    return text.encode(encoding)


def main():
    ROOT.mkdir(parents=True, exist_ok=True)
    samples = [
        'Начало книги. API, PDF, UI/UX, GPS, Wi-Fi, B2B, 4K. Регистр: IT и it; NATO и Nato.',
        'Отдельные буквы в русском тексте: H, V, W, X, Y, Z. Внутри токена: A1 и word.',
        'Русская фраза, затем good morning and unexpected words, затем снова русский текст.',
        'Дата 21.12.2026, числа 12 и 3,5, цена 150 рублей, 25 процентов. Тире — и многоточие…',
        'Неразрывный\u00a0пробел, амперсанд &, угловые скобки < >, кавычки «книга».',
    ]
    short = book('Короткая тестовая книга', samples)
    (ROOT / 'short-utf8.fb2').write_bytes(short)
    (ROOT / 'short-cp1251.fb2').write_bytes(book('Книга Windows-1251', samples, 'windows-1251'))
    (ROOT / 'long-utf8.fb2').write_bytes(book('Длинная тестовая книга', [f'Абзац {i:05d}. {samples[i % len(samples)]}' for i in range(12000)]))
    with zipfile.ZipFile(ROOT / 'single.fb2.zip', 'w', compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr('short.fb2', short)
    with zipfile.ZipFile(ROOT / 'multiple.zip', 'w', compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr('one/book.fb2', short)
        z.writestr('two/book.fb2', book('Вторая книга в архиве', samples))
        z.writestr('README.txt', 'Not a book')
    with zipfile.ZipFile(ROOT / 'no-books.zip', 'w') as z:
        z.writestr('README.txt', 'No FB2 files')
    (ROOT / 'broken.zip').write_bytes(b'PK\x03\x04truncated-test-archive')
    (ROOT / 'broken.fb2').write_bytes(b'<?xml version="1.0"?><FictionBook><body>')
    for path in ROOT.glob('*.fb2'):
        if path.name != 'broken.fb2':
            tree = ET.fromstring(path.read_bytes())
            assert tree.tag == f'{{{NS}}}FictionBook'
    for name in ('single.fb2.zip', 'multiple.zip', 'no-books.zip'):
        with zipfile.ZipFile(ROOT / name) as z:
            assert z.testzip() is None
    manifest = [{'name': p.name, 'bytes': p.stat().st_size, 'intentionally_invalid': p.name.startswith('broken')} for p in sorted(ROOT.iterdir()) if p.is_file() and p.name != 'manifest.json']
    (ROOT / 'manifest.json').write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(f'Generated and checked {len(manifest)} book fixtures in {ROOT}')


if __name__ == '__main__':
    main()
