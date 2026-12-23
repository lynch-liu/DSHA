import struct, sys

def local_data_offsets(path):
    data = open(path, 'rb').read()
    i = data.rfind(b'PK\x05\x06')
    if i < 0:
        raise SystemExit('no EOCD')
    cd_off = struct.unpack('<I', data[i+16:i+20])[0]
    print('file size', len(data), 'eocd at', i, 'cd_off', cd_off, 'cd_off+eocd?', i - cd_off)
    p = cd_off
    out = []
    while p + 46 <= len(data) and data[p:p+4] == b'PK\x01\x02':
        (nlen, elen) = struct.unpack('<HH', data[p+28:p+32])
        lho = struct.unpack('<I', data[p+42:p+46])[0]
        name = data[p+46:p+46+nlen].decode()
        if lho + 30 < len(data) and data[lho:lho+4] == b'PK\x03\x04':
            (lnlen, lelen) = struct.unpack('<HH', data[lho+26:lho+30])
            doff = lho + 30 + lnlen + lelen
            out.append((name, doff))
        p += 46 + nlen + elen
    return out

for path in sys.argv[1:]:
    print('==', path)
    ok = True
    for name, doff in local_data_offsets(path):
        if name.startswith('lib/'):
            a = doff % 16384 == 0
            ok = ok and a
            print(f'{name:42s} local_data_off={doff:>10d} aligned16k={a}')
        elif name == 'resources.arsc':
            a = doff % 4 == 0
            ok = ok and a
            print(f'{name:42s} local_data_off={doff:>10d} aligned4={a}')
    print('ALL_16K_AND_ARSC4:', ok)
