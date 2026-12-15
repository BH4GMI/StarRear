# Mocari 网格更新实验

本地 [mocari](mocari/) 来自 [Eatgrapes/Mocari](https://github.com/Eatgrapes/Mocari) 的 crates.io 0.4.3，保留 [MIT 许可证](mocari/LICENSE)。仅引入库源码和运行依赖，另加 smallvec。对照程序同时链接未经修改的 0.4.3 作为 upstream。这个目录独立于 APK 构建。

## 修改

- 按网格、变形器及其祖先收集实际使用的参数，包括混合形状的约束参数。复用未变化分支和变形网格内存，代价是每个模型常驻一份依赖关系与上次合成结果。
- 按批次计算旋转和网格变形，常见的四个以内插值项在栈上展开，遍历关键帧时同时累加透明度、绘制顺序、颜色和坐标。
- 补充混合形状的绘制顺序与透明度增量，修正网格失活后的残留排序。

## 复现

从 rear-native 目录运行，准备本地 packs 下的 model.moc3 文件。真机步骤还需要已构建的 dist/StarRear-0.4.2.apk、NDK 28.0.13004108、Rust 的 aarch64-linux-android 目标和已授权设备。脚本使用工作区约定的无线 ADB，临时文件在结束时清理。

```powershell
cargo run --locked --release --manifest-path checks/core/Cargo.toml
./checks/core.ps1
```

桌面测试 193/193 个模型通过。每个模型比较 24 组输入下本地版与原版的顶点和乘色、屏幕色，另取两帧从头加载模型，对照增量更新的透明度和排序。桌面测试不加载官方 Core。

Android 对照固定 CPU 4，轮换三种实现的调用顺序。每组 301 帧，前 21 帧只校验，后 280 帧取单次更新耗时中位数。face 驱动头部 X/Y、左眼开合和张嘴，dense 对全部参数施加不同相位的正弦输入。下表单位为微秒，来自一次真机运行。

| 模型 | 输入 | Core 6.0.1 | Mocari 0.4.3 | 本地版 |
| --- | --- | ---: | ---: | ---: |
| anon-live_01 | face | 290.2 | 663.5 | 193.2 |
| tomorin-live_01 | face | 233.8 | 541.0 | 143.0 |
| anon-live_01 | dense | 333.1 | 706.9 | 349.5 |
| tomorin-live_01 | dense | 267.7 | 586.3 | 282.9 |

四组中本地版与 Core 对比的顶点坐标、透明度绝对误差均未超过 0.0001，绘制顺序完全一致。结果保存在 build/*-core.log。计时仅覆盖 csmUpdateModel 和 update_meshes，未验证完整动作、物理模拟、遮罩合成、像素一致性和整机功耗。
