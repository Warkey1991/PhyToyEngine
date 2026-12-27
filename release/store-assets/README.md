# Tovi Camera Google Play artwork

Use the [0.19.1 campaign](gp-0.19.1/README.md) for the eight English phone images and the 1024 × 500 feature graphic. [Preview all eight images](gp-0.19.1/overview.jpg) or [view the banner](gp-0.19.1/en-US/feature-1024x500.png).

The [0.19.0 artwork](gp-0.19.0/README.md) remains available for comparison.

## Tovi Camera launcher and store icon

[Store icon](store-icon.png) · [SVG layout](store-icon.svg) · [Transparent master](../../android/market/tovi/camera-master.svg)

Use the 512 × 512 sRGB RGBA PNG for the store. It has an opaque yellow background and square corners. The transparent SVG master contains the camera paths and lens gradients. The export script adds the launcher background to the store SVG and also writes a transparent 1600 × 1120 PNG. Android uses the same camera on a separate color layer, plus a hand-drawn monochrome vector for themed icons. Pomi Camera retains its own artwork.

Run from the repository root with Node.js and sharp. This updates the Play and Galaxy launcher assets, including all five density variants, and the three store PNG copies.

```sh
node tools/prepare_tovi_icons.cjs
node tools/prepare_tovi_icons.cjs --verify
```

Suggested English alt text

A black camera with a T cutout, red shutter and ivory lens ring on a warm yellow background.

建议中文替代文字

暖黄色背景上的黑色相机，左侧镂空形成字母 T，右侧是象牙白镜圈，顶部有红色快门。

## Archived feature graphic

The original [geometric postcard banner](feature-graphic.png) and its [editable SVG](feature-graphic.svg) remain available. To rebuild this older banner, run the following commands with Python and Pillow. They leave the Tovi icon unchanged.

```sh
python3 release/store-assets/generate_store_assets.py
python3 release/store-assets/generate_store_assets.py --verify-only
```
