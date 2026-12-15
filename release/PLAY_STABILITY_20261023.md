# Google Play 稳定性排查与修复（2026-10-23）

本轮针对审核反馈的崩溃、卡顿、无法安装，检查了 Play 构建产物、Android/JNI 内存路径、Vulkan 同步及 Camera2 生命周期。基线为 `293ba9d`，本轮修复尚未提交 Git。审核方没有提供机型、堆栈或错误码，因此以下区分已复现问题、代码风险和未验证事项。

## 已确认的问题与处理

### 安装：历史包存在版本回退

本地 Play 归档中，较晚生成的 `0.17.8 / 26` 低于此前的 `0.17.8 / 29`。在隔离 Android 模拟器中先装 29，再覆盖安装 26，实际返回 `INSTALL_FAILED_VERSION_DOWNGRADE`；改装更高版本成功。证据：[安装结果](../reports/play_stability_20261023/install-update-test.json)。这能解释一类安装失败，不能据此认定审核方遇到的就是同一错误。

当前默认版本改为 **0.17.9 / 31**。Gradle 渠道打包任务同时检查默认和自定义归档目录，拒绝同渠道、同 application ID 的版本号回退。等版本本地重建仍允许；新的 Play 上传必须使用 Console 中尚未使用的 versionCode，本地归档不能代替 Console 的版本记录。

### Vulkan：呈现信号量复用存在同步风险

原来多个交换链图像共用一个 render-finished semaphore。渲染 fence 完成不代表呈现操作已消费该信号量，后续帧可能过早复用，存在驱动报错、卡住或设备丢失风险。

已改为每个交换链图像各有一个信号量，按本帧获得的图像索引选择，并随交换链在安全销毁点释放。依据：[Khronos Vulkan Guide](https://docs.vulkan.org/guide/latest/swapchain_semaphore_reuse.html)。本轮没有复现审核方的特定驱动崩溃，属于有规范依据的风险修复。

### 内存：控制拍摄缓冲区与旧系统图片解码

- 静态 Java heap 等级不能代表可分配的 native/GPU 内存。新增按当前可用 RAM、低内存状态、heap 等级共同计算的拍摄像素硬上限，为预览和临时数据保留空间。风格和用户照片质量上限继续生效。
- 兼容性兜底现在也必须位于设备内存硬上限内；没有安全的 PRIVATE 输出尺寸时，进入已有的错误恢复/重试路径，不再选一个超限尺寸继续分配。
- Android 8–9 的相册预览与缩略图先读取图片尺寸，再采样解码，避免只查看缩略图或预览也解码整张大图。例如 4000×3000 图片适配 1080×2400 预览时，采样后像素缓冲约 12 MB，原来完整解码约 48 MB（不含其他开销）。新照片的旋转、裁剪和 JPEG 保存仍可能需要临时 Bitmap；本轮没有宣称消除全部瞬时内存开销。
- JNI 在已有异常（例如数组分配失败产生的 OutOfMemoryError）时，保留该异常，避免继续 FindClass/ThrowNew 导致 CheckJNI 中止进程。

### 不正常的 Vulkan 映射：提前识别驱动失败

隔离 Android 11/API30 模拟器的旧 gfxstream/SwiftShader 驱动报告 vkMapMemory 成功，却返回未映射地址。对 4 B、64 KB、3 MB 缓冲区的独立探针均验证到 `mincore=ENOMEM`，进程映射表也没有对应的可读写区域；没有解引用这些无效指针。证据：[探针日志](../reports/play_stability_20261023/vulkan-mapping-probe.log)。

保留原有无效地址保护，增加初始化时的 4 B 映射预检，在开启 Camera2 和编译相机 pipeline 之前发现这种错误；日志补充 errno 与缓冲区大小。这样会进入初始化错误恢复，而不是黑预览下逐帧重复失败。它不能使有缺陷的驱动获得正常渲染能力，也不能代表所有 Android 11 设备都有这一问题。

## 验证结果

| 验证 | 结果与范围 |
| --- | --- |
| Play Release APK/AAB、lint | 最终 0.17.9 / 31 构建成功；[构建日志](../reports/play_stability_20261023/play-release-final-build.log) |
| Play JVM 单元测试 | 62 项通过，0 失败/错误/跳过；包括 14 项新增图片采样与拍摄预算用例 |
| 打包集成回归 | 3 项通过：拒绝自定义目录的降级包、忽略其他 application ID 的归档、保持原有双渠道归档和哈希行为；[日志](../reports/play_stability_20261023/packaging-tests.log) |
| native | Android arm64 JNI/core 编译链接通过；host core 测试 1/1 通过 |
| 签名、包结构、16 KB 静态检查 | APK/AAB 审计通过；独立 APK 签名验证与 ZIP 对齐通过；[审计 JSON](../release-artifacts/packages/play/0.17.9-31-candidate/packaging-audit.json) |
| 最终 AAB 拆分安装 | bundletool 1.18.3 validate 与 build-apks 通过；按 API36 模拟器实际设备规格提取并安装 base、arm64、英语、xhdpi 共 4 个 APK，冷启动及渲染预览通过；4 个 APK 签名与 16 KB ZIP 对齐通过；[安装记录](../reports/play_stability_20261023/bundletool-code31/split-install-evaluation.json)、[分包审计](../reports/play_stability_20261023/bundletool-code31/extracted-apk-audit.json)、[预览](../reports/play_stability_20261023/bundletool-code31/split-app-preview.png)。分包使用一次性测试证书，只在本次创建的隔离模拟器安装，不能代替 Play App Signing 的线上验证 |
| 旧版本覆盖更新 | 26 覆盖 29 实际失败；30 覆盖 29、最终 31 覆盖 29 成功；[最终安装日志](../reports/play_stability_20261023/api36-install-launch.json) |
| Android 16 / API36 模拟器运行 | 最终正式签名 APK 成功启动并渲染，Home 后恢复、前后摄像头切换、黑白/彩色风格切换通过 |
| 实际拍照与保存 | 同一 PID 7819 下保存两张 JPEG：后置黑白 768×1024、前置彩色 960×1280；MediaStore 记录、JPEG 文件与相册查看画面一致；[保存记录](../reports/play_stability_20261023/api36-two-captures-media.txt)、[查看画面](../reports/play_stability_20261023/api36-two-photo-review.png) |
| 崩溃/ANR | 上述最终 APK 拍照回归没有应用 fatal crash；系统最后 ANR 为无记录；[ANR](../reports/play_stability_20261023/lastanr-final.txt)、[应用日志](../reports/play_stability_20261023/api36-capture-final-app.log) |

宽屏/大字体自动 smoke **没有整体通过**：已完成两种窗口下的相机入口触摸区域检查及 Home 恢复，随后在镜头切换后读取 accessibility 界面超时，清理也有一项未完成。失败时截图有正常预览和可用快门；后续直接操作成功完成切换与拍照。保留 [原始失败记录](../reports/play_stability_20261023/api36-capture-verified/evaluation.json)，没有将脚本超时计为应用 ANR，也没有将未跑完的检查计为通过。

最终机械汇总见 [evaluation.json](../reports/play_stability_20261023/evaluation.json)。本轮测试只使用自建隔离模拟器；测试结束后已关闭该模拟器，保留配置、日志和照片证据，移除本轮创建的大型 AVD 数据镜像。AAB 分包生成使用的一次性测试密钥已自动删除，正式签名密钥未修改。

## 最终候选包

- Play application ID：`com.ycolor.team.phytoy.camera.android.gpapp`
- 版本：**0.17.9 / versionCode 31**
- 签名证书 SHA-256：`27b5195d4a2faf157fa6f4656768f0dcba706effad0c0a0fbebd4e073aa7a1f2`，沿用用户指定的三星同一密钥。
- [AAB](../release-artifacts/packages/play/0.17.9-31-candidate/ToviCam-play-0.17.9-31.aab)，SHA-256：`256101997becf352c67a5288e82e9408de42e13f99e51ef17d333ea0acba0678`。
- [APK](../release-artifacts/packages/play/0.17.9-31-candidate/ToviCam-play-0.17.9-31.apk)，SHA-256：`59705e340f237a2fc8533d8a600c3c2ce6703b5bcf9a5fb0d7d438f73a67c2ca`。
- 同目录保留 mapping、native debug symbols 和 SHA256SUMS。Play Console 排查应使用该版本对应的映射与符号文件。

## 仍有的验证边界

1. 当前只有隔离模拟器，没有连接真机、审核堆栈或 Play Console 现场错误。不能保证已经解决全部审核问题或所有设备上的卡顿。
2. 模拟器使用软件 GPU，预览处理耗时明显较长，不能作为手机帧率测量。现有预览策略保持画面细节并按吞吐降低帧率；本轮没有改变成降低预览分辨率的策略，也没有据此宣称中低端机达到稳定 15/30 FPS。
3. 包仍只支持 arm64、API26+、Vulkan 1.1/level1 和所需硬件缓冲能力。32 位、x86 或缺少 Vulkan 的设备不兼容；没有通过删除必要能力声明来扩大商店可安装范围。
4. 测试模拟器实际使用 4 KB 页，16 KB 只做了 ELF/ZIP/分包配置静态检查，仍不能代替真实 16 KB 环境运行。
5. 包仍是 **signed candidate / store_ready=false**。本地 Play RSA 内购公钥未配置，当前客户端继续锁定付费拍摄；免费相机与付费预览不受此门禁影响。本轮没有完成真实购买或 Play 分发签名验证，也没有上传或提交审核。
