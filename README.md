# Touhou Little Maid: Gomoku Pro

为Touhou Little Maid 提供更强五子棋 AI 的 NeoForge 附属模组。

本模组的 AI 引擎移植自 [Rapfi](https://github.com/dhbloo/rapfi)（tag `230903`），使用经典评估模型，具备较深的搜索能力、必胜/必败判断以及可配置的思考时间与置换表大小。

## 功能特性

- 高性能五子棋 AI 引擎（Alpha-Beta 搜索 + 置换表）
- 支持必胜/必败评分显示（`+M` / `-M`）
- 可配置思考时间、置换表大小、最大搜索深度
- 决策日志输出速度、深度、耗时、评分与搜索节点数
- 内置经典评估权重 `model210901.bin`
- 仅支持 Freestyle 规则

## 环境要求

- Minecraft `1.21.1`
- NeoForge `21.1.218`（或兼容版本）
- Touhou Little Maid `1.5.0` 及以上

## 安装方法

1. 安装对应版本的 Minecraft、NeoForge 与 Touhou Little Maid。
2. 从 Releases 或构建产物中获取模组主 Jar：
   `tlm_gomoku_pro-1.0.0.jar`
3. 将 Jar 放入游戏目录的 `mods/` 文件夹。
4. 启动游戏即可。

## 配置说明

配置文件位置：`config/tlm_gomoku_pro-common.toml`

| 配置项 | 说明 | 默认值 |
| --- | --- | --- |
| `thinkTimeMs` | AI 单步思考时间（毫秒），范围 50~10000 | `1000` |
| `hashSize` | 置换表大小（MB），支持 `DISABLED` / `MB_4` ~ `MB_64` | `MB_16` |
| `maxDepth` | AI 最大搜索深度，范围 1~128 | `64` |

> 修改配置后需重启游戏生效。

## 日志示例

```text
[GomokuPro] 引擎开始思考，对手落子：Black[5, 5]
[GomokuPro] 决策完成：(3, 10)，速度：461586 nps，深度：21，思考时间：472ms，评分：+M13，节点数：217869


## 开源协议

## 开源协议

本项目按不同组成部分分别适用以下协议：

1. **AI 引擎代码**
   - 移植自 Rapfi（GPL-3.0），因此相关代码及整体代码部分按 **GNU GPL v3.0** 发布。
   - 完整协议见根目录 `LICENSE`。

2. **AI 评估权重**
   - `assets/tlm_gomoku_pro/ai/model210901.bin` 来自 Rapfi Networks Repo，按 **CC0 1.0** 发布。

3. **Touhou Little Maid相关模型与纹理**
   - 涉及 `assets/touhou_little_maid/models/...` 与 `assets/touhou_little_maid/textures/...` 中基于 Touhou Little Maid 原版资源修改的模型/贴图，按 **CC BY-NC-SA 3.0** 发布。
   - 不得用于商业用途，分发修改版时需保留署名并以相同协议共享。
   - Touhou Little Maid 代码部分采用 MIT 协议。

4. **本项目新增的其他代码与资源**
   - 除上述第三方/衍生内容外，其余代码按 GPL-3.0 发布。

## 致谢与来源

- AI 引擎原始项目：[Rapfi](https://github.com/dhbloo/rapfi)（GPL-3.0）
- Rapfi 原作者：`dotb1ue（dotblue）`及其他 Rapfi 开发者
- Rapfi 版本：tag `230903`
- 评估权重：Rapfi Networks Repo（CC0 1.0）
- 模组集成对象：[Touhou Little Maid](https://github.com/TartaricAcid/TouhouLittleMaid)（代码 MIT，模型纹理 CC BY-NC-SA 3.0）
- 部分方块模型/贴图基于 Touhou Little Maid 原版资源修改
