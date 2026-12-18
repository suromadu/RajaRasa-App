const fs=require('fs'),path=require('path'),os=require('os'),vm=require('vm');
const src=fs.readFileSync(process.env.HOME+'/workspace/tools/wa-bot/index.js','utf8');
const start=src.indexOf("if (requestUrl.pathname === '/webproxy/api/orders/struk'");
const end=src.indexOf("res.writeHead(404",start);
const block=src.slice(start,end);
const dir=fs.mkdtempSync(path.join(os.tmpdir(),'struk-up-'));
const orders=[{id:'ord/evil..1',status:'selesai'}];
let saved=0;
const ctx={fs,path,Buffer,console,
 strukOrdersDir:dir,
 namaFileStrukOrder:(id)=>String(id||'').replace(/[^a-zA-Z0-9_-]/g,'_').slice(0,80)+'.png',
 sotoOrders:orders, simpanPesananSoto:()=>saved++, log:()=>{},
 proxyReadBody:async(req)=>Buffer.from(JSON.stringify(req._data)),
 cors:{}};
vm.createContext(ctx);
async function run(data){
  ctx.requestUrl=new URL('http://x/webproxy/api/orders/struk');
  ctx.req={method:'POST',_data:data};
  ctx.res={status:0,body:'',writeHead(s){this.status=s},end(b){this.body=b||''}};
  await vm.runInContext(`(async()=>{ ${block} })()`,ctx);
  return ctx.res;
}
(async()=>{
  const assert=(c,m)=>{if(!c)throw new Error(m);console.log('PASS',m)};
  const png=Buffer.concat([Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]),Buffer.alloc(200,7)]);
  let r=await run({id:'ord/evil..1',pngBase64:png.toString('base64')});
  assert(r.status===200&&orders[0].strukKasir&&orders[0].strukKasir.ukuran===png.length,'upload PNG valid diterima + strukKasir tercatat');
  const file=path.join(dir,orders[0].strukKasir.file);
  assert(fs.readFileSync(file).equals(png)&&!orders[0].strukKasir.file.includes('/'),'file tersimpan nama tersanitasi di struk-orders');
  r=await run({id:'ord/evil..1',pngBase64:Buffer.from('bukan png sama sekali......').toString('base64')});
  assert(r.status===400,'bukan PNG ditolak magic bytes');
  const besar=Buffer.concat([Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]),Buffer.alloc(701*1024,1)]);
  r=await run({id:'ord/evil..1',pngBase64:besar.toString('base64')});
  assert(r.status===400,'PNG >700KB ditolak');
  r=await run({id:'tidak-ada',pngBase64:png.toString('base64')});
  assert(r.status===400,'order tidak ada ditolak');
  console.log('ALL PASS');
})().catch(e=>{console.error(e);process.exit(1)});
