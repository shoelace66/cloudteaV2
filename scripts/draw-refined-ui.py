"""Draw the original CloudTea vector identity and export small PNGs for WeChat.

The product artwork is illustrative packaging, never SKU photography.
Run after prepare-contest-ui-assets.py if regenerating all project assets.
"""
from pathlib import Path
import json
import subprocess

ROOT = Path(__file__).resolve().parents[1] / 'wechat-miniprogram' / 'assets'
JOBS = []


def export(folder, name, body, size=64, pixels=128):
    directory = ROOT / folder
    directory.mkdir(parents=True, exist_ok=True)
    svg = f'<svg xmlns="http://www.w3.org/2000/svg" width="{size}" height="{size}" viewBox="0 0 {size} {size}">{body}</svg>'
    (directory / f'{name}.svg').write_text(svg, encoding='utf-8')
    JOBS.append({'svg': svg, 'path': str(directory / f'{name}.png'), 'width': pixels, 'height': pixels})


# One bud, one cup. A single line weight and rounded joins across the icon family.
paths = {
    'tea': '<path d="M15 34h32v5c0 10-7 17-16 17S15 49 15 39v-5ZM47 36h3a7 7 0 0 1 0 14h-8M19 59h25M31 29c0-10 6-17 16-18 1 10-5 18-16 18ZM31 29c0-8-5-13-12-14-1 8 4 14 12 14Z"/>',
    'home': '<path d="m11 29 21-18 21 18M17 25v29h30V25M27 54V38h10v16"/>',
    'store': '<path d="M16 23h32l4 31H12l4-31ZM24 25V18a8 8 0 0 1 16 0v7M26 38c5-8 12-6 12-6 1 9-5 15-12 13m0 0 8-8"/>',
    'orders': '<path d="M18 10h22l8 8v37l-8-4-8 4-8-4-8 4V12a2 2 0 0 1 2-2ZM38 10v11h10M24 31h16M24 40h10"/>',
    'profile': '<circle cx="32" cy="23" r="10"/><path d="M13 54v-3c0-10 8-17 19-17s19 7 19 17v3"/>',
    'leaf': '<path d="M15 47C8 25 25 11 51 12c1 25-12 43-34 34ZM14 52l26-27M26 39V27M33 33h11"/>',
    'clock': '<circle cx="32" cy="32" r="21"/><path d="M32 18v15l10 6"/>',
    'gift': '<path d="M13 29h38v25H13V29ZM9 21h46v9H9v-9ZM32 21v33M32 21c-16 1-21-6-15-11 7-5 15 11 15 11Zm0 0s8-16 15-11c6 5 1 12-15 11Z"/>',
    'cup': '<path d="M12 27h34v9c0 11-7 18-17 18S12 47 12 36v-9ZM46 29h4a8 8 0 0 1 0 16h-7M17 59h25M24 8c-5 7 5 7 0 14M35 8c-5 7 5 7 0 14"/>',
    'camera': '<path d="M11 20h11l4-7h13l4 7h10v32H11V20Z"/><circle cx="32" cy="35" r="10"/>',
    'cart': '<path d="M8 12h7l6 30h29l6-22H17M25 49a3 3 0 1 0 0 6 3 3 0 0 0 0-6ZM46 49a3 3 0 1 0 0 6 3 3 0 0 0 0-6Z"/>',
    'truck': '<path d="M8 18h29v27H8V18ZM37 28h12l8 10v7H37V28ZM43 28v10h13"/><circle cx="19" cy="48" r="6"/><circle cx="46" cy="48" r="6"/>',
    'review': '<path d="M12 12h40v32H31L19 53v-9h-7V12ZM21 23h22M21 32h15"/>',
    'heart': '<path d="M32 53 13 35C-3 17 21 5 32 22 43 5 67 17 51 35L32 53Z"/>',
    'share': '<path d="M21 26H12v29h40V26h-9M32 39V8M20 20 32 8l12 12"/>',
    'search': '<circle cx="28" cy="28" r="16"/><path d="m40 40 14 14"/>',
    'pin': '<path d="M48 27c0 13-16 29-16 29S16 40 16 27a16 16 0 0 1 32 0Z"/><circle cx="32" cy="27" r="5"/>',
    'settings': '<path d="m27 9-2 7-7 4-7-1-5 9 5 5v8l-3 5 7 8 7-2 7 3 3 6 10-2 1-7 6-5 7-1 2-10-6-4-2-7 2-7-9-5-6 5h-8Z" transform="translate(2 -2) scale(.94)"/><circle cx="32" cy="32" r="9"/>',
    'arrow': '<path d="M12 32h38M36 18l14 14-14 14"/>',
}
colors = {'green': '#285344', 'muted': '#7c897e', 'gold': '#aa8956', 'cream': '#f6ecd5'}
for name, body in paths.items():
    for tone, color in colors.items():
        export('icons', f'{name}-{tone}', f'<g fill="none" stroke="{color}" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">{body}</g>')

for name in ['home', 'store', 'orders', 'profile', 'guide']:
    for suffix, color in [('', colors['muted']), ('-selected', colors['green'])]:
        export('tabs', name + suffix, f'<g fill="none" stroke="{color}" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round">{paths["tea" if name == "guide" else name]}</g>', pixels=96)

bar = '<svg xmlns="http://www.w3.org/2000/svg" width="750" height="168" viewBox="0 0 750 168"><path d="M0 47H253C291 47 291 45 310 25C325 9 343 3 375 3S425 9 440 25C459 45 459 47 497 47H750V168H0Z" fill="#fffdf8"/><path d="M0 47H253C291 47 291 45 310 25C325 9 343 3 375 3S425 9 440 25C459 45 459 47 497 47H750" fill="none" stroke="#e4e7dd" stroke-width="1.5"/></svg>'
(ROOT / 'icons/nav-surface.svg').write_text(bar, encoding='utf-8')
JOBS.append({'svg': bar, 'path': str(ROOT / 'icons/nav-surface.png'), 'width': 1500, 'height': 336})

# Original, matched product illustrations. No claim of product photography.
defs = '''<defs>
 <linearGradient id="paper" x2="0.8" y2="1"><stop stop-color="#f4f1e7"/><stop offset="1" stop-color="#e6e5d9"/></linearGradient>
 <linearGradient id="white" x2="1" y2="0.7"><stop stop-color="#fcfcf7"/><stop offset=".55" stop-color="#f7f6eb"/><stop offset="1" stop-color="#c8d2ca"/></linearGradient>
 <linearGradient id="green" x2="1" y2="0"><stop stop-color="#163c31"/><stop offset=".4" stop-color="#3a6551"/><stop offset="1" stop-color="#234b3d"/></linearGradient>
 <linearGradient id="red" x2="1" y2="0"><stop stop-color="#603e2d"/><stop offset=".4" stop-color="#956a4a"/><stop offset="1" stop-color="#6e4933"/></linearGradient>
 </defs>'''
base = defs + '<rect width="600" height="600" fill="url(#paper)"/><circle cx="410" cy="180" r="210" fill="#ffffff" opacity=".22"/><path d="M0 500 600 440v160H0Z" fill="#d4d8c9" opacity=".3"/>'
leaf = '<path d="M0 0C-14-35-8-59 7-75 27-38 22-15 0 0Z" fill="#658265"/><path d="M0 0 6-55" fill="none" stroke="#b9c6a0" stroke-width="2"/>'
for name, tint, word, sub in [('black-tea','red','蜜香红茶','HONEY BLACK TEA'),('oolong-tea','green','清香乌龙','GAOSHAN OOLONG')]:
    body = base + f'''<ellipse cx="295" cy="466" rx="169" ry="22" fill="#536750" opacity=".12"/>
    <rect x="189" y="151" width="220" height="296" rx="27" fill="url(#{tint})"/>
    <ellipse cx="299" cy="154" rx="110" ry="28" fill="#{'af8963' if tint=='red' else '567862'}"/>
    <ellipse cx="299" cy="148" rx="100" ry="21" fill="none" stroke="#ead5a3" stroke-opacity=".45" stroke-width="2"/>
    <rect x="248" y="211" width="100" height="177" rx="2" fill="#eee8d5"/>
    <text x="298" y="239" text-anchor="middle" font-family="Georgia" font-size="10" letter-spacing="2" fill="#566650">CLOUDTEA</text>
    <path d="M285 252h26" stroke="#b99b65"/>
    <text x="298" y="284" text-anchor="middle" font-family="Microsoft YaHei" font-size="23" fill="#3c5944">{word[:2]}</text>
    <text x="298" y="317" text-anchor="middle" font-family="Microsoft YaHei" font-size="23" fill="#3c5944">{word[2:]}</text>
    <text x="298" y="363" text-anchor="middle" font-family="Georgia" font-size="7" letter-spacing=".8" fill="#8e7956">{sub}</text>
    <g transform="translate(420 467) rotate(50)">{leaf}</g><g transform="translate(440 455) rotate(105) scale(.75)">{leaf}</g>'''
    export('visual', name, body, 600, 720)

bowl = base + '''<ellipse cx="301" cy="456" rx="187" ry="26" fill="#536750" opacity=".10"/>
 <ellipse cx="300" cy="416" rx="168" ry="31" fill="url(#white)" stroke="#c4cec3" stroke-width="2"/>
 <ellipse cx="300" cy="410" rx="125" ry="20" fill="#ced7cb"/>
 <path d="M162 275H438C422 365 373 408 300 408S177 365 162 275Z" fill="url(#white)" stroke="#c4cec3" stroke-width="2"/>
 <path d="M184 307c44-24 70-10 104 7 52-37 91-16 127-35" fill="none" stroke="#728e8a" stroke-width="3" opacity=".65"/>
 <path d="M197 320c51-11 63 4 83 8 45-18 67-4 113-17" fill="none" stroke="#a5b6a1" stroke-width="2"/>
 <ellipse cx="300" cy="276" rx="140" ry="28" fill="#e1e8dc" stroke="#bdcbbf" stroke-width="2"/>
 <path d="M154 259q31-63 146-65 115 2 146 65Z" fill="url(#white)" stroke="#c5cfc5" stroke-width="2"/>
 <ellipse cx="300" cy="258" rx="146" ry="22" fill="url(#white)" stroke="#bbc8bc" stroke-width="2"/>
 <path d="M281 195v-12q19-16 38 0v12" fill="url(#white)" stroke="#c4cec3" stroke-width="2"/>
 <g transform="translate(134 429) rotate(-36) scale(.8)">''' + leaf + '</g>'
export('visual','porcelain-gaiwan',bowl,600,720)
gift = base + '''<ellipse cx="300" cy="468" rx="202" ry="22" fill="#536750" opacity=".12"/>
 <path d="m129 205 233-50 127 86-235 58Z" fill="#507460"/>
 <path d="m129 205 125 94v163L129 364Z" fill="#214b3a"/>
 <path d="m254 299 235-58v164l-235 57Z" fill="url(#green)"/>
 <path d="m208 188 127 91 40-10-128-90Z" fill="#d1b878"/>
 <path d="m335 279 40-10v163l-40 10Z" fill="#ba9d60"/>
 <path d="m270 327 45-12v75l-45 12Z" fill="#eae3cd"/>
 <path d="m284 337 17-4m-17 10 17-4m-17 10 17-4m-17 10 17-4" stroke="#6c8064" stroke-width="2"/>
 <path d="M315 231c-80-5-87-44-64-49 25-6 64 49 64 49Zm0 0s4-63 31-66c33-4 33 38-31 66Z" fill="none" stroke="#dbc38b" stroke-width="9" stroke-linecap="round"/>
 <g transform="translate(449 464) rotate(79) scale(.8)">''' + leaf + '</g>'
export('visual','tea-gift-box',gift,600,720)
subprocess.run(['node', str(Path(__file__).with_name('render-ui-vectors.cjs'))], input=json.dumps(JOBS), text=True, encoding='utf-8', check=True)
print('Exported CloudTea vector icons, curved navigation and four product illustrations.')
