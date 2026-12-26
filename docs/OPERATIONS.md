# Kewen Arena 2.0.0｜乱斗服运维手册

目标环境：Minecraft 1.20.1、Forge 47.4.20、Java 17、TaCZ 1.1.7-hotfix2、FFA Client 1.3.1。本包从服主自己的 Kewen FFA Server 1.2.0 升级；不是给其他生存服通用的小游戏插件。**只登记已有地形，不会下载地图、复制建筑或粘贴蓝图。** 安装前看第 5 节。

仓库文档（HTML 下载后在本地打开）：[出生点指令生成器](MAP_HELPER.html) · [战备室](screenshots/acc-full-saved.png) · [详细计分板](screenshots/acc-49.png) · [乱斗实战](screenshots/acc-ffa-aim.png) · [验收和已知问题](TESTING.md)。

**升级前看一眼**：服务端停服后只替换 `server/kewen-ffa-server.jar`；客户端退出后只新增 `client/kewen-armory-client-2.0.0.jar`。两端均保留原来的 `ffaclient-1.3.1.jar`。如果要手动开局，请检查目标服 `config/kewen-ffa.json` 有 `"autoStartEnabled": false`，缺少该字段会按旧默认值自动开局。安装脚本会报告这个开关，但不会修改配置。

## 1. 上手：用坐标登记地图

指令关键字、模式、阵营与示例 ID 都用英文。`<x> <y> <z>` 是玩家**脚下位置**的三个数值，不是名字的一部分。尖括号和方括号只是说明，不要输入。控制台去掉开头的 `/`。

也可以在本地双击 `MAP_HELPER.html`，选择模式，填写点名和三项坐标。支持将整组数字直接粘贴到某一坐标栏。生成后逐条复制；只在游戏或控制台执行后才会保存到服务器。工具不联网，也不会对服务器直接做改动。

```text
/addmap tdm red <point> <x> <y> <z> [map]
/addmap tdm blue <point> <x> <y> <z> [map]
/addmap ffa spawn <point> <x> <y> <z> [map]
```

**团队竞技**：管理员（权限等级 2 及以上）添加一红一蓝。省略最后的地图 ID 就放入该模式的 `default`。下面是本地测过的坐标；请替换为你建好的场地坐标。

```text
/addmap tdm red red_base 230 64 -25
/addmap tdm blue blue_base 282 64 25
/mapadmin show tdm default
```

两名玩家先分别执行 `/ffa join`。然后执行 `/ffa start tdm default`。若还没建图，可直接用内置 `/ffa start tdm training`。

**另建一张团队图**：在坐标后加相同的地图 ID；`point` 是点名，`map` 才是图名。

```text
/addmap tdm red alpha 249.5 64 0.5 lane
/addmap tdm blue bravo 263.5 64 0.5 lane
/ffa start tdm lane
```

**乱斗**：给旧场地追加一个点，或给新图 `depot` 分别登记多个点。不要把示例点加到已经占用的格子上。

```text
/addmap ffa spawn middle 256.5 64 0.5 flat
/addmap ffa spawn east 532 64 23 depot
/addmap ffa spawn west 492 64 -23 depot
/mapadmin show ffa depot
/ffa start ffa depot
```

- `230 64 -25` 就是输入的坐标，不自动加 0.5；想站在方块中心可以填小数。也支持原版相对坐标，例如 `/addmap ffa spawn north ~ ~ ~ depot` 会使用执行者当前位置。不要输入反斜杠。控制台用绝对坐标更稳妥。
- 同步记录指令执行者所在维度、水平朝向、俯仰角。想让玩家朝向场内，可在游戏内面向场内录点；控制台也可用 `/execute in minecraft:overworld rotated -90 0 run addmap tdm red alpha 249.5 64 0.5 lane`。
- 点名和图名区分大小写，各限 1–24 个英文字母、数字、下划线、点或连字符，不含空格，不能单独用 `.` 或 `..`。同一张图同类型同名点再次登记会更新位置；红蓝各限一个，改名先删旧点。不同模式可以用同一个图名。
- 新图登记第一点后自动创建；点未配齐不进入投票列表。团队图要红蓝各一个，乱斗图至少两个。多个点要在同一维度、不能同格，脚下有实地、头部有空间、无液体，避开火、岩浆块、仙人掌和传送门等危险位置。录入和开局时都会检查。尽量给乱斗每名玩家留一个点，人数多于点数时位置可能复用。
- 自建图不会套用旧场地的 32 格半径；请自行建好边界，别让大厅与战区相通。旧乱斗 `flat`、`cover`、`cross` 的 8 个原生点保留且不可删除；可以在场内追加。`training` 是只读的团队示例。总计至多 128 张图（含内置），单图至多 128 个点。

## 2. 常用指令

| 权限 | 指令 | 说明 |
|---|---|---|
| 玩家 | `/ffa`、`/ffa map` | 打开分页选图菜单；在大厅也可右键指南针 |
| 玩家 | `/ffa join`、`/ffa leave` | 加入队列或退出并还原原背包、游戏模式 |
| 玩家 | `/ffa status` | 回合、人数、枪池、可用地图数、下一图；乱斗只报存活人数与剩余时间 |
| 玩家 | `/ffa map tdm lane`、`/ffa map ffa depot` | 一人一票，局中投票在下局生效；同名时建议写全模式 |
| 玩家 | `/ffa start` | 按指定图或投票开始；玩家执行会先加入；控制台只用已加入者 |
| 玩家 | `/ffa start tdm`、`/ffa start ffa` | 在该模式内选图，平票优先自建；可在末尾指定具体图名 |
| 玩家 | `/ffa loadout` | 打开团队战备室；需要新客户端扩展 |
| OP2 | `/mapadmin list`、`/mapadmin show tdm lane` | 查看所有图（含未配齐）或某图的维度、坐标和朝向 |
| OP2 | `/mapadmin next tdm lane` | 临时指定下一局；用 `/ffa start` 开始，普通玩家不能用其他图覆盖 |
| OP2 | `/delspawn tdm red red_base` | 删 `tdm default` 上名为 `red_base` 的红方点 |
| OP2 | `/delspawn ffa spawn east depot` | 删除指定图的自定义点。删光后自建图消失 |
| OP2 | `/mapadmin delete ffa depot confirm` | 移除整张自建图的注册，不删方块、世界或文件夹 |
| OP2 | `/ffa admin stop` | 结束本局并送回大厅，不是停服 |
| OP2 | `/ffa admin reload` | 无回合时重读两个 JSON、已加载的 TaCZ 索引及规则；不是热换 JAR 或磁盘枪包 |
| OP2 | `/ffa admin selftest`、`/ffa admin checkloadouts` | 前者仅限无玩家、无回合；后者遍历枪池，建议无人时运行 |

正在使用的图不可编辑；处于团队竞技时也不能改枪包。管理员用 `/ffa leave` 退出队列后再建设场地，避免对局的方块保护拦截。

## 3. 比赛与客户端

**团队竞技（`tdm`）**

- 至少 2 人。开场打乱名单后尽量均分红蓝，局中加入补人数较少的一方。红蓝各登记一个出生点。开局和重生优先按原坐标、原朝向部署；落点有人时才在周围 3×3 范围找同高度的可站立空位，不改配置。旁边没有空位时回到原坐标，建议为每队保留至少 3×3 的安全平地，两队出生点相互远离。玩家阵亡后回本队出生点，重新发放该玩家保存的合法配装。
- 敌方玩家击杀 1 次加 1 分；关闭友伤，自杀、环境死亡和重复死亡事件不加分。先到 **50** 的一队获胜，比分立即锁定，胜负提示后回大厅。一队全离开则中止，不给另一队虚加 50 分。没有 300 秒上限。
- 新扩展顶部常显红蓝比分、目标和本方，按住 **U** 查看两队击杀、死亡、K/D；队名和颜色在昵称前显示。终局比分保留约 5.5 秒。没有扩展时只能用原 FFA Client 的基础玩法、默认或已保存配装和动作栏比分，无法打开新战备室。
- **J**、`/ffa loadout` 或菜单铁砧打开战备室。先点左侧武器，再在右侧搜索名称、包 ID 或资源 ID。点分类切换、右键反向；鼠标滚轮逐行滚动，PgUp/PgDn 或箭头翻页。左下点瞄具、枪口、握把、枪托、激光查看兼容项；右键已装槽位卸下。第一主武器必选，两把主武器不可相同；第二主武器和手枪可清空。
- 点“保存配装”或 Ctrl+Enter 后，服务器校验包、类型、槽位与真实安装结果，并将合法配装写入玩家持久数据。大厅修改下局生效，局中修改下次重生生效，不能即时补弹；Esc 或取消放弃草稿。更换枪包后旧配装失效时发合法基础配装。J/U 可在按键设置里改。
- 扩展不覆盖原来的 `ffaclient`。装有三武器滚轮补丁时可用滚轮或 1/2/3 切枪，第 4 格食物，X/N 轮盘、Tab 视角保持原客户端设置。没有该补丁的新玩家仍沿用原版客户端的切枪限制。

**乱斗（`ffa`）**

- 每人一条命，最后一名生还者胜；超时仍有多人则平局。保留原服随机且不重复的双主武器、手枪或 LR Tactical 刀、兼容随机配件、食物、备用弹药和出生保护。无人可打时仍可单人试枪。
- 死亡后 Minecraft 会重建玩家实体，但只把玩家送去大厅，**不回场、不给枪、不计分**。局中加入、退出再加入或重连都不能获得本局新生命。原客户端击杀提示和武器栏仍保留，不显示团队 HUD 或旧的 FFA 击杀侧栏。
- 使用 `/ffa leave` 退出队列，恢复入局时备份的物品和游戏模式。正常结束后仍在大厅队列中，可直接再开局。

## 4. 控制枪包

只作用于团队竞技。服务端按 TaCZ 实际加载的枪械和配件建立目录；同一物理包下的不同资源命名空间归入 `gunpack.meta.json` 的主命名空间，冲突来源须全部获准。找不到来源的资源用自身命名空间。请先用 `/gunpack list` 确认本服 ID，而不是输入 ZIP 文件名。

| 指令 | 效果 |
|---|---|
| `/gunpack list` | 列出启用状态、主命名空间、来源以及总枪数/配件数 |
| `/gunpack disable rsws` | 禁用 rsws；白名单模式下从允许列表移除 |
| `/gunpack enable rsws` | 启用 rsws；白名单模式下加入允许列表 |
| `/gunpack allowonly tacz` | 切为白名单，仅保留原版 TaCZ 包 |
| `/gunpack allowonly tacz sfms` | 一次指定多个允许包；后一次命令替换之前的白名单 |
| `/gunpack reset confirm` | 清除团队限制，恢复默认全开；全局黑名单仍有效 |

规则保存前至少要剩一把合法主武器，输入错误不会覆盖原规则。配件同样受限，禁用不是单纯隐藏按钮。规则切换前已打开的战备室建议关闭后重开；即使不重开，保存也按服务端当前规则校验。规则不删除磁盘枪包、不向玩家分发枪包，也不会改变乱斗的随机池。两端需要相匹配的资源，不然可能缺图、缺枪模或显示内部 ID。

## 5. 停服升级与回滚

从 [Releases](https://github.com/41kewen/Kewen-Arena/releases/tag/v2.0.0) 分别下载两端 JAR。下文的文件夹命名适用于手动整理后的目录。使用安装脚本时，请先把本目录的 `manage.py`、`artifacts.json` 放在同一空目录，在其旁边创建 `server/` 和 `client/`，再将相应的 JAR 分开放入。

**仅用于现有 Kewen FFA 专服。请勿把两个 JAR 放在同一端，不要把整个压缩包丢进 mods。** 这是独立竞技服核心，沿用大厅传送、全局游戏规则、冒险模式、方块保护和原配置。不要安装到生存服。交付包不含地图、第三方枪包、原 FFA Client、账号、玩家档、私有配置或测试驱动。

### 手动安装

1. 核对实例、在线人数、版本和 `artifacts.json` 的散列。先在服务器副本验证；通知玩家、结束本局，正常停服并等待存档和 Java 进程退出。关闭待更新的客户端。完整备份 `mods/`、`config/`、`tacz/`、世界和玩家数据，备份放在 `mods/` 外。
2. **服务端**：本包 `server/kewen-ffa-server.jar` 替换原 `mods/kewen-ffa-server.jar`，同一时刻只能有一个 `ffaserver`。保留原 `ffaclient-1.3.1.jar`（公共协议）、TaCZ、LR Tactical、依赖、枪包、旧 `config/kewen-ffa.json`、兼容数据包和原世界。别把新客户端扩展放到服务端。
3. **每位玩家**：在相应整合包的游戏目录 `mods/` **新增** `client/kewen-armory-client-2.0.0.jar`。保留原有 `ffaclient-1.3.1.jar` 和与服端相配的 TaCZ、配件、枪包；切勿用原整合包覆盖三武器补丁。不要让玩家安装服务端核心。
4. 启动后在本次日志检查 `Done` 与 `Kewen Arena 2.0.0 ready`。空服控制台逐条执行下面的命令并等待每条返回，再让玩家连接。自检会遍历枪池，启动后第一次可能花十几秒，勿在有人时执行。

```text
ffa status
mapadmin list
gunpack list
ffa admin selftest
ffa admin checkloadouts
ffa status
```

应出现 `FFA_SELFTEST_PASS`、`FFA_LOADOUT_CHECK_PASS`，最后 `running=false, players=0`。`checkloadouts` 为验证异常回滚，会刻意触发一次 `rollback-regression-injection`，看最终 `rollback=PASS`。建议两人各自 `/ffa join`，先在 `training` 验收分队、合法配件、重生与得分，再跑一局有两个出生点的乱斗。保留本次启动和测试日志。

**手动回滚**：结束回合并正常停服，在 `mods/` 外留存新版；换回本次备份的 1.2.0 原核心。客户端完全退出后只移走新增的 `kewen-armory-client-2.0.0.jar`。不要覆盖之后新建的地图、玩家数据、个人选项或其他更新。旧核心不使用新地图 JSON，可保留。按原流程启动并复查原版自检。不要用整服还原代替回滚单个模组。

### 可选：用 manage.py 核验、安装和恢复

Python 3.9+ 标准库，不需要联网。脚本在**目标机器、解压目录内**执行，只支持本手册的两端名称和已验证的版本散列。`--root` 指向直接含 `mods/` 的**具体实例根目录**，不是 `mods` 本身。命令里的路径和备份 ID 必须替换。请使用运行该实例的账号；Linux 可将 `python` 替换为 `python3`。`--stopped` 表示你已确认实例或游戏完全退出；脚本不会替你停服，也不代替完整备份。

```text
python manage.py check server --root "/path/to/ffa"
python manage.py install server --root "/path/to/ffa" --stopped
python manage.py verify server --root "/path/to/ffa"

python manage.py check client --root "D:/path/to/ffa"
python manage.py install client --root "D:/path/to/ffa" --stopped
python manage.py verify client --root "D:/path/to/ffa"
```

`check` 检查升级前状态，`verify` 检查安装后的磁盘文件，不代表已进服。脚本检查同 ID 重复、装错端、已知旧核心、FFA Client 和 TaCZ 的 SHA256。未知版本或另行修改过的 JAR 会拒绝操作，不要强行覆盖。每次安装都会打印独立的 `BACKUP_ID`，保存在实例的 `kewen-ffa-backups/` 内。服务器备份含旧核心和当时存在的两个 JSON；客户端是新增，不替换原模组。回滚传各自的实际 ID：

```text
python manage.py restore server --root "/path/to/ffa" --backup SERVER_BACKUP_ID --stopped
python manage.py restore client --root "D:/path/to/ffa" --backup CLIENT_BACKUP_ID --stopped
```

`restore` 会先校验当前文件是否仍是本次发行版，若有后续改动将停止。脚本只恢复/移出本次 JAR，不恢复 JSON、不覆盖存档或用户选项。脚本仅提供已有 `session.lock` 的额外锁检查；仍要手动确认进程已结束。

## 6. 配置、升级差异与排障

- `config/kewen-arenas.json` 首次运行自动创建。地图与枪包规则每次成功编辑立即写盘并保留上一版 `.bak`，优先原子替换。项目不会发布测试图的配置。外部改文件之后先 `/ffa admin reload`，否则拒绝覆盖；备份错误文件后可在停服状态把正确的 `.bak` 恢复为主文件。无需手写 JSON。
- `config/kewen-ffa.json` 仍是旧的全局设置。`autoStartEnabled` 若已设为 `false` 将保持手动开局；若字段缺失，旧配置默认值是 `true`，请在上线前核对。`roundSeconds` 只用于乱斗（此服 300 秒），`spawnProtectionSeconds` 两模式通用（此服 3 秒）；保护期既不受伤也不能对别人造成伤害。保留旧 `killLimit` 字段用于读取兼容，**不再按 30 杀结算**。团队竞技固定 50 分。
- `autoGunPool`、`excludeExplosiveGuns`、`gunBlacklist`、`attachmentTypes` 和 `attachmentBlacklist` 仍约束全局；`randomAttachments` 只控制乱斗。扩容弹匣不开放。换物理枪包后要保证两端资源一致并正常重启，`/ffa admin reload` 不替换 Java 类。
- 旧 1.2.0 的实际实现是死亡回场、击杀计分。新乱斗按本次要求改为一命制，只隐藏本核心旧的 `kffa_kills` 侧栏，不清除历史计分项目或别的模组的数据。旧对局不会热迁移。
- 既有世界不会因登记地图而铺设地面或清除方块；新建空世界首次运行会沿用原核心的三个测试场和大厅初始化逻辑。若已有世界缺少原场地，核心不会自动重铺，依赖原场地的自检可能失败，请先核对备份和场地。
- 旧包在隔离测试中出现两份 ZIP 的 `invalid CEN header`：`TF2_gun v2.0.zip`、`[FEA]Titanfall_luncher_gun_pack.zip`。原核心和新核心均存在；这两份未计入有效包，不要把这类警告理解为枪包已经生效。另有少数旧枪包索引或配方错误，详见验证记录。
- 如果原版也提示枪弹透射标签未加载，检查 `datapack list enabled`，确认已有 `file/kewen-server-compat` 在 `tacz_resources` 之后加载。只在备份后的空服副本验证顺序；不要在能正常运行的生产服上无故修改数据包。
- 服务端运行 `/ffa status` 能看见 `TDMguns` 但 J 无界面时，先看客户端是否装对扩展、按键是否冲突，再用 `/ffa loadout` 检查服务端反馈。枪包清单、排障和真实画面见仓库中的 `TESTING.md` 与 `screenshots/`。

