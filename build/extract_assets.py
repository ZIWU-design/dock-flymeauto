import zipfile, os
src = r'F:\Desktop\测试文件夹\傻瓜式透明_v1.41.apk'
dst = r'F:\Desktop\测试文件夹\DOCK-TEST\assets'
os.makedirs(dst, exist_ok=True)
z = zipfile.ZipFile(src)
for n in ['b10', 'b20', 'b30', 'b50', 'b80']:
    data = z.read('assets/%s.apk' % n)
    p = os.path.join(dst, '%s.apk' % n)
    with open(p, 'wb') as f:
        f.write(data)
    print(n, '%.2f MB' % (len(data) / 1048576))
print('total %.2f MB' % (sum(os.path.getsize(os.path.join(dst, f)) for f in os.listdir(dst)) / 1048576))
