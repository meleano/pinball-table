import sys
sys.path.insert(0, 'workspace')
import sys
from decode import decode_png
from collections import Counter

w, h, rows = decode_png(sys.argv[1] if len(sys.argv) > 1 else 'shotB.png')

def bucket(xx, yy):
    i = (yy * w + xx) * 3
    return rows[yy][i], rows[yy][i+1], rows[yy][i+2]

# coarse grid: every 16px x 16px, mode color in 4x4 neighborhood
print('--- coarse grid (every 16px) ---')
for y in range(80, 260, 16):
    line = ''
    for x in range(0, 1080, 16):
        c = Counter()
        for yy in range(y, min(y+4, h), 2):
            for xx in range(x, min(x+4, w), 2):
                c[bucket(xx, yy)] += 1
        col, n = c.most_common(1)[0]
        line += f'[{col[0]},{col[1]},{col[2]}]'
    print(f'y={y:3d} {line}')
