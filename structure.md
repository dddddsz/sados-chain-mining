# 项目结构说明（STRUCTURE）

`sados-chain-mining` 基于 **NeoForge ModDevGradle（Minecraft 26.4 / Java 25）** 构建，采用客户端预览渲染 + 服务端权威执行的双端架构。

## 目录树

```text
sados-chain-mining/
├── build.gradle                                      # ModDevGradle 2.0.150 构建脚本（Java 25 工具链）
├── gradle.properties                                 # Mod 元数据与版本配置（v1.2.2）
├── settings.gradle                                   # Gradle 工程设置
├── gradlew / gradlew.bat                             # Gradle Wrapper
├── gradle/                                           # Wrapper 配置与 JAR
└── src/main/
    ├── templates/META-INF/neoforge.mods.toml         # NeoForge Mod 描述文件模板
    ├── resources/assets/sadoschainmining/lang/       # 多语言文本（en_us / zh_cn / zh_tw）
    └── java/com/sados/chainmining/
        ├── SadosChainMiningMod.java                  # Mod 主入口与网络包注册
        ├── ChainFinder.java                          # 26 邻接 BFS 搜索与耐久上限计算
        ├── ChainMiningHandler.java                   # 服务端连锁破坏、掉落物重定向与作物收获
        ├── CropHarvestHelper.java                    # 成熟作物判定、自动补种与时运掉落计算
        ├── network/
        │   └── ChainStatePayload.java                # 客户端→服务端按键激活状态同步包
        └── client/
            └── SadosChainMiningClient.java           # 按键映射、左上角 HUD 与外轮廓线框渲染
```

## 核心模块职责

### 1. 公共逻辑与搜索（`ChainFinder`）
- `findChainBlocks(level, origin, targetBlock, maxBlocks)`：使用 BFS 按 26 邻接搜索完全相同的 `Block`（跳过空气与不可破坏方块），返回有序坐标列表（`origin` 固定在索引 `0`）。
- `getMaxAllowedBlocks(player)`：根据玩家是否创造模式及主手工具剩余耐久计算单次最大可挖掘数（保留最后 1 点耐久；剩余 `<= 1` 时返回 `0`）。

### 2. 网络同步（`ChainStatePayload` & `SadosChainMiningMod`）
- `ChainStatePayload(boolean active)`：注册为 `playToServer` 自定义载荷（`sadoschainmining:chain_state`）。
- 仅在客户端按住/松开连锁键或打开/关闭界面导致状态变化时发包更新服务端 `ACTIVE_PLAYERS` 状态表。

### 3. 服务端执行（`ChainMiningHandler` & `CropHarvestHelper`）
- **连锁挖掘（`onBlockBreak`）**：监听 `BreakBlockEvent`，通过 `ThreadLocal<Boolean> IS_CHAIN_MINING` 防止递归触发；逐个调用 `player.gameMode.destroyBlock(nextPos)` 保证时运、精准采集、经验修补原版生效，并在循环前预留起始方块的 1 点耐久。
- **掉落集中（`onEntityJoinLevel`）**：在连锁破坏期间设置 `ThreadLocal<BlockPos> DROP_ORIGIN`，拦截服务端生成的 `ItemEntity` 与 `ExperienceOrb` 并统一重定向至起始方块中心。
- **作物右键收获（`onRightClickBlock`）**：识别 `CropBlock`、`NetherWartBlock`、`CocoaBlock`；未按连锁键仅收获准星处的成熟作物，按住连锁键时即使准星位于未成熟同类作物上，也会收获连通区域内的所有成熟作物，通过 `Block.getDrops(..., tool)` 保留锄头/工具时运并自动消耗 1 颗种子重置生长阶段为 `0`。

### 4. 客户端交互与渲染（`SadosChainMiningClient`）
- **按键与同步**：注册 `KeyMapping`（默认 `InputConstants.KEY_GRAVE`），在 `ClientTickEvent.Post` 监测按下状态并同步服务端。
- **左上角 HUD**：通过 `RegisterGuiLayersEvent#registerAboveAll` 注册图层，使用 `GuiGraphicsExtractor` 绘制半透明底框与当前预计挖掘数量。
- **无遮挡外轮廓线框**：在 `ExtractBlockOutlineRenderStateEvent` 中合并所有目标方块的 `VoxelShape`（`BooleanOp.OR` + `optimize()`）以剔除内部共享边，并通过自定义 `LineRenderPipelineVariant`（`CompareOp.ALWAYS_PASS`、`0xFFFFFFFF` 白色、0.5 倍线宽）提交渲染，同时返回 `true` 抑制原版黑框。
