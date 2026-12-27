# Tovi Camera · Google Play 英文素材 · 0.19.0

`en-US/phone/` 中的 8 张竖图按文件名顺序排列，均为 1080 × 1920。横向置顶大图为 `en-US/feature-1024x500.png`。9 张均为无透明通道的 24 位 RGB PNG，每张小于 8 MB。`overview.jpg` 仅用于预览。

[Google Play 素材规范](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en)

## 英文替代文字

| 文件 | Alt text |
| --- | --- |
| 01 | The CCD 2003 viewfinder frames a smiling woman by the sea above the camera selector and shutter. |
| 02 | The camera selector shows a night scene with DIGITAL 01 selected. Three camera bodies sit beside the viewfinder. |
| 03 | The FX panel previews a 35mm film frame, a light leak and a 2006 date stamp on a coastal scene. |
| 04 | FISHEYE 05 curves the edges of a close-up of a kitten in a field of daisies. |
| 05 | The 8mm recording interface shows a red car on a coastal road and a red stop button. |
| 06 | Three developed images show a monochrome portrait, a lantern-lit street and a coastal road with orange date stamps. |
| 07 | Photo and video import options appear over a night view in CLASSIC NC. |
| 08 | Photo review shows an instant-style portrait with favorite, share, delete and information controls. |
| Feature | Tovi Camera lettering beside a bronze compact camera and two overlapping summer photos. |

## 画面来源

- `input/travel.png` 是本次生成的四个场景，供测试输入。人物、猫、海岸与夜景均为生成素材。
- `art/` 中的取景器、回看页、暗房和导入面板来自 Play 版原生控件。模拟器测试使用固定场景、已解锁的 UI 展示状态及应用内的机型配置，录像页展示录制状态。照片由项目引擎处理，机身插画来自应用资源。示例包含需要试用或购买的机型和特效。
- 发布文件只需使用 `en-US/`。前一套商店素材位于父目录，保留供对比。

## 重排与验证

在本目录使用 Node.js、Playwright、sharp 和本机 Chrome。排版文件为 `campaign.html`。渲染使用 macOS 系统字体，其他环境可设置 `CHROME_PATH`，替换字体后应复查字宽。

```sh
node render.cjs
node render.cjs --verify
```

仅在需要重做界面素材时，使用安装了 Play Debug 与 Play Debug AndroidTest APK 的专用英文模拟器。初次导出使用 Android 13、1080 × 2160、420 dpi、标准字号。测试入口仅在显式传入 `storePreview` 时渲染示例，默认仍执行购买页测试。按下列命令从本目录导出，ADB 设备应指向该模拟器。

```sh
pkg=com.ycolor.team.phytoy.camera.android.gpapp
folder=/sdcard/Android/data/$pkg/files/store
adb shell mkdir -p "$folder"
adb push input/travel.png "$folder/travel.png"
adb shell am instrument -w -e storePreview true "$pkg.test/com.team.phytoy.camera.PurchaseUiInstrumentation"
adb pull "$folder/." art/
node render.cjs
```

重新导出时状态栏、日期戳、存储容量和时间等可能随设备变化。
