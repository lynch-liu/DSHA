import struct
path = r'C:\LOCAL\DSHA\repo\spike\tools\t103-split\build\apk\lib\x86_64\libnode.so'
f = open(path, 'rb')
d = f.read(0x40)
e_shoff = struct.unpack_from('<Q', d, 0x28)[0]
e_shentsize = struct.unpack_from('<H', d, 0x3a)[0]
e_shnum = struct.unpack_from('<H', d, 0x3c)[0]
e_shstrndx = struct.unpack_from('<H', d, 0x3e)[0]
f.seek(e_shoff)
sh = f.read(e_shentsize * e_shnum)
secs = []
for i in range(e_shnum):
    o = i * e_shentsize
    name, typ, flags, addr, off, size = struct.unpack_from('<IIQQQQ', sh, o)
    secs.append((name, typ, flags, addr, off, size))
f.seek(secs[e_shstrndx][4])
shstr = f.read(secs[e_shstrndx][5])
def sname(n):
    e = shstr.index(b'\0', n)
    return shstr[n:e].decode()
dyn = [s for s in secs if sname(s[0]) == '.dynamic'][0]
f.seek(dyn[4])
dt = {}
while True:
    b = f.read(16)
    if len(b) < 16:
        break
    tag, val = struct.unpack('<QQ', b)
    if tag == 0:
        break
    dt.setdefault(tag, []).append(val)
names = {1: 'NEEDED', 20: 'PLTREL', 24: 'BIND_NOW', 30: 'FLAGS', 0x6ffffef5: 'FLAGS_1'}
def nm(t):
    return names.get(t, hex(t))
for t in sorted(dt):
    if t in (1, 20, 24, 30, 0x6ffffef5):
        print(nm(t), [hex(v) for v in dt[t]])
# DT_NEEDED names
strtab = [s for s in secs if sname(s[0]) == '.dynstr'][0]
f.seek(strtab[4])
strdata = f.read(strtab[5])
for v in dt.get(1, []):
    e = strdata.index(b'\0', v)
    print('NEEDED:', strdata[v:e].decode())
