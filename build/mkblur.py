"""把改过的 classes.dex 塞回插件 apk（其余条目原样保留，含 resources.arsc 的档位 alpha 补丁）。

用法：
    python mkblur.py <原插件apk> <新classes.dex> <输出apk>

注意：
- 只替换 classes.dex，其余条目按原压缩方式原样写回（resources.arsc/.so 保持 STORED）。
- 输出后仍需 zipalign -p 4 + apksigner（platform 密钥）重签，重打包必丢原签名。
"""
import sys, zipfile

orig, dex_path, out_apk = sys.argv[1], sys.argv[2], sys.argv[3]

with open(dex_path, 'rb') as f:
    dex = f.read()

zin = zipfile.ZipFile(orig)
zout = zipfile.ZipFile(out_apk, 'w')
replaced = False
for info in zin.infolist():
    if info.filename == 'classes.dex':
        # 保持原包的压缩方式（原厂把 classes.dex 存为 STORED，这里照抄，避免行为差异）
        zout.writestr('classes.dex', dex, compress_type=info.compress_type, compresslevel=9)
        replaced = True
        continue
    zout.writestr(info, zin.read(info.filename))
zout.close()
zin.close()

if not replaced:
    raise SystemExit('ERROR: classes.dex not found in %s' % orig)
print('OK %s -> %s' % (dex_path, out_apk))
