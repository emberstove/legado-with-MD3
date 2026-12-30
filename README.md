# Legado with MD3（emberstove 自定义 Fork）

<p align="left">
  <a href="https://github.com/HapeLee/legado-with-MD3">上游简体中文</a> ｜
  <a href="https://github.com/HapeLee/legado-with-MD3/blob/main/English.md">上游 English</a>
</p>

> **Fork 来源说明**：本仓库是 [emberstove/legado-with-MD3](https://github.com/emberstove/legado-with-MD3)，fork 自
> [HapeLee/legado-with-MD3](https://github.com/HapeLee/legado-with-MD3)，而上游又基于开源项目
> [gedoor/legado（阅读 3.0）](https://github.com/gedoor/legado)。下方「介绍 / 分支特性 / 核心功能 / 致谢 / 用户协议」等
> 内容沿用上游项目，仅**本 Fork 自定义分支**一节为本仓库独立新增的改动；相关问题请在本 Fork 反馈，不建议直接向上游提交。

## 📖 介绍

**Legado with MD3** 是基于开源项目 [阅读 (Legado)](https://github.com/gedoor/legado) 开发的 Material
Design 3 风格重构版本。

本项目在对 UI 进行重绘的基础上，加入了多项分支独有功能，并正在逐步从传统 View 迁移至 Jetpack Compose
框架，目标是提供更加现代、流畅且一致的阅读体验。

---

## ✨ 分支特性

相比于官方版本，本项目具有以下独有特性：

* **全新主题：** 全新 Material Design 3 设计界面，支持 **预测性返回手势** 与 **共享元素动画**。
* **阅读界面：** 更加个性化的阅读界面与菜单配置。
* **阅读记录：** 提供详尽的阅读记录，支持 **时间轴** 与 **章节维度** 统计。
* **体验增强：** 更健全的 **漫画阅读** 、 **有声书** 与 **发现** 等界面体验。
* **书架布局：** 更多的书架布局选择，针对 **平板端** 进行了专门的界面优化。
* **实用功能：** 新增书籍备注、智能伴生分组（自动归类已读/未读），支持**手柄**上下**翻页**。

---

## 🛠️ 核心功能

1. **多格式支持：** 支持本地 TXT、EPUB 阅读，智能扫描本地文件。
2. **高度自定义：** 切换字体、背景、行距、段距、加粗、简繁转换等。
3. **净化替换：** 强力去除广告，替换正文内容。
4. **翻页模式：** 覆盖、仿真、滑动、滚动等多种模式随心切换。
5. **完全开源：** 无广告，持续迭代优化。

---

## 🧪 本 Fork 自定义分支（`feature/readaloud-and-txt-archive`）

本节记录 emberstove 在 `HapeLee/legado-with-MD3` 3.26.34 基础上新增与修复的内容（相对上游）。
历史发布（朗读起点修复、TXT 自动归档、朗读设置优化、`fast` 构建类型等）见
[GitHub Releases](https://github.com/emberstove/legado-with-MD3/releases) 与 [CHANGELOG.md](CHANGELOG.md)。

### 1. 文件选择器与 SAF 兼容
- 恢复系统默认文件/文件夹选择器；仅在系统权限回收等异常时通过「文件选择器模式」开关启用应用内兜底，不再默认替换系统 SAF。
- 修复选择器模式分派边界与状态清理，补齐多语言文案。

### 2. 本地书导出与「转化为本地书籍」
- **共享导出设置页 + 共享 TXT 引擎**：书架「导出」与「转化为本地书籍」的下载/导出阶段复用同一套 UI 与 TXT 写出引擎，其他转换逻辑保持独立。
- **转化设置页简化**：删除左上角按钮，右上角 Check 一键确认并直接开始导出；默认「并行导出」，默认文件名模板 `{name} {author}`。
- **数据保护**：先写同目录临时文件再改名；目标已存在且改名失败时才删除旧目标重试，避免旧文件丢失；修复 `null` 正文与覆盖风险。
- **一致性**：生成本地书后先校验目录非空，识别失败则保留原在线书并清理半成品；本地书目录重建（更新书籍、删旧章节、插新章节）改为单事务；导出完成后默认跳书籍详情页。

### 3. 书架与书籍详情
- 书架封面右上角新增 32dp **纯透明详情热区**，叠加于未读章节角标之上：外观保持原未读角标不变，点右上角进书籍详情，点封面其余区域仍打开阅读；编辑态与私密锁定态隐藏。
- 简介标题行新增「替换」（读取剪贴板第一条文本写入 `customIntro` 并保存），「复制简介」精简为「复制」；替换内容超过 5000 字时截断并明确提示；空简介书籍同样保留这两个按钮。
- 修复替换简介写错字段导致刷新后只剩半截的问题；修复剪贴板非文本内容被当作字面量 `"null"` 粘贴的问题。
- 修复长按拖动排序卡顿与不跟手。

### 4. 目录与目录规则预览
- 目录页顶栏把当前章节名与位置进度合并为单行，消除标题与副标题左右错位；自动定位改为按 `bookUrl + durChapterIndex` 触发，旋转重建、换书或换章后仍定位当前章，目录刷新不强行拉回手动滚动位置。
- 正文页目录、书籍详情页顶栏与目录页顶栏（三个点左侧）统一提供「目录规则预览」入口；修复双栏展开态规则结果回传与详情页更新目录规则无效的问题。

### 5. 应用图标（切换图标）
- 优化 `LauncherIconHelp`：以进程内缓存 + 只读校验替代每次遍历全部入口，`setComponentEnabledSetting` 调用固定为 **≤ 2 次**，与图标总数无关；冷启动/恢复配置时回退只读校准，避免双图标。
- 新增 **20 个纯白底书系自适应图标**（5 造型「墨晕 / 星页 / 页浪 / 双页蝶 / 页芽」× 4 配色「天青 / 青琥珀 / 珊瑚粉 / 玫瑰粉」），原有图标入口精简保留 2 项；默认图标作为未匹配时的安全回退保留。
- 每款图标约增 0.4 KB，APK 体积基本不变；页浪四款已上移 6dp 避免底部贴边裁切。

### 6. 其他稳定性修复
- 主题导出兼容 SAF 的 `content://` 图片/字体/封面路径，不再静默跳过。
- 保留上游的阅读器核心滚动逻辑、通用顶栏组件与用户协议/免责声明，不在此 Fork 中改动。

### 构建与验证
沿用上游构建说明（JDK 21、Android SDK、submodule 与 `scripts/prepare-ui-forks.py`）。
本分支本地验收使用 `JAVA_HOME` 指向 JDK 21、`ANDROID_HOME` 指向 Android SDK，执行：

```shell
./gradlew :app:compileAppCoreFastKotlin --offline
./gradlew :app:assembleAppCoreFast -x lintVitalAnalyzeAppCoreFast --offline
./gradlew --stop
```

## 从源码构建

首次检出后运行 `git submodule update --init modules/miuix modules/coui modules/mochi`。使用 JDK 21、Python 3.11+，在 `local.properties` 配置 `sdk.dir` 或设置 `ANDROID_HOME`，安装 Android 36、37.0、37.1 平台后执行：

```shell
python scripts/prepare-ui-forks.py
```

这会将固定提交的 COUI、Mochi 构建到本项目 `build/ui-forks/maven`，随后可照常运行 Gradle；Miuix 继续通过 `includeBuild` 编译。GitHub 的验证、Release 和手动 APK 工作流自动执行相同步骤，不需要 Maven 发布凭据。具体更新流程见 [UI fork 构建说明](docs/dev/ui-fork-builds.md)。

## 💬 交流

* **Telegram 群组：** [Legado with MD3](https://t.me/materado)
* **版本发布：**
  最新版本会自动发布至群组，也可在 [GitHub Releases](https://github.com/HapeLee/legado-with-MD3/releases)
  下载。

---

## ❤️ 致谢

感谢以下优秀开源项目提供的灵感与技术支持：

* [gedoor/legado](https://github.com/gedoor/legado) (这个项目最吊的老爹)
* [Luoyacheng/legado](https://github.com/Luoyacheng/legado) (提供了更多的扩展功能)
* [rimvoid/legado](https://github.com/rimvoid/legado) (提供了更多的扩展功能)
* [ItosEO/COUI-Kit](https://github.com/ItosEO/COUI-Kit) (使用 Compose 复刻和优化 ColorOS 17 UI 风格的UI库)
* [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) (使用 Compose 复刻和优化 HyperOS 4 UI 风格的UI库)
* [feice11/mochi-compose](https://github.com/feice11/mochi-compose) (软、弹、跟手的 Jetpack Compose 组件库)
* [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (适用于 Compose Multiplatform 的可自定义 Liquid Glass 特效库)
* [komikku-app/komikku](https://github.com/komikku-app/komikku) (提供了界面灵感与漫画相关实现参考)
* [FoedusProgramme/Gramophone](https://github.com/FoedusProgramme/Gramophone) (提供了界面灵感)
* [jordond/MaterialKolor](https://github.com/jordond/MaterialKolor) (基于 Jetpack Compose
  优秀的取色实现)
* [Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable) (基于 Jetpack Compose
  优秀的拖动排序实现)
* 以及更多开源项目...

## ⚠️ 用户协议与免责声明

> **【特别提示】**
> 在下载、安装或使用本软件前，请您务必仔细阅读并充分理解本协议及免责声明的全部内容。您一旦下载、安装或使用本软件，即视为已阅读、理解并同意接受本声明的全部内容。
> 联系方式：kudomagaz@gmail.com

### 一、软件性质说明

1. 本软件是一款用户可配置的本地化网页内容浏览工具，提供网页访问、内容解析、文本提取、阅读排版与数据管理等技术功能。
2. 本软件默认状态下不预置、不内置、不提供任何第三方网站内容、数据资源或解析规则。
3. 本软件开发者不提供任何内容运营、内容存储、内容发布或内容传播服务。
4. 用户可基于自身需求，自行配置或导入第三方规则，以实现对公开网页内容的个性化浏览与处理。

### 二、用户行为与规则说明

1. 用户可自行创建、编辑、导入或使用第三方分享的解析规则（以下简称"规则"）。
2. 相关规则仅用于定义网页内容的获取、提取与显示方式，其来源、合法性、准确性与适用性均由用户自行判断并承担责任。
3. 用户使用规则访问第三方网站时，相关网络请求由用户设备直接向目标网站发起并接收数据。本软件仅提供本地解析与展示能力，不对第三方网站内容进行修改、编辑或再分发。
4. 用户应遵守所在地法律法规、网络安全要求以及相关网站的服务协议与版权规范，不得利用本软件从事侵犯知识产权、非法传播、未授权数据获取、破坏网络服务或其他违法违规行为。

### 三、第三方内容与社区说明

1. 任何由第三方建立或维护的规则分享平台、论坛、交流群组、网站或其他社区，均属于独立运营的第三方平台，与本软件开发者无隶属关系。
2. 开发者不参与第三方规则、内容或社区的制作、发布、运营、维护与传播行为，亦不对相关内容承担主动审查义务。
3. 用户因使用第三方规则或访问第三方网站而产生的风险，包括但不限于版权纠纷、数据安全风险、网络访问风险或其他法律风险，应由相关行为主体依法承担相应责任。

### 四、隐私与数据说明

1. 本软件主要功能运行于用户本地设备，不设立用于提供网页内容服务的自有内容服务器。
2. 本软件不会主动收集、上传或存储用户的阅读内容、规则列表、浏览记录或其他个人隐私数据。
3. 为提升软件稳定性与兼容性，本软件可能集成第三方统计或崩溃分析服务（如 Firebase Crashlytics
   等），用于收集匿名化的崩溃日志、性能信息及基础设备信息。
4. 部分网络、存储或同步权限，仅用于实现用户主动启用的本地备份、WebDAV 同步或跨设备数据同步等功能。

### 五、知识产权保护

1. 开发者尊重并保护知识产权权利人的合法权益，并反对任何侵犯著作权、商标权或其他合法权益的行为。
2. 用户应确保其使用本软件获取、处理或访问相关内容的行为符合适用法律法规及权利要求。
3. 若权利人认为某些第三方规则存在涉嫌侵权情形，可依法向相关内容实际托管方主张权利。
4. 权利人亦可向开发者提交包含身份证明、权属证明、具体规则信息及相关说明的有效通知。开发者将在合理技术能力范围内，对涉嫌违规规则采取必要处理措施。

