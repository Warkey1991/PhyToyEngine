"""Render reproducible input / DH 2++ color / monochrome comparisons with provenance."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageOps

from phytoy_ref.color import srgb_decode, srgb_encode
from phytoy_ref.pipeline import ReferencePipeline
from phytoy_ref.profiles import load_host_profile, load_toy_profile


def diagnostic_chart() -> Image.Image:
    """Synthetic signal diagnostic, not evidence of real-camera fidelity."""
    width, height = 768, 576
    yy, xx = np.mgrid[:height, :width]
    rgb = np.full((height, width, 3), 0.5)
    rgb[:144] = np.linspace(0, 1, width)[None, :, None]
    colors = [[.85,.15,.12], [.18,.7,.25], [.12,.3,.85], [.85,.7,.12],
              [.12,.7,.7], [.7,.2,.65], [.76,.57,.46], [.45,.31,.24]]
    for index, color in enumerate(colors):
        rgb[144:288, index*96:(index+1)*96] = color
    for index, period in enumerate([2, 4, 8, 16]):
        region = slice(index*192, (index+1)*192)
        pattern = ((xx[288:432, region] // period + yy[288:432, region] // period) % 2)
        rgb[288:432, region] = (.2 + .6*pattern)[..., None]
    rgb[432:] = np.linspace(.025, .3, width)[None, :, None]
    return Image.fromarray(np.rint(rgb*255).astype(np.uint8))


def sensor_input(encoded: np.ndarray, width: int) -> np.ndarray:
    """Exact separable box integral, matching the Android centered sensor grid."""
    h, w = encoded.shape[:2]
    units = min(width // 8, w // 8, h // 6)
    ow, oh = units * 8, units * 6
    if not units:
        raise ValueError('Input too small for 4:3 Bayer sampling')
    pitch = min(w / ow, h / oh)

    def integrate(a, n):
        edges = (len(a) - n * pitch) * 0.5 + np.arange(n + 1) * pitch
        edges = np.clip(edges, 0, len(a))
        i = np.minimum(edges.astype(int), len(a) - 1)
        prefix = np.concatenate([np.zeros_like(a[:1]), np.cumsum(a, axis=0)])
        values = prefix[i] + (edges - i)[:, None, None] * a[i]
        return np.diff(values, axis=0) / pitch

    rows = integrate(srgb_decode(encoded), oh)
    return srgb_encode(np.clip(integrate(rows.swapaxes(0, 1), ow).swapaxes(0, 1), 0, 1))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--input', type=Path, nargs='+', help='Your own sRGB JPEG/PNG photographs; omitted: synthetic chart')
    parser.add_argument('--output-dir', type=Path, default=Path('renders/harinezumi_2pp'))
    parser.add_argument('--max-edge', type=int, default=1024)
    parser.add_argument('--seed', type=int, default=220100)
    parser.add_argument('--grid-study', action='store_true',
                        help='Compare post-resize and pre-Bayer integration on a 4:3 scene')
    args = parser.parse_args()
    if not 32 <= args.max_edge <= 2048:
        parser.error('--max-edge must be between 32 and 2048 (reference renderer memory budget)')
    if args.seed < 0:
        parser.error('--seed must be nonnegative')
    # A fresh directory protects earlier comparisons and input photographs.
    args.output_dir.mkdir(parents=True, exist_ok=False)
    root = Path(__file__).resolve().parents[1]
    host_path = root / 'profiles/authoring/host_generic_srgb.json'
    profile_paths = [root / 'profiles/authoring' / name for name in [
        'toy_harinezumi_2pp_daylight_v0_5.json', 'toy_harinezumi_2pp_mono_v0_3.json']]
    pipelines = [ReferencePipeline(load_host_profile(host_path), load_toy_profile(p)) for p in profile_paths]
    manifest = {
        'purpose': 'Visual comparison; not a calibrated real-camera match',
        'backend': 'Python reference', 'seed': args.seed,
        'sampling': 'Linear pixel area before optics and Bayer' if args.grid_study else 'Input dimensions',
        'profiles': [{'path': str(p.relative_to(root)), 'sha256': hashlib.sha256(p.read_bytes()).hexdigest()}
                     for p in [host_path, *profile_paths]],
        'images': [],
    }
    for index, source_path in enumerate(args.input or [None]):
        if source_path:
            with Image.open(source_path) as opened:
                source = ImageOps.exif_transpose(opened).convert('RGB')
            source_hash = hashlib.sha256(source_path.read_bytes()).hexdigest()
        else:
            source, source_hash = diagnostic_chart(), None
        source.thumbnail((args.max_edge, args.max_edge), Image.Resampling.LANCZOS)
        array = np.asarray(source, dtype=np.float64) / 255
        if args.grid_study:
            if source.width * 3 != source.height * 4 or source.width < 1280:
                parser.error('--grid-study requires 4:3 input and --max-edge of at least 1280')
            def render(a, pipeline=pipelines[0]):
                result = pipeline.render_srgb(a, seed=args.seed).output_srgb
                return Image.fromarray(np.rint(np.clip(result, 0, 1)*255).astype(np.uint8))
            baseline = render(array)
            variants = [('Original grid', baseline),
                        ('Post-resize 960', baseline.resize((960, 720), Image.Resampling.LANCZOS)),
                        ('Sensor 960', render(sensor_input(array, 960))),
                        ('Sensor 640', render(sensor_input(array, 640))),
                        ('Sensor 1280', render(sensor_input(array, 1280))),
                        ('Mono 960', render(sensor_input(array, 960), pipelines[1]))]
            sheet = Image.new('RGB', (1440, 2 * 574), '#191b20')
            draw = ImageDraw.Draw(sheet)
            for j, (label, result) in enumerate(variants):
                result.save(args.output_dir / f'{index:02d}_{j}.png')
                x, y = j % 3 * 480, j // 3 * 574
                draw.text((x+12, y+10), label, fill='white')
                sheet.paste(result.resize((476, 357), Image.Resampling.LANCZOS), (x, y+32))
                w, h = result.size
                crop = result.crop((round(w*.35), round(h*.42), round(w*.65), round(h*.57)))
                sheet.paste(crop.resize((476, 178), Image.Resampling.NEAREST), (x, y+392))
            comparison = f'{index:02d}_grid.png'
            sheet.save(args.output_dir / comparison)
            manifest['images'].append(dict(source=str(source_path), source_sha256=source_hash,
                comparison=comparison, variants={k: list(v.size) for k, v in variants}))
            continue
        outputs = [source]
        for pipeline in pipelines:
            output = pipeline.render_srgb(array, seed=args.seed).output_srgb
            outputs.append(Image.fromarray(np.rint(np.clip(output, 0, 1)*255).astype(np.uint8)))
        labels = ['Input sRGB', 'DH 2++ color v0.5', 'DH 2++ mono v0.3']
        sheet = Image.new('RGB', (source.width*3, source.height+64), '#191b20')
        draw = ImageDraw.Draw(sheet)
        for column, (label, output) in enumerate(zip(labels, outputs)):
            output.save(args.output_dir / f'{index:02d}_{column}.png')
            draw.text((column*source.width+12, 10), label, fill='white')
            sheet.paste(output, (column*source.width, 32))
        draw.text((12, source.height+42), 'Synthetic diagnostic - no real camera reference' if source_path is None
                  else 'Same input and seed - public-sample approximation, not hardware calibration', fill='#d4d7dd')
        comparison = f'{index:02d}_comparison.png'
        sheet.save(args.output_dir / comparison)
        manifest['images'].append({'source': str(source_path) if source_path else 'synthetic_chart_v1',
                                   'source_sha256': source_hash, 'size': list(source.size), 'comparison': comparison})
    (args.output_dir / 'manifest.json').write_text(json.dumps(manifest, indent=2)+'\n')
    print(args.output_dir.resolve())


if __name__ == '__main__':
    main()
