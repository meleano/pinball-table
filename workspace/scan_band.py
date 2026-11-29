import sys
sys.path.insert(0, 'workspace')
from decode import decode_png

w, h, rows = decode_png('shotE.png')
print('size', w, h)

def dark(x, y):
    i = x * 3
    r, g, b = rows[y][i], rows[y][i+1], rows[y][i+2]
    return r < 90 and g < 110 and b < 100

# 1) HUD band: rows with > 1000 dark px across full width (x<1010)
hud = []
for y in range(100, 245):
    cnt = sum(1 for x in range(0, 1010) if dark(x, y))
    if cnt > 1000:
        hud.append(y)
print('HUD band rows:', (hud[0], hud[-1]) if hud else None)

# 2) 3D button inside band: x 940..1100, >= 50 dark px per row
btn_rows = []
for y in hud:
    cnt = sum(1 for x in range(940, 1100) if dark(x, y))
    if cnt >= 50:
        btn_rows.append(y)
if btn_rows:
    x0 = min(x for x in range(940, 1100) if any(dark(x, y) for y in btn_rows))
    x1 = max(x for x in range(940, 1100) if any(dark(x, y) for y in btn_rows))
    print(f'3D button box: x[{x0}..{x1}] y[{btn_rows[0]}..{btn_rows[-1]}]')
    print(f'center: ({ (x0+x1)//2 }, {(btn_rows[0]+btn_rows[-1])//2 })')
