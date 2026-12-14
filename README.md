# DOCK 底栏美化（25 款星瑞 / Flyme Auto 2.3.0）

给吉利星瑞 25 款车机（Flyme Auto 2.3.0，）做的一个本地自用工具：通过覆盖安装系统 UI 插件改掉桌面底栏（DOCK）的背景，做「轻透」和「毛玻璃」两种观感。

**这个仓库只提供源码与构建脚本，不含任何厂商二进制文件**：不附带原厂插件 APK、
不附带打包好的成品包、不附带签名私钥。想复现请自备原厂插件与平台签名密钥（见下）。

## 它能做什么

- 底栏（`flyme_auto_car_bottom_system_bar` 的根节点 `CarSystemBarView`）背景换成
  指定浓度的 `#202429` 半透明，或换成「当前桌面壁纸被模糊后」的玻璃条。
- 4 档浓度 5% / 10% / 20% / 80%，选中后广播下发，**不用重装、不用重启**。
- 只作用于底栏：顶栏（`car_left_system_bar`）根节点是同一个类，靠
  `getLocationOnScreen().y >= screenH/2` 过滤掉。

## 效果

毛玻璃（左：现状纯色 ／ 右：壁纸模糊后的玻璃条）：

![毛玻璃对比](docs/img/bar-compare.png)

雪湖壁纸下的观感：

![雪湖](docs/img/glass-snow.png)

实车底栏原样（改之前，1920×112 那一条）：

![实车底栏](docs/img/real-bar.png)




## 构建

需要：JDK 17、Android build-tools（aapt2 / zipalign / apksigner / d8）、
`platforms/android-33/android.jar`、smali/baksmali 2.5.2。

```powershell
# 1) 准备四个档位基础包（从原厂插件 copy 出 4 份，只改 arsc 的 alpha 字节）
python build/extract_assets.py
# 2) 构建 App（产物名在 build.ps1 里硬编码）
powershell -NoProfile -ExecutionPolicy Bypass -File build/build.ps1
# 3) 生成注入后的插件包
python build/mkblur.py <原厂插件.apk> <注入后的classes.dex> <输出.apk>
```

签名：`apksigner sign --key platform.pk8 --cert platform.x509.pem`。密钥不随仓库提供 ——
需要与车机系统一致的平台签名（AOSP testkey 或车厂自己的 key），否则插件更新装不上。

## 版本线

| 版本 | vc | 说明 |
|---|---|---|
| v1.14 | 19 | 轻透正式版（浓度写在 arsc，换档需重启） |
| v1.15 / v1.16 | 23 / 24 | 轻透实时版：浓度改运行时，点档位即生效 |
| v2.0 / v2.1 / v2.2 | 19–22 | 毛玻璃探索：注入 Flyme blur 失败 → 自绘模糊 |
| v2.3 | 25 | 毛玻璃修复：底图走广播，不再依赖存储权限 |



## 免责

个人自用、非商业。改的是自己车上的系统 UI 插件，覆盖的是更新层（可卸载还原），
不动 `/system`。仓库不含任何吉利/魅族的二进制或反编译产物；如果你要二次分发，
请自行确认当地法律与车辆保修条款。
