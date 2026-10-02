"""Package licensed Pexels photos and original UI illustrations/icons."""
from pathlib import Path
import hashlib, json, urllib.request
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parents[1]
out = root / 'wechat-miniprogram/assets/visual'
out.mkdir(parents=True, exist_ok=True)
photos = [
    ('tea-set.jpg', '4390022', 'ric perin', 'https://www.pexels.com/photo/green-tea-with-dry-brew-and-teapot-4390022/'),
    ('tea-leaves.jpg', '9025660', 'Kseniya Budko', 'https://www.pexels.com/photo/dry-tea-leaves-in-the-bowl-beside-the-tea-strainer-9025660/'),
    ('tea-pot.jpg', '8952043', 'Ivan S', 'https://www.pexels.com/photo/tea-leaves-on-a-teapot-8952043/'),
    ('tea-mountain.jpg', '5061041', 'Shirwan Sany', 'https://www.pexels.com/photo/croplands-mountains-and-a-mountain-town-5061041/'),
]
manifest = []
for name, photo_id, author, source in photos:
    target = out / name
    if not target.exists():
        url = f'https://images.pexels.com/photos/{photo_id}/pexels-photo-{photo_id}.jpeg?auto=compress&cs=tinysrgb&w=1100'
        with urllib.request.urlopen(urllib.request.Request(url, headers={'User-Agent': 'CloudTea contest asset preparation'}), timeout=45) as response:
            target.write_bytes(response.read())
        with Image.open(target) as photo:
            photo = photo.convert('RGB')
            photo.thumbnail((1000, 1000))
            photo.save(target, quality=80, optimize=True)
    manifest.append(dict(file=name, author=author, source=source, license='Pexels License', licenseUrl='https://www.pexels.com/license/', purpose='Contest illustration; not a photograph of the listed SKU', sha256=hashlib.sha256(target.read_bytes()).hexdigest()))

for kind in ['tea', 'teaware', 'gift']:
    im = Image.new('RGB', (600, 600), '#eef1e7')
    d = ImageDraw.Draw(im)
    d.ellipse((80, 80, 520, 520), fill='#e0e7d6')
    if kind == 'gift':
        d.rounded_rectangle((145, 200, 455, 430), 20, fill='#245645')
        d.rounded_rectangle((135, 180, 465, 230), 12, fill='#315f4b')
        d.rectangle((280, 180, 320, 430), fill='#d8bd80')
        d.arc((210, 130, 300, 205), 0, 340, fill='#ba975a', width=9)
        d.arc((300, 130, 390, 205), 200, 540, fill='#ba975a', width=9)
    elif kind == 'teaware':
        d.ellipse((140, 375, 465, 430), fill='#becab6')
        d.pieslice((155, 175, 425, 410), 0, 180, fill='#fffdf4')
        d.ellipse((155, 255, 425, 315), fill='#d4dfcc', outline='#77947e', width=6)
        d.arc((370, 275, 475, 370), 250, 110, fill='#77947e', width=10)
        d.arc((235, 120, 290, 245), 220, 330, fill='#8ca18a', width=7)
    else:
        for x, y, angle in [(220, 210, 0), (315, 230, 20), (270, 320, 0)]:
            d.ellipse((x-45, y-95, x+45, y+95), fill='#466f4c')
            d.line((x, y-60, x, y+65), fill='#bbcb8a', width=6)
        d.line((180, 420, 380, 220), fill='#6c885d', width=9)
    im.save(out / f'{kind}-illustration.png', optimize=True)
    manifest.append(dict(file=f'{kind}-illustration.png', author='CloudTea project', license='Original project artwork', purpose='Fallback illustration'))

icons = root / 'wechat-miniprogram/assets/tabs'
icons.mkdir(parents=True, exist_ok=True)
for name in ['home', 'store', 'guide', 'orders', 'profile']:
    for selected, color in [(False, '#89958c'), (True, '#245645')]:
        im = Image.new('RGBA', (128, 128))
        d = ImageDraw.Draw(im)
        if name == 'home':
            d.line([(22, 61), (64, 25), (106, 61)], fill=color, width=9)
            d.rounded_rectangle((32, 56, 96, 105), 6, outline=color, width=8)
            d.rectangle((55, 77, 73, 107), fill=color)
        elif name == 'store':
            d.rounded_rectangle((28, 44, 100, 105), 7, outline=color, width=8)
            d.arc((43, 18, 85, 70), 180, 360, fill=color, width=8)
            d.line((43, 45, 43, 58), fill=color, width=8)
            d.line((85, 45, 85, 58), fill=color, width=8)
        elif name == 'guide':
            d.ellipse((20, 20, 108, 108), outline=color, width=7)
            d.polygon([(64, 29), (74, 53), (99, 64), (74, 74), (64, 99), (54, 74), (29, 64), (54, 54)], fill=color)
        elif name == 'orders':
            d.rounded_rectangle((32, 24, 96, 108), 6, outline=color, width=8)
            for y in [49, 68, 87]: d.line((45, y, 83, y), fill=color, width=6)
        else:
            d.ellipse((44, 22, 84, 62), outline=color, width=8)
            d.arc((25, 66, 103, 128), 180, 360, fill=color, width=8)
            d.line((25, 98, 103, 98), fill=color, width=8)
        im.resize((64, 64), Image.Resampling.LANCZOS).save(icons / f'{name}{"-selected" if selected else ""}.png')
(out / 'sources.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print(f'Prepared {len(manifest)} visuals and 10 navigation icons')
