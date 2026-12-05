# 聊天过滤与自定义标签

Minecraft Java **1.21.1** 的纯客户端 NeoForge 模组。项目以 **NeoForge 21.1.235 / Java 21** 构建；配置只保存在本机，服务器及其他玩家不需要安装本模组。

## 项目简介

本模组提供三组独立功能：

- 按原文、整句或「刷 L」规则过滤或隐藏聊天。
- 为账号名或 UUID 设置聊天前后缀、名字颜色及本地名字标签。
- 为指定服务器地址启用受限自动聊天边界，并查看本机当前一条安全可见检测。

过滤规则不会修改发送到服务器的纯文本消息；前缀、后缀和名字颜色只用于本机聊天与本人头顶名牌的显示。

## 环境要求

- Minecraft Java **1.21.1**
- NeoForge **21.1.235** 或兼容的更新版本
- Java **21**
- 普通玩家使用时无需构建源码
- 开发构建时需允许 Gradle 下载 Minecraft/NeoForge 依赖

## 安装

1. 安装对应版本的 NeoForge。
2. 将构建产物放进目标 Minecraft 实例的 `mods` 目录。
3. 启动游戏。
4. 在 **模组** 列表中找到「聊天过滤与自定义标签」，打开 **配置**。

常规构建产物为 `build/libs/chatfilter_chattag-1.0.0.jar`。升级时替换旧 jar，配置不会随 jar 自动删除。

## 配置文件

配置保存在当前实例使用的 NeoForge 配置目录：

```text
config/chatfilter_chattag.json
```

- 第一次启动且文件不存在时使用内置默认规则。
- 草稿状态不会直接写入磁盘；只有在配置界面点击「保存」才会更新文件。
- 如果配置文件损坏、格式不受支持或超过读取大小限制，模组会保留原文件并禁止保存，直至修复或重新启动。
- 本模组不会通过网络上传规则、账号标签、UUID、服务器地址或屏蔽本。

## 功能

- **聊天词条**：一页并列出多条规则；每页容量随窗口尺寸和 GUI 缩放调整。可翻页、启停、编辑和调整优先级。每条发言只执行列表中第一条匹配的启用规则。
- **内置规则**：完整[词表](<chat-filter-wordlist.md>)随包分发，默认开启。较短、易误伤的缩写用整句匹配；较明确的短语用字面匹配。已有规则的动作、顺序和启用状态不会被新默认值覆盖。
- **玩家标签**：按真实游戏账号名或 UUID 设置前后缀和名字颜色。名字颜色仅空串或单个 `&0–&9`、`&a–&f`、`&r`（如 `&6` 为金色）；留空或 `&r` 保留原色，不接受修饰码 `&l`、多码或 `&&`。兼容旧 `§6`。颜色只改识别到的名字，不改服务器称号、正文或前后缀自己的颜色。
- **本地样式**：标签使用 `&a` 等格式码，可点击输入框旁的插入按钮，或在支持的输入框按 `Ctrl+Shift+F8` 插入 `&`。聊天和两种命令入口各清洗一次后照常发送纯文本；只有能可靠关联的本人普通回显才在本机恢复着色，不预先添加假消息。F5 自己的头顶名牌与聊天标签独立，使用服务端已同步的显示内容，并尊重隐藏规则。

> 默认只处理可识别的玩家发言，服务器发来的原版遮罩不会被解除。插件若用系统/拟态消息显示聊天，可为那个服务器明确配置下方的格式兼容：只有能唯一对应当前在线他人的作者槽，才将可见正文交给现有词条；本人正文不参与。原版签名及向服务器发送的内容不变。

### 匹配与优先级

| 匹配模式 | 行为 |
|---|---|
| `L` 刷屏 | 只匹配由 `L/l`、空白或标点组成的整条正文 |
| 整句匹配 | 只在原始聊天正文完全相同时匹配 |
| 字面片段 | 在普通正文中查找字面文本，不使用正则表达式 |

词条按列表顺序执行；只要有一条启用规则命中，就只执行该规则，不继续检查后面的规则。重复的「匹配模式 + 匹配文本」不会通过屏蔽本重复导入。

可用动作：

| 动作 | 效果 |
|---|---|
| 替换 | 用指定纯文本替换每个命中片段，留空可删除 |
| 遮词 | 将命中片段替换为 `***` |
| 隐藏整条 | 隐藏整个聊天行 |

预览可通过配置页中的「试用原文」测试当前草稿。列表编辑不会改变已经发送到服务器的消息。

## 服务器格式

先在「玩家标签」给真实登录账号或 UUID 配置前后缀/名字颜色。可信玩家消息先核验 profile UUID 与 sender，且本人须对应当前连接身份；仅在实际 SENDER 内唯一完整账号本体定位成功时加标签。账号已知但服务器只显示昵称时，检测标「显示本体未定位」，不把输入或 profile 名冒充可见名字。

服务器页仅有「服务器地址」「玩家登录名字」两个输入，以及上一条/下一条/新增/删除；仍为原三大页和全局保存/取消。**不再填写模板、昵称、模式或选择候选**。地址仍使用连接时输入的精确地址，主机大小写/默认端口归一，其他端口隔离，不查 DNS。登录输入仅空串或 1–16 位 ASCII 字母、数字、下划线；可离线或存不同账号，不因尚未匹配而阻止保存。

### 受限自动格式（不是通用插件解析器）

- 优先采用安全且已验证的实际 SENDER/CONTENT 参数、次序、翻译与公开频道边界；auto 不再要求旧模板匹配。
- 仅对**显式保存的该精确地址**回退纯字面：行首作者头后的**首个** `:` / `：`，或行首 `<author> message` 的**首个** `>` 且后跟 ASCII 空格。起始形态只选一次语法，失败不重试另一语法/第二分隔符，不扫描正文提名。冒号后最多消费一个 ASCII 空格，其余正文空格保留。
- 作者头只认一个完整合法账号本体，左右称号须以 ASCII 空格分隔、成对且不嵌套；明确支持 `[]`、`()`、`{}`。例如 `qaz: hi`、`qaz：hi`、`[100win] qaz [qwq]: hi`、`<qaz> hi`。称号内先出现冒号会失败；括号内名字不是本体。
- **保留已确认的 bedwars 胜场样式**：行首 ASCII `bedwars`（大小写等价）＋至少一个 ASCII 空格＋一串 ASCII 数字＋`赢`＋`!` / `！`＋可选 ASCII 空格＋完整账号。例如 `bedwars 900赢！qaz : hi`、`BEDWARS 12赢! qaz: hi`，数字及 literal 分段变化可用。该固定前缀只是服务器 rank，不是第二玩家。不会泛化成 From/To/任意裸频道、箭头或统计前缀。
- 头部最多64 UTF-16；组件最多8192 UTF-16、深度32、512节点。未知结构、控制/方向字符、坏码点、混淆、超限、坏首边界、已知私聊/队聊/party/公告/动作栏均保守拒绝。`qaz2`、Unicode 粘连、重复或仅括号内账号不是 `qaz`；不改原名字匹配算法。

纯文本本人标签仅在**非空新输入等于当前合法登录账号**、实际本体唯一且原冲突守卫通过时生效；清空保存仅关闭纯文本本人标签，不自动取本人或旧 alias/owner/search。可信玩家标签始终优先实际 UUID/账号。完全同形的系统公告/仿冒即使符合排版也**不能身份认证**。

### 插件聊天正文过滤 / Plugin chat body filtering

已明确对应当前在线**他人**的作者才过滤正文；不需本人标签，也不因新登录输入为空而关闭他人过滤。例：已保存该地址，在线列表唯一对应 `someone`，原 `ez → gg` 词条才把 `someone: ez` 显示为 `someone: gg`；`fuck/loser → ***` 仍来自用户原规则，不添加特殊规则。作者、rank 和本人正文不滤。

沿用原有两阶段有界相关性、完整账号区分、规则启停/顺序/大小写/替换/遮词/隐藏、保护 barrier 和交互清理。仅完整有界证明无关的坏 TAB 噪声可忽略；真作者/本人 UUID、账号、显示冲突及 UNKNOWN/预算耗尽仍拒绝。auto 不读取休眠 alias/matched/search 作为隐形否决。可信自定义聊天使用真实验证的 SENDER/CONTENT，不受旧模板门槛影响。遮罩或未知内容不从签名/unsigned 原文重建；隐藏只省略本次 HUD 添加，不改变签名、确认、举报/撤回、旁白或出站内容。

### 当前可见检测 / Current visible inspection

唯一路径是服务器两输入下方的**只读文字区**，无按钮/新页/第四 tab/复制导出/历史。显示状态/来源、服务器原装饰 rank 左右、实际可见 name 和**最终已过滤的安全可见 message**；本地自定义标签不是服务器 rank。尚未到 HUD 时「尚未检测」；失败覆盖旧成功，未定位名字不冒称识别成功；HIDE 清空所有内容标「本条未显示」。原版遮罩/混淆/不安全内容不能安全读取时只显示失败，不补隐文。

检测只在既有三个 HUD 包装点准备结果，原 HUD 调用正常返回且仍是同一连接对象后才提交。输入、预览、TAB、HEAD 候选不是成功来源。独立内存 holder 只保留**当前一条**：rank 左右各64、name64、message2048 UTF-16（总2240），码点安全截断并提示；窗口另作有限截断，不覆盖保存/取消。断开、换连接对象（含同地址重连）、登录/退出及成功保存清空；失败/取消不保存。

新增检测不写日志、文件、配置、剪贴板或网络，不保存 Component/Profile/包/签名/UUID/地址/异常/历史。**这不改变 Minecraft 原有日志及举报保留行为**。旧「过滤诊断」仍为独立无正文计数页，不与此内容区混合。完整 GUI、真实 Mixin/HUD、事件生命周期及未知服务端包型尚未实测；静态检查或离线构建不能当联机修复证据。

### v6 显式保存迁移

v1–v5 原样读取、原缺字段规则保留，加载/打开/预览/取消不自动迁移或写盘。**下一次全局显式保存将草稿内所有服务器条目切为 auto=true**，即使只在词条/标签页保存。原七字段永久保留休眠（除用户明确编辑的地址），新输入独立写 `autoLoginName`，另存真实 bool `autoLayout`；不因旧 Unicode 昵称或旧模板/绑定阻止保存或清 owner。旧 ASCII searchName 可预填新输入，旧 Unicode 昵称则新输入留空并提示旧值保留。

v6 严格九键/真实 bool 与 string，保持重复键/大小/深度限制及坏文件、外部修改、原子保存保护；只有成功保存更新 live。旧 JAR 不能读取 v6，降级前需另行备份/转换，不宣称降级 writer 兼容。

**English:** The server form now contains only exact address and optional full ASCII login, four entry actions, and inline read-only current inspection. Explicit global Save migrates **every** server draft to v6 auto layout, retaining the seven dormant legacy values; open/Cancel never migrate. Auto accepts validated public SENDER/CONTENT or first-colon / initial-angle syntax with paired space-separated titles, plus the fixed case-insensitive `bedwars <ASCII digits>赢!account` / `！` prefix. It never retries a second separator or scans the body for names. Blank login disables text-only self tags, not confirmed-other filtering. Current inspection uses the actual server name/adornments and final safe visible body, commits only after successful HUD addition on the same connection, keeps one bounded memory-only entry and clears on failure/HIDE/reconnect/save. It never reconstructs masked signed/unsigned content, logs/exports/persists the new inspection payload, or authenticates identical text spoofing. Vanilla reporting/logging is unchanged. Old JARs cannot read v6. Live GUI, Mixin, lifecycle and server behavior remain untested.

### 过滤诊断 / Filter diagnostics

- 配置页标题旁的「过滤诊断」打开只读分页；「返回草稿」回到同一个设置页，不保存、不清空未保存规则或名字。启用数来自当前已生效设置，不是草稿；预览及名字候选不计入站消息。
- 分玩家 / 系统 / 拟态三路显示饱和累计与最后状态。只有真实执行词条后才记「未命中 / 已修改 / 已隐藏」；替换（即使替换成 `***`）与遮词合并为「已修改」，加标签或本人回显着色不算词条成功。
- 仅观察到达既有聊天 HUD 入口的消息；更早被原 Mixin 拒绝、旧连接排队消息、动作栏及未到入口的消息无法在此判定内容原因。无连接或连接对象改变时清零，不保证仅打开页面就能诊断尚未到达的发言。只在内存保留固定数字与最后原因，不传入或保存正文、名字、UUID、地址、规则文本、异常、时间线，不写日志/文件/网络。
- 过滤专用作者解析仅忽略**完整、有界证明与作者及本人无关**的非法 TAB 账号、重复占位条目或混淆纯字面侧栏；不放宽标签/名字匹配。相关 UUID/账号/显示冲突、重复作者/本人、标题藏第二账号、未知结构或超预算仍拒绝。正向映射仍只用原安全账号/显示投影；原始字面读取只能否决或证明无关，不是身份凭据。每行 256 UTF-16、深度 32（根为 0）、512 节点；4096 行，两阶段共 262144 UTF-16 / 32768 节点，含账号检查、预检、重复读取及安全标题投影，旧安全解析提前退出时仍预留整行预算。纯文本完全同形仿冒仍无法认证。
- **English:** Open Filter diagnostics in the settings header; Back returns to the same unsaved draft. Counts use saved live rules, not draft rules, and exclude previews. Only arrivals at existing player/system/disguised HUD entrypoints are observed, not earlier rejections, stale packets or overlays. Connection changes/disconnect clear memory-only totals and last fixed reasons. No bodies, identities, addresses, rule text, logs, files, network or timeline are retained. Replacement and mask share Modified; tags/self echo are not rule success. Only completely known, bounded unrelated TAB noise is ignored for filtering; related identity/display collisions, unknown metadata and exhausted budgets still refuse. Tag matching is unchanged. Offline fixtures do not prove unknown live packets, event registration or GUI behavior.

### 名字颜色按钮与字面提示

「名字颜色」旁的「修改 & 色码」是专用编辑动作：空框准备单个 `&`；已有 `&6` 时选中第二位，直接键入 `a` 即改为 `&a`；旧 `§6` 先转为 `&6` 再选中第二位。重复点击不会挤成 `&&`，已有 `&&` 或无效前导文字准备为单个 `&`。鼠标及键盘激活后焦点都交回对应编辑框，保留 SPACE 激活/释放保护；前后缀的「插入 &」仍在光标或选区插入，不整段重写。

按钮、提示及编辑框按字面展示 `&`、`&6`，效果预览解释格式码。普通 `&` 键入/粘贴使用原版合法字符路径，不依赖特殊字符放行；旧 `§` 输入兼容保留。书、告示牌和铁砧只沿用原有输入能力，不承诺本机着色或联机保存颜色。可见码点与真实字体像素/系统剪贴板/完整键鼠派发不同；本轮未启动游戏，不能宣称已实测这些路径。

#### 格式码、转义与旧配置

- 仅识别 ASCII `&0–9/a–f/k–o/r`，ASCII 大小写等价：颜色切换清除修饰，`k–o` 追加修饰，`r` 恢复该片段基准样式，前后缀互不串色。旧 `§` 标准码仍兼容；旧未知/孤立 `§` 只去掉该符号，后续普通字符保留。
- 左到右单遍：`&&` 是字面 `&`，不再递归解析。`&&a` 显示/发送字面 `&a`；`&a&&b` 显示绿色字面 `&b`，只发 `&b`。未知 `&z`、孤立 `&` 和 `AT&T` 保持普通文字；`&K` 不等于 `&k`。
- 合法 `&b` 总是色码，包括 URL 参数或旧配置里的字面内容；没有 schema 标记无法自动猜测原意。要保留字面 `&b` 或 URL 的 `&b=2`，请写 `&&b` / `&&b=2`。未知 URL 参数无特殊猜测规则。
- 旧标签打开时只在 UI 草稿中按 token 转成等效 `&`，字面 `&` 以 `&&` 保护；例如 `§a§l[P]` → `&a&l[P]`、`&§a` → `&&&a`，不全串 replace。转义扩长超过前后缀原有 96 单元上限时保留完整原值并提示，不截断；请缩短后再编辑。
- 打开、预览和取消不落盘；用户手动保存使用 v6 与原原子保存保护；规则/标签格式码语义不变，服务器条目按上文显式迁移。聊天 `&a/help` 清洗后仍走聊天而非变成命令；纯格式/空白清空才取消。服务器和其他客户端只收到清洗后的纯文本，不承诺服务端颜色。

## 添加屏蔽本

在**聊天词条**页点击**添加屏蔽本**，选择本机 UTF-8 Markdown 或 JSON 文件。规则加在列表末尾。同一匹配模式和文本的已有规则优先，重复条目不会覆盖已有开关或动作。导入先进入设置页的草稿，点击**保存**才写入当前客户端配置；关闭或取消可放弃草稿。

### Markdown

每行一条。普通列表项和 `[x]` 条目开启，`[ ]` 条目导入但关闭。需要保留特殊字符时可用反引号包住词条。

```markdown
# 我的屏蔽本

- 需要遮住的短语
- [x] `明确骚扰短语` — 隐藏整句
- [x] `不想看见的短语` — 替换为：***
- [ ] `先不启用的短语`
```

### JSON

用 `rules` 数组写条目。`PART` 按字面片段匹配，`WHOLE` 匹配整句。动作 `MASK` 为遮词，`HIDE` 隐藏整句，`REPLACE` 使用 `replacement`。这不是覆盖游戏配置的文件。

```json
{
  "rules": [
    {"pattern":"需要遮住的短语","match":"PART","action":"MASK","enabled":true},
    {"pattern":"某条固定消息","match":"WHOLE","action":"REPLACE","replacement":"替换后的文字","enabled":true}
  ]
}
```

导入只读取显式选中的本机文件，不执行文件内容。文件须为 UTF-8、不能超过 1 MiB；整张规则列表最多容纳 2048 条，每个匹配及替换文本最多 256 个 UTF-16 单元。不支持的格式、损坏或超限文件不会部分导入。

## 配置限制

| 项目 | 上限 |
|---|---:|
| 聊天规则 | 2048 条 |
| 玩家标签 | 128 条 |
| 服务器格式 | 64 条 |
| 匹配文本和替换文本 | 各 256 个 UTF-16 单元 |
| 前缀和后缀 | 各 96 个 UTF-16 单元 |
| 昵称槽位 | 64 个 UTF-16 单元 |
| 配置文件和屏蔽本 | 各 1 MiB |

服务器地址最多 260 个字符，聊天模板最多 256 个字符。模组不会保存重复账号或重复服务器地址。

## 常见问题

**配置界面提示读取失败**

原配置文件可能是旧格式、损坏或不符合当前安全限制。先从客户端日志确认具体错误；修复或恢复配置后重启游戏。本模组不会覆盖无法读取的原文件。

**标签没有出现在聊天栏**

确认玩家标签中的账号名或 UUID 与实际账号一致。可信玩家 SENDER 必须含唯一完整账号；无可信 UUID 的系统/拟态聊天须为该地址保存受限 auto 格式；非空登录输入须与当前登录名一致才加本人标签。缺本体、冲突、未知结构及原版遮罩可能保持原样。

**过滤规则没有生效**

确认规则已启用、匹配模式正确且位于第一条命中的位置。整句匹配区分大小写；字面片段按原始可见文本匹配。默认规则不会覆盖保存后已有规则的开关、动作和顺序。

**服务器格式只对某个地址生效**

地址会规范化大小写和默认端口 `25565`，但不会查询 DNS 或合并其他端口或主机别名。请在同一实例中使用实际连接地址，并保留非默认端口。

## 开发构建

使用 JDK 21 和项目附带的 Gradle Wrapper。Windows（缓存齐全时可加 `--offline`）：

```powershell
.\gradlew.bat build '-Djava.io.tmpdir=C:\Temp' --no-daemon --max-workers=1
```

产物位于 `build/libs/`。资源包内默认词表是[内置资源](<src/main/resources/assets/chatfilter_chattag/default-wordlist.md>)；维护默认词条时，同步更新根目录[可编辑词表](<chat-filter-wordlist.md>)。本项目模组元数据声明 `All Rights Reserved`。

### 项目结构

```text
src/main/java/dev/chatfilter/chattag/
├── ChatFilterClient.java       # 模组入口
├── core/                       # 规则、配置、服务器模板和纯文本处理
├── client/                     # 配置界面、本地样式、配置存储
└── mixin/client/               # 聊天、输入框和本地名牌的客户端接入

src/main/resources/
├── assets/chatfilter_chattag/  # 界面语言和内置词表
├── META-INF/neoforge.mods.toml
└── chatfilter_chattag.mixins.json
```
