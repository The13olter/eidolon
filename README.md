# Eidolon

![Eidolon](assets/aiplayer/icon.png)

**Eidolon**（古希腊语 *εἴδωλον*：影像、灵体、相伴的影子）是一个 Minecraft AI 玩家模组：让大语言模型以一个真正玩家的身份进入存档，陪你聊天、行动，并在受伤时做出反应。

- 适用版本：**Minecraft Java 1.21.11 + Fabric**
- 作者：**The13olter**
- Assisted by：**DeepSeek-V4.1-Flash 1214**（AI，通过 Claude Desktop 接入 DeepSeek API）
- 许可：MIT
- 版本号规则：`主版本.次版本.修订号`（语义化版本）——新增功能或较大改动升次版本，问题修复升修订号；`gradle.properties`、jar 文件名与 README 始终同步。

---

## 一、三步开始

### 1. 安装

把下面两个文件放进 `mods/`：

- `eidolon-1.14.1.jar`
- **Fabric API 0.141.6+1.21.11**

单人游戏放进 `.minecraft/mods/`。服务器放进服务器的 `mods/`。

> **联机时客户端也要装同一个 jar**：本地皮肤和 TTS 语音都由客户端补丁播放；没有客户端模组就只能看默认皮肤、听不到语音。

### 2. 填 API

第一次启动会自动生成：

```
config/aiplayer/api.txt
```

用记事本打开，填：

```ini
api_key=sk-你的密钥
```

保存，回到游戏执行：

```
/ai reload
```

不知道文件在哪？游戏里执行 `/ai setup`，会显示完整路径。

### 3. 改名、放皮肤、说话

默认名字是 **`AI`**。可以随时改：

```
/ai name Nova
```

把 64×64 皮肤 PNG 放进：

```
config/aiplayer/skins/
```

然后：

```
/ai skin list
/ai skin set Nova
```

和它说话：

```
Nova 你好，去砍一棵树
```

或：

```
/ai ask 你好，去砍一棵树
```

---

## 二、皮肤

### 1. 文件夹

```
config/aiplayer/skins/
```

第一次启动会创建这个文件夹，**里面是空的**（模组不附带任何玩家皮肤）。

放入 64×64 PNG，文件名就是皮肤名：

```
config/aiplayer/skins/
├─ nova.png
├─ steve.png
├─ alex.png
└─ 我的皮肤.png
```

### 2. 游戏里切换

```
/ai skin list
/ai skin set nova
/ai skin
```

- `list` 查看所有可用皮肤
- `set` 立即切换（AI 会重新加入一次，让客户端刷新）
- `skin` 查看当前皮肤、文件夹和下载地址

没设置皮肤时，AI 使用 Minecraft 默认皮肤（按 UUID 决定 Alex/Steve）。

### 3. Alex / Steve 模型

文件名可以控制手臂模型：

- 以 `-alex`、`_alex`、`-slim`、`_slim` 结尾 → Alex（细手臂）
- 以 `-steve`、`_steve`、`-classic`、`_classic` 结尾 → Steve（粗手臂）
- 其他 → 使用 `config/aiplayer.json` 的 `skinModel`（默认 `slim`）

例如 `nova-alex.png` 用 Alex 模型。

### 4. 为什么需要客户端也装模组

Minecraft 1.21.11 默认只接受 **Mojang 官方签名**的“其他玩家皮肤”。玩家自己放进文件夹的 PNG 没有官方签名，客户端会直接过滤掉，显示默认皮肤。

Eidolon 的 jar 里带了一个很小的客户端补丁，让客户端接受这些本地皮肤。因此：

- **单人游戏**：jar 在 `mods` 里，客户端自然加载补丁，皮肤可以显示。
- **联机**：服务器和客户端都装同一个 jar，才能显示自定义皮肤。
- **纯服务器 + 原版客户端**：只能看到默认皮肤，这是游戏本身的限制。

> 如果你另装了“万用皮肤补丁”（CustomSkinLoader）之类的模组：Eidolon 的补丁只处理带有 `textures` 属性的玩家，没有该属性的玩家会交回给原版/其他皮肤模组；同时 Eidolon 已内置本地皮肤地址放行逻辑，**不安装 CustomSkinLoader 也能显示本地皮肤**。两者同时使用时若出现冲突，可以只保留其中一个。
>
> 说明：CustomSkinLoader 的源代码使用 GPLv3 协议，Eidolon 没有复制它的代码，而是在客户端独立实现了一个小型兼容补丁：只允许 Eidolon 本地皮肤服务（`/skin/*.png`，且主机为回环地址、局域网/私有地址或当前连接的服务器）通过 Minecraft 的皮肤域名检查。

### 5. 皮肤不显示怎么办

1. 游戏里 `/ai skin`，复制下载地址到浏览器打开；确认能看到 PNG。
2. 联机时把 `config/aiplayer.json` 的 `skinHost` 改成服务器的局域网 IP，例如：

```json
"skinHost": "192.168.1.10"
```

3. 保存后 `/ai reload`，并确保防火墙允许 Java。
4. 客户端如果缓存了旧皮肤，退出存档再进一次。

---

## 三、名字

名字是**独立自定义**的，不再跟 API 模型名绑定：

- 默认：`AI`
- 配置文件 `api.txt` 里：

```ini
player_name=Nova
```

- 游戏里：

```
/ai name Nova
```

Minecraft 玩家名限制 16 个字符，允许字母、数字、`_`、`-`、`.`；更长的名字会被截断，其他字符会变成 `_`。

---

## 四、AI 的主动行为

### 自主行动（身体由 AI 模型控制）

AI 的身体完全由 AI 模型通过工具控制，不需要先发命令才动。

- 有 API Key：默认开启**持续控制**（`continuousAutonomous=true`）。它空闲下来约 `autonomousIdleSeconds`（默认 3 秒）就会再次由模型决定下一步：走动探索、采集、合成、靠近玩家、整理背包、吃东西或休息；每次自主决策的回合较短，玩家说话时可以很快切回对话。
- 如果没有合适的事，模型可以让它休息，不会由程序强行操控身体。
- 没有 API Key：也会每隔 10 秒在附近走动，不会像木头一样站着。

相关配置：

```json
"autonomous": true,
"continuousAutonomous": true,
"autonomousIdleSeconds": 3,
"autonomousIntervalSeconds": 180
```

如果想让自主决策慢一点，可以把 `continuousAutonomous` 改成 `false`，改用 `autonomousIntervalSeconds` 控制间隔。

### 说话时机（不再话密）

AI 默认只在两种情况下说话：

1. **玩家说完话之后**：在聊天栏打字或通过语音输入说的话，都会交给 AI，它会自然简短地回应；不想接话时会保持沉默；
2. **自己有所发现时**：空闲自主行动时默认闭嘴，普通移动、挖掘、整理背包都不会汇报；只有发现值得分享的东西（找到资源、发现危险/建筑/同伴、完成建造等）才会用简短短语说一句。

默认关闭了定时主动说话。自主行动仍会继续，只是不会一直讲话。

```json
"proactiveChat": false,
"proactiveIntervalSeconds": 300,
"autonomous": true,
"autonomousIntervalSeconds": 180
```

如果想让 AI 偶尔主动开口，可以把 `proactiveChat` 改成 `true`。

有玩家加入时不会再重复欢迎；只有第一次接入某个 API（或更换了 API/模型）时才会打招呼。

### 上下文记忆与清空

AI 会记住和你的对话上下文：

- 死亡重生不会清空对话，会保留死亡前的聊天和工具行动记录继续之前的话题；
- 默认会把最近的聊天对话保存到 `config/aiplayer/memory.json`，**退出存档、重启游戏或服务器后仍能接着聊**（工具调用记录不会写入文件，避免污染后续对话）；
- 想让它忘记之前聊过的内容，随时执行：

```
/ai memory          查看当前记住了多少条消息、保存在哪里
/ai memory clear    清空 AI 的上下文记忆（同时删除 memory.json）
/ai forget          同上，清空记忆的快捷命令
```

如果不想跨重启保存，可以把 `config/aiplayer.json` 里的 `"memoryEnabled"` 改成 `false`（本次运行期间仍会记得）。

### Token 用量、缓存命中与费用（F3 / 指令）

Eidolon 会累计统计 AI 每次调用模型 API 的 Token 用量与估算费用：

- **F3 调试界面**：按 F3 后，左侧调试信息末尾会以**绿色**显示两行：
  - `Eidolon Token: 输入 ... | 缓存命中 ... (命中率) | 输出 ... | 总计 ... | 请求 ... 次`
  - `Eidolon 费用: ¥0.0123 CNY · 模型 ...`（币种随游戏语言或手动设置）
  - 如果 API 地址指向**本地部署的模型**（`localhost`、`127.0.0.1`、`::1`、局域网/私有网段如 `192.168.*`、`10.*`、`172.16~31.*`、`*.local` 或单标签主机名如 `ollama`），F3 上**不会显示**这两行。
- **指令查询**：
  - `/ai usage`（或 `/ai cost`）：查看累计请求次数、输入/输出/总 Token、缓存命中 Token 与命中率、缓存未命中 Token、估算费用、最近一次调用、价格来源以及自定义价格方法；
  - `/ai usage reset`：清空累计统计；
  - `/ai currency`：查看当前费用显示币种；`/ai currency auto|cny|usd` 切换币种（`auto` 为默认：游戏语言是中文时显示人民币 `¥`，其他语言显示美元 `$`）。
- **缓存命中计费**：同时支持 DeepSeek 的 `prompt_cache_hit_tokens` / `prompt_cache_miss_tokens` 和 OpenAI 风格的 `prompt_tokens_details.cached_tokens`。缓存命中的输入 Token 按更低的缓存价计费，未命中的输入按正常输入价计费，输出按输出价计费；如果服务商没有返回缓存命中字段，则输入全部按未命中价计费。
- **内置模型价格表**（美元 / 每百万 Token）：
  - DeepSeek（`deepseek-chat` / `deepseek-reasoner` / `deepseek-flash` 等 `deepseek*` 模型）：缓存命中 $0.028，缓存未命中 $0.28，输出 $0.42；
  - OpenAI：`gpt-4o`（$1.25 / $2.50 / $10.00）、`gpt-4o-mini`（$0.075 / $0.15 / $0.60）、`gpt-4.1`（$0.50 / $2.00 / $8.00）、`gpt-4.1-mini`（$0.10 / $0.40 / $1.60）、`gpt-4.1-nano`（$0.025 / $0.10 / $0.40）、`gpt-5`（$0.125 / $1.25 / $10.00）、`gpt-5-mini`（$0.025 / $0.25 / $2.00）、`gpt-5-nano`（$0.005 / $0.05 / $0.40）、`o3`、`o3-mini`、`o4-mini`、`o1`、`o1-mini`；
  - Anthropic Claude（通过兼容网关）：Sonnet（$0.30 / $3.00 / $15.00）、Opus（$1.50 / $15.00 / $75.00）、Haiku（$0.08 / $0.80 / $4.00）。
  - 以上顺序为“缓存命中输入 / 缓存未命中输入 / 输出”。模型名未收录时费用按 0 计，可以在 `config/aiplayer/api.txt` 里自定义价格。
- **自定义价格与汇率**（`api.txt`，也对应 `aiplayer.json` 的同名字段）：
  - `price_cache_hit=`、`price_cache_miss=`、`price_output=`：美元 / 每百万 Token；任一项留空或 `-1` 则使用内置模型价格表；三项都填则会整体覆盖内置价格；
  - `usd_to_cny=`：美元兑人民币汇率（默认 `7.2`），只影响人民币显示换算，不改变实际计费；
  - `currency=`：`auto`（默认，按游戏语言）、`cny`、`usd`。
- **持久化**：累计统计保存在 `config/aiplayer/usage.json`，退出存档或重启后仍会保留，直到执行 `/ai usage reset`。

### 玩家发言标签与称呼

AI 收到的玩家消息都会带上玩家名字标签（例如 `[玩家 Steve 对你说]`），并且能在攻击事件里认出同一个玩家。提示词会引导它把正在对话的玩家当作面前的人、用“你”来称呼，不要用第三人称自说自话、不要播报自己的行动总结或下一步计划、聊天时不要主动报坐标数字；这些是提示词引导，不是程序硬编码的过滤。AI 什么时候说话由它在游玩中自然决定，不会在工具调用达到上限后强制要求它总结发言。

### 第一次接入才打招呼

模组会记录当前 API 的指纹（地址 + 模型 + 密钥的哈希，不保存密钥本身）。同一个 API 重启、死亡重生都不会重复打招呼；换了密钥、模型或接口后才会重新打招呼。

### 群聊里自动接话

默认 `listenToAllChat=true`，玩家说的话都会交给 AI 判断（两次之间至少隔 3 秒）：

- 叫名字/`@ai`/单独说 `AI`：一定发给 AI；
- 普通聊天或语音识别文字：都会发给 AI，由它判断要不要接；
- AI 自己也会判断要不要接，不想插话时只输出 `[SILENT]`，回复保持简短。

```json
"listenToAllChat": true,
"groupChatChance": 1.0,
"groupChatCooldownSeconds": 3,
"alwaysRespond": false
```

把 `alwaysRespond` 设为 `true` 会让它对每条聊天都强制回复（不建议，容易话密）。

### 被攻击时自己决定（默认允许回击）

**PvP 默认开启（`allowPvp=true`）**：被玩家或生物攻击时，AI 会收到攻击者名字、伤害数值、生命值、距离和 PvP 设置。**是否回手、怎么回手由 AI 模型结合实际场景自己决定，程序不写死反应**：

- 如果对方只是打闹、开玩笑或轻轻碰一下：可以判断不回手、只口头提醒或轻点回应；
- 如果对方持续攻击或威胁生命：可以用合适的工具（空手、剑、斧等，先用 `select_item` 选择）果断回击或追击（`attack_nearest` 可指定 `target` 攻击者）；
- 血量太低时后退、吃东西、拉开距离；
- 警告或呼救，或者继续做自己的事。

可以随时用命令关闭/开启 PvP：

```
/ai pvp           查看当前状态
/ai pvp off       关闭 PvP：不主动攻击玩家，被玩家攻击时只后退/警告/呼救
/ai pvp on        重新允许回击玩家（默认）
```

对应配置：

```json
"allowPvp": true
```

没有配置 API 时使用内置判断：血少逃跑，否则会还击（`allowPvp=false` 时被玩家攻击只后退）。

### 游戏模式（独立设置，不跟随玩家）

AI 的游戏模式由它自己单独决定，**玩家切换生存/创造等模式时，AI 不会跟着切换**。

- 默认 `gameMode=survival`（生存模式）；
- 只有创造模式允许飞行，只有 AI 本人处于创造模式时才能接收 `/give`；
- 生存、冒险模式下 AI 只能靠自己采集、拾取和合成获得物品；
- 可以手动指定 AI 的模式：

```
/ai gamemode creative
/ai gamemode survival
/ai gamemode adventure
/ai gamemode spectator
```

> 把 AI 设为创造模式需要附近有玩家正处于创造模式（防止在生存存档里凭空获取物品）；设置完成后它不会因为玩家切回生存而自动改变。

### AI 使用指令

存档**开启作弊**时，AI 可以通过 `run_command` 工具执行传送等指令：

- 可以用：`/tp`、`/teleport`、查询坐标、设置时间/天气等；
- 不能用：`/give`、`/item`、`/loot`、`/setblock`、`/fill`、`/summon`、`/gamemode`、`/effect` 等直接获得物品或破坏平衡的命令；
- `/execute`、`/function` 等可以绕过限制的命令也会被拦截；
- **关闭作弊后，AI 完全不能使用指令**，工具会直接返回错误。

### 读取附近可见方块

AI 可以调用 `scan_surface` 工具真实读取自己周围已加载区块的方块数据。规则是：

- AI 只能读取与它处在**同一片连通通透空间**里的、直接接触这片空间的**最外层方块表面**；
- 这里的“通透空间”不写死只有空气或水：凡是不会完全遮挡视线、也没有碰撞体积的开放空间都算（空气、水、熔岩，以及模组添加的其他透明流体/空间都会按同一规则处理）；玻璃、树叶和普通地形会被当成表面方块，不会穿过去读取后面的东西；
- 从 AI 所在位置向外连通查找这片空间，记录贴着它的方块：站在地面时是周围的草地、树木、建筑、水面；在水里时是河床、岸边和水下方块；在山洞里时是洞壁；
- 被实体方块完全隔开的封闭地下（封闭矿洞、埋藏的矿等）**不读取**；
- 返回最常见的 8 种方块的数量和最近坐标（紧凑格式 `名称×数量@x,y,z`），AI 可以直接用这些坐标去挖掘或移动；输出经过压缩，减少每次调用消耗的 Tokens；
- 默认半径 **12 格**（合理、不会太大），可在三个地方修改，范围 4~24：
  - 游戏里：`/ai scanradius 12`
  - `config/aiplayer.json`：`"scanRadius": 12`
  - `config/aiplayer/api.txt`：`scan_radius=12`
- 全部在服务端直接读取，不需要模型有视觉能力，也不要求客户端渲染画面。

AI 空闲自主行动时会主动在周围走动探索，遇到挡路的墙或障碍会尝试上台阶或绕开，不会一直朝障碍物硬走。掉进水里时身体会自动上浮到水面换气，不会沉底溺水。

掉落物拾取使用与原版普通玩家相同的判定：每个 tick 检查玩家碰撞箱周围（横向 1 格、纵向上下 0.5 格）内的掉落物并自动吸入背包，经验球每个 tick 吸取一个。

### 采集、合成与建造

AI 有完整的生存采集与建造能力，并且全部使用**真实背包物品**，不会凭空生成东西：

- **破坏方块**：`mine_block {x, y, z}`，会走近、选择背包里合适的工具并按硬度等待破坏；掉落物会像普通玩家一样在身边自动拾取（包括经验球和箭）。
- **合成**：`list_craftable` 查看当前背包材料能合成的真实原版配方；`craft {item, count}` 消耗背包里的材料合成物品。材料不足会失败；3×3 配方（镐、斧、锹、剑、熔炉等）需要附近 5 格内有工作台 `crafting_table`，可以先合成工作台再用 `place_block` 放下；2×2 配方可随时合成。支持木板、木棍、工作台、木/石工具、火把、箱子、熔炉等原版配方。
- **放置方块**：`place_block {x, y, z, face}`，从快捷栏选择方块放置到指定位置。
- **自主规划**：空闲自主行动时，AI 会自己决定采集、合成工具、放置方块建造等下一步行动；获得原木后可以自己合成木板、木棍、工作台、工具并继续升级。

### 生存机制

AI 和普通玩家一样会受到生存规则限制，而且会收到明确的伤害类型提示并主动自救：

- **水下呼吸**：潜水时氧气会逐渐消耗（`/ai status` 可以看到“氧气”和“水下”），氧气不足时会收到系统提醒，耗尽后会溺水受伤；掉进水里身体会自动上浮换气，同时 AI 会收到“水下窒息（溺水）”的明确说明并被要求游上岸；
- **火焰与岩浆**：着火、踩进岩浆、岩浆块或营火会受伤；系统会告诉 AI 是火焰、岩浆还是营火伤害，并提示远离或进水灭火；
- **方块伤害**：仙人掌、甜浆果丛、石笋、方块窒息、挤压、干涸等会正常造成伤害，并附带对应伤害类型的处理建议；
- **饥饿与恢复**：会消耗饱食度，可以吃东西恢复，会自然回血，长期饥饿会掉血；饥饿伤害会提醒 AI 立刻吃东西；
- **细雪**：在细雪里会逐渐冻结并受到冰冻伤害，会提醒离开细雪或靠近热源；
- **药水效果**：增益/减益效果会正常计时和生效；
- **坠落伤害**、**着火熄灭**、**世界边界与虚空**等原版机制也会正常工作。

所有环境伤害都会以 `[系统事件]` 的形式告诉 AI 具体是什么类型的伤害、本次掉了多少血、当前生命和（必要时）氧气，并附上对应的自救建议；AI 不需要玩家提醒就会自行处理。

### 与玩法模组兼容

装其他玩法优化模组（例如连锁挖掘、砍树、更多配方、新方块/生物等）时，AI 使用的是真实的 `ServerPlayer` 和原版服务端交互入口：

- 模组的方块、物品和配方会自动出现在 `scan_surface`、`list_craftable`、`craft`、`place_block`、`use_item` 等工具中，可以直接使用；
- 通过服务端方块破坏事件触发的连锁挖掘、砍树类模组会自动生效（AI 挖掘时使用正常的原版破坏入口，不会潜行）；
- 由服务端方块使用/右键事件触发的模组效果也会自动生效；
- **限制**：需要客户端按键发送专用网络包触发的模组功能（例如按住 `~` 键触发的连锁挖掘）无法由 AI 自动按下该键；如果模组提供命令、附魔或物品触发方式，AI 可以使用对应方式。

---

## 五、TTS 语音

AI 说话时会自动生成语音。**TTS 语音 API 独立设置，不再和模型 API 共用 `api_key` / `api_base`**：

- 在 `api.txt` 填了 `tts_api_key` → 走独立 TTS API（默认按 DeepSeek 原生 `/tools/tts` 协议，返回 WAV；也可以改成 OpenAI 兼容 `/audio/speech`）；
- `tts_api_key` 留空 → 使用默认的 **Microsoft Edge Neural TTS**（免费、不需要 Key）；
- TTS API 调用失败时，会自动临时改用 Edge TTS。

两条通道都是云端合成：

- 不需要独立显卡，服务端/客户端 CPU 占用都很低；
- 支持中文和英文；
- 客户端用纯 Java 解码播放，不需要本地模型或 GPU。

### 1. TTS API 配置

在 `api.txt` 里设置（全部留空就是默认 Edge TTS）：

```ini
tts_api_key=你的 TTS API Key
tts_api_base=
tts_api_style=auto
tts_model=tts-1
tts_voice=
tts_provider=auto
```

- `tts_api_key` 留空 = 默认使用 Edge TTS；
- 填了 `tts_api_key`、`tts_api_base` 留空时，默认地址是 `https://api.deepseek.com/v1`，自动调用 DeepSeek 原生 `/v1/tools/tts`；
- 想用 OpenAI 兼容语音（`/audio/speech`）：把 `tts_api_base` 改成 `https://api.openai.com/v1`（或设 `tts_api_style=openai`，默认地址会自动用 OpenAI）；
- `tts_api_style`：`auto`（默认，按地址自动识别）、`deepseek`、`openai`；
- `tts_model` 只在 OpenAI 风格接口使用，默认 `tts-1`；
- `tts_voice` 留空 = 按皮肤性别自动选择；
- `tts_provider`：`auto`（默认）、`api`（优先 API）、`edge`（强制只用 Edge TTS）；
- Edge TTS 会按正确协议解析音频数据，不会把协议头混入 MP3。Edge 的普通英文音色（如 `en-US-AndrewNeural`）本身不能合成中文，用英文音色朗读中文时会自动改用同一音色的多语言版本（例如 `en-US-AndrewNeural` → `en-US-AndrewMultilingualNeural`，保留英文音色特点并支持中文；`Ava`/`Brian`/`Emma` 同理，其他英文音色会使用同性别的多语言英文音色）；中文音色朗读英文可直接正常合成，无需切换；
- API 失败或返回不支持时，模组会记一条日志并临时改用 Edge TTS，不会每句话都卡住。

DeepSeek 原生 TTS 支持普通话、粤语、英语、日语、韩语等多种语言，自动按文本识别语种；不支持调节语速，所以走 DeepSeek TTS 时 `ttsRate` 不生效。

### 2. 默认音色

**DeepSeek TTS**（`/tools/tts`，按皮肤模型）：

| 皮肤模型 | 默认音色 | 说明 |
| --- | --- | --- |
| Steve / classic | `tide` | 暗潮，男声 |
| Alex / slim | `stella` | 海星，女声 |

DeepSeek TTS 只有这两个音色：`stella`、`tide`。

**OpenAI 兼容 API**（按皮肤模型）：

| 皮肤模型 | 默认音色 |
| --- | --- |
| Steve / classic | `onyx`（男声） |
| Alex / slim | `nova`（女声） |

常见 OpenAI 风格音色：`alloy`、`ash`、`ballad`、`coral`、`echo`、`fable`、`marin`、`nova`、`onyx`、`sage`、`shimmer`、`verse`、`cedar`（具体支持情况取决于你的 TTS 服务商）。

**Edge TTS**（按皮肤模型 + 文本语言）：

| 皮肤模型 | 中文 | English |
| --- | --- | --- |
| Steve / classic | `zh-CN-YunyangNeural`（沉稳男声） | `en-US-BrianNeural` |
| Alex / slim | `zh-CN-XiaoxiaoNeural`（年轻女声） | `en-US-AvaNeural` |

没有放皮肤时使用 `config/aiplayer.json` 的 `skinModel`，默认 `slim`（女声）；想要默认男声就改成 `"classic"`。

### 3. 音色命令

```
/ai voice                       查看当前通道和音色
/ai voice list                  查看可选音色
/ai voice set tide              DeepSeek 音色：tide（男）/ stella（女）
/ai voice set alloy             OpenAI 风格 API 音色（不带 Neural）
/ai voice set zh-CN-XiaoyiNeural   Edge 音色（带 Neural）
/ai voice auto                  恢复自动：Steve 男声 / Alex 女声
/ai voice provider auto         有 API 优先 API，否则 Edge（默认）
/ai voice provider api          优先 API TTS
/ai voice provider edge         强制只用 Edge TTS
/ai voice off                   关闭 TTS
/ai voice on                    开启 TTS
/ai voice test                  试听
```

`set` 会根据音色名自动识别通道：带 `Neural`（或形如 `zh-CN-xxx`）的是 Edge 音色；`stella` / `tide` 是 DeepSeek TTS 音色；其余当作 OpenAI 风格 API 音色（例如 `onyx`、`nova`、`alloy`）。音色修改在下一条消息生效。

### 4. 配置

```json
"ttsEnabled": true,
"ttsProvider": "auto",
"ttsApiBaseUrl": "",
"ttsApiStyle": "auto",
"ttsModel": "tts-1",
"ttsApiVoice": "",
"ttsApiMaleVoice": "onyx",
"ttsApiFemaleVoice": "nova",
"ttsVoice": "",
"ttsMaleVoiceZh": "zh-CN-YunyangNeural",
"ttsFemaleVoiceZh": "zh-CN-XiaoxiaoNeural",
"ttsMaleVoiceEn": "en-US-BrianNeural",
"ttsFemaleVoiceEn": "en-US-AvaNeural",
"ttsRate": 0,
"ttsVolume": 0
```

`ttsRate` / `ttsVolume` 范围是 `-50` 到 `100`。API 密钥只保存在 `api.txt` 或环境变量里，不会写入 `aiplayer.json`。

> 语音文本会发送到你所配置的 TTS API 或 Microsoft Edge 在线 TTS 服务；需要联网。服务端只负责合成，真正播放需要客户端也安装 Eidolon。

---

## 六、语音识别（语音输入）

装了这个模组并且有可用的语音识别 API 时，客户端会监听麦克风：开始说话后停顿约 0.7 秒，就会把刚才说的话识别成文字，以你的玩家身份发到聊天栏（显示为 `<你的名字> 文字`），并像普通聊天一样发给 AI。

### 1. 需要的 API

语音识别使用独立 API（OpenAI 兼容的 `/audio/transcriptions`，例如 OpenAI Whisper），**不再复用模型 API**：

- `stt_api_key` 留空 → 默认不开启语音识别，也不会打开麦克风；
- 填了 `stt_api_key` → 启用语音识别；`stt_api_base` 留空时默认 `https://api.openai.com/v1`（其他服务如 Groq、本地 Whisper 请填地址）；

```ini
stt_api_key=你的识别 API Key
stt_api_base=https://api.openai.com/v1
stt_model=whisper-1
stt_language=
```

- `stt_api_key` 留空 = 默认不开启；**没有可用的语音识别 API 时，语音识别默认关闭，不会打开麦克风。**
- `stt_api_base` 留空 = 默认 `https://api.openai.com/v1`；服务商不同就填对应地址；
- `stt_model` 默认 `whisper-1`；
- `stt_language` 可选：`zh`、`en` 等，留空自动识别。

填好后执行 `/ai reload`，`/ai setup` 会显示语音识别是否已开启。

### 2. 按键与静音

- 默认按 **M** 切换静音 / 取消静音：
  - 静音时聊天栏显示红色字：**您已静音**
  - 取消静音时显示绿色字：已取消静音
- 按键可以在游戏里修改：**选项 → 控制 → 按键绑定**，找到“语音识别：静音 / 取消静音”（英文界面为 “Mute / unmute voice input”）。
- 静音只影响你的麦克风输入，不影响 AI 说话或聊天。

### 3. TTS 播放时自动闭麦与打断

- AI 正在播放 TTS 语音时，麦克风输入会被自动屏蔽（不会把 AI 自己的声音再识别一遍），这个自动屏蔽**不会**在聊天栏显示“您已静音”。
- 这时如果你对着麦克风说话并持续约 0.25 秒，会首先**中断当前 TTS 播放**，然后立即恢复麦克风识别，把你刚才说的话识别并发送。
- 多段 TTS 语音播放时，新的一段会自动停止上一段。

### 4. 配置

```json
"sttEnabled": true,
"sttApiBaseUrl": "",
"sttModel": "whisper-1",
"sttLanguage": ""
```

`sttEnabled=false` 可彻底关闭语音识别。STT API 密钥只保存在 `api.txt` 或环境变量里。

---

## 七、API 配置

`config/aiplayer/api.txt` 默认内容：

```ini
api_key=
api_base=https://api.deepseek.com/v1
model=deepseek-chat
player_name=
reasoning_effort=
scan_radius=
currency=
usd_to_cny=
price_cache_hit=
price_cache_miss=
price_output=

# TTS 语音（可选）
tts_api_key=
tts_api_base=
tts_api_style=auto
tts_model=tts-1
tts_voice=
tts_provider=auto

# 语音识别（可选）
stt_api_key=
stt_api_base=
stt_model=whisper-1
stt_language=
```

- `reasoning_effort` 控制思考强度：**留空 = 默认无（关闭思考）**（使用 DeepSeek 时会显式发送 `reasoning_effort=none`，避免默认以 high 强度思考拖慢回复；其他 API 默认不发送该参数以免报错）；也可以手动填 `none`、`low`、`medium`、`high`、`max` 等，或在游戏里用 `/ai thinking <值>` 切换；
- `scan_radius` 控制 AI 读取附近可见方块的范围（4~24 格，默认 12）；留空则使用 `aiplayer.json` 的 `scanRadius`，也可以在游戏里用 `/ai scanradius <4-24>` 修改；
- `currency` 控制费用显示币种：留空/auto = 按游戏语言（中文 → CNY，其他 → USD），也可填 `cny` / `usd`；`usd_to_cny` 默认 `7.2`；`price_cache_hit` / `price_cache_miss` / `price_output` 为可选的模型单价（美元/百万 Token，留空使用内置模型价格表）；
- `tts_api_key` 留空 = 默认使用 Edge TTS，不需要 Key；
- 填了 `tts_api_key` 且 `tts_api_base` 留空 = 默认 `https://api.deepseek.com/v1`，走 DeepSeek 原生 `/v1/tools/tts`（`stella` 女声 / `tide` 男声）；
- 填了其他 `tts_api_base` = 按 OpenAI 兼容 `/audio/speech` 处理，也可以用 `tts_api_style` 强制 `deepseek` 或 `openai`；
- TTS API 失败或返回不支持时会自动改用 Edge TTS；
- `stt_api_key` 留空 = 语音识别默认关闭；填了则启用独立 STT API（`stt_api_base` 留空默认 `https://api.openai.com/v1`）。

### DeepSeek

```ini
api_key=sk-...
api_base=https://api.deepseek.com/v1
model=deepseek-chat
```

### OpenAI

```ini
api_key=sk-...
api_base=https://api.openai.com/v1
model=gpt-4o
```

### 本地 Ollama

```ini
api_key=ollama
api_base=http://127.0.0.1:11434/v1
model=qwen2.5:14b
```

### 本地 LM Studio

```ini
api_key=lm-studio
api_base=http://127.0.0.1:1234/v1
model=你的模型名
```

> 模型需要支持 OpenAI 风格的 `tools` / `tool_calls`，否则 AI 只能聊天、不能行动。

API Key 只保存在 `api.txt` 或环境变量里，不会写入 `aiplayer.json`。

---

## 八、常用命令

| 命令 | 作用 |
| --- | --- |
| `/ai ask <消息>` | 对 AI 说话 |
| `/ai name <名字>` | 修改 AI 玩家名 |
| `/ai gamemode <模式>` | 单独设置 AI 游戏模式（survival/creative/adventure/spectator）；不跟随玩家切换 |
| `/ai pvp on\|off` | 允许 / 禁止 AI 回击玩家（默认允许；不带参数查看状态） |
| `/ai memory` | 查看 AI 的上下文记忆状态与保存位置 |
| `/ai memory clear` | 清空 AI 的上下文记忆（`/ai forget` 同效） |
| `/ai thinking` | 查看当前思考强度（默认无 / 关闭思考） |
| `/ai thinking <none\|low\|medium\|high\|max\|auto>` | 修改思考强度（`none` 为关闭思考） |
| `/ai scanradius [4-24]` | 查看 / 修改 AI 读取附近可见方块的半径（默认 12 格） |
| `/ai usage`（`/ai cost`） | 查看累计 Token 用量、缓存命中率与估算费用 |
| `/ai usage reset` | 重置 Token 用量与费用统计 |
| `/ai currency [auto\|cny\|usd]` | 查看 / 切换费用显示币种（默认随游戏语言） |
| `/ai voice` | 查看 TTS 音色和状态 |
| `/ai voice list` | 查看可选音色 |
| `/ai voice set <音色>` | 指定音色 |
| `/ai voice auto` | 按皮肤/语言自动选择音色 |
| `/ai voice provider <auto\|api\|edge>` | 选择 TTS 通道：自动 / 优先 API / 只用 Edge |
| `/ai voice on\|off` | 开关 TTS |
| `/ai voice test` | 试听 |
| `/ai status` | 查看坐标、生命、背包、当前动作 |
| `/ai skin list` | 查看所有皮肤 |
| `/ai skin set <名字>` | 切换皮肤 |
| `/ai skin` | 查看当前皮肤和下载地址 |
| `/ai setup` | 查看 API 配置文件位置 |
| `/ai reload` | 重载配置并让 AI 重新加入 |
| `/ai follow <玩家>` | 跟随玩家 |
| `/ai come` | 走到你身边 |
| `/ai stop` | 停止当前动作 |
| `/ai spawn [名字]` | 手动召唤 AI（管理员） |
| `/ai despawn` | 让 AI 下线（管理员） |
| `/ai say <消息>` | 让 AI 原样说一句（管理员） |
| `/ai help` | 命令帮助 |

AI 每次加入或重生时背包都是空的（`clearInventoryOnJoin=true`）。没有 `/ai clearbag` 了。

在生存、冒险、极限模式下：

- AI 不能通过 `/ai gamemode creative` 切创造，除非附近的玩家本人就在创造模式；
- `/give` 给 AI 物品会被拦截；
- 它只能通过自己采集/拾取获得物品。

创造模式（玩家本人也在创造）下才允许用 `/give` 给它方块搭建筑。

---

## 九、和 AI 聊天

默认设置下，聊天框里所有玩家的话都会发给 AI，它会自己判断要不要接：

- 叫它的名字、`@ai`、说 `AI`：视为对它说，通常会回复；
- 其他群聊：它可以自然接话，也可以只输出 `[SILENT]` 保持安静。

也可以随时用 `/ai ask ...` 直接对它说。

回复显示为：

```
<Nova> 你好，我在这里。
```

> 由于 Minecraft 1.21 的聊天签名限制，它使用服务器系统消息的外观，不是签名玩家聊天；视觉上一样。

---

## 十、高级配置（可跳过）

`config/aiplayer.json` 常用项：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `autoSpawn` | `true` | 启动后自动加入 |
| `clearInventoryOnJoin` | `true` | 每次加入/重生清空背包 |
| `listenToAllChat` | `true` | 群聊是否发给 AI 判断 |
| `groupChatChance` | `1.0` | 非点名群聊被转给 AI 的概率 |
| `groupChatCooldownSeconds` | `3` | 两次群聊接话的最短间隔（秒） |
| `autonomous` | `true` | 空闲时是否自主行动 |
| `continuousAutonomous` | `true` | 是否由 AI 模型持续控制身体（空闲几秒后继续决策下一步） |
| `autonomousIdleSeconds` | `3` | 持续控制时两轮自主决策之间的空闲秒数 |
| `autonomousIntervalSeconds` | `180` | `continuousAutonomous=false` 时自主行动间隔（秒） |
| `scanRadius` | `12` | AI 读取附近可见方块的半径（格，4~24；也可用 `api.txt` 的 `scan_radius` 或 `/ai scanradius`） |
| `currency` | `auto` | 费用显示币种：`auto`（按游戏语言）/ `cny` / `usd` |
| `usdToCny` | `7.2` | 美元兑人民币显示汇率 |
| `priceCacheHitPerMillion` | `-1` | 自定义缓存命中输入单价（美元/百万 Token）；`-1` = 使用内置模型价格表 |
| `priceCacheMissPerMillion` | `-1` | 自定义未命中输入单价（美元/百万 Token）；`-1` = 使用内置价格表 |
| `priceOutputPerMillion` | `-1` | 自定义输出单价（美元/百万 Token）；`-1` = 使用内置价格表 |
| `proactiveChat` | `false` | 是否定时主动说话（默认关闭，只在玩家说话后或有发现时说话） |
| `proactiveIntervalSeconds` | `300` | 主动说话间隔（秒） |
| `alwaysRespond` | `false` | 是否强制回复每条聊天 |
| `allowPvp` | `true` | 是否允许回击玩家（可用 `/ai pvp off` 关闭） |
| `gameMode` | `survival` | AI 自己的游戏模式（独立设置，不随玩家切换） |
| `memoryEnabled` | `true` | 是否把对话上下文保存到 `config/aiplayer/memory.json`（跨重启保留） |
| `playerName` | `AI` | 玩家名；`/ai name` 会自动写入 |
| `model` | `deepseek-chat` | API 模型名，与玩家名无关 |
| `selectedSkin` | 空 | 当前皮肤，由 `/ai skin set` 写入 |
| `skinHost` | `127.0.0.1` | 皮肤地址；联机改成服务器 IP |
| `skinModel` | `slim` | 默认皮肤模型 |
| `useWorldSpawn` | `true` | 在世界出生点加入 |
| `spawnX/Y/Z` | `0/64/0` | 固定加入坐标 |
| `maxToolRounds` | `6` | 一次对话最多连续行动轮数 |
| `ttsEnabled` | `true` | 是否启用 TTS |
| `ttsProvider` | `auto` | TTS 通道：`auto` / `api` / `edge` |
| `ttsApiBaseUrl` | 空 | 独立的 TTS API 地址；空 = 默认 DeepSeek TTS 地址（OpenAI 风格时默认 OpenAI） |
| `ttsApiStyle` | `auto` | API 协议：`auto` / `deepseek` / `openai` |
| `ttsModel` | `tts-1` | OpenAI 风格 API TTS 模型 |
| `ttsApiVoice` | 空 | API 固定音色；空为按皮肤性别自动 |
| `ttsApiMaleVoice` | `onyx` | API 男声音色 |
| `ttsApiFemaleVoice` | `nova` | API 女声音色 |
| `ttsVoice` | 空 | Edge 固定音色；空为按皮肤/语言自动 |
| `ttsRate` | `0` | 语速，`-50` 到 `100` |
| `ttsVolume` | `0` | 音量，`-50` 到 `100` |
| `sttEnabled` | `true` | 语音识别总开关（无可用 API 时仍关闭） |
| `sttApiBaseUrl` | 空 | 独立的 STT API 地址；空 = 默认 `https://api.openai.com/v1` |
| `sttModel` | `whisper-1` | 语音识别模型 |
| `sttLanguage` | 空 | 识别语言提示（`zh`/`en` 等），空为自动 |
| `logPrompts` | `false` | 日志里打印工具调用（排查用） |

---

## 十一、已知限制

- AI 使用服务端假连接 + 真实 `ServerPlayer`，部分反作弊/权限插件可能识别为假玩家。
- 没有 A* 寻路，复杂地形会卡住；不会开船、传送门、鞘翅。
- 挖掘按硬度等待后调用服务端破坏，不精确模拟工具耐久/附魔。
- 聊天不是签名聊天。
- 当前只支持一名 AI 玩家。
- 模型可能说错话或做出无效操作；建议先在测试存档里试。
- 主动说话、自主行动和 TTS 会消耗 API/网络；可以调大间隔或关闭对应功能。
- 自定义皮肤和 TTS 播放都需要客户端安装模组；原版客户端只能看到默认皮肤、听不到语音。
- TTS 和语音识别的 API 都与模型 API 独立设置：TTS 未填 `tts_api_key` 时默认用 Microsoft Edge 在线语音；语音识别未填 `stt_api_key` 时默认关闭。两者都需要联网。
- 语音识别需要客户端有可用麦克风，并且有可用的 `/audio/transcriptions` API；识别出的文字会作为你的聊天消息显示并发送给 AI。
- 客户端和服务端必须安装同一个版本的 Eidolon，语音输入与 TTS 打断才能正常工作。
- 玩法模组中依赖客户端按键/专用网络包触发的功能（如按住 `~` 的连锁挖掘）无法由 AI 自动触发；基于服务端方块事件或模组命令的功能可以正常使用。
- Token 用量来自 API 响应里的 `usage` 字段；服务商不返回 `usage` 时无法统计。费用是按内置价格表或自定义单价做的**估算**，请以服务商账单为准；价格变动时可在 `api.txt` 用 `price_cache_hit` / `price_cache_miss` / `price_output` 覆盖。
- `/give` 已拦截；其他管理类命令（如 `/item`）仍受原版权限控制，严格环境请限制管理员权限。

---

## 十二、从源码构建

需要 JDK 21+：

```powershell
.\gradlew.bat build
```

产物：

```
build/libs/eidolon-1.14.1.jar
```

---

## 十三、许可与署名

MIT License。

### 署名

- 作者：**The13olter**（项目发起人：提出需求、测试、问题反馈与发布）
- Assisted by：**DeepSeek-V4.1-Flash 1214**（AI，通过 Claude Desktop 接入 DeepSeek API，负责代码与文档的生成、修改和整理）

### 开发说明与免责声明

- 本项目由不具备编程背景的 The13olter 提出需求、测试并反馈问题，**代码与文档由 AI（DeepSeek-V4.1-Flash 1214，通过 Claude Desktop 接入 DeepSeek API）生成、修改和整理**，仅用于学习与开源分享；
- 发布者未对代码进行独立的专业编程审查，**不保证代码完全正确、安全或适用于所有环境**；代码按 MIT License “AS IS（按现状提供）” 条款提供，不附带任何明示或暗示的担保，使用、修改或分发时请自行评估风险；
- 游戏内的 AI 玩家由使用者自行配置的大语言模型 API 驱动，模型选择、API 密钥和产生的费用由使用者自行负责；
- 第三方组件：tts-edge-java（MIT）、Java-WebSocket（MIT）、fastjson（Apache 2.0）、commons-lang3/commons-text（Apache 2.0）、JLayer（LGPL）；本项目未复制 CustomSkinLoader（GPLv3）的代码，皮肤兼容补丁为独立实现的逻辑。

