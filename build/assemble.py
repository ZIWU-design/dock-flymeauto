import sys, zipfile, os

base_apk = sys.argv[1]
dex_path = sys.argv[2]
assets_dir = sys.argv[3]
out_apk = sys.argv[4]

zin = zipfile.ZipFile(base_apk)
zout = zipfile.ZipFile(out_apk, 'w')

# copy aapt2 output, keep resources.arsc stored, others deflate
for info in zin.infolist():
    data = zin.read(info.filename)
    if info.filename == 'resources.arsc':
        comp = zipfile.ZIP_STORED
    else:
        comp = zipfile.ZIP_DEFLATED
    zout.writestr(info.filename, data, compress_type=comp, compresslevel=9)

# classes.dex
with open(dex_path, 'rb') as f:
    dex = f.read()
zout.writestr('classes.dex', dex, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)

# assets
for name in sorted(os.listdir(assets_dir)):
    if not name.endswith('.apk'):
        continue
    p = os.path.join(assets_dir, name)
    with open(p, 'rb') as f:
        data = f.read()
    zout.writestr('assets/' + name, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    print('asset %-10s raw %6.2f MB -> stored' % (name, len(data) / 1048576))

zout.close()
zin.close()
print('unsigned apk %.2f MB' % (os.path.getsize(out_apk) / 1048576))
