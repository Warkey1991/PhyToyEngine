// Render the local layouts at store resolution. No remote resources or typefaces.
const {chromium}=require('playwright');
const sharp=require('sharp');
const fs=require('node:fs');
const path=require('node:path');
const {pathToFileURL}=require('node:url');
const assert=require('node:assert/strict');
const root=__dirname;
const dir=path.join(root,'en-US');
const phone=path.join(dir,'phone');
const names=['pocket-digicam','camera-collection','darkroom','fisheye','8mm','date-stamp','import','instant-frames'];
const file=i=>i===8?path.join(dir,'feature-1024x500.png'):path.join(phone,'0'+(i+1)+'-'+names[i]+'.png');
async function render(){
  fs.mkdirSync(phone,{recursive:true});
  const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',headless:true,args:['--disable-gpu','--force-color-profile=srgb','--disable-background-networking']});
  try {
    const p=await browser.newPage({viewport:{width:1080,height:1920},deviceScaleFactor:1});
    p.on('pageerror',e=>console.error(e));
    await p.route(/^https?:/,r=>r.abort());
    await p.goto(pathToFileURL(path.join(root,'campaign.html')).href);
    await p.evaluate(async()=>{await document.fonts.ready;await Promise.all([...document.images].map(el=>el.decode()))});
    const count=await p.locator('section').count();assert.equal(count,9);
    for (let i=0;i<count;i++){
      const item=p.locator('section').nth(i);
      await item.evaluate(s=>{for(const el of document.querySelectorAll('section'))el.style.display=el===s?'block':'none'});
      const overflow=await item.evaluate(s=>Array.from(s.querySelectorAll('[data-check]')).filter(n=>{let r=n.getBoundingClientRect();return r.right>s.clientWidth||r.left<0||r.bottom>s.clientHeight}).map(n=>n.textContent));
      assert.equal(overflow.length,0,'Text out of bounds '+overflow);
      const png=await p.screenshot({clip:{x:0,y:0,width:i===8?1024:1080,height:i===8?500:1920},animations:'disabled'});
      await sharp(png).removeAlpha().toColourspace('srgb').png({compressionLevel:8}).toFile(file(i));
      console.log(path.basename(file(i)));
    }
  }finally{await browser.close()}
}
async function check(){
  const entries=[];
  for(let i=0;i<=8;i++){
    const f=file(i),m=await sharp(f).metadata();
    assert.deepEqual([m.width,m.height,m.channels,m.depth,m.hasAlpha],[i===8?1024:1080,i===8?500:1920,3,'uchar',false]);
    assert(fs.statSync(f).size < 8*1024*1024);
    if(i<8)entries.push({input:await sharp(f).resize(324,576).png().toBuffer(),left:20+i%4*344,top:20+Math.floor(i/4)*596});
  }
  await sharp({create:{width:1396,height:1212,channels:3,background:'#242321'}}).composite(entries).jpeg({quality:94,chromaSubsampling:'4:4:4'}).toFile(path.join(root,'overview.jpg'));
  console.log('Verified eight phone PNGs and one feature graphic.');
}
(async()=>{if(!process.argv.includes('--verify'))await render();await check()})().catch(e=>{console.error(e);process.exitCode=1});
