import zipfile, os, sys, hashlib

shell = r'C:\LOCAL\DSHA\repo\spike\evidence\T103-BRIDGE-FIX\swap2-x64-signed.apk'
build = r'C:\LOCAL\DSHA\repo\spike\tools\t103-split\build'
outdir = r'C:\LOCAL\DSHA\repo\spike\evidence\T103-BRIDGE-FIX'
out = os.path.join(outdir, 'swap4.apk')

dex = open(os.path.join(build, 'dex', 'classes.dex'), 'rb').read()
libdir = os.path.join(build, 'apk', 'lib', 'x86_64')

zin = zipfile.ZipFile(shell)
with zipfile.ZipFile(out, 'w') as z:
    for i in zin.infolist():
        data = zin.read(i.filename)
        if i.filename == 'classes.dex':
            data = dex
        elif i.filename.startswith('lib/x86_64/'):
            data = open(os.path.join(libdir, os.path.basename(i.filename)), 'rb').read()
        zi = zipfile.ZipInfo(i.filename)
        zi.compress_type = i.compress_type
        z.writestr(zi, data)
zin.close()
print('wrote', out, os.path.getsize(out))
