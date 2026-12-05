# 纯客户端聊天过滤与玩家标签 · 实施方案

沿用当前工程：**Minecraft Java 1.21.1 / NeoForge 21.1.235 / Java 21**。只改变本机的聊天栏和文本编辑体验；服务器和其他玩家不需要安装。用户已确认按下列范围连续实现、验证并打包；超出范围须先确认。

## 玩家实际会看到什么

| 情形 | 预期 |
|---|---|
| 别人发 `L`、`LLLLLLLL`、`LLLL!!!@!@!@` 或 `（l！L？）` | 整条正文只显示一次 `love you`。只含 L/l、空白、Unicode 标点，且至少有一个 L/l 才触发。`Hello`、`LOL`、`看 L`、`L1`、`!!!` 不误伤。 |
| 自定义词条 | 整句或字面片段；可替换、遮词或隐藏该条聊天，可增删改、启停、调整顺序。默认含刷 L 的专门规则、`ez → gg`、`noob → ***`、隐藏整句 `垃圾队友`。用户不必写正则。 |
| 为账号 `qaz` 配置前后缀 | 名字显示为 `[GOOD PERSON] qaz [ciallo~]`，聊天外层仍按原版语言和样式显示。只看这一条的真实发言人，别人提到 `qaz` 不会被改。不改 TAB、头顶名或计分板。 |
| 输入 `§a§l[GOOD PERSON]` 作前缀 | 原版绿色粗体，不串到用户名或正文；`§0–9/a–f` 切色并重置修饰，`§k–o` 添加修饰，`§r` 恢复该片段的基准样式，大小写均可。预览与实际聊天共用实现。 |
| 原版自由文本框 | 允许键入、粘贴 `§`，包括聊天/命令、铁砧、普通及悬挂告示牌、书页与书名。只额外允许这一个字符，长度、只读、换行及控件自己的合法性校验仍有效。数值或资源 ID 不变成任意文本。 |
| 发聊天 `§a你好§r` 或命令 `/msg qaz §b你好` | **总是先去格式，再按原通道正常发送**：分别发 `你好` 和 `/msg qaz 你好`。删除合法格式码及残余 `§`，未知码后的普通字符保留；清洗后为空不发。无“原样发送”开关。书、告示牌、铁砧的联机保存由服务器决定，不承诺他人可见颜色。 |
| 简易 GUI | **Mods → 聊天过滤与自定义标签 → 配置**。词条和玩家标签两页，原文/效果预览，保存后即时生效，取消不落盘。配置只写当前客户端实例 `config/chatfilter_chattag.json`；坏配置或保存失败有提示，不用默认值静默覆盖原文件。 |

## 修改范围（相对项目根目录）

`J` = `src/main/java/dev/chatfilter/chattag`，`R` = `src/main/resources`。不另建工程，不加库，不安装包，不写 Git，不改真实游戏配置、已有测试、`.env` 或其他项目。**如需超出下表，先停下来说明差异、原因，再等确认。**

| 阶段 | 范围 |
|---|---|
| 方案/结果 | 仅根目录 `plan.md`；交付时补真实结果及未测项。 |
| B · 模板 | `gradle.properties` 仅改 `mod_id=chatfilter_chattag`、`mod_name`、`mod_group_id=dev.chatfilter.chattag` 三个身份字段；`R/META-INF/neoforge.mods.toml` 仅改说明和启用 `[[mixins]]`。停用并移除四个示例文件：`src/main/java/com/example/examplemod/{ExampleMod,ExampleModClient,Config}.java` 和 `R/assets/examplemod/lang/en_us.json`。新建唯一纯客户端入口 `J/ChatFilterClient.java`、接线 `J/client/ClientFeatures.java`、`R/chatfilter_chattag.mixins.json`；不注册方块、物品、服务端事件或网络通道。 |
| C · 功能 | 接手 B 的接线文件和 Mixin 列表；`J/core/{Settings,RuleEngine,OutboundText}.java`，`J/client/{ChatPresenter,LegacyText,TextInput,ClientConfigStore,SettingsScreen}.java`，`R/assets/chatfilter_chattag/lang/{zh_cn,en_us}.json`；`J/mixin/client/{ChatListenerMixin,EditBoxMixin,MultiLineEditBoxMixin,MultilineTextFieldMixin,TextFieldHelperMixin,BookEditScreenMixin,ClientPacketListenerMixin}.java`。 |
| D · 验证 | 现有 wrapper 和依赖只读。允许构建自己的 `build/`、`.gradle/`、隔离开发实例 `run/client/`、临时断言与真实 patch（放在忽略的 `build/verification/` 或临时目录）；不改仓库测试。源文件修正仅限上述白名单。 |

## 实现约束与依据

- 现有 `build.gradle` 是 **NeoGradle userdev 7.1.38**，wrapper **9.2.1**。入场已有 ` M build.gradle`（三条 Maven 仓库），SHA-256 `f761f9590b3c7ae7c3c4df90e08a7fe05f30cba30e421be27bd7999d0bc6475c`，不碰、不还原、不计入本次 diff。
- 按[该版 NeoForge 源与补丁](https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.235/)及 [Mojang 1.21.1 映射](https://piston-data.mojang.com/v1/objects/2244b6f072256667bcd9a73df124d6c58de77992/client.txt)核实调用点。入站在 `ChatListener.showMessageToPlayer` 的两处 `ChatComponent.addMessage(component, signature, tag)` 只改 HUD 参数或跳过该次添加；不取消整个玩家聊天流程，不修改签名、确认、举报、撤回和原版旁白。保留服务器遮罩；不从签名原文重建已被过滤的内容。
- 仅原版普通玩家聊天 `ChatType.CHAT`，排除自己、系统、动作栏、私聊、队聊和不可识别的插件格式。按实际 GameProfile/UUID 匹配账号（账号名不区分大小写，也支持按 UUID），只装饰 `sender` 槽。保留原版译键、兄弟组件和未修改文字的颜色/点击/悬浮；未知结构原样放行。词条在可见正文上匹配，遮罩不可跨越，不把转换结果再递归过滤。
- 输入侧只改客户端 `EditBox`、多行框、`TextFieldHelper`、`BookEditScreen` 的键入和粘贴路径，不放宽公共 `StringUtil` 或内置服务端校验。书名若无原生粘贴分支则补标准粘贴并复用其原校验。出站在普通聊天 `ClientChatEvent` 和命令 `ClientPacketListener.sendCommand/sendUnsignedCommand` 签名前清洗，不构造网络包、不改变权限、不让普通聊天因清洗露出 `/` 而变成命令。
- GUI 用原版控件和 NeoForge `IConfigScreenFactory`。用游戏自带 Gson 和 JDK 做本地配置的校验、临时写入和替换；无需 Cloth Config 等第三方依赖。

## 验收与交付

1. B 核对客户端入口、元数据和空 Mixin 清单，确认示例注册移除、原构建脚本哈希不变；出示本阶段真实 diff。
2. C 用 JDK 21 临时断言调用实际生产代码，验证上表 L 正反例、遮词/替换/隐藏、非递归、发言人而非正文、§ 合法/未知/孤立码、空聊天/命令、配置往返/异常不覆盖；收集相对 B 的真实 diff 和实际输出。无需改测试或装包。
3. D 通过 `mc_gradle` 调用本工程 wrapper，构建等价命令 `gradlew.bat build -Djava.io.tmpdir=C:\Temp --offline`。检查 `build/libs/chatfilter_chattag-1.0.0.jar` 的 ID、客户端注入、语言资源和示例移除；在隔离开发客户端验证 Mixin、GUI 和输入。缺缓存先报告，不改仓库/依赖来掩盖。
4. 联机双端观察、举报与撤回需要获准的无模组测试服和第二位玩家；环境不存在则标为**未实测**，不擅自使用用户账号或连接外服。交付可安装 JAR、使用入口、真实构建/验证结果与补丁；不把编译通过说成联机实测。

## 交付记录

- 产物：[chatfilter_chattag-1.0.0.jar](<build/libs/chatfilter_chattag-1.0.0.jar>)。适用 MC 1.21.1 / NeoForge 21.1.235（元数据接受同游戏版本下不低于该值的 NeoForge）；只放客户端 `mods/`。从 Mods → 聊天过滤与自定义标签 → 配置进入，支持按账号名或 UUID 设标签。
- 实际差异：[骨架 B](<build/verification/B.patch>)、[功能 C](<build/verification/C.patch>)。现有构建脚本与原依赖未改；界面文案中英各 42 个键。
- 实际验证：[C 临时探针](<build/verification/C-probe.txt>) 82 项断言通过；[隔离客户端运行探针](<build/verification/D-client-probe.txt#L14-L41>) 26 项检查通过，包含游戏主界面到 Mods 配置入口、刷 L 预览、`§` 输入、绿色粗体标签预览、取消不写文件及七个客户端 Mixin 加载。运行探针通过代码调用控件，不能替代所有屏幕的手动键入与剪贴板测试。
- 未实测：未装模组的外部服务器双端聊天、举报/撤回、告示牌/书/铁砧联机回读；未知聊天插件格式和未知文本控件保持原行为。

## 补修：实际 `§` 输入与联机本地显示（已确认）

- 用户实测：剪贴板和 Windows `Alt+0167` 都不能输入 `§`。上次只调用了配置框的控件方法，没有覆盖系统剪贴板或真实键盘事件，不能据此判定已经修好。当前只按屏幕和字段标签放行；先收集失败界面、对照键盘与粘贴实际路径，不假定是输入法、字体或其他模组的问题。
- 实现目标：在真实聊天框与标签编辑框验证粘贴后的编辑缓冲区和屏幕显示，保持普通文字行为。为支持的自由文本框补一个游戏内插入 `§` 的快捷键，标签 GUI 可加「插入 §」按钮；不依赖 Windows Alt 数字码能否到达游戏。结构化输入和原版合法性/长度校验不放宽。
- 联机含义：加入服务器照样对本机显示做词语过滤和账号标签；服务器仍执行原版聊天与命令，其他人看到原文；不传规则、标签或客户端美化后的内容，不新增模组网络包。按已选行为，聊天/命令带格式码时只发送原版纯文本。若还要求自己的带格式发言在本机聊天记录中显示颜色，须单独确认；不默认为此维护本地回显或更改其他原版同步。
- 待批范围：`J/client/{TextInput,SettingsScreen}.java`、`J/mixin/client/{EditBoxMixin,MultiLineEditBoxMixin,TextFieldHelperMixin,BookEditScreenMixin}.java`、`R/assets/chatfilter_chattag/lang/{zh_cn,en_us}.json`。若复现确认为聊天屏本身绕过控件，可新增 `J/mixin/client/ChatScreenMixin.java` 并仅更新 `R/chatfilter_chattag.mixins.json` 对应声明。不改入站匹配规则、签名和发送逻辑、依赖、构建脚本、已有测试及真实游戏配置；范围还需扩大时先停。
- 验收：在隔离客户端用实际粘贴和游戏内插入路径，而不只调用 `EditBox.insertText`；检查显示、编辑缓冲、未支持字段不受影响。离线构建并给实际 diff。若有获准的原版测试服与第二端，对照同一条聊天在两个客户端的显示，核验服务器只处理普通聊天、无美化数据；环境不具备则如实标作未实测，不接入用户的外服。

### 新增范围：自己的普通发言只在本机着色（已确认）

- 用户补充：未显示的是自己的账号前缀。旧版 `ChatPresenter` 明确排除本机发言；在该已获批修改文件中取消对自己的标签排除。自己的正文仍不走过滤词条；按原版可识别的真实发言人处理自己的标签，不按聊天行猜身份。

- 用户确认报错位置是模组设置界面，并选择「自己看到颜色，其他人仍看纯文本」。输入修复优先覆盖配置页的前缀/后缀；保留真实聊天框的补测。
- 发 `§a你好` 时，依原版只发送一条纯文本 `你好`；客户端暂存本机样式，不传服务器，不落盘。不预先添加一条假的聊天记录；收到服务器正常返给自己的普通玩家聊天后，只替换本机那一行的正文样式，不动发送者、签名、确认、举报、撤回或旁白。命令照旧清洗，不把命令结果重染；服务器未回显、遮罩/改写、识别不出原版发言或关联不确定时保留原显示。
- 已核对 `ClientPacketListener.sendChat` 是 NeoForge 出站事件、签名前清洗、原版 `ServerboundChatPacket` 的路线；未签名服务端可重建时间与盐，不能把本机时间/盐当成所有服务器的稳定 ID。已签名时按当前连接和消息签名精确关联；无签名时仅允许短时、同一连接、真实本人、可唯一关联的普通纯文回显。内存有限长/过期/随连接清除，不能跨服或把别人同文着色。
- 申请在上一段输入白名单之上增改 `J/client/{ClientFeatures,ChatPresenter,LegacyText}.java`、`J/mixin/client/{ClientPacketListenerMixin,ChatListenerMixin}.java`，新增 `J/client/LocalChatStyle.java`；仅为本机关联和样式渲染，不增加任何网络协议、包、频道或服务端修改。沿用构建依赖、规则配置和现有测试；如实现需要其他源文件或版本属性，暂停另批。
- 验收增加：`§a你好` 发出载荷仅 `你好`，匹配本机回显恰好显示一次绿色；另一位玩家同句、同文重复或歧义、无回显、改文、遮罩、换服、普通命令均不误染。原版无模组服验证不了则在隔离探针实测消息和 HUD 入口并列明未测项。

### 新增范围：F5 显示自己的服务端名牌（已确认）

- 仅在 F5 第三人称、相机仍跟随本机角色时，让本机看见自己的头顶名牌；包含单机、离线账号进服及正常联机，不按是否登录微软账号设门槛。与「自定义聊天标签」分开：名牌使用客户端已经同步的服务端原版显示数据，不把本地聊天前后缀强加到头顶。
- 1.21.1 原版 `LivingEntityRenderer.shouldShowName` 因自己的角色是相机实体而不画名牌；NeoForge 的 `RenderNameTagEvent` 已拿到 `getDisplayName()`。原版网络处理已经把队伍前后缀和颜色更新到客户端记分板，也正常处理已发到本机的实体元数据。复用该渲染事件和现有客户端状态，不截取/重解析原版包、不注册自定义包；服务端用不下发的私有数据或特殊插件协议造的名牌不猜测支持。
- 优先保留已有渲染事件组件；沿用原版队伍前后缀、颜色、名字下方分数与样式；如果确实同步了玩家实体的 CustomName，可使用同步名而非本地猜名字，也保留原版队伍装饰。尊重服务端队伍隐藏名牌设置、其他渲染器明确禁止、原版隐藏 HUD 等条件，不强制揭示隐藏信息。
- 申请范围：`J/client/ClientFeatures.java` 注册事件，新增 `J/client/SelfNameTag.java`；不改入站网络处理、实体数据、服务端、依赖和构建。验证第一人称不显示、第三人称自己显示、前后视角、原版队伍前后缀更新、真实离线开发身份、服务端设为隐藏后不显示、其他玩家不被修改。

### 补修交付状态

- 三片已实现并生成[同名修复版 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>)，SHA-256 `98e9cd0dadba2405e4e27b92636115b3761bfa11df83018adcea39bbe8e6bb16`。用新版替换旧包，不要同时安装。
- 真实差异：[输入](<build/verification/input-fix.patch>)、[本人聊天](<build/verification/local-chat.patch>)、[F5 名牌](<build/verification/self-nametag.patch>)。输入快捷键为 `Ctrl+Shift+F8`；前后缀输入框旁也有插入按钮。
- 因用户机器内存不足，已终止该轮开发客户端验证。不要把打包和源码检查视为系统剪贴板、F5 或多人联机实测。

## 再修：多人聊天前后缀仍不显示（待确认，先交文档）

**复现和目标。** 用户用上版修复包实测：自己设置的聊天前后缀，单人有效，多人无效。目标是联机也只在本机聊天栏显示前后缀；原版聊天与命令正常发送，服务器和别的玩家不应收到美化内容。不改 F5、TAB、头顶名、输入快捷键或已完成的出站清洗。

### 目前能确认什么

- 现版已不排除实际本人，但 [`ChatPresenter`](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L23-L49>) 同时要求原版 `ChatType.CHAT`、预期译键、发言人和正文槽、原版正文形态。任何条件不符都会原样显示；甚至正文无法解析时，名字也一起跳过。这个限制能解释单人成功、某些联机失败，但**还没有该服实际消息数据，不能认定是某种插件或包型**。
- 1.21.1 的 [客户端入站分流](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/ClientPacketListener.java#L939-L984>) 显示：`PlayerChat` 有发言人 UUID；`DisguisedChat` 有显示结构却没有同等的发言人 UUID；`SystemChat` 可只有显示组件。后两路当前不进本模组的玩家标签路径。离线服、代理或不同账号环境还可能让同一账号在不同连接上的 UUID 不同，因此诊断时需区分配置里用的是账号名还是 UUID。

### 拟修范围（仅在确认后执行）

1. **先修能可靠识别的一路。** 在本地聊天 HUD 上，把「给已确认的发言人加标签」与「解析/过滤正文」拆开。原版结构保持不变；对已验证账号的玩家包，仅在存在可识别且唯一的发言人显示槽时插入前后缀；即使正文被服务端重排或包含无法安全解析的组件，也应尽可能保留原文并给名字加标签。不把正文明文中的名字当发送者；`§` 本人回显仍使用更严格的匹配。账号名和 UUID 按该连接实际身份匹配，UUID 规则不偷偷改按显示名。
2. **按样例决定插件格式回退。** 如果服务器给的是拟态或系统聊天，先核对实际聊天长相。不全局扫描公告、私聊或任意 JSON；仅建议为确认的服务器格式做明确、默认关闭的本地适配，要求固定布局、明确作者槽以及唯一在线账号对应。拟态/系统路径没有原版发言人证明：名字不唯一、仅有昵称、无样例、布局不匹配时原样显示，不猜身份，也不做本机彩色回显。若服务端连可区分的作者信息都没发来，纯客户端不能可靠复原它。用户只需提供一条普通聊天栏原样或截图（保留括号、分隔符和身份前缀，账号/地址可以打码），不需要管理权限、服务端日志或插件列表。
3. **先划定文件。** 第一步候选白名单：`J/client/ChatPresenter.java`、`J/mixin/client/ChatListenerMixin.java`；仅在核实需要时可改 `J/mixin/client/ClientPacketListenerMixin.java` 的入站关联，不动发送路径。第二步若确需按服适配，先凭样例确定数据入口与文件范围，再等批准；本方案不先授权配置/GUI 持久化改造。无新的数据包、频道、服务端插件、依赖、测试文件、真实游戏配置或 Git 写操作。
4. **验收与打包。** 静态核对和低内存样例验证：单人及原版玩家包本人/他人、服务端自定义消息组件、身份缺失/重复、正文提及名字、公告、动作栏、私聊、过滤遮罩、跨服切换。保留样式、组件交互、签名、确认、举报和撤回；不新增、重复显示聊天。确认后才用 `mc_gradle build`，参数 `-Djava.io.tmpdir=C:\Temp --offline --no-daemon --max-workers=1`，交实际 diff、构建结果与 JAR；按上次内存要求，不启动 Minecraft 或测试服。没有真实多人验证时明示，不用构建成功冒充联机修好。

### 按服务器配置的格式兼容（用户已确认）

- 保留上一轮可信玩家包处理；另增默认关闭的纯客户端回退。用户在 Mods 配置页按实际连接地址添加、删除和编辑配置，各服独立；模板例如 `[会员] {name}: {message}`，可选 `[{rank}] {name}: {message}`。地址仅本地精确归一匹配（主机名大小写和默认端口），不连接、不查 DNS。自动使用当前服务器提供的登录账号名作 `{name}`，可按服填明确的显示昵称覆盖（仅用于该模板，不改变配置中的玩家账号/UUID）。
- 从行首严格匹配模板，只检查唯一的作者槽；`{message}` 必须在模板末尾，正文里的任何昵称、冒号都不参与。`[会员] impro: qaz wsp` 不加本用户标签；`[会员] qaz: wsp` 只围绕 `qaz` 加对应玩家标签。不匹配、缺配置、单机、无标签及动作栏不动。对没有发言人元数据的消息这是明确启用的排版推断，并非身份认证；服务器若把公告或仿冒内容发送成完全相同的格式，纯客户端无法绝对区分。
- 白名单：`J/core/{Settings,ServerChatFormat}.java`、`J/client/{ClientConfigStore,SettingsScreen,ServerChatTags}.java`、`J/mixin/client/ChatListenerMixin.java`、对应中英语资源与 `README.md`。沿用客户端配置的原子保存、读旧版本；不碰实际用户配置、入站玩家签名路径、过滤规则、出站、F5、构建依赖和 Git。仅在系统/拟态聊天显示入口中改变 HUD 组件，不加包，不吞原文，不改动作栏；尽量保留原有样式和交互。格式不安全或不适配保持原样；如需超出白名单先停。
- 验收：离线小探针覆盖正文提名及冒号、前缀边界、归一地址/端口隔离、无配置不改及旧配置升级；`mc_gradle build` 单 worker、离线、`-Djava.io.tmpdir=C:\Temp`；不启动游戏、不连接真实服务器。

### 玩家名颜色与按服自动匹配（用户已确认）

- **玩家标签 → 名字颜色**：可填写原版 `§0`–`§f`，例如 `§6` 是金色；留空或 `§r` 沿用服务器原色。提供格式码插入按钮和实时预览。只覆盖已识别到的玩家名字颜色，不覆盖服务器称号、正文、本地前后缀或原有点击/悬浮和其他样式。名字边界不明确时不把整段身份头强行染色。作用域仍是本机聊天栏，不改 F5、TAB 或其他客户端。
- **服务器格式 → 自动匹配**：在当前地址的配置中填目标名，点「自动匹配」，保存后在下次进该服时继续自动找候选。候选需要记录完整服务器称号以便识别玩家；不读取聊天正文，不发包，不请求额外数据。优先按同一账号的 UUID 或完整名字关联，把去除格式后含有独立目标词的 `[EPIC] qaz` 放在高位；编辑距离等宽松匹配仅用于可靠身份下的候选排序，不自动认领相似的陌生名字。UI 只展示少量候选并可手动选择；其他服、旧连接和正文提名不进入候选，不把整条聊天写到配置。没有收到相应显示信息时列表可以为空，仍能手动填昵称。
- **选择后怎么显示**：选中并保存候选才生效，保留 `[{rank}] {name}: {message}` 一类既有模板；匹配时只检查 `{name}`，必要时把可分离的服务器称号留在原位置。比如 `[EPIC] qaz: hi` 可显示为 `[EPIC] [本地前缀] qaz [本地后缀]: hi`，其中 `qaz` 可为金色；`[EPIC] impro: qaz wsp` 不触发。当前发布版的纯文本兼容继续限定为本人标签；原版有身份的玩家聊天仍可按账号或 UUID 给其他玩家设置标签。不会仅凭相似度给其他玩家套用本人的标签。
- **白名单**：`J/core/{Settings,ServerChatFormat}.java`、`J/client/{ClientConfigStore,SettingsScreen,TextInput,LegacyText,ChatPresenter,ServerChatTags,ServerNameMatches}.java`、`J/mixin/client/ChatListenerMixin.java`（仅候选观察点必要时）、中英语资源及 `README.md`。配置代码读旧版本并保留原有标签、手动昵称、规则和服务器配置；保存才迁移，不直接改用户的真实文件。禁改构建、依赖、出站、过滤、F5、已有测试及 Git；如需扩大范围先停。
- **验收**：验证 `§6` 与恢复原色、称号/正文样式不变、作者槽分离、同名冲突、`qaz2`/正文 `qaz` 不误绑、切服隔离、手动确认、向后兼容；只用低内存离线探针和 `mc_gradle build -Djava.io.tmpdir=C:\Temp --offline --no-daemon --max-workers=1`，不启动游戏或连接服务器。
- **交付结果**：[新版 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>)，SHA-256 `e4d414dd58a48d37debb18a57dfccd196611745d5aad95f23cd6f150f52fc6b5`。单 worker 离线构建 20 秒成功。[离线探针](<build/verification/server-name-C2-probe.txt>)通过候选 54 项和名字颜色回归 91 项，未启动游戏；GUI、Mixin 运行时和实际服务器未实测。阶段真实差异：[独立颜色](<build/verification/name-color-C1.patch>)、[按服匹配](<build/verification/server-name-C2.patch>)。

### 屏蔽词草稿

先交 [可编辑词表](<chat-filter-wordlist.md>)：现有 4 条规则和分类候选分开，全部候选默认不勾选。用户可自行增删、勾选、写明动作；本轮不把草稿导入包、不修改现有默认规则、不覆盖本地配置。等用户改完，再确认要纳入哪些词条、匹配模式与动作。

## 本轮三项补修（已确认；已构建交付，游戏内未实测）

**执行授权更新：用户在方案汇总后回复“可以了”，同意本轮三项及封闭白名单；以下 A 阶段“待确认/尚未批准”均为调研时历史状态。当前依序执行 B→C→D，不再重复询问已确认边界。Lead 已加载 minecraft-java-build 与 minecraft-neoforge-mod；不启动游戏，不改真实配置、依赖、构建脚本、现有测试或 Git。**

**调研日期：2026-11-26。状态：仅 A 调研方案，等用户确认；旧章节和交付记录保留，不构成本轮实施授权。** 本轮唯一写入是向本文末尾追加本节；没有改源码、资源、测试、构建、依赖、JAR 或真实配置，没有 Git 写操作、安装包、运行探针/构建或启动 Minecraft。按本次 A 角色的更高优先级边界，未加载技能文件；已直接读取实际工程与本地映射源码，不声称完成技能加载。

### 目标、版本与成功条件

- 沿用 **Minecraft 1.21.1 / NeoForge 21.1.235 / Java 21，现代 1.20.5–1.21.x 时代**，不新建或重新 scaffold。实读 [构建脚本](<build.gradle#L1-L5>) 为 **NeoGradle userdev 7.1.38**，不是 ModDevGradle；[属性](<gradle.properties#L10-L21>) 保持 Parchment 2024.11.17 与当前游戏/NeoForge 版本；[wrapper](<gradle/wrapper/gradle-wrapper.properties#L3>) 已固定 **Gradle 9.2.1**，不按通用模板擅自换成 8.x；[元数据](<src/main/resources/META-INF/neoforge.mods.toml#L48-L54>) 为客户端功能与既有 Mixin 声明。
- [构建脚本](<build.gradle#L38-L39>) 指定 Java 21；[settings](<settings.gradle#L8-L10>) 已有 foojay 工具链解析器。本轮未运行 Java，**当前进程实际 JDK、离线工具链可用性未验证**；未来不能通过安装 JDK 或改依赖绕过失败。[内存属性](<gradle.properties#L1-L6>) 当前 Xmx1G 且并行开启，只建议未来命令行限制，不改文件。未发现 `libs/` 内文件；本改动不需要 vendored JAR 或新 Maven 坐标。
- 成功标准：名字颜色控件点击后能继续输入/覆盖色码，输入缓冲、焦点、可见字形三者分开验收；确认的编辑位置可看见原始 `§`，预览仍能显示真实颜色；另加**按服默认关闭、只面向当前客户端本人的动态作者前缀模式**，统计变化不失配，`qaz2`、正文提名、切服和歧义不误标。不宣称纯文本模板是身份认证。

### 1. 名字颜色点「插入」后不能打字：已确认的机制与未确认的根因

1. [控件创建](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L177-L183>) 使用普通可编辑 EditBox，没有给名字颜色加专门的逐字过滤器；[字段工厂](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L486-L500>) 的 responder 只更新草稿/预览，不会重建控件或禁用它。名字颜色的 [长度上限](<src/main/java/dev/chatfilter/chattag/core/Settings.java#L15-L28>) **确为两个 UTF-16 字符**，保存时才要求空串或单个 `§0–f/§r`。
2. [按钮回调](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L681-L699>) 先设置屏幕焦点，再调用目标框 `charTyped('§', 0)`。本地 [容器鼠标分发](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/components/events/ContainerEventHandler.java#L49-L59>) 确实会在 onPress 返回后把焦点给按钮；但当前 [屏幕覆写](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L360-L371>) **已经在完整 mouseClicked 返回前把焦点还给目标框**。基础 [setFocused 实现](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/components/events/AbstractContainerEventHandler.java#L39-L49>) 也会更新目标控件的 focused 标志。因此，不能把「点击按钮必然永久抢走焦点」作为本源码的已证实根因；空框单击插入后继续键入失败，**目前未复现、根因未定**。
3. 能从源码确定的失败条件：已有 `§6` 时在末尾再插入不会增加字符；空框连续插入两次会成为非法 `§§` 并填满两个位置，此后未选中字符再打字不会改变值。原版 [insertText](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/components/EditBox.java#L143-L165>) 在无容量时不更新内容，而 [charTyped](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/components/EditBox.java#L382-L405>) 仍可能返回 true。**这能确定解释“满格后看似打不进”，不能确定用户遇到的就是此情形。** 需问按钮点击前的值、是否连续点、能否退格、点回输入框是否恢复，以及实际安装包是否对应当前源码；本轮不检修改已安装游戏文件。
4. 拟修 UX（待确认）：名字颜色采用专门的“输入/更改色码”动作，不盲目向两字符字段再塞一个 `§`：空串准备一个 `§`；已有合法色码则保留 `§`、选中第二字符供覆盖；孤立 `§` 不再重复插入；非法两字符则明确提示并提供选中改写。前后缀按钮仍按原来的光标/选区插入。保留两字符最终模型，不通过放宽公共过滤、关闭长度限制或全局 `setCanLoseFocus(false)` 掩盖问题。鼠标、键盘激活后的屏幕焦点与控件焦点均须一致，不替换已有导航/缩放保护。

### 2. 「不能显示 §」：必须区分显示层和发送语义

- **编辑框的当前代码并非统一把 `§` 当格式码隐藏。** 本地 [EditBox 默认 formatter](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/components/EditBox.java#L68-L74>) 为 `FormattedCharSequence.forward`，实际 [编辑绘制](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/components/EditBox.java#L425-L477>) 用该序列；[forward 实现](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/util/FormattedCharSequence.java#L18-L20>) 走不解释格式码的 iterate。按钮 [专门绘制](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L693-L699>) 和 [TextInput.literal](<src/main/java/dev/chatfilter/chattag/client/TextInput.java#L63-L65>) 也已使用字面序列。[EditBox Mixin](<src/main/java/dev/chatfilter/chattag/mixin/client/EditBoxMixin.java#L14-L37>) 已在限定字段允许输入/粘贴该字符，并修正选择框及 getScreenX 的字符串宽度；不能只重复添加“字面渲染”就宣称修好。
- **已证实的隐藏原因存在于另两层：** [LegacyText.render](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L22-L52>) 将合法 `§x` 转成样式，孤立或未知的 `§` 自身会被丢弃，因此效果预览不画原始控制符；[OutboundText.strip](<src/main/java/dev/chatfilter/chattag/core/OutboundText.java#L6-L19>) 会在发送前去掉合法格式码及残余 `§`。这是历史确认过的行为，不应未经确认改成原样发服。[StringDecomposer.iterateFormatted](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/util/StringDecomposer.java#L100-L117>) 也会把字符串/普通组件中的 `§` 当控制序列处理；但这不能反证当前 EditBox 的字面路径。
- 字符串测量与字面测量必须分开：本地 [Font.width 与截断](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/gui/Font.java#L292-L309>)、[StringSplitter](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/StringSplitter.java#L29-L82>) 证实 `width(String)` 会解释格式码，而 `plainSubstrByWidth` 使用普通字符遍历。**不能因名字带 plain 就笼统断言它吞符号。** 本地配置框字形仍消失的实际原因（未插入、所用包/资源字体、其他模组修改或未知路径）**UNVERIFIED**；本轮没有启动游戏或验证字体资源，不归咎输入法/字体/其他模组。
- 待确认后的最小实现：只保证标签编辑框及插入按钮中“原始文本可见”，与“效果预览解释色码”明确分栏；如确有实际缓冲包含 U+00A7 而该绘制路径不提交该码点，再在限定字段修正 formatter/绘制/度量，不改全局 Font。设置中的账号、模板、搜索名等结构化字段继续禁止格式控制符；不把它们也当自由文本。聊天正文是否要显示字面的 `§` 是另一项需求，未获确认不扩展。

### 3. 本人动态作者前缀：宽松的是称号，不是身份

**现有失配根因已定位。** [候选](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java#L109-L117>) 保存完整作者槽；系统/拟态回退 [apply](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L71-L95>) 根据保存的 matchedName 调用完整槽相等匹配；[matchName](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java#L158-L182>) 要求槽长和内容完全一致；可信玩家发送者的 [decorateMatchedName](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L114-L135>) 也要求投影结果等于旧 matchedName。因此保存 `bedwars 900赢！qaz` 后统计变 901，会使该细分路径失效。可信玩家路径还有普通标签 fallback，所以“细分未命中”不等于该路径完全不显示，不能混为同一种 bug。

**拟增 `looseSelfAuthor` 布尔模式（项目内待实现字段，不是 Minecraft API）**：每个已配置地址独立，默认 false；新旧配置均默认严格。仅显式开启的服务器采用以下顺序：

1. 从当前连接的 local GameProfile 取得本人账号和 UUID，按现有账号/UUID优先级取得本人标签；没有本人标签/连接/合法账号就放行。不拿搜索词、旧候选、编辑距离结果或任意正文当本人身份。原版有发言人 UUID 的路径仍先验证真实发言人，别人的签名聊天不进入本人的动态模式。
2. **先定槽再认名。** 对系统/拟态行仍复用现有严格模板、行首锚点与首次分隔符：`{message}` 必须在末尾，作者在正文之前；明确的 SENDER/CONTENT 结构还必须满足原来的 insideSender 边界。解析遇到第一个作者分隔标记就承诺该位置，失败不去正文重试。公告/私聊/动作栏/未知组件的现有排除保持，不增加全行搜索或相似度后备通道。
3. 用户示例 `bedwars 900赢！qaz : hi` 可配置 **`{name} : {message}`**，使整个动态头落入作者槽；没有冒号前空格时是 **`{name}: {message}`**。宽松模式不再要求整段作者槽等于已存的 900 赢候选：忽略同一槽内账号之前的统计/称号变化，但仍以该槽为上限，不跨过正文边界。如果模板将变化的 `900` 写成固定字面量，它仍会失败，应改模板使变化部分位于槽中；不偷偷把模板固定字面量或分隔符一起模糊化。既有 `[{rank}] {name}: {message}` 仍可使用，不增加正则输入或新占位符。
4. 在这个已识别槽内，要求**唯一、独立、完整的本人登录账号词**（账号大小写不敏感），并按“前缀会变化”的需求优先要求该账号是作者槽末端的名字，统计只在其前方。复用并审查 [Unicode 名词边界/称号防护](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L16-L18>) 与 [visibleNameStart](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L91-L101>)：`qaz2`、`_qaz`、`别qaz`、`qaz` 后结合符、括号称号里仅出现 `qaz`、重复 `qaz qaz` 均不认领；不删除所有符号/空格后拼接身份。模式中只装饰本人账号子区间，统计、服务器称号、正文及原有样式/点击/悬浮不变。
5. 在同一连接的在线 profile/可解析显示名中保留并补强冲突检查；作者槽内还有另一个已知在线账号、或他人的显示作者槽可与本人的这一识别结果冲突时放行，不替模糊结果自动消歧。观察缓存继续按地址、connection ID、owner 清理，限 24 条、UI 最多 4 候选；不持续保存滚动统计、整行或正文。保存的旧 matchedName 在动态模式仅作展示/参考，不充当新的身份凭据；关掉开关回到原来的严格匹配。
6. 可信本人玩家包的 SENDER 内也可按同样“完整本人账号子区间”装饰，避免仅因称号统计变化就退回包围整段称号；[ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L82-L91>) 需允许显式动态模式调用此分支，而不要求先有旧候选 matchOwner。仍不扫描 CONTENT；不改变原版签名、确认、举报、旁白、正文过滤及本地回显关联。纯文本回退没有真实作者证明，即使开启模式，**仿冒/公告若在作者槽故意写成完全相同的本人账号和模板，客户端仍无法绝对区分**；这必须在开关说明中提示。

**是否需要昵称编辑距离？建议本轮不需要，也不实现。** 用户例子的变化是 `900→901` 等头部信息，账号 `qaz` 不变；放松头部相等即可，无须把 `qaz` 与 `qaz2` 当相似名字。短名字一处编辑就可能是另一个真实玩家，Unicode 同形/组合字符、昵称碰撞、恶意称号会扩大误认风险。将来若确需“昵称改一个字也认出”，只能先有同一连接可信 UUID 关联，编辑距离用于候选排序并人工确认，不能让它越过作者槽或单凭分数认领本人；无 UUID 的昵称-only 系统行继续手工精确别名或放行，不借此扩大本轮范围。

### 具体文件白名单与阶段所有权（仅确认后有效）

未列入的文件保持只读；不要让 B/C/D 在本轮开始执行。以下是预期修改的**封闭清单**，不是整个目录授权。B 不重新搭工程、不改 wrapper；C 接手行为；D 只在同一白名单评审/必要修正。若定位结果需要新 Mixin、新资源或其他源码，先报告差异再获批。

| 文件 | B：骨架/数据接线 | C：行为内容 | D：评审重点 |
|---|---|---|---|
| [ServerChatFormat](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java>) | 新布尔字段、保留旧构造入口及 false 默认、equals/hashCode | 动态作者槽辅助契约（仍由原 parser 定槽） | 首分隔符、不读正文、长度边界 |
| [ClientConfigStore](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java>) | v5 结构与旧版本读取接线 | 完整迁移、严格类型/字段、原子保存回归 | 旧配置不写回、坏配置保护 |
| [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>) | 按服开关草稿，布局复用 | 色码编辑动作、插入后焦点/选区、开关保存/取消 | 三个标签框、导航/缩放、小窗口 |
| [ServerNameMatches](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java>) | 不新增网络接线 | 动态前缀与候选提示/安全姓名区间共用 | owner/连接/地址隔离，缓存有界 |
| [ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>) | 不改入口 | 仅本人、定槽后动态匹配与冲突检查 | 正文提名、假近似作者均不误标 |
| [LegacyText](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java>) | 不改格式码含义 | 动态名字子区间装饰、保持样式 | 不把 § 编辑显示问题变成全局 render 语义变化 |
| [ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>) | 不改签名/出站接口 | 可信本人 SENDER 接入动态细分 | 他人/CONTENT/过滤/回显均保持原行为 |
| [中文语言](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[英文语言](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>) | 新开关键/专用色码动作键占位 | 解释默认关闭、格式边界和身份风险 | 键一致、§ 字面提示不被格式化吞掉 |
| [README](<README.md>) | 无 | 说明动态前缀模式及例子、严格模式和发送语义 | 不承诺身份认证或真人联机已测 |
| [TextInput](<src/main/java/dev/chatfilter/chattag/client/TextInput.java>)、[EditBoxMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/EditBoxMixin.java>) | 不增新 Mixin | **仅证据定位到输入/字面显示路径时才改**，保留字段白名单、长度/只读限制 | 不扩公共 StringUtil/Font，不新增全屏放行 |
| [plan.md](<plan.md>) | 本轮 A 已仅追加此节 | 获批后追加真实实施结果，不改历史 | 写明未测项 |
| 拟新 `build/verification/three-fixes-*` 临时探针/报告（当前不存在） | 无 | 用户同意进入实施后才可新建临时断言 | D 低内存运行并记录实际输出，不改已有测试或历史探针 |

**明确不改：** [Settings](<src/main/java/dev/chatfilter/chattag/core/Settings.java>) 的规则/默认标签模型（新开关放在按服格式）、[ChatListenerMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/ChatListenerMixin.java>) 现有观察/HUD 接入（目前足够）、[Mixin 清单](<src/main/resources/chatfilter_chattag.mixins.json>)、[出站 Mixin](<src/main/java/dev/chatfilter/chattag/mixin/client/ClientPacketListenerMixin.java>)、其他输入 Mixin、F5、词表、入口/元数据、构建/依赖/真实配置/现有测试；不改 Git、不替换安装包。本轮即使发现其他文档表述问题，也不顺手修正。

### 默认、迁移和兼容约束

- 建议保存版本升为 **v5**，新增每服布尔字段；v1/v2/v3、v4 三字段旧服务器配置、v4 六字段已选候选配置均继续可读，新字段缺省 false，所有旧 rules/tags/nameColor/alias/searchName/matchedName/matchOwner 原样保留。只在用户按“保存”时写新版本，取消和加载不迁移落盘；旧版程序不认识 v5 的回退限制须说明，不承诺旧 JAR 可直接读取新版配置。
- 特别注意当前 [JSON 读取器](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java#L140-L177>) **对象最多 6 个键、只接受数字版本 1–4**。新增第七个字段若只改 DTO 会直接加载失败；须按 v5 严格 schema 更新对象键上限及版本数字分支，不能把未知字段/任意数字都放开。布尔值必须真布尔，不接受字符串 `"false"`、null 或重复键；大小/深度/条数限制保持。
- 保留现有严格模式、手动精确昵称、已选候选及 owner 绑定；动态模式不要求重新认领相似昵称，也不暗中更新旧 matchedName。模式仅扩大本人的动态作者头兼容，不替他人打开宽松匹配。地址仍精确归一，不查 DNS、不同端口不合并。
- 硬上限继续为作者槽 64、正文/组件树 MAX_TEXT 8192、深度 32、节点 512；统计变化识别是定长槽扫描，不做整行 Levenshtein、全 HUD 搜索、无界缓存或每帧全玩家重算。

### API 核实依据（2026-11-26）

本节使用的目标 API 已对照本地 exact 1.21.1 NeoForge 生成源码，并抓取以下同版参考页面；外部页面仅核实名称/签名，行为证据以已链接本地实现为准。未使用新依赖或未核实 Maven 坐标。

- [1.21.1 EditBox 映射](https://mappings.dev/1.21.1/net/minecraft/client/gui/components/EditBox.html)：`charTyped(char,int): boolean`、`insertText(String): void`、`canConsumeInput(): boolean`、`setFormatter(BiFunction<String,Integer,FormattedCharSequence>)`、`setCursorPosition(int)`、`setHighlightPos(int)`、`setFocused(boolean)` 已核实；`isEditable()`/`getMaxLength()` 是 private，不能假定为公开可用，方案不要求直接调用它们。
- [1.21.1 ContainerEventHandler 映射](https://mappings.dev/1.21.1/net/minecraft/client/gui/components/events/ContainerEventHandler.html)：`mouseClicked(double,double,int)`、`charTyped(char,int)`、`getFocused()` 与 `setFocused(GuiEventListener)` 已核实；后者是屏幕子控件焦点，与 EditBox 自身 boolean 焦点不同。
- [1.21.1 FormattedCharSequence 映射](https://mappings.dev/1.21.1/net/minecraft/util/FormattedCharSequence.html)：`forward(String,Style)` 和 `accept(FormattedCharSink)` 已核实，原始码点探针可借此验证 U+00A7 是否真的进入绘制序列。
- [1.21.1 Font 映射](https://mappings.dev/1.21.1/net/minecraft/client/gui/Font.html)：`width(String)`、`width(FormattedCharSequence)` 和 `plainSubstrByWidth` 重载已核实；勿混用字符串格式测量与字面序列测量。
- 本地 [ClientPacketListener 身份/连接 API](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/ClientPacketListener.java#L2457-L2505>) 核实 `getOnlinePlayers(): Collection<PlayerInfo>`、`getLocalGameProfile(): GameProfile`、`getId(): UUID`；现有调用不需要新增包监听或请求玩家数据。候选排序若未来新增编辑距离 API，目前 **UNVERIFIED/本轮不引入**。

### 低内存探针与构建验收（仅获批后由 C/D 执行）

**本轮实际结果只限源码/API 调研；以下均未执行，不得写成通过。** 历史 [候选探针记录](<build/verification/server-name-C2-probe.txt#L8-L63>) 是离线生产断言，未覆盖本次真实鼠标/键盘/字形失败，不能据此宣称 GUI 没问题。

1. 先做只用现有缓存/JDK 21 的小 JVM 断言，建议 `-Xmx256m`，一次一个进程，放在上表新临时路径，不动已有测试/真实配置；不 bootstrap Minecraft、LWJGL 窗口、客户端或测试服。纯 core fixture 直接调用生产 parser/迁移代码；客户端组件 fixture 仅在现有缓存能无 GUI 初始化时运行，否则记录阻塞，不为跑探针而启动游戏或装库。
2. 输入回归必须区分：空串单击后输入 `6`→`§6`；合法色码改单字；重复点两次不锁死；选区替换、退格、左右键、粘贴、快捷键、非目标字段/只读/超限；走完整 `Screen.mouseClicked` 再走屏幕 charTyped/keyPressed，不能只直接调用按钮 onPress 或 EditBox.insertText。分别断言 screen.getFocused 与 box.isFocused/canConsumeInput、值/光标/选区和 responder 草稿；验证鼠标释放不把焦点改回按钮。若这些必须完整 MC 实例才能验证，则把这一项明确标为“运行时未测”，**不使用复制出来的简化焦点模型充当生产验证**。
3. 字面符号 probe 用真实 `FormattedCharSequence.accept` 收集码点，确保 `§`、`§6`、未知/孤立符号在编辑路径提交原始字符，而预览继续按原合同解析；同时检查 literal 字宽与选择区间一致。码点断言不等于真实字体像素、系统剪贴板或输入法已测；没有开游戏这些均保持未测。
4. 动态模式正例：`bedwars 900赢！qaz : hi`→901/12345、新增可分离称号、大小写 QAZ、账号跨组件但唯一且末端；只包围 qaz、本地颜色不改称号/正文、继承点击/悬浮不丢。反例：开关关闭、无该服、无本人标签、不同端口/切服/换账号、`qaz2`、`_qaz`、`别qaz`、结合符、标题内 `[qaz] impro`、重复账号、另一个在线账号冲突、只有昵称没有完整登录名；`impro : qaz`、`impro : qaz : hi`、首次分隔符畸形后正文又有 qaz 均不回退扫描。测试上限/树深/混淆、动作栏/私聊/公告排除。将完全同形的仿冒系统行列为不可判真边界，而不是用一个断言虚构能识破。
5. v1–v4→v5 fixture 迁移、布尔 false 默认、true/false 往返、无保存不写入、取消/坏配置/并发修改保护、保留手动别名/候选 owner/颜色和所有规则。fixture 仅写新的临时路径，绝不读写用户正在用的实例配置。
6. D 仅通过现有 wrapper 的 `mc_gradle`：先 `task="compileJava"`（必要时定位编译失败），再 `task="build"`；每次 args 建议 `--offline --no-daemon --max-workers=1 --no-parallel -Djava.io.tmpdir=C:\Temp`，`timeoutMs=600000`。不要先 clean，避免低内存下强迫重新反编译；确认 `C:\Temp` 可用，缺缓存/JDK/磁盘资源则停报，不联网下载、不加库、不升级 wrapper，不改内存属性。即使 no-daemon 仍可能启临时 daemon，要报告真实资源失败而非无限重试。
7. 构建后检查产物的 class/配置版本、中英资源、既有七个客户端 Mixin/元数据，给真实差异、JAR 校验和、探针通过/失败/未测清单；编译不保证注入运行成功，不重启游戏替换用户包，不把构建成功当联机验收。当前未获实施批准，所以本轮不执行任何上述 task，也不生成新 JAR。

### Lead 汇总：本轮问答已确认的语义

- 用户明确：不能显示 `§` 的位置是**“插入 §”按钮或提示文字**，不是聊天正文。此次显示补修限定设置页按钮及提示；编辑框沿用现有字面渲染，不因本项去改聊天、出站或全局字体。按钮目前已有字面序列专用绘制，提示仍需逐处核实；实际字体像素未复现，不能预先判定具体一处就是全部根因。
- 用户选择：**名字完整、前缀可变**；不做账号编辑距离，不将 `qaz2` 当 `qaz`。仅在模板作者槽内识别本人完整账号，正文提名不参与。
- 上述问答确认的是位置与匹配边界，尚未获得整个实施方案的执行确认。向用户汇总：名字颜色按钮避免重复塞 `§` 导致两字符满格，并保留焦点/选区；设置按钮/提示显示字面符号；按服默认关闭动态作者模式。收到整体确认后才依次 B→C→D。
- 据此 `TextInput.java`、`EditBoxMixin.java` 不列为预期实际改动；若确有新的输入/显示路径证据需要改动，先停下来说明并确认。所有效果预览、聊天发送与现有 F5 行为保持不变。

### 用户需确认的语义 / 主要风险

1. “不能显示 `§`”具体指**名字颜色框、前后缀框、插入按钮、效果预览、自己的聊天正文，还是别人收到的正文**？建议编辑框原样显示 `§6`，预览/聊天效果解释色码；发送仍清洗。不确认不改 LegacyText/出站语义。请给出点按钮前后的内容，以及点回框/退格是否可恢复；不用提供账号密码或整份配置。
2. 同意名字颜色按钮使用上述“准备一个 § / 选中色码供覆盖”的专用行为吗？还是更希望直接提供颜色选择控件？后者 UI 布局范围需另明确。
3. 同意“搜索引擎式宽松”只放松**本人账号前面的统计/称号**、本人完整账号仍必须在**同一作者槽末端**精确出现吗？`bedwars 900赢！qaz : hi` 中冒号前后空格是否固定？若实际把称号放在账号后，或只显示不含完整登录名的昵称，需给一条打码但保留分隔符的样例，先补方案，不偷改成整行模糊身份识别。
4. 同意按服默认关闭的动态开关、旧配置加载不写回、主动保存为 v5；昵称编辑距离本轮不做；系统/拟态模式只是排版推断、完全同形仿冒无法认证吗？
5. 风险顺序：用户现场输入/字形根因尚未复现；纯文本无 UUID 的身份推断有不可消除边界；v5 第七字段及旧结构迁移容易漏改；低内存/离线工具链可能阻塞；Mixin/系统剪贴板/真实联机均无本轮运行证据。**本轮到此为止，收到确认前不让 B/C/D 开工。**

### C · 三项补修实施交接（2026-11-26；按第 119 行整体授权执行）

- 接手 [B 契约](<build/verification/three-fixes-B/handoff.md>) 后先记录精确 B 状态的 [C 入场快照](<build/verification/three-fixes-C/baseline.json>)；没有重搭工程或改动构建、依赖、入口/元数据、真实配置、Git、出站、F5、任何 Mixin 或已有测试。B 的 ServerChatFormat 七参/false 默认与 ClientConfigStore v5 严格迁移接线经源码复核，C 未另行改写这两个文件。
- [设置页](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>)：名字颜色专用按钮准备单个 `§` 或选中第二位供覆盖，重复点击修复 `§§` 满格；前后缀仍按光标/选区插入。沿用已有鼠标结束后的焦点恢复和键盘 onPress 焦点转交，不全局锁焦点；实际完整屏幕派发尚未运行验证。
- 不把已有按钮字面绘制冒称新找到的根因：仅修正按钮字面测量/截断保留 `§`，对该页三种标签框及插入/色码按钮的提示，在所有 widgets 的正常 tooltip 调度之后用 raw FormattedCharSequence 覆盖，并保留鼠标/键盘提示定位与旁白。中英仍各 97 键，增加 `§6`/`§l`/`§r` 直观示例。未改预览、聊天正文、出站语义或全局字体/输入路径。
- [动态系统/拟态路径](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>)先由原 parser/首次分隔符拉取有界作者头，失败不从正文重试；只有本人完整、唯一、独立且位于作者槽末端的登录账号可以装饰。[可信玩家路径](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>)同样在 SENDER 细分，动态模式不要求旧候选 owner；真实运行使用当前连接 local GameProfile。失败/冲突不退回包围整个称号。称号/正文与名字原有交互样式保留，UUID/署名/过滤/回显路径不变。
- [共享匹配与缓存](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java>)保留地址/连接/owner 隔离、24 条缓存与 4 候选上限，模式改变也会清除旧候选安全结论；补上在线账号/可解析显示作者冲突检查，动态候选只认可完整登录名，不按昵称或编辑距离认领。[名字装饰](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java>)只修改已识别账号子区间，不改格式码解释语义。关掉开关保留既有严格行为。
- 实际 C-only diff：[补丁](<build/verification/three-fixes-C/three-fixes-C.patch>)；[契约/未测清单](<build/verification/three-fixes-C/handoff.md>)；[精确本地 API 摘录](<build/verification/three-fixes-C/api-evidence.txt>)；[实际静态输出](<build/verification/three-fixes-C/static-output.txt>)验证语言 JSON/97 键一致及白名单外源码/构建/wrapper 哈希不变。只执行了 Python 静态报告，**C 角色禁止构建，未运行 javac、Java 探针或 Gradle**。
- 已提供直接调用生产类的新 [parser/配置探针](<build/verification/three-fixes-C/CoreConfigProbe.java>)、[组件/编辑 helper 探针](<build/verification/three-fixes-C/ComponentProbe.java>)及 [顺序低内存执行脚本](<build/verification/three-fixes-C/run-probes.py>)，留 D 编译/运行；不修改历史探针，不用复制的焦点模型充当真实 Screen 测试。若组件不能在无 Minecraft bootstrap/窗口的缓存环境运行，D 应记录阻塞，不启动游戏绕过。
- D 下一步仅通过 mc_gradle 运行 compileJava/build，均传 `-Djava.io.tmpdir=C:\Temp --offline --no-daemon --max-workers=1 --no-parallel`，不 clean；运行新脚本并保存真实输出，必要修正只在原白名单内。**C 未生成本轮 JAR**；现存旧包不代表三项补修已打包。未测：Java 编译/迁移与行为断言、完整 GUI 鼠标/键盘/释放/缩放派发、真实字体像素/系统剪贴板、Mixin 运行时、真实服务器/签名撤回回归。纯文本同形仿冒不可认证的边界仍明确保留。

### D · 三项补修构建与验证结果（由 Lead 汇总追加）

- 通过 mc_gradle 依序离线 compileJava（31s）、窄修后 compileJava（20s）、build（41s），实际 stdout 均为 **BUILD SUCCESSFUL**；参数为 `-Djava.io.tmpdir=C:\Temp --offline --no-daemon --max-workers=1 --no-parallel`，未 clean。test/testJunit 是 NO-SOURCE，不冒称仓库测试通过。工具未暴露数值退出码，未伪造；[原始工具文本](<build/verification/three-fixes-D/mc-gradle-output.txt>)。
- D 仅修正 [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>)：名字颜色按钮 SPACE 激活的独立字符/重复事件保护，释放、其他输入、移焦、鼠标或重建时清除；以及其他控件悬停时的提示优先级。不改全局输入、Mixin、长度/只读、动态身份边界、出站或 F5。[真实 D-only 差异](<build/verification/three-fixes-D/three-fixes-D.patch>)。
- 顺序、无 bootstrap 的生产代码探针：配置/解析 **96** 项、动态/缓存无 hover 组 **59** 项、字面/EditBox helper **26** 项、实际 Screen 回调/激活后 guard/提示优先级 **13** 项，去重合计 **194 项通过**，对应成功子进程 exit 0。Lead 还实跑 B 构造兼容探针 4 项（与上述部分重叠，不另叠加）。原组件组和可信/结构化组有真实 exit 1：HoverEvent/ChatTypeDecoration/ItemStack/BuiltInRegistries 需要注册表初始化，未强行 bootstrap/启动游戏。SPACE guard 测试显式设置激活后状态，未执行完整按钮置位/GLFW 链，不能当成完整键鼠测试。
- 首跑 Windows @argfile 非 ASCII 路径问题仅修新 D runner 的相对路径；原始失败日志保留，未改 C 或历史探针。[全部结果及阻塞详情](<build/verification/three-fixes-D/report.md>)、[D 审计](<build/verification/three-fixes-D/audit.txt>)。
- 交付 [新版 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>)，160905 字节，SHA-256 `0c8d89333f60af3c60da9ab305e01028e4256c6d0fbb5518a70cb239b5e12827`。CLIENT 入口、v5、动态开关与 SPACE guard、七个原有客户端 Mixin、全部生产 class/Java21、97 键中英资源和词表已审计。仅残留两个无文件的旧示例目录，不擅自 clean/修改构建清理它们。
- Lead 独立执行 [最终包/范围审计](<build/verification/three-fixes-lead-final-audit.txt>)：六个禁止修改文件的实施前哈希全部一致，11 个 tracked diff 路径均在批准范围，git diff --check 通过；JAR 语言等于当前资源，Java21 类和动态字段齐全，校验和与 D 一致。不安装、不改真实配置、不写 Git、不启动任何 Minecraft/client/server/window。
- 使用：替换客户端旧包，不并装；服务器格式为实际地址配置 `{name} : {message}`（空格按实际消息），开启默认关闭的「动态本人」并保存，滚动胜场/称号无需重新选候选。本人账号必须是作者槽末端唯一完整账号；正文提名、近似账号及冲突不匹配。保存才升级为 v5，加载/取消不落盘，旧规则/别名/候选保留；旧 JAR 不保证可读 v5。
- **交付的是已编译包，不是完整游戏内验收结论**：未测真实鼠标/SPACE/Enter/焦点/缩放/剪贴板/§ 字形像素/提示定位、Mixin 运行、可信结构与 hover、真实联机/举报撤回/其他客户端。提供 [游戏内补测清单](<build/verification/three-fixes-manual-checklist.md>)。纯文本完全同形仿冒/公告不可认证；没有可靠信息或有冲突时保留原文。[整轮真实差异](<build/verification/three-fixes-D/whole-round-readonly-git.patch>)为 D 审计时的生产实现与当时计划快照，最终追加的本段以当前文档为准。

## 本轮独立方案：用户颜色入口由 § 改为 &（A 调研；2026-11-26）

**权限状态：用户已在本轮确认问题中选择“可以，按此修改并打包”，整体白名单及 `&&` 字面转义已确认，现依序执行 B→C→D。** 本节不沿用历史章节的执行授权；A 阶段只追加本文，没有修改源码/资源/配置/测试/构建、运行探针或游戏、安装包、写 Git。后文“确认前/待定”均指 A 调研时历史状态；当前以此授权和已选语义为准。
- A 角色上位指令禁止查阅技能，因此未加载技能、不冒称完成；Lead 确认后须按适用 minecraft-java-build / minecraft-neoforge-mod 技能接手。本节 API 已查精确本地源码并联网核实。
- 只读 `git status --short` 实见原有 **11 个 tracked 未提交文件**：README、本文、ChatPresenter、ClientConfigStore、LegacyText、ServerChatTags、ServerNameMatches、SettingsScreen、ServerChatFormat、中英语言。全部保留；B/C/D 从当前磁盘基线增量修改，绝不按 HEAD 恢复/覆盖旧成果。
- 沿用现代 1.20.5–1.21.x 时代 **MC 1.21.1 / NeoForge 21.1.235 / Java 21**；实读 [build](<build.gradle#L1-L5>) 为 NeoGradle userdev 7.1.38、[props](<gradle.properties#L10-L21>) Parchment 2024.11.17、[wrapper](<gradle/wrapper/gradle-wrapper.properties#L3>) 9.2.1、[元数据](<src/main/resources/META-INF/neoforge.mods.toml#L52-L54>) 为既有 Mixin 接线；不 scaffold/升级。[settings](<settings.gradle#L8-L10>) 已有 foojay；未发现 libs 文件，不需新坐标或 vendored JAR，实际 JDK/离线缓存本轮未运行验证。

### 目标与统一语义（整体确认时一并确认）
- 覆盖前后缀、名字颜色、标签预览、自己普通聊天本机回显、聊天/两种命令出站、按钮/帮助与全部既有插入快捷键；编辑时显示原始 `&a`，预览/可靠本人回显解释颜色，服务器及其他客户端仍只收去格式纯文。
- `&0–9/a–f/k–o/r` **仅 ASCII、大小写等价**；切色清除修饰，k–o 追加修饰，r 回到片段基准，前后缀不串色。名字颜色仅空串或单个 `&0–f/&r`（兼容旧 § 对），拒绝 `&l`、多码、孤立符号及任何转义串；维持两字符上限。
- **未知 `&z`、孤立 `&`、AT&T、URL 的未知 & 参数均是普通文字，render 与 strip 一致保留**；不能照旧 § 清洗把所有 & 吞掉，不加 URL/单词猜测例外。合法 `&b` 在 URL/旧文本中同样有歧义，需明确告知。
- **最小建议采用 `&&` 表示字面 &，待 Lead 整体确认**：左到右单遍，先消费 &&，其产物不重新解析；`&&a` 显示/发送字面 `&a`，`&a&&b` 显示绿色字面 `&b`，出站为 `&b`；URL 想保留 `&b=2` 应写 `&&b=2`。不采用此建议时必须先收窄契约，C 不自行另选语义。
- 保留旧 `§` 输入实现及合法码兼容；旧未知/孤立 § 维持原来的去符号行为，未知后续普通字母不丢。新 & 不依赖 § 放行才能键入/粘贴，不把原版所有文本/组件全局转码。
- 旧标签进入 UI 草稿时把合法 § 对转成等效 & 表示；转换必须保持 token 序列，混合 &/§ 边界必要时用 && 保护，不能简单全串 replace；转义扩长若超过既有上限则保留原值并提示，不截断/静默丢字。不把旧配置里的普通字符自动猜为身份或模板格式。
- [存储器](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java#L54-L69>) 保持 **v5/schema/原子保存完全不变**；只改标签草稿及验证，加载/预览/取消不写盘，用户手动保存才落新表示。无 schema 标记无法区分旧字面 `&b` 与新颜色码：旧字面内容需改为 `&&b`，不承诺无歧义自动迁移。
- 服务端原始 Component 中 `§` 拒绝检查、候选剥离与作者边界 **一律保留**；不把 & 当服务器隐藏格式码，不修改动态本人/作者识别、UUID、刷 L、F5、网络协议/签名或回显关联条件。
- 快捷键仍 `Ctrl+Shift+F8`，仅插入字符改为 &；名字颜色按钮继续“准备单个 & / 选中第二位覆盖”，保留上一轮焦点、SPACE 重复/释放保护。书/牌/铁砧仍只保证原有输入能力，不新增本机渲染或联机存储承诺。
- 本人回显仅把 [LocalChatStyle.sent](<src/main/java/dev/chatfilter/chattag/client/LocalChatStyle.java#L41-L59>) 的 § 门槛接到共享“存在合法格式 token”检测；载荷一致校验、签名/真实本人/短时唯一性、32 条/5 秒、遮罩/改文/连接清理等安全逻辑不变，不预插假消息。
- 出站保持 [ClientFeatures](<src/main/java/dev/chatfilter/chattag/client/ClientFeatures.java#L37-L42>) 现有事件接线、先路由再清洗、空文不发；**每个原始参数只清洗一遍**，不能对清洗结果再 strip（&& 及删除后新相邻字符均可能制造合法码）。
- 已发现 [命令 Mixin](<src/main/java/dev/chatfilter/chattag/mixin/client/ClientPacketListenerMixin.java#L61-L75>) 清洗与空值回调都调用 command；拟保留 HEAD ModifyVariable 单遍清洗，将空值检查移到原方法第一次 `ClientCommandHandler.runCommand(String):boolean` 调用前，仅检查已清洗参数是否为空，不再清洗；不靠两个 HEAD 注入的偶然顺序，不改客户端命令/原版签名发送顺序。

### 封闭白名单与所有权（确认后才生效；未列文件只读）
| 文件（J=src/main/java/dev/chatfilter/chattag） | B 骨架 | C 内容 | D 复核/必要窄修 |
|---|---|---|---|
| 拟新 `J/core/FormatCodes.java`（唯一新生产文件） | 纯 Java helper 契约/骨架 | 单遍 token、ASCII 码/颜色判断、strip、hasFormatting、toEditable；无 MC 依赖 | 同源语义/非递归/边界；不得用复制实现当测试 |
| [Settings](<src/main/java/dev/chatfilter/chattag/core/Settings.java>) | 只读 | 仅名字颜色验证委托 helper，兼容 §/&；不碰规则/默认值/身份 | 严格单色/重置与长度 |
| [OutboundText](<src/main/java/dev/chatfilter/chattag/core/OutboundText.java>) | 只读 | 保留 strip/chat/command 公共 API，委托 helper | 未知 & 不丢、单遍、空文 |
| [LegacyText](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java>) | 只读 | 仅 render/renderChat/nameColor 使用 helper；样式算法保持 | candidateTitle/NameView/姓名定位保护原样，不解释入站 & |
| [LocalChatStyle](<src/main/java/dev/chatfilter/chattag/client/LocalChatStyle.java>) | 只读 | 仅 sent 的合法码检测门槛 | 其他关联/安全逻辑逐项不变 |
| [TextInput](<src/main/java/dev/chatfilter/chattag/client/TextInput.java>) | 只读 | 新插入字符常量 &；SECTION_SIGN/allowed/filter/字段白名单保留 | & 完全走原版合法字符路径 |
| [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>) | 只读 | 标签草稿转换、按钮字符/截断/prepareNameColor 与提示 | 原焦点/SPACE guard/导航/缩放/只读/上限不回退 |
| [EditBoxMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/EditBoxMixin.java>) | 只读 | 仅快捷键插入改 & | § 放行/粘贴/字宽修补不删 |
| [MultiLineEditBoxMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/MultiLineEditBoxMixin.java>) | 只读 | 仅快捷键插入改 & | 原 active/范围限制不变 |
| [TextFieldHelperMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/TextFieldHelperMixin.java>) | 只读 | 仅告示牌快捷键插入改 & | 原粘贴/§ 兼容不动 |
| [BookEditScreenMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/BookEditScreenMixin.java>) | 只读 | 仅书页/书名快捷键插入改 & | 原验证/粘贴/长度不变 |
| [ClientPacketListenerMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/ClientPacketListenerMixin.java>) | 只读 | 仅上述命令单遍清洗/空值检查 | sendChat 原文捕获、observeSend、validatedEcho 及入站完全不动 |
| [中文](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[英文](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>) | 只读 | 仅格式码按钮/帮助/例子改 & 与转义说明，保留既有键 | 键集合一致；动态开关等文案不动 |
| [README](<README.md>) | 只读 | 仅格式码说明/例子/旧配置/纯文本发送；不顺手改其他段 | 说明 & 歧义与未实测，不承诺服务端颜色 |
| [plan.md](<plan.md>) | A 本次追加 | B/C/D 只追加本轮真实交接/结果 | 不改旧历史 |
| 拟新 `build/verification/ampersand-*` 文件或目录 | 基线/契约 | 新临时探针/阶段 diff | 实际报告/日志/哈希/JAR 审计；不覆写历史工件 |
- 明确只读：[ClientFeatures](<src/main/java/dev/chatfilter/chattag/client/ClientFeatures.java>)、[MultilineTextFieldMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/MultilineTextFieldMixin.java>)（原版 & 粘贴已合法）、[ClientConfigStore](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java>)、[ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>)、[ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>)、[ServerNameMatches](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java>)、[ServerChatFormat](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java>)；所有其他源码、Mixin 清单、元数据、构建/wrapper/依赖、真实配置、已有测试/词表及 Git 均不授权改动。发现需要越界先停报。

### API 与证据（核实日 2026-11-26；无新库）
- [StringUtil 1.21.1 API](https://mappings.dev/1.21.1/net/minecraft/util/StringUtil.html) 核实 `isAllowedChatCharacter(char):boolean`、filterText 两重载；[本地精确实现](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/util/StringUtil.java#L65-L88>) 条件为非167、>=32、非127，故 &（38）原生合法；不是继续放开 § 的问题。
- [EditBox API](https://mappings.dev/1.21.1/net/minecraft/client/gui/components/EditBox.html) 核实 charTyped(char,int)、insertText(String)、canConsumeInput()、setCursorPosition(int)、setHighlightPos(int)；[ChatFormatting API](https://mappings.dev/1.21.1/net/minecraft/ChatFormatting.html) 核实 getByCode(char)/isColor()。helper 必须先限定 ASCII，不能让 Character.toLowerCase 把 K 接受为新 &k。
- [NeoForge 1.21.1 ClientChatEvent 源](https://raw.githubusercontent.com/neoforged/NeoForge/1.21.1/src/main/java/net/neoforged/neoforge/client/event/ClientChatEvent.java) 的 getMessage/setMessage 与可取消行为，已对照 [本地 21.1.235 源](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/neoforged/neoforge/client/event/ClientChatEvent.java#L24-L55>)；网络分支参考不冒充固定发行版本证据。
- [ClientPacketListener API](https://mappings.dev/1.21.1/net/minecraft/client/multiplayer/ClientPacketListener.html) 核实 sendChat(String):void、sendCommand(String):void、sendUnsignedCommand(String):boolean；[精确补丁后源码](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/ClientPacketListener.java#L2530-L2566>) 核实事件在签名前，两命令首个调用均为 runCommand；[该方法](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/neoforged/neoforge/client/ClientCommandHandler.java#L135-L145>) 为 public static boolean，目标描述符 `(Ljava/lang/String;)Z`。新注入运行命中 **UNVERIFIED**，必须离线字节码检查，不能把源码检查说成 Mixin 实测。
- FormatCodes 是拟新增项目内 API，不是 Minecraft API；B 必须给 C 明确 token 消费长度、码值/字面文本、未知 § 与 & 的差异及 toEditable 等价性契约，不各处重写正则/判断。

### B→C→D 交接与验收
- Lead 只需简短确认一次整体白名单及上述 && 建议后再依序委派；此前不让 B/C/D 写文件。各阶段从实际前一阶段状态做快照/哈希与真实增量 diff，保留11项旧改动；禁止 reset/checkout/restore、覆盖整个旧文件或用历史 patch 重放。
- B 只建 helper 最小骨架与入场基线/契约，不改现有行为、不构建；向 C 交已确认语义、文件清单与基线。C 完成统一扫描/渲染/验证/编辑/快捷键/命令窄修，向 D 交新探针与真实 diff；D 修复仅在同白名单内。
- 纯 core 低内存探针直接调用生产 helper/Settings/OutboundText：所有合法码大小写、颜色/重置限制、`&z`、`&`、`&&`、`&&a`、`&a&&b`、AT&T、含未知参数及转义合法参数 URL、§ 混输、Unicode K/emoji/代理对、空文/仅码；render 可无 bootstrap 时断言可见文等于 strip，切色/重置/粗体及前后缀隔离。
- 单遍专项：聊天 `&&a` 只发字面 &a；两命令 `&&a` 不被二次清洗误取消，`msg qaz &b你好` 清洗为 `msg qaz 你好`；`&a/help` 仍是聊天而非命令；仅合法码清空才取消。核对两命令原始字节码目标/最终注入参数与空值检查顺序，无窗口可行性不足则标运行时未测。
- UI/配置：旧 §6/§a§l 草稿呈现等效 &，预览一致；打开/取消字节不变、手动保存仍v5、坏文件保护及规则/服务器字段不变；转换碰撞与96边界不丢字。按钮/快捷键 &、重复点击、第二位替换、选区/退格/粘贴、完整鼠标/键盘/SPACE释放、只读/结构化框均列验证；不能跑完整屏幕就明确未测，不造简化焦点模型代替生产。
- 安全回归保持未知入站 & 原文字面及原 § 安全拒绝；同文他人/重复/歧义/改文/遮罩/无回显/过期/换服不误染，单次正常本人回显才恢复样式；保留动态本人、作者边界、UUID、签名与刷L/F5 原实现的哈希或限定方法差异。
- D 唯一 Gradle 任务 **mc_gradle task="build"**，args=`["-Djava.io.tmpdir=C:\Temp","--offline","--no-daemon","--max-workers=1","--no-parallel"]`，timeoutMs=600000；不 clean/compileJava/升级/改配置。允许标准 build/.gradle 构建产物；新验证工件仅上述 ampersand-*；确认现有 C:\Temp 可用，离线缓存/JDK/内存缺失则停报，不安装或联网补包。
- 新小 JVM 探针单进程建议 -Xmx256m，仅新临时 fixture；**禁止 Minecraft/client/server/window、Bootstrap.bootStrap 或任何注册表 bootstrap**。组件受初始化阻塞就列未测，不复制核心实现掩盖。构建后审计 JAR/中英键/既有7个Mixin/Java21、SHA-256、真实diff和未测项，不安装替换用户包，不把构建成功称游戏内修好。
- 主要风险/待定点：**&& 是否采用（建议采用，需单遍命令窄修）及旧字面合法 &b 歧义**；其次混合表示转换扩长、旧工作树保护、离线低内存、真实 UI/剪贴板/Mixin/多人联机均未测。本轮 A 到此为止，不预告已经修复。

## 用户追加：启用 ez 词条但 `someone: ez` 未转换（已确认范围，C2 切片）

- 用户在 & 切片进行中补充：别人单独发 `ez` 不转换；明确词条存在且开启，样例 `someone: ez`，同服刷 L 是否有效尚未测。用户已选择“可以，一起修复并打包”，允许扩大到已配置服务器模板可识别的他人正文；不是授权扫描全部系统文本或改真实配置。
- Lead 在上一轮成功构建的生产类上实跑默认规则与显式整句规则，均 `ez → gg`，实际输出来自新 `ampersand-ez-diagnose` 探针。它不证明用户真实包/配置路径；源码已确认 `ServerChatTags` 系统/拟态回退只做本人标签，未调用词条，是一个明确缺口，但不能仅凭字符串认定实际包型。
- 现有 A/B 格式码骨架不变；C1 仍只在原 & 白名单内完成。收到 C1 真实结束通知后，顺序启动 C2，最后 D 合并验证两项。不得与 C1 并改源码。无新 schema、默认词条、依赖或服务器协议。
- **C2 额外封闭源码白名单**：`J/client/ServerChatTags.java`、`J/client/ChatPresenter.java`、`J/mixin/client/ChatListenerMixin.java`（J=`src/main/java/dev/chatfilter/chattag`）；共享文档/资源仅 `README.md`、本计划、中英语 JSON。新临时工件仅 `build/verification/ampersand-ez-*`。其他原 & 源码均冻结，尤其 RuleEngine/Settings/存储器/ServerChatFormat/身份候选/F5/出站/输入不改。若必须超出此表先停报。
- 复用当前地址已经明确配置的模板（例 `{name}: {message}`），无模板、模板/首分隔符失败、未知/过深/过大组件、已知私聊/队聊/公告/动作栏均放行，不做默认通用冒号拆分，不以全文找 ez 或作者。先确定作者槽及正文起点，再只把可见正文送进现有 `RuleEngine`，启用/顺序/大小写/替换/遮词/隐藏规则均沿用，不硬编码 ez、不强行启用任何规则。
- 仅可明确归属当前连接某个唯一在线**他人**的作者：优先真实玩家包 UUID，文本模板路径须唯一完整在线账号/可明确对应的显示名，拒绝近似/正文提名/重复/冲突或无法识别的昵称；本人登录名、当前别名/候选或潜在本人歧义不处理，保留原本人排除。纯文本模板无法认证完全同形仿冒/公告，继续明确此边界，不能承诺识破。
- 系统/拟态路径把正文过滤与本人的标签决策拆开：没有本人标签也应可过滤明确他人；本人仍只走原标签。保留作者、称号、正文未改字符的样式与交互。隐藏只跳过那一次 HUD addMessage，不向 HUD 传 null，不取消整个消息处理；不动原版签名、确认、举报、旁白、撤回、延迟消息的连接隔离或额外发包。
- 如实际是可信玩家自定义格式：只在本服模板能验证结构化 SENDER/CONTENT 边界时补现有词条入口，原版普通聊天原逻辑不改；始终从已显示的正文读文本，遮罩/未知正文保守放行，不从签名原文重建已遮罩内容。不是放宽全部自定义 ChatType。
- 验收：生产代码精确例 `someone: ez → someone: gg`、模板称号/分段样式、缺本人标签仍有效；`ez` 只在作者名/称号时不替换，正文中提及本人不误改标签；本人、未知作者/冲突、无配置、不同端口、畸形首分隔符、私聊/公告/动作栏不误伤；验证词条停用/顺序、MASK/HIDE、只跳过HUD不传null、原版可信路径/遮罩保持。不得复制过滤算法当测试，核心引擎不改。
- D 沿前述唯一 mc_gradle build 离线单 worker/C:\Temp，不 clean/不启动游戏/任何注册表 bootstrap；在本轮 C1/C2 真实磁盘基线及新旧证据上审计各自范围，不能把 C2 已获新授权的 3 文件当 C1 越界，也不能用旧探针数量冒充新增验证。交付更新 JAR 与真实成功/失败/未测清单。

### 本轮合并交付结果（& 色码与 ez 模板正文）

- A→B→C1→C2→D 已依次结束。B 新建纯 Java helper 契约；C1 完成 15 个获批文件的格式码切换，C2 仅新增三处聊天路径与 README 修改；D 没有生产源码修正。[C1 实际差异](<build/verification/ampersand-C/C.patch>)、[C2 实际差异](<build/verification/ampersand-ez-C/C2.patch>)、[本轮基于 B 入场磁盘的差异](<build/verification/ampersand-D/whole-round.patch>)；不重放旧 HEAD 补丁，不覆盖原 11 项未提交成果。
- 唯一 Gradle 调用为 mc_gradle build，带 `-Djava.io.tmpdir=C:\Temp --offline --no-daemon --max-workers=1 --no-parallel`，实际 **BUILD SUCCESSFUL in 21s**，新编译与资源/JAR 任务实际执行；test/testJunit 是 NO-SOURCE，不当作单元测试通过。工具只有文本回执，未提供数值 exitCode；[原始构建输出](<build/verification/ampersand-D/build-tool-stdout.txt>)。
- 新探针最终 **14 组：12 PASS、2 BLOCKED**。C1 真实 FormatCodes/Settings/OutboundText、v1–v5 配置、渲染、EditBox、草稿、Screen 回调、聊天事件、sent gate 和两种命令回调均 exit 0；C2 plain、无 hover 样式、HUD 回调/字节码均 exit 0，实测生产代码 `someone: ez → someone: gg` 且不需要本人标签。hover 与可信结构化组 exit 1，因注册表未初始化而阻塞，未强行 bootstrap。899577 是生成/属性检查的成功断言执行次数，不是独立语义用例数，未重复加总重跑结果。
- 当前新包：[chatfilter_chattag-1.0.0.jar](<build/libs/chatfilter_chattag-1.0.0.jar>)，167745 字节，SHA-256 `c76828779d7bb9f789cbf413ce62208ac9ca9c5d733361c615d6beb9b6a71421`。D 审计 69 个 Java21 生产 class 与 fresh outputs 逐 byte 相同、FormatCodes/Token/Kind 与 C2 三类齐全、98 键中英资源/词表/原七个客户端 Mixin/元数据匹配；没有安装到用户实际 mods 目录。
- [D 完整报告](<build/verification/ampersand-D/report.md>)及[实际分组结果](<build/verification/ampersand-D/captured-results.json>)保留全部失败与阻塞输出。D 自建 218 条审计通过；独立 Lead 脚本首次仅因原计划 EOF 空行在 git diff --check 停止，该历史失败日志保留。Lead 追加本交付记录，使旧末尾空行成为正常章节间隔，再次执行[独立审计](<build/verification/ampersand-lead-audit.txt>)已 exit 0 通过：19 个只读文件哈希不变、范围及 git diff --check 通过、69 个 Java21 生产 class 与 JAR 逐 byte 一致、语言/元数据匹配且 SHA-256 与 D 一致。未改源码或旧证据掩盖历史失败。
- 使用：仅替换客户端旧包，勿并装；名字颜色填 `&6`，前缀可用 `&a&l文字&r`，按钮/快捷键均插入 `&`。`&&a` 表示字面的 `&a`，普通未知/孤立 & 保留；旧标准 § 码兼容，配置只在手动保存时落新编辑形式，仍为 v5。名字颜色只接受单个颜色或重置码。
- 对 `someone: ez` 这类插件聊天，必须在当前地址的服务器格式保存精确模板 `{name}: {message}`，保留已开启的 `ez → gg` 规则。仅唯一在线他人可过滤，不是默认扫所有冒号行；本人、未知/冲突身份、无模板/不同端口、已知限制频道与未知/遮罩组件保守放行。未硬编码 ez、未强制开规则、未改真实配置。
- **未实测**：真实游戏/服务器包型/联机第二端、完整 Mixin 变换与命中顺序、hover/可信结构化/完整 mask 运行时、完整键鼠 arming/导航/缩放/字体像素/OS 剪贴板/全部快捷键屏幕、真实连接切换/签名举报撤回旁白流程；纯文本完全同形仿冒仍不能认证。离线通过不等于保证用户服务器已修好，保留此边界。

## 本轮独立方案：只输入名字，容忍左右称号变化（A 调研；2026-11-27）
- **状态：用户已在本轮确认“可以，就按这个改并打包”，并选择“保留模板，只简化名字匹配”；现按 B→C→D 执行。** 完整名字保持精确、前后称号可变化、输入后保存即用且不再选候选；旧历史授权不自动覆盖本轮，以下待定/确认前文字仅为 A 阶段历史。A 仅追加方案，未改生产文件或运行构建。
- 工作树保护：委派明确已有 21 个 tracked 修改及新 FormatCodes，全部视为受保护磁盘基线；本 A 未执行 Git，数量不冒称重新核验。任何后续阶段均不得从 HEAD 恢复、重放旧补丁或用旧版整文件覆盖。
- 平台实读：现代 1.20.5–1.21.x 时代，沿用 MC 1.21.1 / NeoForge 21.1.235 / Java 21；[build](<build.gradle#L1-L5>) NeoGradle userdev 7.1.38、[props](<gradle.properties#L10-L21>) Parchment 2024.11.17、[wrapper](<gradle/wrapper/gradle-wrapper.properties#L3>) 9.2.1、[元数据](<src/main/resources/META-INF/neoforge.mods.toml>) neoforge.mods.toml；[settings](<settings.gradle#L8-L10>) 已有 foojay。libs 无匹配文件，无新库/坐标/工程或工具链升级。
- 技能边界：A 上位角色明确禁止查阅技能，且无可用技能加载工具；本阶段未加载、不冒称完成。Lead 在确认后按适用 minecraft-java-build / minecraft-neoforge-mod 技能接手；本节使用实际精确源码/API，不猜签名。
### 已核实失败链（不是单改一个判断就够）
- [ServerNameMatches.selfName](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java#L111-L116>) 强制完整账号结束于作者槽末端，故 `[100win] qaz [qwq]` 失败；[LegacyText.visibleNameStart](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L87-L98>) 已有独立 Unicode 词边界、唯一性及括号称号保护，可复用而非整段编辑距离。
- 严格路径：[ServerChatFormat.matchName](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java#L168-L173>) 比较整个作者槽，[ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L85-L107>) 依旧 owner 选 matchedName；[LegacyText](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L130-L138>) 也严格比较 matchedName/slot 并按 title 末端投影。左右称号一变即失效，不能只让候选显示“可选”。
- 动态路径：[ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L101-L122>) / [dynamicSelf](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L162-L175>) 不要求旧 owner，却仍要求模板投影及末端登录名；searchName 在这里不是运行时身份依据，旧 alias/候选不能代替当前连接账号。
- UI 实际门槛：[SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L224-L269>) 输入只改 searchInput，必须 auto_match 才写 searchName；[save](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L590-L606>) 拒绝未 armed 输入；[stageCandidate](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L302-L310>) 才写完整 matchedName/owner。与“输入并保存直接用”相反，须整条解除而非仅改帮助文字。
- ez 共用风险：[otherAuthor](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L116-L139>) 同样调用 selfName；放开中间账号将扩大他人过滤范围。当前非法 profile 会保守拒绝整次解析、本人/潜在本地 alias 排除、第二账号/第二匹配拒绝等不能因“高相似度”被删去。
### 建议统一语义（需整体确认）
- “相似”仅指**账号本体完整相同，左右装饰可不同**。输入 qaz，作者槽 `[100win] qaz [qwq]`、`qaz [new]`、`[new] qaz` 均定位 qaz；标签仅包 qaz，服务器称号原样保留。不是整段相似分/拼写容错；短名 qaz 容许一字误差就可能把另一玩家认成自己，qaz2/qa2 不认。
- 身份与边界分开：可信玩家包仍先核 UUID/profile 一致，仅在结构化 SENDER 找唯一完整账号，**此路径不需额外服务器模板**；TAB 仅用当前连接 packet-backed PlayerInfo 作辅助/冲突证据，不拿 TAB 字符串、候选或正文单独认证系统消息。不扫描 HUD、正文、公告中的名字。
- System/无可信 UUID 的拟态内容仍必须显式按服模板解析作者槽；保留首分隔符承诺、固定文字、SENDER/CONTENT 边界与频道排除。称号可变范围限 `{name}`（及原有 `{rank}`）内部，不把模板固定边界变成全球冒号猜测；无边界证据原样放行。
- 匹配 helper 返回原始 UTF-16 的 Name(start,end)，保留长度/坏字符/零宽/混淆样式保护、唯一完整词与不在称号括号中的条件；只去“账号必须 terminal”，不做 contains 子串认领、不标准化/折叠 Unicode 冒认、不 strip 入站 & 后重定位。保持重复 qaz、称号内 `[qaz]` 及另一在线账号冲突拒绝。
- 本人纯文本回退只接受当前连接合法登录账号；直接模式的非空 searchName 必须与当前登录名完整相同（账号大小写按既定规则），不一致则不应用，不能忽略输入偷偷装饰另一个名字；输入不是身份凭据，旧 Unicode 昵称/alias 不自动提升为动态登录身份。可信 UUID 路径按原 tagFor 账号/UUID 选标签，若能定位本体则只包本体，失败不退回包整段称号；不扩大 System 为任意玩家标签或 NPC 身份识别。
- UI 主路径改成名字输入→保存即生效，删除 auto_match/选中完整称号候选这一必经流程；实时输入仅改草稿，取消不生效。候选可保留为只读诊断但不得卡保存；现有观察入口签名保留兼容，不改 Mixin。名字前后缀和颜色编辑/焦点/SPACE guard 完全保持上一轮。
- 无新 schema：复用 searchName + looseSelfAuthor 表示主动保存的直接模式；新建/改名字草稿的有效非空输入保存即提交 searchName/启用该地址直接模式，显式清空则停用。用仅内存 dirty 状态区分显式编辑：旧严格条目加载及仅保存其他页时不自动开启、不抹 alias/owner/matchedName；编辑名字/地址/模板并主动保存才清过时绑定，动态运行不依赖旧候选 owner；未编辑的空输入旧动态配置仍按当前登录名工作。若现有字段不能无歧义表达，先停报而非新增字段。
- [ClientConfigStore](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java#L83-L143>) 已兼容 v1–v5，缺 looseSelfAuthor 默认 false，显式保存仍 v5；存储器/核心格式 parser 本轮只读。加载/取消不写盘；正常保存原子性、坏文件及外部变更保护原样保留。换地址/端口/连接/本地 UUID 不复用旧观察或安全结论。
- 共享 selfName 放宽后，otherAuthor 只能命中**一个合法在线他人**，仍排除本人账号/旧 alias/候选可能性；账号重复、同时命中两个 profile、显示名映射冲突、空/非法/NPC 数据维持保守失败，不能跳过异常后把剩余人“高分胜出”。selfConflict 同样 fail closed；纯文本完全同形仿冒不可认证。
### 封闭文件白名单与所有权（确认后生效；未列文件只读）
| 文件 | B 骨架/契约 | C 实现 | D 复核/必要窄修 |
|---|---|---|---|
| [ServerNameMatches](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java>) | 只读确认 Name/Scope/Query 契约 | 账号非末端定位、合法在线身份/冲突守卫；观察签名/隔离不破坏 | 同白名单窄修；查所有 selfName 调用者 |
| [LegacyText](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java>) | 只读确认原始偏移 | 仅名字本体定位/装饰，动态不依赖整段 matchedName | render/renderChat/nameColor/FormatCodes 逻辑保持 |
| [ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>) | 只读边界契约 | 动态本人本体及共享 otherAuthor 兼容保护 | ez 唯一他人/本人排除/首 fence 回归；不改过滤算法 |
| [ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>) | 只读可信路径契约 | 只调整 SENDER 本体装饰与直接模式门槛 | UUID/遮罩/词条/回显/结构/协议保持 |
| [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>) | 只读草稿/保存契约 | 只改服务器名字输入、保存、候选及相关布局 | 颜色/规则页/F5/输入事件保护不回退 |
| [中文](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[英文](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>)、[README](<README.md>) | 只读 | 仅匹配说明/操作/边界及旧配置说明 | 中英键对应，无 & 语义或其他功能改写 |
| [plan.md](<plan.md>) | A 本次唯一写文件；B 只读 | 只读 | 只读，结果写新验证报告，由 Lead 决定后续追加 |
| 新 `build/verification/name-match-*` 文件或目录 | 基线/契约/fixture 清单 | 新纯 fixture/真实增量 diff/交接 | 新日志/报告/范围哈希/JAR 审计；不覆盖历史工件 |
- 明确冻结：ServerChatFormat、ClientConfigStore、Settings、RuleEngine、FormatCodes、所有出站/颜色/回显/输入/F5 实现、所有 Mixin/入口/元数据/构建/wrapper/依赖/测试/词表/真实配置/Git；不加生产文件。若确需越界，停报并再次获批，不借旧章节授权。
### 精确 API 与来源（核实日 2026-11-27）
- [PlayerInfo 1.21.1](https://mappings.dev/1.21.1/net/minecraft/client/multiplayer/PlayerInfo.html) 的 public getProfile():GameProfile、nullable getTabListDisplayName():Component、getTeam():PlayerTeam 已对照[本地精确源码](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/PlayerInfo.java#L58-L121>)；getTeam 内部访问 Minecraft.level，纯 fixture 不调用它来假装真实连接。
- [ClientPacketListener 1.21.1](https://mappings.dev/1.21.1/net/minecraft/client/multiplayer/ClientPacketListener.html) 及[本地源码](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/ClientPacketListener.java#L2453-L2505>) 核实 getOnlinePlayers():Collection<PlayerInfo> 返回 playerInfoMap.values（非仅可见 TAB）；getPlayerInfo(UUID) 可空、getLocalGameProfile():GameProfile、getId():UUID。不要用大小写敏感的 getPlayerInfo(String) 代替既定账号匹配规则。
- [ChatType.Bound 1.21.1](https://mappings.dev/1.21.1/net/minecraft/network/chat/ChatType$Bound.html) 对照[本地源码](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/network/chat/ChatType.java#L82-L106>) 的 record chatType/name/targetName 与 decorate(Component):Component；名字槽不是正文身份搜索入口。Name/Scope/Query/selfName 等是项目内部 API，已读当前源码，不是杜撰 MC API。
- [官方 1.21.1 NeoGradle MDK](https://raw.githubusercontent.com/NeoForgeMDKs/MDK-1.21.1-NeoGradle/main/build.gradle) 联网核实 userdev 7.1.38、Java21、net.neoforged:neoforge 的用法；既有固定版本以本工程为准，不跟随远程 main 升级。真实服务端包型、完整 GUI/可信组件/Mixin 运行时仍 **UNVERIFIED**，既往 bootstrap 阻塞不能当成功。
### B→C→D 契约、验收与限制
- Lead 先取得下述一次整体确认；B 不 scaffold、不写生产骨架、不构建，仅把当前磁盘基线哈希/既有 helper 与字段契约、新 fixture 清单交 C，写新 name-match-B 工件。C 按上表增量实现后交 D 新源码 diff/真实 fixture/待测项；D 只在同白名单窄修，不能覆写旧成果或拿旧探针次数当新增验证。
- 主验收：qaz 输入后直接保存、不 arm/点候选；`[100win] qaz [qwq]: hi` 在明确 `{name}: {message}` 下只给 qaz 加前后缀/颜色；左右称号增减/数字滚动/后缀更换不重选。另测 `{rank}` 模板/可信 SENDER/TAB 辅助、空搜索旧动态、旧 strict owner 及跨本地账号配置。
- 反例：qaz2/qa2、qaz_q、中文/数字/组合音标紧贴、零宽/方向控制、emoji/代理对边界、`[qaz]`/重复 qaz、多个在线账号/显示名冲突/非法 profile/NPC、无模板/错误首次 fence、正文提及 qaz、作者另人却正文像标题、私聊/公告/动作栏均不得凭模糊认领；未知结构/超限/混淆放行。
- 隔离/持久化：换服/端口/断开重连/本地 UUID/query 变化不串候选；v1–v5/缺字段旧配置往返、打开/取消字节不变、主动保存 v5/保留旧别名及未编辑项、坏文件/外部改动不覆盖。输入离线草稿可保存合法配置，但不生成在线身份结论。
- 回归：`someone: ez → someone: gg`（含前后称号且唯一在线他人、无本人标签）、本人正文 ez 不过滤、正文提名/本人 alias/冲突不误过滤；MASK/HIDE/遮罩原样边界、原普通玩家 UUID 路径保持。&/&&/旧 § 前后缀与名字颜色/预览/出站单遍/F5 保持，使用实际生产实现而非复制算法。
- D 唯一 Gradle task 为 mc_gradle 的 build，projectDir 为本工程绝对路径，args=`["--offline","--no-daemon","--max-workers=1","--no-parallel","-Djava.io.tmpdir=C:\Temp"]`，timeoutMs=600000；不 clean、不另跑 compileJava/test/tasks/runClient，不安装、不联网补包/改依赖。标准 build/.gradle 产物允许；额外验证工件仅 name-match-*。
- 低内存纯 fixture 顺序运行建议小 JVM -Xmx256m；不得启动 Minecraft/client/server/window 或任何 registry bootstrap。直接调用生产 matcher/parser/配置/无 bootstrap 可用组件，碰到 ChatType/hover 初始化阻塞就记 BLOCKED；静态源码/字节码审计不冒称游戏实测。D 出真实成功/失败/未测、范围哈希/JAR/SHA-256，中英资源审计，不宣称现场已修复。
### 一次确认问题与主要风险
- 建议一次问清并获整体授权：“按完整名字 qaz 精确识别、忽略左右称号（不把 qaz2/qa2 当 qaz），输入后保存即用、不再选候选，可以吗？无 UUID 的纯文本聊天仍允许为该服填一次作者模板吗，还是你也要求不填模板？若要后者，请给保留分隔符的一条实际聊天示例，先限定可信范围，不默认扫全部冒号/公告。”
- 首要风险是‘高相似度’是否包含错拼及‘直接用’是否还意味着免模板，尚未确认；其次共享 selfName 会影响 ez 身份排除、旧模式迁移及工作树保护，最后是离线低内存/JDK/缓存/C:\Temp 可用性和真实组件/UI/联机证据不足。纯文本同形仿冒不可认证；本轮到此只交方案，等用户确认再 B→C→D。

### 本轮名字直接匹配：实施与交付结果（Lead 汇总）

- 用户已确认完整名字精确、忽略左右称号、输入保存即用、不选候选，并保留纯文本模板。B 只交当前磁盘基线与契约，C 仅修改五个既有 Java、中英 JSON 与 README 共八个获批文件；D 没有生产源码窄修。无新生产文件或 schema；原 21 个 tracked 与 FormatCodes 成果增量保护。[C 真实差异](<build/verification/name-match-C/C.patch>)、[本轮以 B 原字节为基线的真实差异](<build/verification/name-match-D/whole-round-v2.patch>)。
- 名字可在 `[100win] qaz [qwq]` 中间，只给 qaz 本体加本地前后缀/颜色，称号及原样式保留；完整词/Unicode/括号/重复/坏数据/冲突守卫保留，不把 qaz2/qa2 或正文提名认作 qaz。可信 SENDER 本体实现不依赖模板，纯文本本人模式仍须按服模板/当前合法登录名/非空输入一致；未知或冲突保守放行，不认证同形仿冒。
- 服务器格式输入改为「完整登录名字」→保存即直接模式，候选只读且不门控保存；仅内存 nameDirty 记录主动编辑，清空停用直接模式。未编辑旧 strict/旧空搜索 dynamic 保存其他设置均保留，旧 strict 需主动编辑一次名字再保存（改后改回也可）；原别名/owner 兼容及 v5 原子存储不重写。纯文本仍用 `{name}: {message}` 等实际模板。
- D 仅一次 mc_gradle build，参数 `--offline --no-daemon --max-workers=1 --no-parallel -Djava.io.tmpdir=C:\Temp`，实际 **BUILD SUCCESSFUL in 23s**；compileJava/processResources/jar 执行，test/testJunit NO-SOURCE 不算行为通过；工具未给数值 exitCode/timedOut，不杜撰。[构建原始输出](<build/verification/name-match-D/build.stdout.txt>)。
- 新生产探针最终六组 exit 0：word 58、draft-store 61、names 28、system 37、ez 28、amp 23，合计 **235 条 PASS**。hover/masked/trusted 各 exit 1、0 断言，均真实静态初始化 Not bootstrapped 阻塞；没有启动游戏/注册表绕过。首次 fixture 的 null UUID 被 authlib 构造器拒绝，D 只在新副本将两项记 UNTESTED，不当 PASS；保留原失败与修正补丁，不覆写 C 或历史探针。B 的 106 项只是规格，不另加为通过数。[实际分组结果](<build/verification/name-match-D/probes-20261128T003240509402Z/results.json>)。
- [交付 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>)，168719 字节，SHA-256 `c5c2e87a92ea9606d2138b18ea0411545be08084b6e55add3f230dc18e143dde`。D 审计 69 全部 Java21 production class 与 fresh build/classes 集合/逐 byte 一致，98 双语键、原七个 Mixin、正确 CLIENT 入口/ID/schema v5/FormatCodes 保留；没有 probe 混入或操作用户 mods 目录。
- Lead 再次真实执行[独立范围及 JAR 审计](<build/verification/name-match-lead-audit.txt>) exit 0：31 个冻结源/资源/构建等文件哈希不变、没有生产新增/移除、范围与 git diff --check 通过、& 交互字符串保持、69 class 逐 byte/语言/Mixin 匹配，SHA 与 D 相同。核心 parser/store/Settings/RuleEngine/FormatCodes、出站/输入/F5/Mixin/构建/依赖/已有测试/真实配置/Git 未改。
- **未实测**：完整 GUI save/cancel/焦点/SPACE/缩放/native 键鼠/字体/剪贴板、实际 Mixin/服务器包型/联机、完整可信 UUID/SENDER 链、hover/vanilla mask/普通 keyed ChatType/签名回显/ACK/report，以及被构造器阻止的 null UUID 和 S18 全部语言结构变体。names helper 成功不冒充完整 trusted 链成功，ez MASK/HIDE 不冒充原版遮罩包验证。[完整 D 报告及边界](<build/verification/name-match-D/report.md>)。仅交已编译验证包，不保证所有真实服务器已修好。

## 本轮独立方案：词条过滤的无关 TAB 否决与无正文诊断（A；2026-11-28）
- **状态：用户已选择“可以，修复并加诊断后打包”，本轮六文件白名单及无正文诊断已确认；现依序执行 B→C→D。** 后文待确认/确认前均指 A 调研时历史，不要求再次确认已选范围。A 只读调研并追加本节，未改生产或运行构建；Lead 已加载 Java build 与 NeoForge 技能。
- 版本先实读核对：**MC 1.21.1 / NeoForge 21.1.235 / Java 21，现代 1.20.5–1.21.x 时代**；[build](<build.gradle#L1-L5>) 为 NeoGradle userdev 7.1.38，[props](<gradle.properties#L10-L21>) 为当前 Parchment/版本，[wrapper](<gradle/wrapper/gradle-wrapper.properties#L3>) 9.2.1，[元数据](<src/main/resources/META-INF/neoforge.mods.toml>) 为 neoforge.mods.toml；[settings](<settings.gradle#L8-L10>) 有 foojay，不 scaffold/升级。libs 无匹配文件，不需 vendored JAR/新坐标；本轮未执行 JDK/缓存检查。
- 委派给定的 **21 个 tracked 修改与新 FormatCodes** 全部保护，本 A 未执行 Git、不冒称重新计数；B/C/D 以实际当前磁盘字节快照增量接续，绝不从 HEAD 重建、restore/checkout/reset、套旧 patch 或覆盖旧成果。
### 事实、根因与成功标准
- 用户已明确：**别人发，ez/fuck/loser 分开发均无效；配置页预览有效，实际聊天无效**。不再追问合并发/本人问题，不改词表/规则、不继续折腾标签，也不能拿旧 235 条 PASS 宣称现场已好。
- Lead 的[实际输出](<build/verification/filter-regression-diagnose/actual-output.txt#L5-L19>)实见：干净在线列表三个词各自正确；加入无关混淆 TAB 显示、非法账号 @tabrow、重复 spacer 账号任一种，三个词全原样。已读[探针](<build/verification/filter-regression-diagnose/FilterRouteProbe.java>)与[runner](<build/verification/filter-regression-diagnose/run.py>)：使用当前已构建 production classes、无游戏/bootstrap；**不是现场包型或真实配置证据**。
- [当前 otherAuthor](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L117-L147>) 对任意坏/重复 profile、任意非空不可读 display 全局 return null；[name-match 实际差异](<build/verification/name-match-C/C.patch#L187-L213>)新增了重复/不可读 display 等全局守卫，足以解释这组回归，不证明用户服务器必然同一路。[ampersand-ez 交接](<build/verification/ampersand-ez-C/handoff.md#L10-L17>)确认过滤入口原本与本人标签分开；[上轮报告](<build/verification/name-match-D/report.md#L9-L29>)的可信/hover/masked 阻塞不能当通过。
- 成功：无关 TAB 元数据不再关闭已明确他人的正文过滤；真作者/本人相关冲突继续拒绝，名字匹配、规则、原 body/遮罩/模板/频道/消息顺序不变；用户可在配置页看到**不含正文和身份的过滤原因**，下次反馈不用只靠合成样例猜。
### 最小修复：只缩小过滤作者解析的否决范围
- 只改 otherAuthor 及其本地 private helper；保留对外/探针原签名。先按原模板/首 fence 定作者槽，保留合法 local、本人完整登录词及 alias/matchedName/searchName 的潜在本人 veto；只从当前 packet-backed 在线数据确认**一个合法唯一他人**，无候选/未知作者仍拒绝。
- 建议两阶段、与列表顺序无关：先收集原有精确账号/安全可解析显示映射的候选与相关性，后复核候选 UUID/账号及本人相关的所有记录。不能边遍历边跳坏行后立即返回成功；在扫描到候选之后也必须检查此前/此后的潜在冲突。第二账号出现在作者槽（包括称号）仍否决。
- 相关记录包括：账号在作者槽内；安全 display 或原始 veto 检查含作者槽/选中账号/本人登录或本人别名线索；UUID/账号与已选作者或本人碰撞。**任一相关条目无效/重复/显示冲突/不可读，或出现第二个候选，均拒绝**；同 UUID 异名、同账号异 UUID、重复作者即使是同一对象重复也拒绝。弱线索只能 veto，不能认证。
- 可明确无关的无效账号、重复 spacer、混淆的纯字面无关 TAB 显示可忽略，但须完整有界核实：UUID 不碰作者/本人，原始账号/显示无作者或本人线索，且未留下无法判定的结构。未知内容/null profile/缺失身份信息、超限、不能安全读完的条目不能声称无关，保守拒绝。与作者/本人无关的重复只影响它自己的组，不触发全局唯一性失败。
- 对 candidateTitle 返回 null 的 display，允许**仅供冲突/veto**的本地原始 PlainTextContents 遍历：可查看混淆样式下的原始字面文字以证明“没有相关线索”，但不能用它作显示名正向映射；保留原 UTF-16、跨 run 连续检查，不调用无界 getString、不 strip 后借偏移、不解码格式/猜 Unicode。发现 §、坏代理、控制/方向/零宽字符、非字面内容或不完整遍历时标 UNKNOWN→拒绝，不用“未找到”冒充无关。
- 建议显式预算：作者槽仍 64；每条元数据原文最多 256 UTF-16、深度 32、节点 512；每次在线快照最多 4096 条、两阶段合计扫描最多 262144 字符/32768 节点，超限拒绝并报预算原因。只保留当次短期解析状态，不跨消息缓存身份结论；空节点同样计数。正向映射仍用原有安全 candidateTitle/project/selfName，不改其语义。
- **标签完全隔离**：[ServerNameMatches.selfConflict](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java#L132-L159>) 与整个文件只读；dynamicSelf/strict 标签决策、SENDER 名字装饰和认领策略不动。本次忽略无关过滤元数据不得顺带让本人标签更宽松。
### 无正文过滤诊断：选最少文件的 nested holder
- 在现有 ChatPresenter 内嵌运行期 holder/纯计数 State（不加生产文件），由当前真实 player 入口与 ServerChatTags 的 system/disguised 显示入口记录；不改 Mixin。按现有 bound 是否为 null 区分 system/disguised，player 单列，**含无模板等早退**；配置页预览及候选观察不得增加入站计数。
- 固定枚举与饱和 long 计数/每路最后状态，最多 3 路×16 原因；原因覆盖尚未观察/无连接、规则全停用、无当前服模板、模板或首 fence 不符、作者未确认、本人/潜在本人、身份/display 冲突、metadata 未知/超预算、排除频道、不支持组件或遮罩、未命中、已修改（替换/遮词）、已隐藏。snapshot 只含枚举/数字/布尔及**当前生效 Settings 的启用规则数**，不显示未保存草稿数量。
- RuleEngine.Result 仅有 hidden/edits，无法可靠区分 MASK 与 replacement="***"；因此 UI 用“已修改（替换/遮词）”合并状态、HIDE 单列，不猜动作、不复制匹配器/二次执行规则、不扩 RuleEngine。只在已有结果点记录；未执行规则不能标“未命中”，普通玩家不需模板不能标“无模板”。每次真实入口最多一条终态，不把标签成功当过滤成功。
- 诊断纯观察：不得参与是否过滤/隐藏/加标签的条件，不改短路求值、解析顺序、原 body 读取、回显消费、返回值或 HUD 调用次数；传入诊断的只能是原因枚举，**不得传 Component/String/姓名/UUID/地址/规则文本/异常对象**，不日志/打印/落盘/复制剪贴板/网络/持久化，不保留消息历史或时间线。
- 连接隔离：holder 仅可保留当前 ClientPacketListener 的弱引用作不透明对象身份比较，绝不取出/存储 UUID、地址或姓名；每次运行入口和 UI snapshot 比较连接对象，变化/null 先清零。由 holder 在真实客户端首次使用时一次性注册 LoggingIn/LoggingOut 只清理监听（已有 EVENT_BUS.addListener 模式），无需改 ClientFeatures/Mixin；退出事件允许字段 null，不读取身份。纯 State fixture 不触发注册/MC 初始化。
- 配置页加一个“过滤诊断”按钮，复用 SettingsScreen 中 nested 只读 Screen，提供有限行状态/计数及返回；标题区让出按钮宽度，小窗口保护，计数在该页 tick/snapshot 刷新。原 SettingsScreen 作为 parent 保留未保存草稿，进入/返回不调用 save、不改变名字/规则操作；无任何配置字段、自动模板或开关。中英文案解释这是**到达现有 HUD 入口的观察**，未到入口/旧连接被原 Mixin 拒绝不能诊断成某个内容原因。
### 封闭白名单与 B→C→D 所有权（待本轮确认后才有效）
| 唯一允许文件 | B（只建契约/基线，不写生产） | C（增量实现） | D（评审/必要窄修） |
|---|---|---|---|
| [ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>) | 相关性/拒绝矩阵 | 过滤专用解析及本地 bounded veto helper；已有结果点诊断 | 无关三例成功、真冲突拒绝；标签区域保留 |
| [ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>) | 诊断枚举/生命周期契约 | nested holder/State、player 与 Body 既有结果点只观察 | 原过滤/Body 编辑/本人回显与名字装饰语义不变 |
| [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>) | UI 只读契约 | 诊断按钮/nested Screen/snapshot，不改规则或名字编辑逻辑 | 草稿/取消/焦点/缩放不回退 |
| [中文](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[英文](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>)、[README](<README.md>) | 只读 | 仅过滤诊断说明/原因与隐私边界 | 键对应，无标签/规则/格式码重写 |
| [plan.md](<plan.md>) | A 唯一追加；B 只读 | 只读 | 只读，结果交 Lead 决定追加 |
| 新 `build/verification/filter-regression-B/`、`filter-regression-C/`、`filter-regression-D/` | 磁盘基线/契约/fixture 规格 | 新探针/增量 diff/交接 | 新日志/报告/哈希/JAR 审计；不覆写任何历史工件 |
- 合计 **3 个既有 Java＋2 个语言 JSON＋README，共 6 个生产/说明文件；零新生产文件**。所有其他路径冻结，尤其 NameMatcher（ServerNameMatches）、LegacyText、RuleEngine、Settings、FormatCodes、ServerChatFormat/parser、ClientConfigStore/store、全部 Mixin、出站/输入/F5、入口/元数据/build/props/wrapper/依赖、词表/已有测试/真实配置/Git。若确有证据必须越界，停报另批，旧授权不能代替本轮白名单。
### API 依据（2026-11-28；已查当前精确源码及在线参考）
- [PlayerInfo 1.21.1](https://mappings.dev/1.21.1/net/minecraft/client/multiplayer/PlayerInfo.html) 与[本地精确源](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/PlayerInfo.java#L58-L121>)核实 public getProfile():GameProfile、nullable getTabListDisplayName():Component；getTeam 访问 Minecraft.level，不在纯 fixture 假装真实连接。
- [ClientPlayerNetworkEvent 1.21.1 分支源](https://raw.githubusercontent.com/neoforged/NeoForge/1.21.1/src/main/java/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java) 已对照[本地 21.1.235 源](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java#L17-L124>)：LoggingIn/LoggingOut 是客户端主 EVENT_BUS 非取消事件，LoggingOut 字段可 null；注册沿用[已有 addListener 模式](<src/main/java/dev/chatfilter/chattag/client/ClientFeatures.java#L22-L30>)，无需新依赖/注入。远程分支不是固定发行证据，精确本地源为准。
- [现有 HUD 接线](<src/main/java/dev/chatfilter/chattag/mixin/client/ChatListenerMixin.java#L55-L128>)只读核实三路已有入口与旧连接保护；[Body/规则结果](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L152-L202>)、[RuleEngine.Result](<src/main/java/dev/chatfilter/chattag/core/RuleEngine.java#L9-L46>)及[候选投影](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java#L110-L117>)均读当前实现，不杜撰 API。新诊断类型是项目内契约；现场包型、完整 UI/事件注册/Mixin 运行仍 **UNVERIFIED**。
### 验收与低内存执行（仅确认后）
- B 不 scaffold/生产骨架/构建：新目录保存当前磁盘快照/哈希、保护方法切片、上述明确相关/明确无关/UNKNOWN 矩阵与诊断契约，交 C。C 只在六文件内实现并交新 fixture/diff；D 同范围窄修。保护旧21 tracked＋FormatCodes，不拿 HEAD 或旧断言次数当基线/新增覆盖。
- **复用现有复现但不覆写历史**：将原 FilterRouteProbe/run.py 的生产调用和 fixture 复制到新的 filter-regression-C，输出改到新目录，增加三个无关组的明确断言；D 构建后在新 filter-regression-D 副本运行，验证 ez→gg、fuck/loser→*** 各自及三类无关 TAB，全排列/候选前后位置应一致。历史 diagnose 的原失败输出保留。
- 反例必须拒绝：真作者重复、同 UUID 异名、作者重名异 UUID、本人 UUID/账号碰撞、本人登录/别名/候选、相关混淆 display、display 指向选中作者但 profile 为别人、第二账号藏在称号、未知作者/仅弱昵称、null/未知组件、无法完整判无关、超限/空节点攻击；对照明确无关非法/重复/混淆数据应放行过滤，不一概跳过坏条目。
- 回归使用真实生产实现：REPLACE/MASK/HIDE、规则停用/顺序/区分大小写/原文非递归、无本人标签、正文提名、模板/首 fence/不同端口/频道排除、保留样式/交互清理、遮罩不穿透；可信 player/custom 与 system/disguised 均列组。所有标签路径/独立 metadata 不改变标签结论；&/&&/旧 §、出站单遍、回显/输入/F5 冻结哈希或受保护方法切片相同。
- 诊断验收：每入口一次终态；preview 不计、启用数取 live Settings；no-template/不匹配/本人/未知/冲突/预算/未命中/修改/隐藏可分辨；REPLACE="***" 不伪报 MASK。固定数组/饱和计数、断开/重连/同地址新对象/不同连接清零；快照不可携带敏感字段，源码/字节码检查无日志/IO/正文引用/网络。诊断开关不存在，观察前后返回组件/原对象/null 及消息调用顺序必须一致。
- GUI 新页返回保留规则/名字草稿与原保存/取消行为，中英键一致，小窗口/长翻译/计数上界可读；完整 Screen/事件/Mixin/hover/可信/遮罩若需注册表或窗口，**保留实际 BLOCKED/UNTESTED**，不复制算法/简化焦点模型冒充生产通过。
- D 唯一 Gradle 调用：mc_gradle，projectDir=本工程绝对路径，task="build"，args=["--offline","--no-daemon","--max-workers=1","--no-parallel","-Djava.io.tmpdir=C:\Temp"]，timeoutMs=600000；不 clean/compileJava/test/tasks/runClient，不安装/联网补包/升级。标准 build/.gradle 构建输出允许，新验证文件仅上述 filter-regression-*；缺缓存/JDK21/C:\Temp/内存就停报。
- 新小 JVM 探针顺序运行、建议 -Xmx256m，使用现有缓存直接调用生产类；禁 Minecraft/client/server/window、Bootstrap.bootStrap 或任何注册表初始化。D 交真实 diff、范围/保护哈希、JAR 与 fresh classes/Java21/语言/原7Mixin/FormatCodes 审计、SHA-256及 PASS/FAIL/BLOCKED/未测清单，不装包，不把离线通过称现场修好。
### 只需一次确认与未定风险
- 给用户一次确认：**“仅修词条过滤的无关TAB否决，并加无正文诊断，名字匹配和规则不动，可以吗？”** 获整体确认后才依序 B→C→D；不再追问已明确的三个词/发言人，不索取聊天正文、姓名、UUID、地址或整份真实配置。
- 首要风险：真实服务器包型/入口仍未知，此方案只修实证存在的过度否决；不能安全证明无关的 metadata 必须继续保守拒绝。其次是诊断生命周期/完整 UI/可信与遮罩组受无 bootstrap 限制、离线低内存环境，以及纯文本同形仿冒无法认证。A 本轮没有执行任何新验收或生成新 JAR。

### 过滤回归切片已完成验证，等待追加 UI/检测需求合并

- B→C→D 已顺序结束。C 仅六个获批文件，D 只在 ServerChatTags 过滤相关性 helper 窄修完整合法账号前缀误判（qaz2/someone2 不再因包含 qaz/someone 子串而全局否决）；名字匹配/标签/规则与 & 策略均未改。[C 差异](<build/verification/filter-regression-C/C.patch>)、[D 窄修](<build/verification/filter-regression-D/D-only.patch>)、[本切片整轮差异](<build/verification/filter-regression-D/whole-round.patch>)。
- 三次指定离线 mc_gradle build 成功（22s/14s/20s），最后真实编译/打包；无 clean/额外任务/安装/联网/bootstrap。主生产 JVM 组：State402、过滤回归10064、相关性2177、预算371、规则语义33、基本样式10，共13057条通过；另有真实导航按钮叶节点9、静态诊断字节码120、名字渲染28、&23及HUD回调/字节码14，不混成完整运行时验收数。hover/trusted-custom/known-mask 各 exit1、0断言BLOCKED；原失败、修正与完整日志均保留。
- 已实测正常/三类无关TAB × ez/fuck/loser 十二组合、排列及联合噪声恢复过滤，真作者/本人/UUID/display冲突仍拒绝；不证明用户真实包型。只读「过滤诊断」位于设置标题旁，运行期计数不存正文/身份，预览/候选不作为入站；完整事件/连接/GUI/Mixin仍未实测。[报告](<build/verification/filter-regression-D/report.md>)。
- 当前过滤切片包 [JAR](<build/libs/chatfilter_chattag-1.0.0.jar>)191768字节，SHA-256 `209109a5516a4783faed449d8568e8652929a8cf7c05346052e835b56eba12f1`；80个Java21生产class/资源/126语言键/原七个Mixin/v5/FormatCodes审计通过。Lead原[独立审计](<build/verification/filter-regression-lead-audit.txt>)也实际exit0，33个冻结文件和原语言值保留。本包尚未作为最新追加UI需求的最终合并交付。
- 用户在该D阶段追加：昵称填写仍不显示自定义rank；服务器格式只留地址、玩家名字、上/下条、新增/删除及原三大页签，并加当前实际检测的rank/name/message只读区。D原范围未并发扩大，已结束后再启动下一A2，整体确认后B2→C2→D2；不得把输入值伪装检测成功。此新视图由用户明确要求可显示当前可见消息，只在本机运行期保留当前一条，不能借此向原无正文计数诊断加入敏感字段，也不写日志/落盘/网络。

## A2 独立整体方案：两字段服务器页＋有限自动边界＋当前可见检测（待一次整体确认；2026-11-28）
- **用户已确认“可以，按这个实现并打包”：九文件范围、两字段界面、受限自动格式（含已给 bedwars 胜场例）、v6 显式保存迁移和当前一条可见检测均已授权；现顺序执行 B2→C2→D2。** 以下待确认文字仅为 A2 调查时历史；第一条修复链已结束，禁止并发改动。已明确输入是登录账号名，不再追问。
- 版本先实读：[build](<build.gradle#L1-L5>) NeoGradle userdev 7.1.38、[props](<gradle.properties#L10-L21>) MC **1.21.1 / NeoForge 21.1.235**、[wrapper](<gradle/wrapper/gradle-wrapper.properties#L3>) **9.2.1**、[元数据](<src/main/resources/META-INF/neoforge.mods.toml>) neoforge.mods.toml，属现代 1.20.5–1.21.x；Java21＋[foojay](<settings.gradle#L8-L10>)不变。不 scaffold/改版本；libs 路径不存在，不需 vendored JAR/新 Maven 坐标；本 A2 未运行 JDK。
- 基线是**当前磁盘字节**，含给定21 tracked修改＋新 FormatCodes；不从HEAD恢复、不套历史patch。上轮[报告](<build/verification/filter-regression-D/report.md>)13057主断言通过、三组bootstrap阻塞与真实联机未测均保留；80class包SHA `209109a5516a4783faed449d8568e8652929a8cf7c05346052e835b56eba12f1` 不是本需求已完成的证据。
### 调查事实与成功条件
- [服务器页](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L204-L248>)确有地址/模板/alias/模式/候选/旧确认及填当前地址控件；[ServerDraft.value](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L943-L993>)仍构造严格模板，[parser](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java#L175-L193>)按模板首fence定槽。只删UI而不改后端，会留下用户再也无法修改的门槛；**不能据此判定未知现场包型或其唯一根因**。
- [可信路径](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L177-L245>)已核profile UUID与message.sender、SENDER/CONTENT，再装饰账号本体；[系统/拟态](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L74-L130>)仍依赖模板。现有候选不是当前实际正文；[旧诊断](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L27-L130>)只允许enum/数字/bool，**其State/Snapshot/Observation/Diagnostics原区块冻结，不塞任何内容或身份**。
- 成功须同时满足：UI只有两输入/四条目操作/三大tabs；免手填模板的受限auto实际驱动装饰与过滤；新增只读区展示真实当前可见rank/name/message及失败状态，不用输入或候选伪造成功；旧过滤修复、名字边界、&语义和隐私回归。
### UI：唯一检测入口，不加第四大tab
- 保留原「聊天词条 / 玩家标签 / 服务器格式」三大tab与全局保存/取消；服务器表单仅「服务器地址」「玩家登录名字」两个可编辑框，以及「上一条 / 下一条 / 新增 / 删除」四项条目操作、位置说明。移除模板、alias、模式、候选翻页/选择/确认/清除、旧matched框、填当前服务器地址按钮；不留隐藏必填或候选门控。
- **检测唯一路径：原“服务器格式”tab两输入下方的只读文字区**，无新按钮/子页/第四tab。不是只读EditBox，不增加表单字段；固定显示状态/来源、rank（服务器左右装饰）、name、message；只读、无编辑/复制/导出/历史操作。原标题「过滤诊断」保留为独立无正文入口，不与此表单混合。
- rank只是服务器显示装饰，不冒称协议有语义rank字段；可分时标左右装饰，无装饰显示“无”，无法确定显示“未解析”，不把本地自定义前后缀算作服务器rank。name取实际组件中的本体切片；message取最终HUD安全可见正文，非输入/预览/旧TAB候选。
- 未到HUD显示“尚未检测”；边界失败/账号未定位/身份冲突/未知结构/超限/排除频道明确区分，不保留上一条成功字段伪装当前成功。结构已分离但名字未定位，可显示已确定的正文并单独标名字未解析，不能报“玩家识别成功”。本轮不另加原始整行字段，减少重复敏感内容。
- 窗口最小300×240仍保留保存/取消和四操作；只读区按剩余高度有限换行/截断并显式标“已截断”，不与footer重叠；小于原最小尺寸沿用提示/取消。长中英文、空列表、换条/切tab/缩放/SPACE导航不丢草稿，规则页与颜色输入逻辑冻结。
### 自动解析：明确白名单，不承诺所有插件格式
- 仅显式保存了该精确地址的auto条目启用文本回退，地址归一/端口隔离不变，不查DNS；原版可信普通玩家路径仍不要求服务器配置。**先可信身份与结构，后字面排版；任何路径都不全行找玩家、不在第二冒号重试、不扫描正文提名。**
- 结构优先：复用当前安全SENDER/CONTENT与频道排除验证、唯一槽次序、实际translation/args核对及有界组件读取；auto结构分支直接使用已证明的SENDER/CONTENT边界，**不再要求旧模板完全匹配**。仅有槽并不等于有身份；disguised/system不可提升为可信UUID玩家。
- 纯字面白名单：①行首作者头后**首个ASCII `:` 或全角 `：`**；②行首`<author> message`，承诺首个`>`且须后随ASCII空格。两种语法由起始形态一次选定，失败不换语法/分隔符重试；冒号前允许ASCII空白，分隔后最多消费一个ASCII空格，其余属于正文。
- 为避免把“From qaz:”等私聊外壳随意当公共聊天，基本auto作者头支持一个完整合法账号本体＋其左右由空白分隔的配对括号称号（如`[100win] qaz [qwq]`），括号内账号不是本体；不支持任意裸文字频道、自定义箭头/多作者/嵌套未知结构。称号内先出现冒号会失败，绝不越过它继续找正文；`<...>`仅作外层边界，不把内部本体误作括号称号。
- **用户已确认保留先前实际给出的 bedwars 胜场样式**：在上述首分隔策略内额外白名单识别行首 ASCII `bedwars`（大小写等价）＋至少一个 ASCII 空格＋1个以上 ASCII 数字＋字面 `赢`＋`！`或`!`＋可选 ASCII 空格＋完整账号；支持 `bedwars 900赢！qaz : hi`、数字变化及分段 literal。此固定前缀是已知称号，不作为另一个玩家本体；不能泛化成 From/To/任意裸统计前缀。非此已知样式的旧自定义格式保存切 auto 后明确不支持，需要凭样例另批，不宣称填名一定修复所有服务器。
- 作者头仍≤64 UTF-16，组件≤8192 UTF-16/深度32/512节点，首边界惰性读取；未知内容/混淆/坏码点/控制方向字符/超限不加标签。已知公告/私聊/队聊/party/动作栏排除保持；纯system完全同形的公告/仿冒即使符合白名单也**不能身份认证**，UI/README必须提示此边界。
- 可信player先核profile UUID==message.sender；本人还核当前连接local身份，SENDER内唯一完整本体才装饰，不按输入给陌生UUID套本人标签。标签仍用实际profile UUID/账号优先级；账号与可见昵称不同则标“账号已知、显示本体未定位”，不拿profile名/input当实际可见name，不启昵称模糊匹配。
- 纯文本本人仅当非空输入等于当前合法local登录账号、头内唯一完整本体、原冲突守卫通过才加本人标签；空输入允许保存，但关闭纯文本本人标签，**不回退旧alias/owner或自动取本人**。他人仅按当前packet-backed在线身份与现有安全映射判定；`qaz2`、正文qaz、重复/括号内qaz、真UUID/账号/display冲突均不认作qaz。
- 在ServerChatTags内复用/扩展有界Line与一个**每次调用临时解析结果**（原始作者/本体/正文范围、身份/状态），供auto装饰、过滤和inspection共同消费，不另写“面板专用成功解析器”；可信auto同样使用该SENDER范围，装饰可复用Line现有范围拼接，不改LegacyText/原NameMatcher算法。
- 过滤继续调用原RuleEngine/Body，普通可信路径、本人正文排除、原遮罩/barrier/交互清理不变；auto只替换配置边界来源。otherAuthor沿用上轮完整有界相关性判断，不恢复无关TAB全局否决；true conflict/UNKNOWN/budget仍拒绝。auto判本人线索只读当前local/auto输入，**休眠旧alias/matched/search不得变成隐形否决**；legacy分支保持原策略。
### 配置决定：v6显式auto字段，旧数据不删除
- 建议v6每服在原七字段外加`autoLayout:boolean`、`autoLoginName:string`；**新增项目字段，不是MC API**。双字段分离是为保留旧searchName/alias/template/matchedName/matchOwner/looseSelfAuthor原数据及旧构造不变量，不把旧昵称当新的登录输入。新条目auto=true，旧字段给固定合法兼容默认模板与空绑定，用户不必填它们。
- v1–v5原样读取/原默认迁移逻辑保持，运行时legacy不在加载时擅自启auto；v6严格读两新字段。打开UI只建草稿：旧searchName若为合法ASCII账号可预填**可编辑输入**，否则空并提示旧昵称保留；这不是检测结果。无服务器条目的默认值仍为空列表，不全服默认启用。
- **本次整体确认包含：下一次全局显式“保存”把草稿中的所有服务器条目切为auto=true**（不要求再编辑一次旧名字）；旧七字段除用户明确编辑的地址外保留作休眠兼容数据，新输入仅写autoLoginName。旧模板/alias/确认/模式不参与auto运行和保存门控；不静默删除旧数据。删除条目仍是用户明确删除行为。
- auto输入仅空串或Settings.isAccountName允许的ASCII账号；不同账号/离线仍可保存合法草稿，不产生身份结论。旧Unicode searchName保留在旧字段，不作隐藏报错；地址/输入的可见错误与重复地址明确定位。清空输入关闭纯文本本人标签，不关闭已明确他人的过滤。
- 仅成功原子保存才更新live Settings/v6；打开/进入检测区/预览/取消/保存失败不改磁盘或live，坏文件及外部修改保护保持，迁移fixture只用新临时路径。v6读写必须显式保留v5分支（不能把旧current别名漏掉）、严格9键上限/版本6/真bool/string与重复键/大小深度限制；旧JAR不能读v6需明确降级限制。不读写用户真实cfg。
### 当前一条：独立holder与显示提交点
- 在ChatPresenter新增**独立nested inspection纯状态/不可变快照＋lazy运行holder**，不新增生产文件，不借用/扩大旧无正文State/Snapshot。纯状态只装有界字符串与固定enum/bool，单条替换不积历史；holder弱引用不透明连接对象，入站/UI读取都比对象身份，null/换服/同地址重连及LoggingIn/Out清空。配置成功保存也清空，避免旧结果冒充新配置。
- rank左右各≤64、name≤64、message≤2048 UTF-16，总展示载荷≤2240，合法码点边界截断并有标志；不保留Component/GameProfile/PlayerChatMessage/签名/异常/时间线/地址/UUID/规则文本。解析临时对象只在一次HUD调用内存在；UI tick只取快照，不重扫HUD或玩家列表、不查文件/网络、不用输入重新解析旧消息。
- 需要**明确新增授权现有ChatListenerMixin三个HUD wrapper方法**（systemHud/disguisedHud/display），不是HEAD观察点：present生成最终Component＋临时inspection提交资料，原有Component返回入口保留兼容；仅在`original.call`成功完成且当前连接仍一致后提交可见快照。失败/早退也生成状态，不再要求先有模板/标签/规则命中才观察。
- inspection rank/name从本次实际服务器可见作者切片取，message从实际过滤/着色后的最终安全可见正文取；共用本次解析结果与原结果，不二次执行规则、不把本地标签混入服务器rank。被HIDE则只清空内容标“本条未显示”，不采集正文；全过滤/原版隐私隐藏未到HUD不采集。禁止读取signedContent/unsignedContent来补面板，被遮罩只显示实际`#`等安全可见内容或“无法安全解析”。
- 延迟player/disguised旧连接guard、原original.call次数/签名参数/旁白/ACK/report/撤回路径不变，旧连接拒绝不可写入当前holder；不新增Mixin目标/描述符或发包。原HEAD候选观察若保留仍不能成为新面板数据源；新面板只保留当前一条，无任何新候选缓存。
- 用户授权仅**本机当前可见内容展示**：新增路径禁止日志/控制台/异常携正文/配置序列化/落盘/剪贴板/导出/网络/聊天历史；fixture仅用人工合成内容且只输出状态/计数，不采现场消息。此限制不修改原版已有聊天日志/举报行为，不能谎称Minecraft自身从不存聊天。
### 封闭白名单与所有权（一次整体确认后才有效；不继承旧扩大授权）
| 唯一文件 | B2：只读基线/契约 | C2：增量实现 | D2：评审/同范围必要窄修 |
|---|---|---|---|
| [ServerChatFormat](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java>) | legacy/auto分支与首边界矩阵 | 两auto字段、严格legacy构造兼容、受限纯core边界/投影 | 首分隔、原偏移、旧字段休眠不门控 |
| [ClientConfigStore](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java>) | v1–v6字段/fixture契约 | v6严格读写与保留旧七字段 | 原子保存/坏文件/取消/外部变更 |
| [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>) | 两输入四操作三tab/草稿契约 | 删旧服务器控件，inline只读区，显式保存auto | 颜色/规则/导航原方法切片保护 |
| [ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>) | 共用临时Line结果/拒绝矩阵 | auto边界/身份/装饰/原过滤接线、inspection资料 | 上轮相关性算法与预算不回退 |
| [ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>) | 可信身份及独立holder契约 | auto可信SENDER接线、临时presentation资料、独立inspection | 旧无正文诊断区块/Body/普通过滤/回显保护 |
| [ChatListenerMixin](<src/main/java/dev/chatfilter/chattag/mixin/client/ChatListenerMixin.java>) | 仅三HUD wrapper调用点契约 | 最终HUD成功后提交inspection、同连接守卫 | 不增注入，不动HEAD/延迟绑定/协议参数 |
| [中文](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[英文](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>)、[README](<README.md>) | 键/旧说明范围 | 两字段/auto支持与失败/隐私/迁移说明 | 中英键相同，不改其他功能文案 |
| [plan.md](<plan.md>)；新`build/verification/server-inspect-*` | A2只追加本节；B2只写新基线/契约工件 | 新合成fixture/diff/交接；plan只读 | 新报告/输出/哈希/JAR审计；plan只读，交Lead汇总 |
- 合计**6个既有Java＋2语言JSON＋README＝9文件，零新生产文件**；不授权整目录。尤其[ServerNameMatches](<src/main/java/dev/chatfilter/chattag/client/ServerNameMatches.java>)、[LegacyText](<src/main/java/dev/chatfilter/chattag/client/LegacyText.java>)、[Settings](<src/main/java/dev/chatfilter/chattag/core/Settings.java>)、RuleEngine/Body算法/FormatCodes/&/&&/原§/出站/输入/签名回显/F5、其他Mixin/清单/入口/元数据/build/props/settings/wrapper/依赖/词表/已有测试/真实配置/Git全冻结；确需新文件或越界必须停报另批。
### API/来源核实（2026-11-28；本地exact为行为依据）
- [ChatListener 1.21.1映射](https://mappings.dev/1.21.1/net/minecraft/client/multiplayer/chat/ChatListener.html)联网核实handleSystemMessage(Component,boolean)、handleDisguisedChatMessage(Component,Bound)、showMessageToPlayer(Bound,PlayerChatMessage,Component,GameProfile,boolean,Instant)；[本地21.1.235源](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/chat/ChatListener.java#L131-L195>)核实隐私/遮罩检查后才addMessage、system overlay另走分支。只复用已存在wrapper，未虚构新事件/API。
- [Bound映射](https://mappings.dev/1.21.1/net/minecraft/network/chat/ChatType$Bound.html)联网及[本地源](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/network/chat/ChatType.java#L82-L106>)核实name()/targetName()/chatType()/decorate(Component)；[本地连接](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/ClientPacketListener.java#L2453-L2505>)getOnlinePlayers/getLocalGameProfile/getId、[PlayerInfo](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/minecraft/client/multiplayer/PlayerInfo.java#L58-L121>)getProfile/getTabListDisplayName已读，不使用getTeam来绕纯fixture初始化。
- [网络生命周期分支源](https://raw.githubusercontent.com/neoforged/NeoForge/1.21.1/src/main/java/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java)已抓取对照[本地发行源](<build/neoForm/neoFormJoined1.21.1-20240808.144430/steps/transformSource/transformed/net/neoforged/neoforge/client/event/ClientPlayerNetworkEvent.java#L17-L124>)：主EVENT_BUS LoggingIn/LoggingOut可只清理、后者字段可null；lazy注册沿用现有模式。新auto/inspection/presentation类型只是项目内拟定契约；现场包型、完整GUI/Mixin/事件运行仍**UNVERIFIED**。
### B2→C2→D2验收与执行限制（本A2未执行）
- B2不scaffold/生产骨架/构建：先新工件记录所有当前源/资源/构建和旧工件字节哈希、保护方法切片，定v6/Line/提交时机/隐私契约与合成fixture；C2按九文件实现；D2仅同白名单必要窄修。历史报告/失败输出/原21tracked＋FormatCodes均增量保护，不还原、不覆写旧工件。
- UI验收：正好2可编辑输入/4条目操作/3大tab，无旧服务器控件/隐藏必填；inline区不是输入/候选且唯一入口；原独立过滤诊断保留，保存/取消/切tab/换条/删除/空列表/缩放/长翻译/导航保草稿；完整GUI若需窗口就如实UNTESTED，不用按钮叶节点或复制焦点模型冒充。
- 存储验收：v1–v5 fixture无保存字节不变，显式全局保存→v6auto并保留全部旧字段/规则/标签/颜色；v6往返/空输入停本人/旧Unicode休眠/不同地址端口/坏文件/外部变更/真bool与重复键/大小限制；v5不能因VERSION更新被漏读。只在新工件临时路径写合成cfg，不碰用户实例。
- auto正例：可信普通/自定义SENDER+CONTENT无需旧模板；`qaz: hi`/`qaz：hi`/`[100win] qaz [qwq]: hi`/`<qaz> hi`及跨literal run、称号变化只改本体。反例：首分隔在称号内、畸形首边界后正文有qaz/第二冒号、From/私聊/公告已知频道/动作栏、自定义箭头/裸统计头、qaz2/Unicode粘连/括号内或重复账号、多人冲突、未知组件/超预算，不加标签；完全同形仿冒列能力边界而非虚构能识破。
- inspection验收：输入/预览/TAB不产生成功；无模板/无标签/解析失败仍有实际HUD状态，尚未收到为空；rank/name实际切片、message最终可见（REPLACE/MASK后）、HIDE清空无正文、mask/unsigned隐藏不泄露签名原文；仅最后一条、上限/码点截断/不可变快照、断开/同地址重连/旧延迟消息/保存清空、提交仅在HUD成功后；源码/字节码审计无新增IO/log/clipboard/net/history，旧无正文诊断区块字节保护。
- 回归必须调用实际生产实现：无本人标签时他人ez→gg、fuck/loser→***各自与三类无关TAB/排列组合；真作者/本人/UUID/display/UNKNOWN/budget拒绝、本人正文不滤、普通/可信custom/system/disguised、首边界/正文提名、原REPLACE/MASK/HIDE/规则顺序不变。原名字helper与&/&&/§、颜色/出站/签名/ACK/F5用冻结哈希/方法切片及既有生产探针新副本核对，不拿旧次数充新通过。
- 顺序小JVM建议-Xmx256m，仅现有缓存与生产类，无Minecraft/client/server/window、Unsafe或任何registry bootstrap；hover/trusted/mask若初始化阻塞保留真实BLOCKED。额外工件只新`build/verification/server-inspect-*`；标准build/.gradle输出允许，不覆写历史探针/报告。
- **D2唯一Gradle任务：** mc_gradle，projectDir=`C:\Users\zhenz\Desktop\谁都别动\ChatFilter and Custom chattag`，task=`build`，args=`["--offline","--no-daemon","--max-workers=1","--no-parallel","-Djava.io.tmpdir=C:\Temp"]`，timeoutMs=600000。不clean/compileJava/test/tasks/runClient、不安装/联网补包/改依赖；缺JDK21/缓存/C:\Temp/内存就停报。交真实diff/范围哈希/fresh class资源与原7Mixin/JAR SHA及PASS/FAIL/BLOCKED/未测，不安装包、不把构建成功叫现场已修好。
### 一次整体确认与首要风险
- 请一次确认：**“服务器页只留地址、登录名、上/下条/新增/删除和原三tab；同页加当前真实rank/name/message只读区。保存后所有服务器条目改用上述有限auto格式（旧模板/昵称数据保留但不参与auto），不再手填模板；仅支持明确SENDER/CONTENT或首冒号/原版尖括号＋括号称号，其他格式标不支持，检测只存本机当前一条。按九文件范围依序B2→C2→D2，可以吗？”** 不再问已明确登录账号的问题。
- 首要风险是**未知现场格式可能不在有限auto集合**，纯system无身份认证且同形仿冒不可区分；其次v6全局保存的显式行为变化/旧字段休眠与过滤相关性回归、HUD提交及连接清理证据不足、低内存bootstrap阻塞。上述设计/白名单仍待整体确认，A2没有新实现、测试PASS或新包可交付。

### D2 失败回执与后续缓存补齐授权

- D2 实际仅尝试一次离线 build，配置阶段失败：用户 Gradle 缓存缺 `C:\Users\zhenz\.gradle\caches\minecraft\launcher_metadata.json`，可见 exit1/BUILD FAILED in13s，未到 Java 编译；新8编译组/20运行组均未启动，0新断言。当前包仍历史 SHA209109...，不是本 UI/检测需求的新交付。[真实失败报告](<build/verification/server-inspect-D/report.md>)及[原始输出](<build/verification/server-inspect-D/build-01.stdout.txt>)保留，不改写成成功。
- 用户已另行选择“允许补缓存，继续验证打包”：允许临时联网由 Gradle 补当前固定版本所需缺失缓存，随后恢复原参数离线构建/探针。仅缓存和标准生成输出可写，不安装/升级包、不改任何依赖版本/构建脚本/环境设置/真实游戏配置，不使用 refresh-dependencies 或清理缓存。其余九文件及隐私/无 registry bootstrap 范围不变；旧“不联网”仅对此次明确授权缓存补齐被覆盖。
- 先由 Lead 通过专用 mc_gradle 的 build（只去掉 offline，其他单 worker/no-daemon/no-parallel/C:\Temp/600000ms不变）补齐并尝试配置/编译，真实输出保留；之后将 D2 原失败作为附加上下文重新委派 D，执行离线 build、fresh gate、探针和完整审计。不能因资源缺失假定代码已编译，也不交旧包冒充新版。

### 两字段服务器页与当前检测：最终合并交付结果

- 已在同一当前磁盘成果上顺序完成 A2→B2→C2→D2；D2首次离线失败完整保留。用户另批补缓存后，Lead 只对专用 build 去掉 offline，实际 **BUILD SUCCESSFUL in 1m14s**，真实 compileJava/processResources/jar 执行；未安装/升级或更改依赖/构建/环境/真实配置。[缓存补齐可见回执](<build/verification/server-inspect-cache/lead-build-receipt.txt>)。独立 D 重验恢复 offline 后实际 **BUILD SUCCESSFUL in22s**，全部28任务up-to-date，未声称又重新编译；test/testJunit NO-SOURCE 不计通过。
- C2仅原九个获批文件变化，零新增生产文件，D重验生产修正0。两编辑框、四条目操作、三原tab与全局保存取消保留；旧模板/alias/模式/候选/填当前地址控件和隐藏门槛移除。服务器tab同页只读状态/来源/rank左右/name/message，不新增tab或检测子页，原独立「过滤诊断」无正文块全保留。[本轮当前字节差异](<build/verification/server-inspect-D-retry/whole-round-vs-B.patch>)。
- 新v6九key（autoLayout/autoLoginName独立于旧七字段）；打开/取消/载入不改盘，显式全局保存一次把全部服务器草稿启用auto，原七字段保留休眠且不再卡auto或当隐形veto。未知/坏文件/外部改动/原子读取保存保护未松；旧JAR不保证读取v6。自动仅明确SENDER/CONTENT或首冒号/尖括号及括号称号，另支持已确认bedwars数字胜场例，未知格式状态失败不重试第二分隔、不从正文找名字。
- 只读检测使用与真实标签/过滤同一次的Parsed结果，实际原名字/服务器rank切片及最终HUD安全可见正文；名字不是input/profile/TAB猜值，rank不是本地自定义标签。只有original.call正常返回且同一当前连接才提交，HIDE清载荷、失败覆盖旧成功、无HUD尚未检测，当前一条64+64+64+2048≤2240且码点安全截断；无日志/文件/剪贴板/网络/历史或签名/unsigned隐文重建。新独立状态不污染旧enum计数诊断。
- 重验全部8编译组exit0，20执行组为 **16 PASS / 4 BLOCKED / 0 FAIL**，15,944成功断言执行（含字节码静态适配器，不当完整live行为用例数）。core315、state18、draft26、storage142、auto过滤2545、实际检测/最终正文40、auto预算76，旧过滤五组10064/2177/371/33/10、names28/&23、回调4/字节码72。structured和hover/trusted/masked各exit1、0断言，均真实registry Not bootstrapped阻塞，未注册/启动游戏绕过。B202规格/13样本/旧13057/编译/NO-SOURCE不另计新增PASS。[原始分组退出与计数](<build/verification/server-inspect-D-retry/actual-group-counts.json>)、[完整报告](<build/verification/server-inspect-D-retry/report.md>)。
- 最终交付[精确校验副本](<build/verification/server-inspect-D-retry/verifiedpkg/chatfilter_chattag-1.0.0.jar>)214561字节，SHA256 `45ba22778fa4376db8ff806309e8118b72738d737185546305e4c914b3d015b5`；90个生产class集合及字节等于fresh outputs、Java21 major65，158中英键/资源、CLIENT ID/原七个Mixin/FormatCodes/v6字段及无probe混入均通过。[交付清单](<build/verification/server-inspect-D-retry/verifiedpkg/manifest.json>)。没有安装到用户mods或改真实cfg。
- Lead原[独立审计](<build/verification/server-inspect-lead-audit.txt>)再次真实exit0：30冻结文件、无生产新增/移除、原无正文诊断区块exact、旧诊断/&语言不变、scope/git diff --check、90class/locale/Mixin/JAR逐byte通过。精确副本与build/libs哈希一致。B/C/原D失败/缓存回执和历史探针不覆写，旧21tracked+FormatCodes保留。
- 使用：替换旧包、只留一份后重启；填写服务器地址/实际登录名，显式全局保存一次启用auto并写v6；回游戏收到聊天，再开同服务器页下方查看当前只读检测，未知原因可看独立无正文过滤诊断。真实300×240/字体/GLFW/GUI保存/连接与事件/HUD时序/延迟消息/实际Mixin/服务器包型/联机/签名ACK旁白举报撤回/真原子系统调用并发均未实测；离线包可交，现场功能不保证全格式可用，同形纯文本仿冒不能认证。

## A · 按服确认聊天显示名、标签与过滤解耦（待确认，只提案）
- 沿用既有现代工程：MC 1.21.1 / NeoForge 21.1.235 / Java 21 / NeoGradle userdev 7.1.38 / Gradle wrapper 9.2.1；已核构建与客户端元数据，不重建、不引入 API 或依赖。
- 现场事实：用户用同一玩家和标签，大厅不生效、对局能用。当前源码确有布局和身份门槛；没有现场消息结构证据，包型与唯一根因均未验证。
- [SettingsScreen:187–229](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L187-L229>) 仍用 16 位登录名字段，且 [保存](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java#L511-L532>) 校验登录账号；[ServerChatFormat:250–308](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java#L250-L308>) 的自动作者解析也只认合法账号。
- [ServerChatTags:740–789](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L740-L789>) 经 `otherAuthor`/`autoSelfFailure` 依赖在线名单/TAB；[ChatPresenter:317–365](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java#L317-L365>) 的自动标签使用会读正文的 `Parsed`。[ChatListenerMixin:55–139](<src/main/java/dev/chatfilter/chattag/mixin/client/ChatListenerMixin.java#L55-L139>) 已有三条 HUD 路径，复用即可，不更改注入点。

### 界面与作者匹配
- 本人只在「服务器格式」确认：填该服公开聊天作者槽里的游戏内显示名（可为中文等昵称，不填称号、登录账号或整行来代替），按已解析的名字完整匹配，不做相似匹配或候选确认。
- 「玩家标签」加「当前检测到的本人」选项：从当前连接、当前已保存配置下实际匹配的作者取状态，未匹配不冒充成功；选择只打开/预填当前本人的已有标签草稿（UUID 优先、账号其次），不再确认昵称，不另存昵称标签、不覆盖其他玩家。
- 地址仍按现有规范化地址/端口隔离；「使用当前服务器」可选，仅填写或选中当前地址的草稿，不自动保存。保留显式保存/取消，不加开关排、不新增诊断、日志或聊天采集；切服、重连或保存后旧检测不带入。
- 优先复用明确的公开 `SENDER/CONTENT`；文本只接受已支持且可唯一拆分的布局（首边界、可分离称号），在作者槽内匹配并只装饰名字。保留原样式；正文提名、相似名、重复/歧义作者、未知整行均不认领。可信 UUID 明示是他人时不可套本人标签。

### 过滤独立（放宽待用户另行确认）
- 保留此前用户已确认的「仅在线他人」限制，除非用户明确同意 Lead 提案：当前服已显式保存启用兼容时，只要能分离公开发言人与正文，就对可处理的可见正文执行现有规则，不要求在线名单/TAB，不以是否设本人标签为条件。
- 已知本人不滤（可信 UUID 优先，文本仅用已保存该服本人显示名与可明确识别的本人账号）。公告、动作栏、私聊/队聊及未知整行原样；不扫整条兜底、不绕服务器遮罩。纯文本完全同形的仿冒或公告无法认证/区分，不扩大未知格式覆盖。
- 标签不依赖规则命中或正文可滤；过滤不依赖标签匹配。复用现有规则与可见正文处理，签名、确认、举报、撤回、出站和 F5 不变。

### 兼容、封闭白名单与最小验收
- 建议 v7 每服新增可选 `selfDisplayName`（缺键保留旧运行；明确留空关闭该服文本本人标签）。继续读 v1–v6，保留 v6 九键、旧模板/别名/候选及 UUID/账号标签的颜色和前后缀；不把旧登录名自动当昵称。只在显式保存所改条目时启用新语义，不批量切换未编辑条目；继续原子保存及坏文件保护。
| 后续封闭白名单（七个既有文件） | B：只读核对 | C：实现 | D：评审 |
|---|---|---|---|
| [ServerChatFormat](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java>)、[ClientConfigStore](<src/main/java/dev/chatfilter/chattag/client/ClientConfigStore.java>) | 定旧/新字段契约 | 作者边界、兼容落盘 | 旧版本、原子保存 |
| [ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java>)、[ChatPresenter](<src/main/java/dev/chatfilter/chattag/client/ChatPresenter.java>) | 定作者/正文边界 | 独立标签与过滤、当前本人状态 | 频道、遮罩、本人 |
| [SettingsScreen](<src/main/java/dev/chatfilter/chattag/client/SettingsScreen.java>)、[zh_cn.json](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[en_us.json](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>) | 核草稿接线 | 本人入口及文案 | 保存/取消及双语 |
- 获批后按表执行，不另建骨架，超范围先停。当前 A 只追加本文，不改代码、其他文件、Git、测试、真实配置、依赖或 .env，不安装/启动/构建。
- 最小验收：同一配置分别核大厅和对局的本人/他人公开聊天；昵称和称号分离、正文提名不误贴、本人不滤。若批准放宽，用空/缺 TAB 样本核他人 `ez→gg`、遮词和隐藏；公告/动作栏/私聊/未知行不改。
- 再核旧 v6 与 UUID/账号标签、取消不生效、保存才生效、地址/端口及重连隔离。真实两场景拿不到则标未测；获批实施后 D 用现有 `mc_gradle` 跑 `build`（离线、单 worker、600000 ms、`-Djava.io.tmpdir=C:\Temp`），缺缓存/JDK 报停，不安装或启动。

### 实施确认
- 用户回复「可以可以」，以上方案与去掉在线名单/TAB 门槛均获准，按七文件范围实施及离线验证。上文「待确认」为原方案记录。旧条目不批量改写；对该服使用「使用当前服务器」或保存已改的该条时启用新行为，不必填写名字才能过滤。

### 实施与验证结果
- 七个获批生产文件实施完成；D 保留普通聊天的既有过滤/本人回显，并核对本人选择仅在已保存的显示名完整匹配作者时激活。只读诊断、既有 Mixin、依赖和真实配置未动。[实际增量](<build/verification/self-display-changes.patch>)。
- 离线 `mc_gradle build` 最终输出 `BUILD SUCCESSFUL in 12s`，28 个任务（2 执行、26 up-to-date）。独立复验：新样例 25 条断言通过；旧合成自动路径 2545 条、旧检测结果 40 条、旧预算 76 条通过。旧已编译探针的私有接口不匹配，改用临时副本适配后通过，原测试文件保持不变。真实大厅/对局、完整 GUI 与连接生命周期未测；绑定结构/服务器遮罩的历史探针缺运行时注册表初始化，未计通过。
- [客户端 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>) SHA-256 `9481138ec6087d6fcca926dab0121d2a9ecc90b02cb319033af76bcbaab7ff17`。使用：进服 → 服务器格式 → 使用当前服务器 → 保存；仅要过滤时不填显示名。要加本人标签则填写聊天显示名、保存并发一条公开消息，再到玩家标签选择「当前检测到的本人」。

## 带 rank 的公开聊天漏滤（仅排查，待确认）
- 用户实测无 rank 能滤，带 rank 会漏。用当前编译类确认：`someone: ez` 与 `[VIP] someone: ez` 能拆出正文，`[VIP]someone: ez`、`[VIP+]someone: ez` 与 `VIP someone: ez` 不能。尚无真实 rank 排版，不能认定实际是哪一类。
- 用户补充对照：两名玩家均发 `ez`，客户端 `[System]` 日志中有称号的 `EPIC Example_Admin_: ez` 原样显示，无称号的 `Example_alt: gg` 已过滤，中间一条是进入大厅提示（账号已匿名化）。用现版编译类复跑可见排版：第一条未拆出发言人/正文，第二条拆出 `ez`，进大厅提示未通过。客户端日志不能还原组件树，以上不是现场包结构实测。
- **拟改范围：仅 [ServerChatFormat](<src/main/java/dev/chatfilter/chattag/core/ServerChatFormat.java#L263-L345>) 的新兼容字面解析。** 在既有首分隔符和名字边界内，把 `EPIC 玩家: 正文` 这类单段、无括号的大写前缀当显示装饰；不写死具体 rank、不查询玩家资料，不让 rank 或名字进入词条匹配。已有括号、胜场、本人免滤、频道判断照旧。若需其他文件或新解析范围，先停告知；不改 UI、词条、真实配置、依赖、测试或 Mixin。
- 验收：带和不带该前缀的 `ez` 都变 `gg`，前缀和名字不动；带该格式的已知本人、原括号称号、进入大厅提示、私聊与公告回归。确认后用现有 `mc_gradle` 离线 `build`、单 worker、`-Djava.io.tmpdir=C:\Temp`，不启动游戏。

### 实施与验证
- 用户确认范围，并提出 `MAJESTIC someone: ez` 对照。只改新兼容字面冒号解析：允许任意一个符合形状的大写 ASCII 装饰词（可带数字、`+`、`_`、`-`），不维护具体称号名单，保留名字区间和正文切点；旧入口和尖括号分支未动。[本轮实际差异](<build/verification/bare-rank-changes.patch>)。
- `BUILD SUCCESSFUL in 21s`（28 任务：2 执行、26 up-to-date）。真实生产代码离线探针 45 条通过（字面 35、结构化 2、存储 8），原核心回归 315 条通过；`EPIC` 和 `MAJESTIC` 正文均变 `gg`，进大厅提示、本人、已知私聊与公告照旧。未进真实服务器验证，不改原有测试、配置、依赖或 Mixin。
- [修复版 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>)的 SHA-256 为 `39845bccc3b35f391f486184c4631c1538c62c3aa0cac2e3597b7885651139ee`；已启用兼容的服务器不用重配。

## 兼容过滤不依赖 rank；字面词条按词边界（待确认）
- 用户实测 `HEROIC 玩家 [ARCH.MC]: ez` 仍原样，要求所有配置词条通用，单独 `ez` 命中而 `squeeze` 不误伤。离线用现有编译类复现两种同屏排版：纯字面版会改成 `gg`，将前缀做成翻译组件后同样可见文字却原样；旧字面片段还确实会把 `squeeze` 改成 `squegge`。这是合成复现，未确定实服具体组件。[复现脚本](<build/verification/chat-word-baseline.py>)。
- **范围**：[ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L898-L971>) 的按服新兼容入站路径、[RuleEngine](<src/main/java/dev/chatfilter/chattag/core/RuleEngine.java#L20-L56>) 共享匹配器；如需说明「字面片段」的边界，同步 [中文](<src/main/resources/assets/chatfilter_chattag/lang/zh_cn.json>)、[英文](<src/main/resources/assets/chatfilter_chattag/lang/en_us.json>) 文案，不加界面控件。其他文件超出先停告知；不改标签识别逻辑、词表、配置格式或存量设置、测试、依赖、Mixin 和 Git。
- 保留结构明确的正文优先。对已启用兼容的服，新收到的聊天行若能从可见组件切出正文（例如名字头后的冒号），就用现有规则过滤正文，不要求作者或 rank 格式通过标签解析；用可见字样和样式定位，保留冒号前组件、样式和已知本人/频道处理。保留已知私聊、队聊、公告和进出大厅提示排除，不扫历史、不扫描无法切出正文的整条系统消息，也不恢复保护/遮罩。未标记的冒号式通知可能与聊天同形，不能用文字完全区分。
- 对所有现有「字面片段」规则，英文/数字类词首/尾用实际词边界（句首/句尾、空白、标点），不强制输入两个空格；以字母、数字、下划线等连续词字符阻止词中命中。以中文等无需空格书写的文字开头/结尾，保留该侧现有片段语义。大小写、真实配置里的词条、首条匹配顺序、整句、刷 L、替换/遮词/隐藏保持。
- 获准后用真实匹配器复验 `ez`、`ez!`、`squeeze`、另一条用户自定义词、可见排版相同但 rank 组件不同、称号/本人/通知/私聊不误改，离线 `mc_gradle build` 打包；未改生产源码、没有新包。

### 已批准：最小实现契约
- [ServerChatTags](<src/main/java/dev/chatfilter/chattag/client/ServerChatTags.java#L898>) 仅改新兼容入站：优先用 `PublicSlots`；否则在既有预算内用已核对的 `Component.visit` 采集可见字样及有效样式，安全定位正文后只替换正文，保留到分隔符的原前缀及样式；标签仍由原识别决定，不作为过滤门槛。已知本人免滤，已知频道/通知排除与保护/遮罩照旧；无法安全分割则原样，不扫整条或历史。
- [RuleEngine](<src/main/java/dev/chatfilter/chattag/core/RuleEngine.java#L49>) 对所有 `PART` 候选按需检查词条两端：句首尾、空白及标点可作边界，邻接字母、数字或下划线等词字符则挡住词中命中；中文等无需空格书写的词条端保留片段语义。不读或跨越保护段，大小写、首条优先、`WHOLE`、刷 L 及动作不变；必要时只改既有中英文案，不增词表或界面功能。
- 关键回归：无 rank、字面 rank、同屏混合翻译 rank 中 `ez`→`gg`、`ez!`→`gg!` 且前缀样式不变；`squeeze` 保留，另测自定义英文词和中文片段；已知本人、私聊/队聊、公告/进出大厅、遮罩及无可靠正文切点的系统行不误改。

### 交付与实际验证
- 按批准范围改了两个 Java 文件及中英现有匹配提示；D 保留有 `bound` 但找不到 `PublicSlots` 时的原样行为。[实际增量](<build/verification/chat-word-changes.patch>)。
- 离线 `mc_gradle build` 成功（20 秒）。D 与 Lead 复跑 [离线探针](<build/verification/chat-word-check.py>)，各 53 条断言通过（43 字面/富文本、2 结构化、8 存储）；确认混合翻译 `HEROIC` 保留原前缀组件与样式、自定义词与中文片段正常、`squeeze` 不变、已知本人/通知不改，不越过保护分段。未验证真实服务器、未启动游戏、未修改已有测试、词表或真实配置。
- [修复版 JAR](<build/libs/chatfilter_chattag-1.0.0.jar>) SHA-256 `43e966e0127c4f74feef371326585cc2e80e17bc3c76c38915ac3146c6689776`，原已启用的兼容服不用重配。

---

## 任务规划：中文片段确认、按服 Auto GG、原版乱码渲染

> **状态**：已实现并打包，Auto GG 实服触发和乱码动态渲染待实机。
> **预计影响范围**：约 14–17 个文件（中文过滤若回归通过则不改匹配器；渲染 Mixin 数量以 1.21.1 真实调用链为准）。

### Part 1：执行摘要

1. **中文过滤不加空格。** 源码已核对：现有「字面片段」只在词条 ASCII 字母、数字或下划线所在端检查边界；纯中文按连续子串查找。添加词条 `操尼玛` 时，`你操尼玛啊` 能命中，不需要在前后加空格。英文词条填 `shi` 能命中，`shiny` 不命中。这里说的是已进入过滤器的聊天正文、已启用的字面片段词条，不是保证默认词表里一定有这两个词。保留大小写、规则顺序、整句、刷 L、保护片段与原有聊天识别范围。
2. **每个服务器独立 Auto GG。** 在现有服务器页选条目，单独设置开关、粘贴框和延迟（秒，建议默认 2 秒），不要求填写玩家名字才能启用。比如填 `Match overview`，服务器聊天栏新收到对应的完整结算行后，等设定时间正常发一条小写 `gg`。默认不开启。推荐：粘贴多行后从中选一条稳定的触发行；断线、换服或关闭规则时取消待发；同一串结算刷屏会去重，不扫描历史。
3. **`&k123` 用原版动态乱码。** 普通/悬挂告示牌（编辑与放置后）、铁砧命名输入和输出预览、作为物品的命名牌以及其他自定义命名物品（物品提示、手持切换提示）都列为验收。客户端将 `123` 交给原版字体按 obfuscated 样式绘制，不自己拼随机字符。输入仍可编辑为原始 `&k123`；存档与联机走原本的写入流程。原版裸客户端不会自动识别 `&k`；服务器如果拦截或改掉原始字样，客户端无法保证回读后仍显示乱码。命名牌已用于生物后的头顶名不在本版默认范围。

**验收**：
- [ ] 中文连续子串与英文标点边界按上例工作；原有聊天排除、保护范围和规则优先级不变。
- [ ] 两个服务器能使用不同规则与延迟；玩家正文提到触发词、历史和换服后待发消息不触发；重复结算只发一次，后续正常新局仍可触发。
- [ ] 四类显示均走原版字体；`&k123&r456` 仅前三字混淆，`&&k123` 可显示字面 `&k123`；普通文本和已带原版样式的组件行为不变。

### Part 2：Agent 执行蓝图

沿用 1.21.1 / NeoForge 21.1.235 / Java 21 和现有按服设置结构。路径前缀 J、R 同本文原约定。只改以下功能涉及的源码、必要的 Mixin 注册和本地化资源；不改已有测试、真实配置文件、依赖、构建脚本或 Git。不增加网络通道或服务端依赖。超出范围先确认。

1. **过滤回归**：用 J/core/RuleEngine.java 和现有入站路径验证两组案例，测试词条以独立临时样本注入，不改词表。如均成立，不改匹配器；如有失败，先区分词条导入/规则优先级、正文识别和边界，不放宽既有排除。
2. **配置与触发器**：J/core/{Settings,ServerChatFormat}.java、J/client/{SettingsScreen,ClientConfigStore}.java 按需增加启用、稳定触发行和延迟，继续按现有标准化地址查找，旧配置未提供字段则视为关闭。保持三主页面和既有服务器条目操作；输入验证放在保存流程中，不写无效或空规则。J/client 新增 AutoGg，在 J/mixin/client/ClientPacketListenerMixin.java 的服务器系统聊天包入口（用户已确认），原版线程检查后、聊天显示前读取非 overlay 消息；按完整独立行、去首尾空白匹配，排除已知玩家聊天及通知误识别，不匹配签名玩家聊天、标题、计分板或历史。多行粘贴时仅选定的稳定行有效。若服务器把玩家聊天与结算发成完全相同的系统行，两者不能只靠客户端区分，改用更具辨识度的结算行，不放宽为子串检测。
3. **发送状态**：J/client/ClientFeatures.java 接入经核对的客户端 tick，在客户端线程用单调时钟处理待发。待发与原连接实例、服务器键、规则快照绑定；变更或失效即清除，先消费待发再调用现有发送聊天通道，失败不重试。合并等待期重复命中并在发送后短暂防抖；没有局 ID 时按窗口去重，不声称能永久辨认每一局。首版固定发送普通聊天 gg，不发命令，不自动切频道。
4. **本地显示**：复用 J/core/FormatCodes.java 与 J/client/LegacyText.java 的已有 & 语法，必要时新增局部显示辅助类；仅对目标文本做一次解析并保留基础样式，通过原版 Component/格式化文本交给原版 Font。先核对目标版本的告示牌世界渲染与编辑、铁砧 EditBox 专属格式化路径、自定义物品名进入提示与手持提示的调用点；再在 J/mixin/client 下加这些限定入口和 R/chatfilter_chattag.mixins.json 注册，UI 文案仅在 R/assets/chatfilter_chattag/lang 的现有中英文资源内补充。普通文本不动、只在绘制层处理，不改全局 Font / ItemStack getter、文本组件数据、原版服务器校验、发送包或聊天清洗。编辑状态保持原始下标、光标、选择和宽度逻辑一致；如直接在输入框内解码会造成定位错误，保留原码编辑并以原版场景/输出预览显示效果。普通或悬挂告示牌的前后面、材质颜色以及原版已有的组件样式不得破坏。
5. **验证**：逐步审阅真实 diff；用独立临时断言测边界、按服存取、触发/去重/换服和样式标志；离线运行 Windows wrapper 的 `build --offline -Djava.io.tmpdir=C:\Temp`。动态字形、编辑和保存回读必须经过游戏画面验收（用户实测或另行同意后在隔离客户端验证）；离线编译不算这些已通过。

### 本轮实现与验证
- 中文与英文边界通过离线回归，原匹配器未改。已实现按服设置、延迟和去重，以及目标场景的显示层格式解析。
- 原计划的 ChatListener 系统消息入口也被 LocalPlayer 用来显示本机提示。经用户确认，已改为在现有 ClientPacketListenerMixin 的 handleSystemChat 中只读观察非 overlay 消息，不改原版收包或过滤链。
- 最终 Windows Wrapper 离线构建输出 `BUILD SUCCESSFUL in 4s`；[合成探针](<build/verification/autogg-surface-smoke.py>)通过 25 项（过滤、两份按服设置、状态机、原版样式标志）。没有启动游戏或修改真实配置。

