// Export the transparent Tovi master to Play and Android resource sizes.
// Run with Node and sharp. The Pomi flavor owns its own launcher artwork.
const fs = require('node:fs/promises');
const path = require('node:path');
const assert = require('node:assert/strict');
const sharp = require('sharp');
const project = path.resolve(__dirname, '..');
const android = path.join(project, 'android');
const main = path.join(android, 'sample/src/main');
const res = path.join(main, 'res');
const market = path.join(android, 'market');
const artwork = path.join(market, 'tovi');
const store = path.join(project, 'release/store-assets');
const master = path.join(artwork, 'camera-master.svg');
const densities = {mdpi:1, hdpi:1.5, xhdpi:2, xxhdpi:3, xxxhdpi:4};
const verify = process.argv.includes('--verify');
const transparent = {r:0, g:0, b:0, alpha:0};
const png = image => image.withIccProfile('srgb').png({compressionLevel:9}).toBuffer();
const square = (size, background) => sharp({create:{width:size,height:size,channels:4,background}});

async function exportFile(file, bytes) {
  if (verify) assert((await fs.readFile(file)).equals(bytes), 'Stale icon: '+file);
  else await fs.writeFile(file, bytes);
}

// Supersample the same vector paths at every size, including the smallest mipmaps.
function raster(svg, width) {
  return sharp(Buffer.from(svg), {density:288}).resize(width);
}

async function render() {
  const colors = await fs.readFile(path.join(res, 'values/colors.xml'),'utf8');
  const bg = colors.match(/name="launcher_background">(#\w+)</)[1];
  const camera = (await fs.readFile(master,'utf8')).trim();
  await exportFile(path.join(artwork,'camera-master.png'),await png(raster(camera,1600)));

  // Align the 400 × 280 artwork to the approved 512 × 512 store layout.
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512" role="img">
  <title>Tovi Camera</title>
  <desc>Black camera with a T cutout, red shutter and ivory lens ring.</desc>
  <rect width="512" height="512" fill="${bg}"/>
  <g transform="translate(56 113)">
${camera}
  </g>
</svg>\n`;
  await exportFile(path.join(store,'store-icon.svg'),Buffer.from(svg));
  const icon = await png(raster(svg,512));
  const meta = await sharp(icon).metadata();
  assert.deepEqual([meta.width,meta.height,meta.channels,meta.space,meta.hasProfile],[512,512,4,'srgb',true]);
  assert.equal((await sharp(icon).stats()).isOpaque,true);
  assert(icon.length<=1024*1024);
  for(const file of [path.join(market,'ic_launcher-playstore.png'),path.join(main,'ic_launcher-playstore.png'),
    path.join(store,'store-icon.png')]) await exportFile(file,icon);

  if (!verify && process.env.TOVI_EXPORT_DIR) {
    const large = await png(raster(svg,1024));
    await exportFile(path.join(process.env.TOVI_EXPORT_DIR,'Tovi-1024.png'),large);
  }

  for(const [density,scale] of Object.entries(densities)) {
    const dir = path.join(res,'mipmap-'+density);
    const size = 108*scale;
    const input = await raster(camera,56*scale).png().toBuffer();
    const foreground = await square(size,transparent).composite([{input,left:26*scale,top:Math.round(34*scale)}])
      .webp({lossless:true}).toBuffer();
    const alpha = await sharp(foreground).extractChannel('alpha').raw().toBuffer();
    for(let i=0;i<alpha.length;i++) {
      if(alpha[i]<32) continue;
      const x = (i%size+.5)/scale-54;
      const y = (Math.floor(i/size)+.5)/scale-54;
      assert(Math.hypot(x,y)<=33,'Adaptive safe area exceeded in '+density);
    }
    await exportFile(path.join(dir,'ic_launcher_foreground.webp'),foreground);
    // Supersample legacy launcher masks before reducing to each target size.
    for(const round of [false,true]) {
      const radius = round ? 256 : 112;
      const mask = Buffer.from(`<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512"><rect width="512" height="512" rx="${radius}"/></svg>`);
      const clipped = await sharp(icon).composite([{input:mask,blend:'dest-in'}]).png().toBuffer();
      const bytes = await sharp(clipped).resize(48*scale).webp({lossless:true}).toBuffer();
      await exportFile(path.join(dir,round?'ic_launcher_round.webp':'ic_launcher.webp'),bytes);
    }
  }
  console.log(verify?'Verified':'Exported', 'Tovi artwork, 3 store PNGs, 1 SVG and 15 Android WebPs.');
}
render().catch(error=>{console.error(error);process.exitCode=1});
