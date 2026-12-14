# DOCK 底栏美化 · 开发文档（PRD）

> 本文档只记录**已确认/已验证**的内容，作为后续迭代的唯一依据。
> 最后更新：2026-12-09 · 当前版本 v1.14（versionCode 19）· 下一版规划 v2.0（毛玻璃）

---

## 1. 项目定位

| 项 | 内容 |
| --- | --- |
| 产品名 | DOCK 底栏（App 显示名「DOCK 底栏」） |
| 包名 | `com.dockbar.dock` |
| 性质 | 个人自用、非官方、本地侧载，不上架任何应用商店 |
| 适用车型 | 25 款星瑞 · Flyme Auto 2.3（车机 API 28，屏幕 1920×968 @160dpi，即 1920×968dp） |
| 核心目标 | 只调整系统底栏（Dock）**底色不透明度**，让桌面壁纸透出来 |
| 明确不做 | 不改播放小窗（`com.flyme.auto.mediacontrol`）、不改地图组件、不改应用建议小卡片、不改系统分区文件 |

**一句话原理**：把系统界面插件 `com.flyme.auto.systemuiplugin` 用一个「预构建 + 平台签名」的同版本包覆盖安装成更新层（`/data/app`），底栏颜色随之改变；还原 = 卸载更新层。

---

## 2. 已确认的技术事实（不可推翻的结论）

1. **档位包的差异只在 `resources.arsc` 的 4 个 alpha 字节**。
   底栏底色 `#202429` 在 arsc 中是 little-endian `B G R A`，起始 3 字节固定为 `29 24 20`，alpha 在第 4 字节。
   命中偏移 `1135264 / 1135280 / 1147528 / 1147544`；`1147512` 那处 alpha 恒为 `FF`（属另一资源，不可动）。

2. **alpha 与百分比换算**
   `5% = 0x0D`、`10% = 0x1A`、`15% = 0x26`、`20% = 0x33`、`30% = 0x4D`、`50% = 0x80`、`60% = 0x99`、`80% = 0xCC`。

3. **车机系统签名 = AOSP platform testkey**
   指纹 `C8:A2:E9:BC:CF:59:7C:2F:…:1F:51:19:2A:B8`（SHA-256 `c8a2e9bccf59…192ab8`）。
   即 `build/target/product/security/platform.x509.pem`，**不是** AOSP 默认 `testkey`（`a40da80a…`）。
   → App 自签 platform key 后自动获得 `INSTALL_PACKAGES`（signature 级），静默安装通道可用。

4. **「装上了」不等于「生效」** —— 已闭环（2026-12-09）
   v1.4 起能成功装成 `26091070`（自检显示更新层版本与时间）；2026-12-09 实车装 10%/20% 档 + 长按 OK 键重启后**底栏透明度真实生效**（20% 时壁纸透出、10% 时浅色底栏可见），首次免责声明弹窗字号合适。方案（platform 签名 + 覆盖更新层）确认可用。

5. **毛玻璃（高斯模糊）当前版本做不了可控开关**（v1.5 尝试后被否决，v2.0 重新攻关，见 §10）
   - 插件资源里只有 `attr/blurRadius`、`colorBlurredBg`、`color/fa_blurred_bg(_dark)`、`integer/fa_blur_radius_dialog`、`dimen/bar_editro_blur_corner_radius`；
   - 全量扫 `res/**/*.xml` 对 `attr/blurRadius`（字节 `77 00 04 7F`）**零命中** → 资源层无现成开关，模糊半径在 dex 常量里。

6. **重新打包 = 丢签名**
   从已有档位包改 alpha 后重新 zip，会把 v2 签名块抹掉，导致安装报
   `INSTALL_PARSE_FAILED_NO_CERTIFICATES: Failed to collect certificates`。
   → 结论：**档位包一律用原版未改结构的包**；确需自制时必须用 platform key 重签。

---

## 3. 功能需求（当前版本已实现）

### 3.1 启动与免责声明（首次必弹）
- 首次打开弹出「使用前请确认」，同意后写 `SharedPreferences("dock") → agreed_v1=true`，不再弹。
- 文案（固定）：
  > 本工具为个人自用、非官方程序，仅调整底栏底色的不透明度，不涉及播放小窗、地图组件、应用建议小卡片，也不修改系统文件。
  > 原理：以「覆盖更新层」的方式替换 `com.flyme.auto.systemuiplugin`，还原即卸载该层。
  > 风险：修改车机原生界面可能导致界面异常、配置丢失，甚至影响质保。行车途中请勿操作，后果自负。
- 按钮：右「同意」/ 左「退出」。点「退出」直接 `finish()`。
- **尺寸要求（针对 1920×1080 车机，用户明确要求放大）**：

| 元素 | 规格 |
| --- | --- |
| 弹窗宽度 | `min(屏宽 68%, 780dp)`，1080p 下约 1300px |
| 标题 | 22sp，加粗，`#E9F0F7` |
| 正文 | 17sp，色 `#9AAABF`，`setLineSpacing(10dp, 1f)` |
| 正文容器 | `ScrollView`，`WRAP_CONTENT`（超高时只滚正文，按钮常驻） |
| 按钮 | 17sp，正向按钮用主色加粗 |
| 内边距 | 26 / 22 / 26 / 10 dp，圆角 20dp，描边 1dp |

### 3.2 底栏浓度选择（4 档，固定）
| 档位 | 名称 | 说明 | alpha | 资源 |
| --- | --- | --- | --- | --- |
| 5% | 极轻 | 几乎完全复原，只剩一点影子 | 0x0D | `assets/b5.apk` |
| 10% | 很轻 | 桌面几乎复原，只留一层薄纱 | 0x1A | `assets/b10.apk` |
| 20% | 轻透 | 桌面颜色透得出，图标依然清楚 | 0x33 | `assets/b20.apk` |
| 80% | 接近原厂 | 几乎原厂浓度，仅轻微通透 | 0xCC | `assets/b80.apk` |

- 资源名规则：`"b" + 百分比 + ".apk"`。
- 四档按钮排一行，选中态：底色主色 + 文字 `#0B1220`。
- 默认选中「很轻 10%」；若能读到已装档位则自动跳到对应档位。
- 切档时大预览实时更新：底栏色 `argb(alpha, 0x29,0x24,0x20)`，图标按底色亮度切黑/白。
- **要求**：50%、30%、毛玻璃档位均已删除，不得再出现。

### 3.3 大预览
- 用从用户实拍截图里抠出的真实底栏线性图标 sprite（`res/drawable-nodpi/dock_ic_{car,temp,seat,360,bolt,phone,grid}.png`）。
- 浅色桌面底 + 一条模拟底栏，按档位 alpha 叠色，直观展示通透程度。
- 下方一行说明：`<档位说明> · 不透明度 <N>%`。

### 3.4 安装（双通道 + 结果回执）
1. 从 assets 拷出对应档位包到私有目录；
2. **优先静默安装**：`PackageInstaller` 会话提交，靠 platform key 带来的 `INSTALL_PACKAGES` 权限直接装；
3. 静默通道抛异常 → **回退系统安装界面**（`ACTION_INSTALL_PACKAGE` + FileProvider `com.dockbar.dock.apk`）；
4. 用 `PendingIntent` + 自定义 action `com.dockbar.dock.INSTALL_RESULT` 接收结果；
5. 安装后记录安装前版本，下次回到前台自动比对，提示「✔ 已被替换为 …」或「⚠ 版本没变」。

### 3.5 车机自检
显示内容（三行）：
1. 插件 `versionName · versionCode`
2. `当前  <档位名> <N>% 浓度`；解析失败显示「原厂浓度」
3. `签名 <证书 SHA-256 前 12 位> · 更新 <MM-dd HH:mm>`

**解析规则（v1.11 修复过的坑，务必保留）**
- 版本名形如 `2.0.0.(fs11a3)(26091070)(a80)`；
- 必须用正则 `\(a(\d{1,2})\)` 取**末尾括号内的标记**；
- ❌ 禁止用 `(a(\d{1,2}))` —— 会先命中 `fs11a3` 里的 `a3`，永远显示「自定义 3% 浓度」，并导致档位按钮无法自动定位。

### 3.6 环境诊断面板
- 入口：自检卡右上「诊断」。
- 内容：本应用版本/UID/是否持有 `INSTALL_PACKAGES`、车机型号与 API、关键系统包列表（包名、版本、签名前 12 位、sourceDir、是否系统应用）。
- 「复制」按钮：整段诊断文本进剪贴板。

### 3.7 导出原厂插件
- 优先读 `/system/app/GeelyAutoSystemUIPlugin/GeelyAutoSystemUIPlugin.apk`，回退到 `sourceDir`；
- 写到 `Download/DOCK原厂插件_<vc>.apk`（需 `WRITE_EXTERNAL_STORAGE` 运行时权限）；
- 用途：拿到车上**真正在用**的原厂插件，后续要按它重做档位包。

### 3.8 还原原厂
- 优先 `DELETE_PACKAGES` 静默卸载更新层；
- 失败则跳插件详情页让用户点「卸载更新」；
- 均提示「长按 OK 键 10 秒以上重启车机后生效」。

---

## 4. 视觉规范（已定稿）

### 4.1 配色
| 用途 | 值 |
| --- | --- |
| 主色 accent | **`#65B5F0`**（用户指定色卡实测均值 RGB 101,181,240） |
| 页面背景 | 上 `#0A0E13` → 下 `#111A25` 纵向渐变 |
| 卡片 | `#151B25`，描边 `#222C3A`，圆角 16dp |
| 主文字 | `#E9F0F7` |
| 次文字 | `#9AAABF` |
| 弱文字 | `#6C7A8E` |
| 未选档位底 | `#1B2331` |
| 选中档位文字 | `#0B1220` |

主色只用于：分区标题左侧竖条、选中档位胶囊、主按钮、弹窗正向按钮文字。

### 4.2 应用图标（自适应）
- `res/mipmap-anydpi-v26/ic_launcher.xml` + `roundIcon`，同时保留 5 个尺寸 PNG（48/72/96/144/192）兜底。
- 背景：`ic_launcher_bg.xml` 纵向轻微渐变 `#4A86DF → #68A4EE`，圆角 22%。
- 前景 `ic_launcher_fg.xml`（108 单位画布）：

| 元素 | 坐标 | 说明 |
| --- | --- | --- |
| 白色圆角方块 | x 46–66，y **29–49**，圆角 6 | 纯白 100%，v1.12 已下移 9 单位 |
| 胶囊 | x 24–84，y 62–82，圆角 10 | `#33121A2A` 半透明深色玻璃 |
| 四个小方块 | 居中于胶囊，边长 8，y 68–76 | 纯白，alpha 依次 255 / 205 / 150 / 95（不同透明度白色） |

- 必须用 `Image.alpha_composite` 叠加（PIL 直接写 alpha 会发灰），脚本 `mkicon4.py` 同时输出 PNG 与 512px 预览。
- 历史问题已解决：早期非自适应图标会被车机套一层大白框，v1.5 起因改用自适应图标消失。

### 4.3 排版与适配
- **实车屏幕基线（2026-12-09 诊断确认，勿再猜）**：`1920×968 @160dpi` → 逻辑尺寸就是 1920×968dp（1dp = 1px），属超宽矮屏。之前按 1280×720dp / 960×540dp 做验证都是错误假设，只能当兜底回归。
- **自适应缩放 `uiScale`**：`uiScale = clamp(min(屏宽dp/1000, 屏高dp/640), 0.85, 1.45)`，所有 `dp()`、字号都乘这个系数；弹窗字号用 `22/17 / uiScale` 反向抵消，保证免责声明在任何分辨率下视觉尺寸恒定。
  - 实车 1920×968dp → `min(1.92, 1.5125)` 被上限截为 **1.45**（v1.14 之前上限是 1.30，实车上显得整体偏小，已上调）。
  - 960×540dp → 取地板 0.85；1280×720dp（旧假设）→ 1.125。
- **内容宽度 `contentRatio`（v1.14 定稿 0.88）**：内容栏与底部操作区宽度 = `屏宽 * 0.88`（实车 1690px），水平居中，两侧各留 ~115px；硬上限 `屏宽 - 36dp*uiScale` 防溢出。
  - 历史教训：固定限宽 880dp 在 1920dp 宽屏上只占 60% 宽度，用户真实反馈「整体偏小、没有 v1.12 大」；v1.12 是无上限、近似铺满的。0.96 又太满（等同用户否决过的「预览横跨整屏」），0.88 是折中值。
- **底部主按钮**：吸底、高 38dp、圆角 14dp、字号 15sp。
- **档位胶囊**：字号 14.5sp、上下内边距 6dp、间距 6dp，四档等分。
- **诊断按钮**：字号 12.5sp、内边距 16/6 dp（v1.14 放大过，勿改小）。
- **浓度卡片内部结构**（v1.14 定稿）：内边距 12/10/12/12 → 档位胶囊行 → 预览（MATCH_PARENT 宽、高 42dp、上间距 7dp）→ 档位说明行（11sp、单行、超长省略、上间距 4dp），说明行**固定留在预览正下方、卡片内**。
- **预览区**：宽度与档位胶囊行等宽（卡片内宽，即 MATCH_PARENT），不做独立限宽；底栏占预览高度的 0.29–0.87。
- **运行状况行**：吸底区第一行，位于安装按钮正上方，11.5sp、**固定 2 行高（`setLines(2)`）**、下间距 6dp；常态显示 `准备就绪 · 选好浓度后点下方「安装」，装完长按 OK 键重启`，安装/还原过程中显示进度与结果。与卡片内的说明行**分开两处**，不要再合并。
- **防跳动约束（v1.14 加）**：整页是「上下留白均分居中」的，任何控件的行数变化都会导致全局上下位移，因此所有会变文案的控件高度必须恒定：① 运行状况行固定 2 行；② 自检正文 `setMinLines(3)`；③ 安装校验结果（`✔ 插件已被替换为…` / `⚠ 版本没变`）不再写进自检正文，改写到运行状况行，避免自检卡在安装完成的瞬间多出一行。
- 一屏结构：标题 + 副标题 → 车机自检卡 → 「选择底栏浓度」→ 四档 chips → 大预览（与胶囊等宽）→ 说明行（卡片内）→ 运行状况行 → 主按钮 → 还原按钮 + 提示；内容不足一屏时上下留白均分（居中），超出时滚动。

**排版踩坑（勿重犯）**：① 说明行挪出卡片、与状态行合并成两行块省高度 → 宽屏下说明离预览太远，已否决；② 说明行留在卡片内但卡片底部不留白 → 紧屏下贴边框，已否决；③ 内容固定限宽 880dp → 在 1920dp 超宽屏上只占 60%，实车显小，已否决；④ **文案行数变化会让整页上下窜**（运行状况行 1↔2 行、自检正文 3↔4 行），实车表现为「调浓度时红框内文字和预览整体上移」，必须靠固定行数解决，见上方「防跳动约束」；⑤ 改版式必须在 `wm size 1920x968` + `wm density 160`（实车真实条件）下截图并 `uiautomator dump` 核验，再用 320/240dpi 做兜底回归，不能只看一种。

---

## 5. 文案规范（固定，勿随意改）
- 副标题：`25 款星瑞 Flyme Auto 2.3`
- 底部提示：`只覆盖插件更新层不改系统文件 · 装完长按 OK 键 10 秒以上重启生效`
- 安装按钮：`安装「<档位名> <N>%」`
- 已删除的旧文案：任何含「原厂/已装」角标、毛玻璃、50% 档的内容。

---

## 6. 构建与签名（无 Gradle 自建链）

```
aapt2 compile → aapt2 link → javac → d8 → assemble.py 组包 → zipalign → apksigner
```

| 项 | 说明 |
| --- | --- |
| 工具链 | agent workspace `tools\` 下：JDK 17、build-tools r33.0.2、platform-33 `android.jar` |
| 构建脚本 | `build\build.ps1`（**必须保存为 utf-8-sig**，无 BOM 会被 PowerShell 5.1 判为语法错误） |
| 组包 | `build\assemble.py`，assets 用 deflate 压缩（16.7MB → 约 6.4MB） |
| 签名 | `build\platformkey\{platform.pk8, platform.x509.pem}`；`apksigner --key/--cert` 直签，**不需要 keystore** |
| 坑 | aapt2 不认中文路径（拷到 ASCII 的 `stage` 再编）；`Session.openWrite()` 必须用三参版本 |
| 产物名 | `DOCK底栏美化_v<版本>.apk`，放项目根目录 |

**档位包要求**：四个包必须同为 `16,728,768` 字节、同一 versionCode `26091070`、同一 platform 签名。
`b5.apk` 直接取自参考工具 `傻瓜式透明_v1.41.apk` 的 `assets/b05.apk`（版本名 `(a5)`），**不要**自造。

---

## 7. 版本记录

| 版本 | vc | 变更 |
| --- | --- | --- |
| v1.0–1.2.2 | 1–5 | 自绘 UI、免责声明、双通道安装、真实底栏 sprite 预览、删角标 |
| v1.3 | 7 | 新增环境诊断面板、签名读取修复 |
| v1.4 | 8 | 改用 platform key 签名 + 导出原厂插件 |
| v1.4.1 | 9 | 标题角标改读真实 versionName |
| v1.5 | 10 | 自适应图标；删 50% 变 4 档；加毛玻璃开关（**随后被否决**） |
| v1.6 | 11 | 删毛玻璃；档位改 5/10/20/80；新图标；主色改 `#ABDAEC` |
| v1.7 | 12 | 放大免责声明弹窗（21/16sp、宽 620dp） |
| v1.8 | 13 | 免责声明弹窗改为按屏宽/正文滚动自适应（标题 22、正文 17sp） |
| v1.9 | 14 | 主色改 `#65B5F0`；自造 5% 包用平台 key 重签 |
| v1.10 | 15 | 5% 改用参考工具的原版 `b05.apk`（原签名、原名 `(a5)`） |
| v1.11 | 16 | 修复「永远显示自定义 3% 浓度」正则 bug |
| v1.12 | 17 | 图标白色方块下移 9 单位（y 20–40 → 29–49） |
| v1.13 | 18 | 真机确认可用后重排版式：屏宽/屏高自适应缩放（`min(宽/1000, 高/640)`，地板 0.85）、档位字 14.5sp、诊断 12.5sp、说明行回到预览下方（卡片内）、运行状况行独立在安装按钮上方、预览 42dp；诊断新增「屏幕」行（分辨率/dpi/dp/缩放）【实车仍显小，被 v1.14 取代】 |
| v1.14 | 19 | 实车屏幕确认为 1920×968@160dpi；`uiScale` 上限 1.30→**1.45**、内容宽度由固定 880dp 改为**屏宽 0.88**（解决实车显小）；修复「调浓度时整页上移」：运行状况行固定 2 行、自检正文 `setMinLines(3)`、安装校验结果移入状态行；产物文件名改 `DOCK底栏美化_v1.14.apk` |

---

## 8. 待闭环 / 待办

1. ~~**真机验证**~~ **已闭环（2026-12-09）**：实车装 10%/20% 档 + 长按 OK 重启后底栏透明度真实生效，20% 时壁纸透出、10% 时浅色底栏可见；首次免责声明弹窗字号合适。当前在用包仍是 `26060222` 原厂构型，档位包来自参考工具的 `26091070` 系列，安装更新层方案有效。
2. ~~实车 density 待确认~~ **已确认（2026-12-09）**：诊断面板实测 `屏幕 1920x968 @160dpi 1920x968dp 缩放 1.30`（当时上限 1.30，现已提到 1.45、内容宽度 0.88）。实车即 1920×968dp 超宽矮屏。
3. `DOCK底栏美化_说明.md` 仍是旧内容（旧档位、旧图标），需同步或废弃。
4. git 仓库最新提交停在 v1.3 时代，v1.4–v1.14 未提交（本地 main，不设远程）。
5. v2.0 毛玻璃：预研闭环（§10.5）、DockWalls 逆向（§10.6）、**OTA 静态核查（§10.9）结论是 Plan A 大概率无效果**；试验包已出（§10.8），主线转 Plan B（§10.7）。

---

## 9. 文件索引

| 路径 | 说明 |
| --- | --- |
| `DOCK底栏美化_v1.14.apk` | 当前成品（vc19，platform key 签名，24.75MB） |
| `DOCK底栏美化_v1.13.apk` | 上一版中间态（vc18，实车上用过，版式偏小） |
| `DOCK底栏美化_v1.12.apk` | 历史版（vc17） |
| `source/AndroidManifest.xml` | 包名、版本号、图标、权限 |
| `source/src/com/dockbar/dock/MainActivity.java` | 全部 UI 与业务逻辑 |
| `source/src/com/dockbar/dock/DockPreview.java` | 大预览自绘 |
| `source/res/drawable/ic_launcher_{bg,fg}.xml` | 图标前景/背景 |
| `source/res/mipmap-anydpi-v26/ic_launcher.xml` | 自适应图标入口 |
| `source/res/drawable-nodpi/dock_ic_*.png` | 预览用底栏图标 sprite |
| `assets/{b5,b10,b20,b80}.apk` | 四个档位包（原版未改结构） |
| `DOCK底栏美化_v2.0毛玻璃试验.apk` | v2.0 毛玻璃试验包（vc19 / vn `1.14-blurtest`，25.43MB），4 个档位包均已注入原生 blur |
| `build/mkblur.py` | 把改过的 classes.dex 塞回插件包（保留 arsc 档位补丁与原压缩方式） |
| `build/build.ps1`、`build/assemble.py` | 构建与组包 |
| `build/platformkey/` | 车机平台私钥 |
| `傻瓜式透明_v1.41.apk` | 参考工具（档位包来源、逆向对象） |
| `A_应用管底栏_com.flyme.auto.systemuiplugin.apk` | 用户导出的插件包（vc26091013，**非车上在用**） |
| `F:\Desktop\DOCK原厂插件_26060222.apk` | 车上原厂在用包（vc26060222，作纯原厂参照，**不可拿来做档位**） |

---

## 10. v2.0 规划：毛玻璃（底栏高斯模糊）

> 状态：**已从 OTA 包静态核查（2026-12-09）**：Plan A（框架 blur 注入）在这台车上大概率拿不到 drawable（§10.9），主线转 Plan B（壁纸模糊贴图，§10.7）。试验包（§10.8）仍建议装一次拿实车证据。v1.x 继续只做「底色不透明度」。

### 10.1 目标（待与用户确认细节）
- 底栏在保持透出壁纸的同时，对底栏背后的内容做**高斯模糊**（真正毛玻璃，而非单色半透明）。
- 期望仍保留现有 4 档浓度控制，并能与模糊强度组合或单独开关。

### 10.2 已知障碍（v1.5 调查结论，v2.0 需重新验证）
1. 插件资源层**没有可用开关**：只有 `attr/blurRadius`、`colorBlurredBg`、`color/fa_blurred_bg(_dark)`、`integer/fa_blur_radius_dialog`、`dimen/bar_editro_blur_corner_radius` 这类间接项。
2. 全量扫 `resources.arsc` 与 `res/**/*.xml` 对 `attr/blurRadius`（字节 `77 00 04 7F`）**零命中** → 引用只存在于 dex，模糊半径是 dex 常量。
3. 底栏本身是系统 UI 绘制，App 侧无法通过 overlay/窗口叠一层实现真模糊（API 28 无 `RenderEffect`，跨进程背景模糊不可用）。

### 10.3 待验证的候选路线（按可行性排序）

> 2026-12-09 更新：下面第 1 条「改常量」已被 §10.5 的实测结论取代 —— 不是改常量，而是**注入一次原生 blur 调用**。保留原文以便回溯。
1. **改 dex 常量**：定位 `com.flyme.auto.systemuiplugin` 内负责底栏背景的类，找 `blurRadius` 相关常量/字段，改数值后整体重打包并用 platform key 重签（注意「重打包必丢签名」的坑，必须重签）。
2. **改资源里的模糊实现路径**：若 dex 里读的是 `R.integer.fa_blur_radius_dialog` 之类资源 id，则改 arsc 数值可能绕开改 dex。
3. **换用其他版本的插件包**：不同 Flyme Auto 版本插件的底栏背景实现可能不同（例如车上原厂 `26060222` 与参考工具 `26091070` 的 arsc 底栏色写法就不同），比对两版 dex 可能找到带毛玻璃的实现。
4. 兜底：若三条都不通，v2.0 退化为「更接近毛玻璃观感的替代方案」——如多层渐变 + 内阴影/描边模拟玻璃质感，需用户先确认可接受。

### 10.4 验收口径（草案）
- 装档 → 长按 OK 重启 → 底栏背后壁纸内容**明显被糊化**（不是单纯变暗/变亮）。
- 仍能一键还原原厂，且不引入启动崩溃、底栏错位。
- 滚动/滑动桌面时模糊跟随，无明显掉帧（车机 API 28、GPU 弱，性能需实测）。

### 10.5 第一条预研结论（2026-12-09，基于两版插件 dex 全量反编译）

**结论：不需要移植 MiniDock 的软件模糊，车上插件里已有 Flyme 原生的「背景模糊 Drawable」栈，只是底栏没用它。v2.0 走「给底栏注入一次 blur 调用」，由系统合成（性能远好于自截屏+软件模糊）。**

1. **原生模糊栈存在且完整**
   - `com.flyme.auto.design.drawable.BackgroundBlurDrawableProxy`（Drawable 子类）保存模糊参数，setter 齐全：`setBlurRadius(I)`、`setColor(I)`、`setCornerRadius(I/FFFF)`、`setAlpha(I)`。内部默认值：`blurRadius=100`、圆角 `30`（四角同值）、`color=0xD9FFFFFF`、`alpha=255`。
   - 真正的安装逻辑在助手类 `q4.d.c(View, BackgroundBlurDrawableProxy)`：反射 `View.getViewRootImpl()` → `scheduleTraversals()` → `createBackgroundBlurDrawable()` → 对返回的框架类 `com.android.internal.graphics.drawable.BackgroundBlurDrawable` 依次设圆角/半径/颜色/alpha → `view.setBackground(drawable)`。**drawable 为 null 时只打一条日志 `setupBackgroundBlur: drawable is null` 并 return（原背景保留）；全过程包在 try/catch 里，异常只 printStackTrace。**
   - `BackgroundBlurDrawableProxy.onStateChange` 自带「懒安装」：若已设为某 View 的背景且该 View 已 attach，就直接走 `q4.d.c`；未 attach 则挂 `q4.c`（`OnAttachStateChangeListener`）等挂载后再装。
   - 插件里已在用这套的是气泡/列表项/搜索框/对话框：`TextBubbleView.<init>`、`FlymeListItemView.<init>`/`setIconRight`、`FlymeSearchView.setCloseButtonVisibility`、`com.flyme.auto.design.dialog.a.onCreate`、`h4.j.onViewAttachedToWindow`。
   - ⚠️ 易混淆：`q4.d.a(View,IIII)` **与模糊无关**，它是用 `TouchDelegate` 扩大点击热区的工具，别误接。

2. **底栏为什么没有模糊**：底栏布局 `res/layout/flyme_auto_car_bottom_system_bar.xml` 根节点是 `com.android.systemui.car.systembar.CarSystemBarView`，`android:background=@color/bottom_bar_color_without_alpha`（0x7f060029）；`CarSystemBarView` 全文（含 `$a`/`$b`、`CarSystemBarButton`）**零 blur 调用**，就是一块纯色。

3. **安全边界（重要）**：插件 dex 里自带一份同名空壳 `com.android.internal.graphics.drawable.BackgroundBlurDrawable`（`draw()` 直接 `return-void`）。Android 的 `PathClassLoader` 是父优先，ROM 有真实实现时解析到框架类，空壳不会被用到；ROM 没有该 API 时 `createBackgroundBlurDrawable()` 反射直接抛异常 → 走 null 分支保留原底色。因此**最坏结果是「装了没效果」，不会把底栏糊成全透明**。

4. **推荐路线 v2.0-A（改 smali 注入）**
   - 注入点：`CarSystemBarView.onAttachedToWindow()`（`.registers 3` → 4，尾部插入约 12 条指令）：
     `new BackgroundBlurDrawableProxy` → `getResources().getColor(0x7f060029)` 取到底色 → `setColor(该色)`、`setBlurRadius(固定半径)`、`setCornerRadius(0)`（底栏贴边不要圆角）、`setAlpha(255)` → `invoke-static {p0, proxy}, Lq4/d;->c(...)V`。
   - **关键收益：颜色仍从 `R.color.bottom_bar_color_without_alpha` 读，现有 4 档 arsc 的 alpha 补丁继续生效，4 个档位包不必重做**；模糊半径固定，浓度继续控制「奶白层」厚度——与 MiniDock「blur 固定、opacity 只调奶白层」的产品逻辑一致。
   - 备选 v2.0-B（不动 dex）：把底栏 XML 的 background 换成 blur drawable。需要新增 drawable 资源 + 改 arsc 条目，资源侧改动量比改 dex 大，暂不选。

5. **工具链已闭环（本机可跑）**：`baksmali/smali 2.5.2` + `dexlib2/util/guava/failureaccess/jcommander/antlr-runtime` 全部就位；实测 vc26091070 的 `classes.dex` 反编译 7,251 个 smali（168s）、原样回编译 8.5s 得 7,031,888B（原 7,031,884B，差 4B 属正常）；重打包沿用「替换 classes.dex + 其余条目原样 → platform key 重签」。
   - ⚠️ smali 依赖缺一不可：classpath 必须同时含 smali/baksmali/dexlib2/util/guava/failureaccess/jcommander/**antlr-runtime**，否则报 `NoClassDefFoundError: org/antlr/runtime/TokenStream`。

6. **仍需实车才能确认的两点（模拟器无 Flyme framework，验证不了）**
   - 该 ROM 的 `ViewRootImpl` 是否真提供 `createBackgroundBlurDrawable()`；
   - SurfaceFlinger/RenderNode 是否真对底栏窗口做背景模糊（底栏是常驻系统条窗口，可能被排除在模糊区域之外）。
   - 免费旁证：看车上 Flyme 自己的气泡/弹窗/搜索框现在是否带模糊——它们走的是同一套 API，有模糊就说明能力在。

7. **下一步**：试验包已出（§10.8），等实车验证；结果决定 v2.0 产品形态（是否加「模糊强度」档、80% 档怎么处理）。

### 10.6 参考 App 逆向：DockWalls「液态玻璃」到底怎么实现的（2026-12-09）

**对象**：`F:\Desktop\液态玻璃Dock栏.apk` = `com.along.dockwalls`（DockWalls 1.0.62，vc63，33.5MB，minSdk 26 / targetSdk 35，compileSdk 35）。

1. **本质是「动态壁纸」，不是悬浮窗、也没碰系统 UI**
   - 清单里有 `android.software.live_wallpaper`、`TWPWallpaperServicesR`（继承 `WallpaperService`，受 `BIND_WALLPAPER` 保护），**没有 `SYSTEM_ALERT_WINDOW`**。
   - 所以壁纸、Dock、玻璃全是它自己在壁纸层用 GLES 画的——它拥有全部像素，想怎么糊就怎么糊。

2. **技术组成**
   - `assets/shader/**` 176 个 GLSL（blur / glass / frost / voronoi / particle / magnifier / merge …）。
   - 4 个 ABI 的 `libliquid-simulation.so`，导出 `Simulation::createParticles` / `extractPolygonsFromImage` / `step`、`b2Vec2`/`b2Fixture` —— 是 **Box2D 流体粒子物理**，负责「液态」流动晃动，**跟模糊无关**（容易被名字误导）。
   - `ScreenCaptureService` + `ScreenshotActivity` 是「录屏/截屏当壁纸」的素材入口，不是实时模糊。

3. **模糊算法：dual-filter（Kawase）两趟**
   - `down_blur`（5 抽头）：中心权重 4 + 四角 ×1，合计 ×0.125，同时降采样；
   - `up_blur`（8 抽头）：中心 + 4 组对角（其中 4 个 ×2），×0.0833，逐级升采样。
   - 两趟就能拿到很大半径的模糊，成本极低——与 MiniDock「先缩小再模糊」同类思路，但它在 GPU 上做。

4. **玻璃质感怎么来的**
   - 折射：`glass3` 用**模糊底图的亮度梯度算法线**（`X=(L-R)/2`、`Y=(U-D)/2`、`Z=1/depth`），按法线扰动 UV（强度 0.2）去采样模糊图——不是真折射，但观感极像。
   - 磨砂：`frost` 用 `hash22` 噪声抖 UV（幅度 `0.1×uFrost`）+ gamma 2.2 往返。
   - 结构：`dock_blur_merge` 用圆角 SDF 裁形，再叠外阴影 / 内阴影 / 1px 描边（`uBgBorderColor`、`uBgBorderWidth`）/ `blurColor` / `transparency` / `dockBrightness`。
   - 六个旋钮（模糊强度、透明度、玻璃色、亮度、霜度、描边）正好对应 v2.0 要定的参数集。

5. **能不能用在我们项目上：不能直接搬，三个硬约束不变**
   - 它拥有壁纸层绘制权，我们只是资源覆盖层；
   - API 28 没有 `RenderEffect` / `SurfaceControl` 模糊；
   - MediaProjection 需系统授权弹窗，车上没有这个入口。

6. **间接价值**：它证明了「**拿壁纸当模糊源**」就足够好看 → 催生 Plan B（§10.7）。

### 10.7 Plan B（兜底）：壁纸模糊贴图

**适用条件**：§10.8 试验包在实车确认「框架 blur 不可用」时才启用。

- 做法：插件跑在 systemui 进程，`WallpaperManager` 可读壁纸 → 按底栏位置裁一条 → 缩小后做 1–2 趟盒式/dual-filter 模糊（一次性，几十毫秒）→ 生成 BitmapDrawable 当底栏背景 → 再叠 `#202429` 半透明 + 顶部 1px 高光 + 内阴影。
- 观感：非常接近 DockWalls 那套（因为它本质上也是拿壁纸 blur，不是拿真实屏幕）。
- 代价（必须诚实告知）：
  1. **静态**：桌面滑动/切页时底栏底下内容变了、底栏那张图不变，会露馅（车机壁纸通常固定、底栏下多为壁纸区，影响有限但不是零）；
  2. 壁纸视差/平移动画时对不齐；
  3. 需要处理壁纸深色/浅色两种场景的 tint 与高光强度。
- 不引入 GLES、不引入原生库，纯 Java + Bitmap，风险远低于接原生层。

### 10.8 试验包 v2.0-blurtest（已出，待实车）

**产物**：`DOCK底栏美化_v2.0毛玻璃试验.apk`（vc19 / vn `1.14-blurtest`，25.43MB，platform 签名 `27196e38…`）
- 与 v1.14 相比**只有 4 个档位包不同**：`assets/{b5,b10,b20,b80}.apk` 全部换成注入版，App 代码/界面/文案零改动。
- vc 保持 19 → 可直接覆盖装回 v1.14（vc 相同不算降级）。

**注入内容（dex 层）**
- 目标：`com.android.systemui.car.systembar.CarSystemBarView.onAttachedToWindow()`，`.registers 3 → 5`，尾部插入 12 条指令：
  1. `new BackgroundBlurDrawableProxy` + `<init>()`
  2. `getResources().getColor(0x7f060029)` 取到底色（**保留 4 档 arsc 的 alpha 补丁**）
  3. `setColor(该色)`、`setBlurRadius(0x64 = 100)`、`setCornerRadius(0)`（底栏贴边）、`setAlpha(0xff)`
  4. `invoke-static {p0, proxy}, Lq4/d;->c(...)V`（Flyme 自己的安装方法：反射 `ViewRootImpl.createBackgroundBlurDrawable()` → 设参数 → `view.setBackground`）
- 反汇编已核对：`invoke-static {v4, v2}, Lq4/d;.c` 正确落在方法末尾、`return-void` 之前；dex 7,031,960B。
- 三个包内 dex SHA-1 一致（`A0FA787CC4562250E3C64CFA4EAAE51CF4EE7146`），四个档位包 arsc 仍为 `#0D/#1A/#33/#CC202429`。

**复现步骤**
1. `baksmali` 拆 `assets/b*.apk` 里的 `classes.dex`（源码同 `26091070`，与 v1.14 完全一致）；
2. 改 `CarSystemBarView.smali`（上面 12 条指令）；
3. `smali` 回编译 → `python build/mkblur.py <档位apk> <新dex> <输出.apk>`（保留 arsc、保留 classes.dex 的 STORED）→ `zipalign -p 4` → `apksigner`（platform key，v1+v2）；
4. 把 4 个注入包放进资产目录，走原构建链出 App。

**实车验证口径（三种结果）**
| 现象 | 结论 | 下一步 |
| --- | --- | --- |
| 底栏背后的壁纸/图标明显被糊化，且 4 档透明度仍有效 | 框架 blur 可用 | 直接做 v2.0（定模糊半径档位、处理 80% 档） |
| 底栏观感与 v1.14 一致（无变化） | ROM 未提供 `createBackgroundBlurDrawable()` 或 SF 不糊 | 转 Plan B（§10.7） |
| 底栏变成纯半透明色块、没有糊化 | blur drawable 生效但 SF 没做模糊 | 转 Plan B，并保留原色兜底 |

**风险与回退**
- 注入失败只打日志、保留原背景（§10.5 第 3 条），不会把底栏变全透明，也不会崩 systemui；
- 回退：装回 `DOCK底栏美化_v1.14.apk`（vc19，可直接覆盖），再点「还原原厂」即可。

### 10.9 实车 OTA 包静态核查（2026-12-09，结论：Plan A 大概率无效果）

**素材**：`F:\Desktop\测试文件夹\南山寺夜雨常用软件合集\25款星瑞车机系统包\25款星瑞 Flyme auto 2.3.0.zip`（2.41GB）→ 内层 `OS/update.zip`（2.41GB，28 个条目）→ `system.new.dat.br`(2307MB) + `system.transfer.list` + `vendor.new.dat.br`(111MB)。
**还原方法（本机已跑通）**：Python `brotli` 分段解压 → 自写 `sdat2img.py`（version 4 语义：`<cmd> <N>,<边界值…>`，`new` 为源块区间成对、`erase` 为输出块区间成对）→ `system.raw.img` 6.34GB（superblock magic 0xEF53、卷名 `system`、1,548,324 blocks / 387,840 inodes）。中间产物在 `F:\Desktop\测试文件夹\_sysdump\`（约 18GB，可随时删）。

**系统画像（build.prop 实测）**
- `ro.build.version.sdk=28`、`ro.build.version.release=9`、`ro.build.date=2026-06-11`、`ro.build.type=user`、`ro.build.tags=test-keys`；
- `ro.product.model=IHU623G`、`ro.product.brand=GEELY`、`ro.manufacturer=250060`、`ro.build.flyme_auto=true`、平台 `ro.ecarx.version.platform=ECARX_E02_C2_V1.0`、`ro.sf.lcd_density=160`（与实车诊断 160dpi 一致）、MTK 平台（`vendor.rild.libpath=mtk-ril.so`）。

**字符串级证据（全镜像扫描，6.34GB）**
| 关键词 | 命中 | 含义 |
| --- | --- | --- |
| `createBackgroundBlurDrawable` | 35 | API 名字在 ROM 里确实存在（含插件自身 1 处反射字面量） |
| `BackgroundBlurDrawable` | 799 | 类名大量被引用 |
| `Lcom/android/internal/graphics/drawable/BackgroundBlurDrawable;` | 39 | 类描述符存在，非插件独有 |
| `setBackgroundBlurRadius` / `backgroundBlurRadius` | 3 / 4 | 有相关调用痕迹 |
| `ro.surface_flinger.supports_background_blur` | 1（仅代码里的字符串） | **不是配置项，只是代码常量** |
| `ro.surface_flinger.supports_background_blur=1` / `=0` | **0 / 0** | system 与 vendor 的 build.prop **都没设这个属性** |
| `# begin build properties`（system/vendor） | 1 / 1 | 全镜像只有两份 build.prop，都没有 blur 开关 |

**最硬的一条否定证据**：插件自带 `BarEditorPanelViewController`（底栏「编辑」面板控制器）里有个字段 `mBlurDrawable`，本意就是给面板铺模糊背景；但**整个 dex 里这个字段从未被写入**（只有 4 处 `iget-object` 读取，零 `iput-object`）。它的 `setBlurBackground(View)` 逻辑是：字段为 null → 直接 `return`，先 `setBackgroundColor(0x7f060024)` 铺纯色。**也就是 Flyme 自己在这台车的底栏编辑面板上都没接上模糊，退化成纯色。**

**结论**
1. 我们注入的 `q4.d.c`（反射 `createBackgroundBlurDrawable`）在这台车上**很可能拿到 null**，走同一条「打印日志 + 保留原底色」路径——即装了没变化（§10.8 表格第 2 行）。
2. 根因不是我们改得不对，而是**这台车的 SF/hwui 侧没开背景模糊**（`supports_background_blur` 未置位，Flyme 自己的调用点也留空）。
3. 因此 v2.0 主线应转为 **Plan B（§10.7 壁纸模糊贴图）**：纯 Java + Bitmap，不依赖 framework blur，离线可做、模拟器可验观感；Plan A 试验包仍建议顺手装一次（10 分钟）拿实车证据闭环。
4. 待办：OTA 里的**原厂插件包（26060222 那一版）**理论上可从 system.img 里取出（当前 ext4 直读受镜像块映射限制未完全打通），若后续需要原厂 arsc 对照再攻。



---

### 10.10 v2.0 Plan A 实车判死刑 + Plan B 运行时模糊最小验证包（2026-12-09）

**Plan A 实车结论：无效果（已闭环）**
- 实拍（雪湖/雪山草原/日落三张壁纸）：底栏区域内冰面裂纹、碎冰高光、浪花边缘全部锐利，与 v1.14 完全一致，不是「退化成半透明色块」。
- 自检确认安装链路正常：`1.14-blurtest / 19`、插件 `26091070(a20)`、签名 `c8a2e9bccf59`、`INSTALL_PACKAGES 有`。
- 补证：解析用户导出的原厂 `DOCK原厂插件_26060222.apk`（vc 26060222、dex 7,024,860B）：`BackgroundBlurDrawableProxy` 命中 11、`createBackgroundBlurDrawable` 命中 1、`setBackgroundBlurRadius` **0**——与 §10.9 的「属性未设 + 编辑面板 mBlurDrawable 零写入」互相印证。
- 结论：不是包做错，是这台车的 SF/hwui 未开背景模糊，底栏窗口也不是 blur-capable window。**Plan A 作废。**

**官网对照（用户提供 flymeauto.com 截图）**
- 放大比对：官网底栏里蓝色丝带斜边被柔化成亮带（模糊半径约 10~15px）+ 极淡白纱 + 1px 细亮边，属「轻毛玻璃」。
- 同倍数放大实车：底栏内细节锐利 → 官网为设计稿级合成/另一 UI 栈，实车无此能力。

**Plan B 形态选择**
- B1 静态贴图：一次性、需按每张壁纸重打包；实测车内壁纸是**轮播**的（一次上传 5 张实拍壁纸互不相同），静态贴图必然对不上，**否决**。
- **B2 运行时模糊（采用）**：插件内自绘，读当前壁纸 → 裁底栏条 → 软件盒式模糊 → 设为背景，并监听 `ACTION_WALLPAPER_CHANGED` 重算。不依赖 framework blur。

**实现（本版代码）**
- 新增 Java 类 `com.dockbar.blur.BarBlur`（源码 `build/blur-src/com/dockbar/blur/BarBlur.java`）：
  - `install(View)` 入口；`post` + `postDelayed(1200ms)` 各算一次（防止插件在 attach 后把背景刷回纯色）；
  - `WallpaperManager.getDrawable()` → 按 `DisplayMetrics` 画成整屏位图 → 用 `getLocationOnScreen` 定位、裁出底栏那一条；
  - 模糊：降采样 4× → 3 趟水平+垂直盒式模糊（半径 4，等效原图约 16px）→ 放大回原尺寸；
  - 叠色：压暗 `#0A0C10` α12 + 白纱 α22 + 上沿 2px 亮边 α0x30；
  - 任一步失败（读不到壁纸/尺寸为 0/异常）直接返回，**保留原背景**，不会把底栏弄黑。
- 注入点：`CarSystemBarView.onAttachedToWindow()` 尾部 `invoke-static {p0}, Lcom/dockbar/blur/BarBlur;->install(Landroid/view/View;)V`（Plan A 的 proxy 代码已整段移除）。
- 打包：BarBlur 编译 → d8 → baksmali → 并入 `pre/smali_blur` 树 → smali 汇编为单 dex（7,036,048B，SHA-1 `A3133CF31F2B858D784B2D1829A63F474FA6FC50`），避免 multiclass 加载的不确定性；四个档位包只换 `classes.dex`（`resources.arsc` 与 `AndroidManifest.xml` CRC 不变），zipalign + platform 重签。

**产物**
- App：`DOCK底栏美化_v2.0毛玻璃验证.apk`（vc 20 / vn `1.15-blurtest2`，25.44MB，platform 签名同 `27196e38…`）。
- 内置四包：`b5/b10/b20/b80.apk` 均 16.11MB，内嵌 dex SHA-1 同上。
- v1.14 已恢复原位（24.75MB，可随时退回；vc 19 < 20，需先卸载再装）。

**验证口径（实车三步）**
1. 装任一档 → 长按 OK 10 秒重启 → 看底栏是否透出「糊掉的壁纸」。
2. 糊了 = B2 可行，进入参数打磨（模糊强度/白纱/档位语义）。
3. 没糊 = 插件进程读不到壁纸（`WallpaperManager` 权限或插件进程上下文受限），需换取图通路（读壁纸文件 / 让 App 侧提供截图源）。
4. 底栏仍是锐利壁纸 = 注入未生效（smali 调用没跑到或背景被插件随后覆盖）。

---

## 10.11 v2.1 修正版（vc21 / 1.16-blurtest3）· 只锁底栏 + 真实壁纸作底图

**vc20 实车结论（v2.0「验证」包，失败）**
- 三张不同壁纸实拍（雪湖 / 雪村 / 高原草甸）底栏**永远是同一条靛蓝→紫渐变**，与画面任何一处都对不上 → 读到的不是桌面壁纸，而是系统默认壁纸。
- 顶栏同时被染成深蓝 → 钩子挂在 `CarSystemBarView` 上，上下两个栏都命中（`car_left_system_bar.xml` 与 `flyme_auto_car_bottom_system_bar.xml` 根节点同类）。
- 四档 5/10/20/80 看不出差别 → 给的是不透明 `BitmapDrawable`，档位 alpha 全部失效。
- 判定：**机制通了（真读图、真糊、真设上去了），取图源和生效范围错了。**

**v2.1 四项修正**
1. **只作用底栏**：`apply()` 用 `getLocationOnScreen` 取 `loc[1]`，`< screenH/2` 直接 return（顶栏 y≈0），顶栏不再被改。
2. **底图来源分级**：`/sdcard/Download/DOCK底图.png`（App 抓的真实桌面整屏截图）→ 失败才退 `WallpaperManager.getDrawable()` → 都没有就**保留原背景**，不会出现紫条。
3. **档位恢复语义**：模糊图铺满后叠 `Resources.getColor(0x7f060029)`（即各档 arsc 里带 alpha 的 `#202429`），5% 近乎全透、80% 接近实色。
4. **抓图通路**：插件注册动态广播 `com.dockbar.dock.CTRL`（`cmd=hide` → `setBackground(null)`；`cmd=render` → 重算 apply）。App 点「⤓ 抓取当前桌面作底图」→ 发 hide → `moveTaskToBack` → 700ms → 反射 `SurfaceControl.screenshot(int,int)` 截整屏 → 写 `/sdcard/Download/DOCK底图.png` → 发 render → 回前台 toast。底栏隐藏期间截到的就是真实壁纸，避免自己糊自己。
5. **诊断补全**：插件每次 apply 追加写 `/sdcard/Download/DOCK毛玻璃诊断.txt`；App「环境诊断」新增「毛玻璃」段：动态壁纸包名、`READ_FRAME_BUFFER` 是否授予、本次抓取结果、底图文件大小与时间、插件日志最近 5 行。

**实现细节**
- `BarBlur.java` 重写（`build/blur-src/com/dockbar/blur/BarBlur.java`），编译 → d8 → baksmali → 合并 `pre/smali_blur` → smali 汇编单 dex `classes_b21.dex`（7,037,012B，SHA-1 `F84E4BDE96072907B5448E606398DBD99CAF7B84`）。
- 四个档位包只换 `classes.dex`，`resources.arsc` / `AndroidManifest.xml` 不动（arsc CRC：b5 `0x2c2d59d1`、b10 `0x23a76e90`、b20 `0xc6f2832d`、b80 `0x212e6760`）。
- App 侧：`MainActivity` 新增 `grabBtn / sendCtrl / grabScreen / grabDesk`，`buildDiagText()` 增「毛玻璃」诊断段；`AndroidManifest.xml` 增 `READ_FRAME_BUFFER`（平台签名下预期直接授予，诊断里可核）。

**产物**
- `DOCK底栏美化_v2.1毛玻璃修正.apk`（vc 21 / vn `1.16-blurtest3`，25.45MB，platform 签名 `c8a2e9bc…`）。
- 内置四包各 16.11MB，内嵌 dex SHA-1 同上。
- 预览：`preview/v21snow_毛玻璃.png`（整屏）、`preview/v21_bar_对比.png`（实拍紫条 vs 预期玻璃条）。

**验证口径（实车）**
1. 装任一档 → 长按 OK 10 秒重启 → 看**顶栏是否恢复原样**（应恢复）+ 底栏是否变玻璃。
2. App 点「抓取当前桌面作底图」→ 底栏应变成「当前壁纸糊掉」的样子；换壁纸后需重抓。
3. 打开「环境诊断」看「毛玻璃」段：底图文件有大小时间 = 抓图 OK；`截屏权限 无` 或「本次抓取」报异常名 = 抓图通路被拦，需改 MediaProjection 或让用户选图。
4. 底栏仍是纯色不变 = 插件没跑（看插件日志有无行）；日志有 `skip top bar` 才说明分层生效。

---

## 10.12 v2.2 实时版（vc22 / 1.17-live）· 档位与底图改为运行时，不再靠重装

**为什么以前每次都要重启**
- 插件 `com.flyme.auto.systemuiplugin` 带 `sharedUserId="com.android.system"`，其类被加载进 **SystemUI 进程**（我们的注入点 `CarSystemBarView` 就在里面）。
- v1.x 的浓度写在 `resources.arsc` 的 `bottom_bar_color_without_alpha`（4 个 alpha 字节）。换档 = 换一个 APK = 换插件资源 → SystemUI 进程里缓存的 `ClassLoader`/`Resources` 不刷新，必须让进程重启才生效。

**v2.2 的做法：把浓度搬出 arsc**
- 新增配置文件 `/sdcard/Download/DOCK浓度.txt`（内容就是一个 1–100 的百分比）。`BarBlur.levelPercent()` 优先读它，读不到才退回 arsc alpha，再不行用 20%。
- 插件在 `render()` 里用该百分比算 tint alpha（`#202429` 基色不变），上沿亮边随浓度自适应（`max(0x18, 0x46 - alpha/6)`）。
- 广播 `com.dockbar.dock.CTRL` 新增 `cmd=level`：App 写文件后发一条，底栏当场重算。
- App：点档位胶囊 → `applyLevelLive()` 写文件 + 广播 + toast「已实时应用 N%（无需重装/重启）」；装插件时也同步写一次（`writeLevelQuiet`），保证重启后读到的就是界面选的档。
- 界面文案：底栏按钮改为「安装插件 · 轻透（仅需一次）」，状态行改为「插件装一次即可，之后切浓度/换壁纸都实时生效」。

**从此哪些操作不用重启**
- 切 5/10/20/80 档 → 实时。
- 换壁纸 → 点「抓取当前桌面作底图」→ 实时。
- 只有**改插件代码**（模糊算法、观感参数）才需要重启一次。

**产物**
- `DOCK底栏美化_v2.2实时版.apk`（vc 22 / vn `1.17-live`，25.46MB，platform 签名 `c8a2e9bc…`）。
- 内置四包各 16.11MB，内嵌 dex 7,037,560B / SHA-1 `3C237169F75D4B3AF4165B49E46DD3A071A111A8`。
- 诊断新增「浓度文件」一项（读到几 %）。

**遗留可选方案（未做）**
- 用 platform 签名可申请的 `android.permission.FORCE_STOP_PACKAGES` 直接 `forceStopPackage("com.android.systemui")`，让 SystemUI 自动重启来重载插件——理论上装完新版插件不用整车重启。风险：车机上 SystemUI 重启期间顶栏/底栏会短暂消失，万一不自动拉起还得长按 OK 重启，故暂不默认启用；需要时再单独加「重载插件」按钮并实车验证。

---

## 10.13 v1.15 轻透实时版（vc23 / 1.15-live）· 正式线补上「不重启换档」

**能不能给 v1.14 加实时档位：能，且 v1.14 的观感一点不变。**
v1.14 的浓度本来就是 `resources.arsc` 里 `bottom_bar_color_without_alpha` 的 alpha，换档 = 换 APK = SystemUI 进程内的插件资源不刷新 → 必须重启。v1.15 把「设背景」这件事搬进注入代码：不再依赖 arsc 的 alpha，而是运行时读配置、自己设一个同色 `ColorDrawable`，所以观感和 v1.14 完全一致（还是 #202429 半透明，没有模糊、没有亮边）。

**实现**
- 新增 `com.dockbar.tint.BarTint`（源码 `build/blur-src/com/dockbar/tint/BarTint.java`）：
  - 只在 `getLocationOnScreen().y >= screenH/2` 时动手（顶栏 `y≈0` 直接跳过并写日志），保证不误伤顶栏；
  - 浓度读 `/sdcard/Download/DOCK浓度.txt`（1–100），算 `alpha = round(pct*255/100)`，`setBackgroundDrawable(new ColorDrawable(argb(alpha,0x20,0x24,0x29)))`；
  - 读不到配置才退回 arsc alpha，再不行 20%；全程异常只写日志，不把底栏弄没；
  - 监听 `com.dockbar.dock.CTRL` 的 `cmd=level`，收到就重算 → App 点档位当场生效；
  - 诊断写 `/sdcard/Download/DOCK轻透诊断.txt`。
- 注入点与 v2.x 同：`CarSystemBarView.onAttachedToWindow()` 尾部 `invoke-static {p0}, Lcom/dockbar/tint/BarTint;->install(Landroid/view/View;)V`；`pre/smali_tint` 为原厂 7251 文件树 + 该注入 + 4 个 BarTint 类，汇编单一 dex（7,034,940B，SHA-1 `0DE38A993188F390E8F96C918E99791E0BF3EF53`）。
- 四个档位包仍按 5/10/20/80 分（arsc alpha 现在不参与，留作回退兜底），只换 `classes.dex`，zipalign + platform 重签。
- App 用同一套源码，`BLUR_ON=false` 编译：不装「抓取当前桌面作底图」按钮、诊断段标题变「轻透：」（只显示浓度文件 + 插件日志）、状态行提示「插件装一次即可，之后切浓度实时生效」；本版不申请 `READ_FRAME_BUFFER`。

**产物**
- `DOCK底栏美化_v1.15实时版.apk`（vc 23 / vn `1.15-live`，25.44MB，platform 签名 `c8a2e9bc…`）。
- 内置四包各 16.11MB，内嵌 dex SHA-1 同上，包内只有 `BarTint`、没有 `BarBlur`。

**版本顺序提醒**
- v1.15 的 vc23 高于已出的 v2.2（vc22）。先装 v1.15 后若要再测 v2.2，会提示降级：卸掉 v1.15 或让我把 v2.2 重打成 vc24。

**验证口径**
1. 装 v1.15 → 长按 OK 重启一次（装上插件代码，这一次省不掉）。
2. 打开 App 点 5/10/20/80：底栏应当场变浅/变深，不再需要重装或重启；顶栏应保持不变。
3. 「环境诊断 → 轻透」里能看到「浓度文件 20%」，插件日志末尾应有 `ok bar=... pct=20`；若只有 `skip top bar` 没有 `ok`，说明底栏没被算到（把日志发我）。

---

## 10.14 v1.16 / v2.3 修复（vc24 / vc25）· 根因：App 没有存储运行时权限，控制通道全是断的

**实车证据（用户 12-14 提供）**
- v1.15：界面 toast 是「写入浓度失败」；`DOCK轻透诊断.txt` 只有 `post / post+1200ms` 两轮 `ok ... pct=20 a=51`，**没有任何 `cmd=level` 行**。
- v2.2：`DOCK毛玻璃诊断.txt` 只有 `post | ok src=wallpaper ... pct=5`，**没有 `cmd=hide` / `cmd=render`**；App 诊断里「本次抓取 -」「底图文件 无」「浓度文件 无」。
- 两份诊断都显示 `浓度文件 无`，v2.2 诊断显示「动态壁纸 com.flyme.auto.wallpaperlauncher」「截屏权限 有」。

**根因**
1. App（`com.dockbar.dock`，uid 10052/10053）**从未申请过 `WRITE_EXTERNAL_STORAGE` 运行时授权**（清单里声明了，但 API 28 属危险权限，必须运行时申请）。所以 App 写 `/sdcard/Download/DOCK浓度.txt`、`DOCK底图.png` 全部 `EACCES`。
2. v1.15/v2.2 的控制链路是「App 写文件成功 → 才发广播」，写文件失败 → **广播根本没发**，插件自然收不到档位/抓图指令。v1.15「档位无反应」、v2.2「底图无文件」都是这一个原因。
3. v2.2 底栏仍紫：没有底图文件 → 插件退回 `WallpaperManager`；而桌面是**动态壁纸**（`com.flyme.auto.wallpaperlauncher`），`getDrawable()` 只能拿到系统默认紫色壁纸，糊出来还是紫的。
4. 顶栏紫色已解决（位置过滤生效），说明注入、分层、渲染都是通的。

**v1.16 / v2.3 的做法：控制通道彻底不落盘**

| 通道 | 旧（v1.15/v2.2） | 新（v1.16/v2.3） |
|---|---|---|
| 档位 | App 写文件 → 再发广播 | **App 直接广播 `cmd=level` + `pct` 整数**；插件自己应用并自己落盘 |
| 底图 | App 写 PNG 到 /sdcard → 插件读 | **App 把整屏缩到 1/4、JPEG 编码后塞进广播 `jpg` 字节**，插件解码→放大→裁条→模糊 |
| 日志 | App 读 /sdcard 的 txt | **插件广播 `com.dockbar.dock.DIAG`**，App 存内存环形缓冲（200 行），诊断面板显示最近 8 行 |
| 结果 | 无 | 插件广播 `com.dockbar.dock.RESULT`，App 回前台后 toast「插件反馈」 |
| 持久化 | App 写文件（失败） | **插件自己写 `/sdcard/Download/DOCK浓度.txt` 和 `DOCK底图.png`**（SystemUI uid 有 sdcard 写权限，日志文件已证明） |

**插件侧改动**
- `BarTint`（轻透）：广播带 `pct` → 立即 `setBackgroundDrawable(ColorDrawable(#202429 + alpha))`；同时把 pct 写进 `/sdcard/Download/DOCK浓度.txt`，冷启动读它。
- `BarBlur`（毛玻璃）：新增 `cmd=shot`，收 `jpg` 字节 → `BitmapFactory.decodeByteArray` → `createScaledBitmap(1920x968)` → 存 `DOCK底图.png`（供冷启动复用）→ 裁条 → 盒式模糊（1/4 降采样、半径 4、3 趟）→ 叠 `#202429` @pct + 上沿亮边 → `setBackgroundDrawable`。
- 两者都不再读 arsc alpha 当档位（v1.15 实车 `pct=20` 就是 arsc 读串了，掩盖了真实档位）；无配置时统一默认 20%。

**App 侧改动**
- `applyLevelLive`：只发广播 + 存 SharedPreferences，不再以写文件成功为前提；档位切换永远有反馈。
- `grabDesk`：`cmd=hide` 收底栏 → `moveTaskToBack` → 1200ms → 反射 `SurfaceControl.screenshot(1920,968)` → 缩 1/4 → JPEG q88（约 30–60KB）→ 广播 `cmd=shot`+`pct`+`jpg` → 1600ms 后自动回前台 toast 插件回执。
- 启动时 `pushLevelOnStart()` 把上次档位重推一次；诊断面板新增「当前档位 / 插件反馈 / 插件日志（广播收集）」。

**产物**
- `DOCK底栏美化_v1.16实时修正.apk`（vc 24 / vn `1.16-live`，25.44MB，`BLUR_ON=false`，无抓图按钮、不申请 READ_FRAME_BUFFER）
  内嵌 dex 7,035,464B / SHA-1 `286C1A0D3224CB513B1BCBA9E3FB73DAEB01C551`（只有 `com.dockbar.tint.BarTint`）
- `DOCK底栏美化_v2.3毛玻璃修复.apk`（vc 25 / vn `1.18-blurtest4`，25.46MB，`BLUR_ON=true`）
  内嵌 dex 7,039,684B / SHA-1 `DB253004515F02EFABAE420DE768DB958AA335FA`（只有 `com.dockbar.blur.BarBlur`）
- 注意：源码里 `BLUR_ON` 现在是 `true`；要重打轻透包必须改回 `false` 再编。

**验证口径（实车）**
1. 装 v1.16 → 长按 OK 10 秒重启（这一次仍需要，装的是插件代码）。
2. 点 5/10/20/80：底栏应立刻变化，toast 为「已实时应用 N%（无需重装/重启）」，**不应再出现「写入浓度失败」**；顶栏保持原样。
3. 打开诊断 →「轻透」段：应看到「当前档位 20%（实时）」与来自广播的插件日志（`cmd=level ... | ok ... pct=20 a=51`）。
4. v2.3 额外一步：在桌面点「⤓ 抓取当前桌面作底图」→ App 自动退到后台约 1.2s（期间底栏消失）→ 自动回前台，toast 显示「底图已更新」或具体异常名；底栏应变成当前壁纸的毛玻璃。
5. 若 v2.3 报 `抓取失败：<异常名>`，说明反射截屏被拦；日志里会有 `shot fail ...`，下一步换 MediaProjection 授权截屏（需用户在弹窗点允许）。

---

## 10.15 v2.4：底图改成「插件自抓」（参考 BlurFloatBack 的取图思路）

**外部参考**（2026-12-14 调研）
- `BlurFloatBack`（用户提供）：`su -c screencap` 截整屏 → RenderScript `ScriptIntrinsicBlur` 高斯 → 全屏 `ImageView` 浮窗盖住。本质是静态截图遮挡，需要 root、非实时、点一下就没。**不能直接用**。
  唯一有价值的是取图通道：它借 su 拿到 `READ_FRAME_BUFFER` 去问 SurfaceFlinger 要帧；而我们的注入代码本来就跑在 SystemUI 进程（uid 1000），这个权限本来就有，不需要 root。
- `mmin18/RealtimeBlurView`（★3.3k）：把背景 View 画进 Bitmap 再 RenderScript 模糊，要求被模糊内容在同一棵 View 树里；SystemUI 底栏和壁纸是两个窗口，用不了。
- `QWEA0/Liquid-Glass-Android`（★403）：SDF 折射 + 色散，需要一个可采样的 backdrop，且每帧 CPU 计算，车机 SoC 撑不住；只能借观感（边缘高光）。
- `Ak1o-T/NothingLayer`：LSPosed 让 Nothing OS 走系统自带 blur —— 等于 Plan A，本车 SF 没开 `supports_background_blur`，已封板。
- 结论：**模糊算法不是瓶颈，底图来源才是**；市面上没有一个库能直接拿到「SystemUI 独立窗口后面的壁纸」。

**v2.4 改动**
1. 抓图搬进插件，三条路按序试，日志记录实际用的哪条：
   - `SurfaceControl.screenshot(Rect,int,int,int)` 反射（API 28 隐藏静态方法，进程内有 READ_FRAME_BUFFER 即可）
   - `Runtime.exec("/system/bin/screencap -p")` 读 stdout（继承 uid 1000）
   - 老路子：App 广播的 jpg / 上次落盘的 PNG
2. 抓图瞬间把底栏背景置空 90ms，截到的是「底栏后面真正的壁纸」，不是它自己。
3. 换壁纸广播（`android.intent.action.WALLPAPER_CHANGED`）触发重抓。
4. 材质重做：模糊从「1/4 缩、r=4、3 遍」改成「1/8 缩、r=3、3 遍」（去掉 v2.3 那种竖条纹残留），加顶部内高光、底部内阴影、1px 描边、±2 灰阶噪点抗色带。
5. 不再依赖 App 写 `/sdcard`，也不再要求用户点按钮；档位广播链路不变。

**产物**
- `DOCK底栏美化_v2.4自抓底图.apk`（vc 26 / vn `2.4-selfcap`，25.49MB）
- 内嵌插件 dex 7,044,380B / SHA-1 `56A616240534C8A102E98A738E4B12C594CF1E28`，只含 `com.dockbar.blur.BarBlur`
- `resources.arsc` 未动（四个档位包与 v2.3 同源 base）

**验证口径（实车）**
1. 装 v2.4 → 长按 OK 10 秒重启一次（装的是插件代码）。
2. 桌面直接看底栏：应已是当前壁纸的毛玻璃，**不需要进 App 点任何按钮**。
3. 打开 App → 诊断 →「毛玻璃」段日志应出现 `capture ok via surfacecontrol`（或 `screencap`）与 `ok src=captured`。
4. 若两条都失败：日志里会有 `cap sc fail ...` / `cap exec fail ...`，此时退回 `fallback`（用旧底图），需要在 App 里点一次抓图。
5. 切壁纸后再看底栏是否自动更新（动态壁纸未必要发广播，若没更新就走 App 的手动抓图）。
