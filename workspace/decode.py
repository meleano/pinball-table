import zlib, struct, sys

def decode_png(path):
    data = open(path, 'rb').read()
    idx = 8
    idat = b''
    width, height, bitdepth, colortype = 0, 0, 0, 0
    while idx < len(data):
        ln = struct.unpack('>I', data[idx:idx+4])[0]
        typ = data[idx+4:idx+8]
        chunk = data[idx+8:idx+8+ln]
        if typ == b'IHDR':
            width, height = struct.unpack('>II', chunk[:8])
            bitdepth, colortype = struct.unpack('>BB', chunk[8:10])
        elif typ == b'IDAT':
            idat += chunk
        elif typ == b'IEND':
            break
        idx += 12 + ln
    raw = zlib.decompress(idat)
    ch = 4 if colortype == 6 else (3 if colortype == 2 else 1)
    stride = width * ch
    rows = []
    p = 0
    prev = bytearray(stride)
    for y in range(height):
        f = raw[p]; p += 1
        line = bytearray(raw[p:p+stride]); p += stride
        if f == 1:
            for i in range(stride):
                a = line[i-ch] if i>=ch else 0
                b = prev[i] if i<stride else 0
                c = line[i-ch] if i>=ch else 0
                d = prev[i-ch] if (i>=ch and i<stride) else 0
                line[i] = (line[i] + ((a+b+c+d)>>2)) & 255
        elif f == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 255
        elif f == 3:
            for i in range(stride):
                a = line[i-ch] if i>=ch else 0
                b = prev[i] if i<stride else 0
                line[i] = (line[i] + ((a+b)>>1)) & 255
        elif f == 4:
            for i in range(stride):
                a = line[i-ch] if i>=ch else 0
                b = prev[i] if i<stride else 0
                c = line[i-ch] if i>=ch else 0
                dd = prev[i-ch] if (i>=ch and i<stride) else 0
                pa, pb, pc, pd = a,b,c,dd
                pp = pa+pb+pc+pd
                line[i] = (line[i] + ((pa*1 + pb*5 + pc*3 + pd*7)>>3)) & 255
        rows.append(line)
        prev = line
    return width, height, rows



