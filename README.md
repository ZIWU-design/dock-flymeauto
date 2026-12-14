# DOCK 底栏美化（25 款星瑞 / Flyme Auto 2.3.0）

给吉利星瑞 25 款车机（Flyme Auto 2.3.0，1920×968 @160dpi，Android 9 / API 28，机型 IHU623G）
做的一个本地自用工具：通过覆盖安装系统 UI 插件 `com.flyme.auto.systemuiplugin` 的更新层，
改掉桌面底栏（DOCK）的背景，做「轻透」和「毛玻璃」两种观感。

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

## 原理（三句话）

1. 原厂插件包 × 4 份，只在 `resources.arsc` 的几个 alpha 字节上不同 —— 但换档位要换 APK，
   而插件类被加载进 SystemUI 进程（`sharedUserId="com.android.system"`），换包必然要重启。
2. 所以真正生效的浓度不写在资源里，而是**运行时**：注入类 `BarTint` / `BarBlur` 读广播里的
   `pct`，自己 `setBackgroundDrawable()`。
3. 毛玻璃不依赖 SurfaceFlinger 的背景模糊（这台车的 SF 没开 `supports_background_blur`），
   而是 App 截一张桌面图 → 缩到 1/4 → JPEG 字节塞进广播 → 插件解码、放大、裁条、
   盒式模糊、叠色。全程不落盘、不需要存储权限。

## 目录

```
source/                     App 源码（Java，无 AndroidX）
  src/com/dockbar/dock/     MainActivity / DockPreview / ApkProvider
  res/                      图标等资源
  AndroidManifest.xml
build/
  build.ps1                 一键构建（aapt2 → javac → d8 → 组包 → zipalign → apksigner）
  assemble.py               组包脚本（resources.arsc STORED，其余 deflate 9）
  mkblur.py                 把新 classes.dex 换进原厂插件包
  extract_assets.py         从原工具里抽取四个档位基础包
  blur-src/                 注入进插件的两个类
    com/dockbar/tint/BarTint.java     轻透（纯色实时档位）
    com/dockbar/blur/BarBlur.java     毛玻璃（运行时自绘模糊）
preview/                    效果预览渲染脚本（PIL）与代表性渲染图
PRD.md                      需求/逆向记录/每版验证结论（含失败复盘）
```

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

失败复盘与实车证据都记在 `PRD.md` 的 §10.x 里，包括：为什么这台车的 SF 不支持背景模糊、
为什么系统壁纸是动态壁纸（拿不到桌面那张图）、为什么 App 写 `/sdcard` 会 EACCES。

## 免责

个人自用、非商业。改的是自己车上的系统 UI 插件，覆盖的是更新层（可卸载还原），
不动 `/system`。仓库不含任何吉利/魅族的二进制或反编译产物；如果你要二次分发，
请自行确认当地法律与车辆保修条款。