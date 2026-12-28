# BinahSigils

**Minecraft Java 1.20.1 · Forge 47.4.10+ · Java 17**

作者 **EsKaler、ChatGPT**（AI 辅助开发）

以 Project Moon 作品中的调律者为灵感制作的非官方同人模组。四件法阵各自拥有独立技能，可在战斗中切换使用。本项目与 Project Moon、Mojang 和 Microsoft 无隶属关系。

| 法阵 | 左键 | 右键 |
| --- | --- | --- |
| 妖灵 | 贯穿斩击和弹射 | 同左键，按住可连发 |
| 柱 | 扇形推击，撞墙追加伤害 | 蓄力发射，吸附目标并在终点爆炸 |
| 锁 | 两段闭锁，限制治疗和蓄力 | 解放·禁闭，封锁出入并定期降下斩击 |
| 链 | 缚链，截断目标行动 | 解放·封锁，潜行时以自身为中心 |

**天地合锁**　同一施法者的天链与禁闭阵在目标身上相遇时，禁闭阵重置计时并向阵内未捆绑的目标补链。天降斩击改为每两秒一次强化脉冲。成功造成脉冲伤害时，缚链增加一层并延长十秒，最多五层，每次成功截断消耗一层。

## 安装和配置

客户端与服务端使用同一版模组，放入 `mods/`，旧版本请先移出。神化（Apotheosis）为可选联动。公开版用 Minecraft 原版音效事件替代提取的音效，不包含外部角色模型或音频包。

- 获取下界之星后解锁工作台配方。`config/binah_sigils-common.toml` 中的 `enableRecipes` 默认开启。
- 世界目录的 `serverconfig/binah_sigils-server.toml` 控制伤害、范围、冷却、妖灵叠层和合锁。20 刻为 1 秒，百分比填 `1.0` 代表 1%。
- `config/binah_sigils-client.toml` 控制暖金发光、动态照明和天链细节。修改配置前请备份，退出世界或停服后编辑。

## 从源码构建

安装 JDK 17。将以下三个编译依赖放入仓库根目录的 `libs/` 文件夹，保持文件名不变。仓库不分发这些第三方 JAR。

- `Apotheosis-1.20.1-7.4.8.jar`
- `Placebo-1.20.1-8.6.3.jar`
- `ApothicAttributes-1.20.1-1.3.7.jar`

Windows 执行 `gradlew.bat build`，Linux 或 macOS 执行 `./gradlew build`。构建产物位于 `build/libs/`。默认使用 Forge 47.4.10。仓库已包含运行所需的烘焙模型和贴图，常规构建无需运行 `tools/` 下的美术脚本。

## 许可与同人声明

自 **1.1.7** 起，本项目的原创代码、着色器源码、构建逻辑、脚本、玩法数据及配置采用 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）。分发受该协议约束的改版时，请保留许可和版权声明，注明修改，并按 GPL 第 3 版提供对应源码。此前已发布的 [1.1.6](https://github.com/Antatis-int/BinahSigils/tree/v1.1.6) 仍适用该版本发布时的许可。

同人美术、贴图、模型、音效和角色设定不在代码许可范围内。请在复用或再分发素材前核实相关权利。详见 [NOTICE.md](NOTICE.md)。
