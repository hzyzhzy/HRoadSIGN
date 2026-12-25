# HRoadSIGN 弯曲建筑与道路 / Curved buildings and roads

适用于弧形建筑、曲面立面、弯桥、隧道、站台、坡道等沿线重复结构。用 `/curvedbuild capabilities` 查询 JSON 能力描述，用 `/lupai road help` 查施工规则。不是任意建筑蓝图自动变形的承诺。

AI 和玩家必须先放置或复用真实的 `lupai:road_node[direction=N]` 方块。每条路段的两端和共享点必须存在实体节点；不得只写路网数据。方向 N 为 0–23，每档 15°；0 南、6 西、12 北、18 东。共享点只放一次，方向冲突或有建筑时停止，不覆盖。

先测绘和备份，执行 `/lupai road help`、`/lupai road list`、`/lupai road preview`，确认后 `apply`。施工后执行 `/lupai road nodes` 核对端点和方向，确认玩家持道路工具右键可继续延伸。缺失、未加载或无法选中的节点不得报告验收通过。

Place and retain real `lupai:road_node` blocks at both ends of every segment, including shared junctions. Never create data-only endpoints. Verify positions and directions with `/lupai road nodes` and check that a player can extend the road. Do not overwrite existing structures.
