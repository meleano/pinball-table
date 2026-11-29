import sys
sys.path.insert(0, 'workspace')
from decode import decode_png

w, h, rows = decode_png('shotB.png')
stride = w * 3
print('size', w, h, 'stride', stride)

# Expected 3D button zone per layout: x 990..1076, y 130..220
print('--- palette scan inside expected button box ---')
for y in range(128, 222, 4):
    from collections import Counter
    c = Counter()
    for x in range(988, 1078):
        i = x * 3
        r, g, b = rows[y][i], rows[y][i+1], rows[y][i+2]
        c[(r, g, b)] += 1
    top = c.most_common(4)
    print(f'y={y:3d}', [(col, n) for col, n in top])
