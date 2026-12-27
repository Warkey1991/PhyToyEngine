# Tovi Camera · Google Play 英文市场图 · 0.19.1

[8 张手机图总览](overview.jpg) · [横版置顶图](en-US/feature-1024x500.png) · [上一版](../gp-0.19.0/overview.jpg)

商店文件在 `en-US/` 目录。8 张手机图按文件名前缀排序，尺寸为 1080 × 1920。横版图为 1024 × 500。均使用 24 位 RGB PNG。总览和源文件无需上传。

## 英文替代文字

| 顺序 | 标题 | Alt text |
| --- | --- | --- |
| 01 | Retro digicam | The CCD 2003 viewfinder frames a smiling woman by the sea. |
| 02 | 10 cameras | A lantern-lit street appears above the camera selector with DIGITAL 01 selected. |
| 03 | Film effects | The effects panel previews a film frame and light leak on a coastal road. |
| 04 | Fisheye lens | A kitten looks into the circular FISHEYE 05 viewfinder. |
| 05 | Date stamps | An orange date stamp appears in the lower right of a night street photo. |
| 06 | 8mm video | The 8mm recording view shows a red car driving along the coast. |
| 07 | Import media | Photo and video import options appear over an evening street scene. |
| 08 | Instant frames | A portrait in an instant frame appears above the photo review controls. |
| Feature | Tovi Camera | Tovi Camera lettering beside a black camera with a T cutout, red shutter and ivory lens ring on a warm yellow background. |

## 素材与排版

手机图沿用 A 版图标的品牌黄（#FFCD38）、镜圈暖白（#FFF5DA）和红色快门（#F03923）。标题统一使用 Helvetica Neue Bold。第 5 张夜景样片按取景器的比例裁切左右两侧，保留右下角日期。其余 7 张保留原生界面的宽高比。

保留上一版的四个生成场景作为固定测试输入。取景器、暗房、录像状态、导入和回看画面由 Android 0.19.1 的原生控件绘制。日期戳图使用 STREET 84 输出的夜景样片。横幅直接引用 [Tovi 图标透明原稿](../../../android/market/tovi/camera-master.svg)，品牌字使用 Helvetica Neue Bold 和 Georgia 斜体。界面展示已解锁状态，部分机型和效果涉及试用或购买。示例不用于评估实拍画质。

在本目录使用 Node.js、Playwright、sharp 和本机 Chrome 运行以下命令。排版源文件为 `campaign.html`。本次使用 macOS 系统字体。可以通过环境变量 CHROME_PATH 指定 Chrome。

```sh
node render.cjs
node render.cjs --verify
```

只更新八张手机图和总览时运行 `node render.cjs --phone-only`。只更新横幅时运行 `node render.cjs --feature-only`。横幅按两倍尺寸渲染，最终输出 1024 × 500 PNG。八张手机图保留原文件。

如需重新导出原生素材，使用专用英文模拟器和同版本 Play Debug 与 AndroidTest 调试包。导出时使用 Android 13、1080 × 1980、420 dpi 和标准字号。以下命令在本目录运行，ADB 应指向该模拟器。

```sh
pkg=com.ycolor.team.phytoy.camera.android.gpapp
adb shell run-as "$pkg" mkdir -p files/store
adb shell -T "run-as $pkg sh -c 'cat > files/store/travel.png'" < ../gp-0.19.0/input/travel.png
adb shell am instrument -w -e storePreview true "$pkg.test/com.team.phytoy.camera.PurchaseUiInstrumentation"
adb exec-out "run-as $pkg sh -c 'cd files/store && tar -cf - hero.png city.png wide.png video.png darkroom.png review.png import.png street.png'" | tar -xf - -C art
node render.cjs
```
