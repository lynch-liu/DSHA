# t63 attempt-3 continuation swap: installable dual-ABI shell (s1apk-form.apk,
# t23-verified installable) + new classes.dex + new x86_64 .so set
# (bridge RTLD_LAZY + logshim + libnode + libc++_shared). .so entries STORED,
# every other entry keeps its original compress_type.
import zipfile, shutil, os

SHELL = r'C:\LOCAL\DSHA\repo\out\s1-apk-form\s1apk-form.apk'
BUILD = r'C:\LOCAL\DSHA\repo\spike\tools\t103-split\build'
OUTDIR = r'C:\LOCAL\DSHA\.tmp-t63-apks'
OUT = os.path.join(OUTDIR, 'swap-final2.apk')
TMP = os.path.join(OUTDIR, 'swap-final2-unsigned.apk')
os.makedirs(OUTDIR, exist_ok=True)

REPL = {
    'classes.dex': os.path.join(BUILD, 'dex', 'classes.dex'),
    'lib/x86_64/libnode-runner-bridge.so': os.path.join(BUILD, 'jni', 'x86_64', 'libnode-runner-bridge.so'),
    'lib/x86_64/liblogshim.so': os.path.join(BUILD, 'jni', 'x86_64', 'liblogshim.so'),
    'lib/x86_64/libnode.so': os.path.join(BUILD, 'apk', 'lib', 'x86_64', 'libnode.so'),
    'lib/x86_64/libc++_shared.so': os.path.join(BUILD, 'apk', 'lib', 'x86_64', 'libc++_shared.so'),
}

zin = zipfile.ZipFile(SHELL, 'r')
zout = zipfile.ZipFile(TMP, 'w', zipfile.ZIP_DEFLATED)
for item in zin.infolist():
    data = zin.read(item.filename)
    if item.filename in REPL:
        with open(REPL[item.filename], 'rb') as f:
            data = f.read()
        is_so = item.filename.startswith('lib/')
        zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
        zi.compress_type = zipfile.ZIP_STORED if is_so else zipfile.ZIP_DEFLATED
        zi.external_attr = item.external_attr
        zout.writestr(zi, data)
        print('replaced', item.filename, len(data))
    else:
        zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
        zi.compress_type = item.compress_type
        zi.external_attr = item.external_attr
        zi.create_system = item.create_system
        zout.writestr(zi, data)
zout.close(); zin.close()
shutil.move(TMP, OUT)
print('wrote', OUT, os.path.getsize(OUT))
