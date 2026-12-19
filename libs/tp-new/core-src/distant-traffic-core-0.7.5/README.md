# 远景车流核心 0.7.5

包含路网读取与连接、车道分布、车辆运行采样、平滑时钟和道路名称解析。
使用 Java 17 与 Maven，执行 `mvn package` 编译独立核心库。
`CustomVehicles` 是独立构建适配层，车流采样使用内置车型。
用 `examples/sample-route.json` 测试路网读取。游戏内功能使用对应的正式模组 JAR。

作者为黑山 HEISHAN。按 PolyForm Noncommercial 1.0.0 提供，详见 NOTICE.md。

本版包含路口信号、车道转向、排队和分隔道路交叉口合并。独立核心使用内置车型长度估算前后悬，省略游戏编辑器、预览和模型资源。道路标准文件从工作目录读取。
