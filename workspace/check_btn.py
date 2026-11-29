import sys
sys.path.insert(0, 'workspace')
from decode import decode_png

w, h, rows = decode_png('shotB.png')
print('size', w, h)

def px(x, y):
    i = (y * w + x) * 4
    return rows[y][i], rows[y][i+1], rows[y][i+2]

found = {}
for y in range(120, 240, 2):
    cnt = 0; xmin = 9999; xmax = 0
    for x in range(900, 1100):
        r, g, b = px(x, y)
        if r < 90 and g < 110 and 90 < b < 170 and (r + g + b) > 120:
            cnt += 1
            xmin = min(xmin, x); xmax = max(xmax, x)
    if cnt >= 30:
        found[y] = (cnt, xmin, xmax)
for y in sorted(found):
    print(f'y={y:3d} btn_px={found[y][0]:3d} x[{found[y][1]:3d}..{found[y][2]:3d}]')
