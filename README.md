# Kewen Arena

**Minecraft 1.20.1 · Forge 47.4.20 · Java 17 · 版本 2.0.0**

Kewen Arena 是为 TaCZ 乱斗专服开发的对战模组。想和队友配合，就在战备室选好枪械和配件，打到 50 分；想试试随机装备，就进乱斗，一条命打到最后。

[下载模组](https://github.com/41kewen/Kewen-Arena/releases/tag/v2.0.0) · [出生点指令生成器](docs/MAP_HELPER.html) · [运维手册](docs/OPERATIONS.md) · [实测记录](docs/TESTING.md) · [源码](https://github.com/41kewen/Kewen-Arena/archive/refs/tags/v2.0.0.zip)

![团队竞技实机画面：红方 49 分，蓝方 6 分，按住 U 查看双方战绩](docs/screenshots/acc-49.png)

## 两种玩法

| | 团队竞技 · `tdm` | 乱斗 · `ffa` |
|---|---|---|
| 获胜条件 | 击杀一名敌人得 1 分，先到 50 分的队伍获胜 | 最后一名生还者获胜；超时仍有多人生还则平局 |
| 分队与出生 | 自动均分红蓝两队，每队一个出生点，关闭友伤 | 不分队，尽量分散到不同出生点 |
| 阵亡后 | 回本队出生点，重新发放配装 | 回大厅等下一局，退出重进也不能回场 |
| 装备 | 自选两把主武器、手枪及兼容配件 | 随机两把不同主武器、手枪或刀、随机配件和食物 |
| 计分 | 顶部实时比分，按住 **U** 查看击杀、死亡和 K/D | 不显示计分板 |

## 玩家快速上手

1. 每位玩家输入 `/ffa join` 加入队列。也可以右键大厅指南针，打开[选图菜单](docs/screenshots/acc-menu.png)并投票。
2. 打团队竞技前按 **J** 选择装备，点击「保存配装」。乱斗不需要提前选枪。
3. 一人输入 `/ffa start`，按指定地图或投票结果开局。想直接试一局，可从下面两条指令中选一条。

| 开局指令 | 使用场地 |
|---|---|
| `/ffa start tdm training` | 内置团队训练场，至少 2 人 |
| `/ffa start ffa cover` | 内置乱斗掩体场，可单人试枪 |

用 `/ffa status` 查看当前对局。比赛结束后仍在队列中，可以直接再开一局。输入 `/ffa leave` 退出队列，恢复原背包和游戏模式。

### 战备室

![战备室实机画面：左侧选择武器和配件槽，右侧搜索枪械](docs/screenshots/acc-full-saved.png)

按 **J** 或输入 `/ffa loadout` 打开。先选左侧武器栏，再按枪名、枪包 ID 或资源 ID 搜索。第一把主武器必选，第二把主武器不能与第一把相同；第二把主武器和手枪可以留空。

点击瞄具、枪口、握把、枪托或激光槽位，查看当前枪械的[兼容配件](docs/screenshots/acc-scope.png)。右键已装槽位可以卸下配件。大厅里保存的配装在下次团队开局时生效；局中保存则要等到下次重生，不会立刻换枪或补弹。

## 管理员：登记地图和出生点

需要 **OP 权限等级 2**。先在世界里建好场地，再登记出生点。`/addmap` 只记录位置和朝向，不导入建筑，也不生成围墙。使用服务器控制台时去掉开头的 `/`。

```text
/addmap tdm red <point> <x> <y> <z> [map]
/addmap tdm blue <point> <x> <y> <z> [map]
/addmap ffa spawn <point> <x> <y> <z> [map]
```

- `point` 是出生点名，`map` 是地图名。省略地图名时使用该模式的 `default`。不要输入尖括号或方括号。
- `x y z` 填玩家脚下的三个坐标，例如 `230 64 -25`，支持小数。整数坐标不会自动加 0.5。站在目标位置时也可填 `~ ~ ~`。
- 图名和点名区分大小写，限 1–24 个英文字母、数字、下划线、点或连字符，不能单独使用 `.` 或 `..`。同图、同类型、同名的点再次登记会更新原位置。
- 游戏内录点时，面向希望玩家出生时看向的方向。同一张图的点须在同一维度、不能同格，脚下有地面，头顶留足空间。

### 示例一：创建团队地图

以下示例使用默认地图名 `default`。把两组坐标换成你场地的实际坐标。

```text
/addmap tdm red red_base 230 64 -25
/addmap tdm blue blue_base 282 64 25
/mapadmin show tdm default
```

两队的点都登记好后，让至少两名玩家分别执行 `/ffa join`，再执行 `/ffa start tdm default`。如要另建一张图，在两条 `/addmap` 指令的坐标后加相同的地图名，例如 `yard`。

每队只需登记一个点。建议在周围留出 **3×3 的安全平地**，同队多人同时出生时可以错开站位。

### 示例二：创建乱斗地图或给旧图加点

```text
/addmap ffa spawn east 532 64 23 depot
/addmap ffa spawn west 492 64 -23 depot
/addmap ffa spawn mid 511.5 64 0.5 depot
/mapadmin show ffa depot
```

新图至少要有两个点才能开局。人数较多时建议每人预留一个点。上面的地图用 `/ffa start ffa depot` 开始。

给已有地图追加出生点时，沿用原图名，换一个新的点名。例如给内置 `flat` 增加一个中心点：

```text
/addmap ffa spawn middle 256.5 64 0.5 flat
```

![乱斗实机画面：随机配装，没有团队计分板](docs/screenshots/acc-ffa-aim.png)

### 地图维护

| 指令 | 用途 |
|---|---|
| `/mapadmin list` | 列出地图，包括尚未配齐出生点的地图 |
| `/mapadmin next ffa depot` | 指定下一局，再用 `/ffa start` 开始 |
| `/delspawn ffa spawn mid depot` | 只删除 `depot` 的 `mid` 点 |
| `/delspawn tdm red red_base` | 删除默认团队图的红方点，便于换名重建 |
| `/mapadmin delete ffa depot confirm` | 删除整张自建图的登记，不改世界方块 |
| `/ffa admin stop` | 结束当前对局，玩家回大厅，不停服 |
| `/ffa admin reload` | 无对局时重新读取配置、地图和枪包规则 |

正在对战的地图不能编辑。内置乱斗图 `flat`、`cover`、`cross` 可以追加和删除自建点，不能删除原始点。内置团队图 `training` 只读。

## 管理员：限制团队枪包

先用 `/gunpack list` 查看本服实际加载的包 ID。输入的是**包 ID，不是 ZIP 文件名**。以下命令按需使用，不必依次执行。

| 指令 | 效果 |
|---|---|
| `/gunpack disable rsws` | 禁用 `rsws` 的武器和配件 |
| `/gunpack enable rsws` | 重新允许 `rsws` |
| `/gunpack allowonly tacz sfms` | 仅允许这两个包，替换旧白名单 |
| `/gunpack reset confirm` | 清除团队限制，仍遵守全局黑名单 |

团队对局进行中不能改规则。服务器会在保存和发放时重新检查配装；禁用前已经打开的面板也不能保存被禁物品。规则至少要保留一把可用主武器，**不会改变乱斗随机池**。

## 安装与升级

> 本版用于已有的 **Kewen FFA Server 1.2.0 独立竞技服**，依赖原配置和大厅。核心会设置全局游戏规则、传送玩家并保护场地，请勿装到生存服。

已验证环境：Minecraft 1.20.1、Forge 47.4.20、Java 17、TaCZ 1.1.7-hotfix2、LR Tactical 0.4.1、FFA Client 1.3.1。发行包不包含第三方模组、枪包或世界存档。

1. 结束对局并正常停服，关闭待更新的客户端。备份 `mods/`、`config/`、`tacz/`、世界和玩家数据，备份放在 `mods/` 外。
2. **服务端**：用[服务端核心](https://github.com/41kewen/Kewen-Arena/releases/download/v2.0.0/kewen-ffa-server.jar)替换 `mods/kewen-ffa-server.jar`，不要同时保留两版核心。
3. **客户端**：向游戏目录的 `mods/` **新增**[战备室扩展](https://github.com/41kewen/Kewen-Arena/releases/download/v2.0.0/kewen-armory-client-2.0.0.jar)。两端都要保留原有的 `ffaclient-1.3.1.jar`，不要互换两端 JAR。
4. 需要手动开局时，确认 `config/kewen-ffa.json` 中有 `"autoStartEnabled": false`。缺少该字段会沿用旧默认值 `true`。
5. 启动后等待日志出现 `Kewen Arena 2.0.0 ready`，在无人在线时逐条执行以下控制台指令。

```text
ffa status
ffa admin selftest
ffa admin checkloadouts
```

应看到 `FFA_SELFTEST_PASS` 和 `FFA_LOADOUT_CHECK_PASS`。地图和团队枪包规则会写入 `config/kewen-arenas.json`，上一次保存的版本保留为 `.bak`。

没有安装新扩展的旧客户端仍可参赛，但只能看动作栏比分，不能打开战备室和详细战绩。如果需要回滚，正常停服后换回已备份的原核心，关闭客户端后移走新增扩展即可。具体脚本、版本校验与排障见[运维手册](docs/OPERATIONS.md)。

## 开发与验证

[源码包](https://github.com/41kewen/Kewen-Arena/archive/refs/tags/v2.0.0.zip)包含 Gradle 项目和测试。使用 JDK 17，将原版 `ffaclient-1.3.1.jar` 和 `tacz-1.20.1-1.1.7-hotfix2.jar` 放入源码根目录的 `libs/`，运行 `.\gradlew.bat clean build`（Linux：`sh ./gradlew clean build`）。两端产物位于 `build/libs/`。

本地隔离环境通过 39 项单元测试，另用 Forge 客户端完成了 [50:6 的团队对局](docs/screenshots/acc-victory.png)、[乱斗淘汰后重连](docs/screenshots/acc-reconnect.png)、枪包限制和重启回滚验证。测试范围及原有第三方枪包错误见[验收记录](docs/TESTING.md)。

[MIT License](LICENSE) · © 2026 kewen
