const fs=require('fs'), vm=require('vm'), {Readable}=require('stream');
const src=fs.readFileSync('/home/hatch/workspace/tools/wa-bot/index.js','utf8');
const start=src.indexOf('// --- API publik APK pembeli');
const end=src.indexOf('// Halaman status saja');
const code=src.slice(start,end);
let orders=[]; let open=true;
const os=require('os'), path=require('path');
const strukDir=fs.mkdtempSync(path.join(os.tmpdir(),'struk-orders-'));
// Waktu tetap 12.00 WIB supaya validasi jam ambil deterministik.
const TETAP=Date.UTC(2026,11,18,5,0,0);
class TanggalTetap extends Date{
  constructor(...a){super(...(a.length?a:[TETAP]));}
  static now(){return TETAP;}
}
const ctx={require, console, Buffer, fs, path, log:()=>{}, Date:TanggalTetap,
 DIR:strukDir,
 strukOrdersDir:strukDir,
 namaFileStrukOrder:(id)=>String(id||'').replace(/[^a-zA-Z0-9_-]/g,'_').slice(0,80)+'.png', SOTO:{buka:7,tutup:20}, jamBukaSoto:()=>open,
 ambilMenuSoto:async()=>[{id:'a1',name:'Soto Ayam Biasa',price:15000,category:'makanan'},{id:'b2',name:'Es Teh Manis',price:3000,category:'minuman'}],
 sotoOrders:orders,
 catatPesananSoto:({pembeli,namaJam,pesanan,total,sumber,tokenHash,catatan,idempotencyKeyHash,idempotencyPayloadHash})=>{
   const o={id:'id'+orders.length,waktu:new Date().toISOString(),pembeli,namaJam,items:pesanan.map(h=>({name:h.item.name,qty:h.qty,price:h.item.price})),total,status:'baru',sumber,tokenHash,catatan,idempotencyKeyHash:idempotencyKeyHash||'',idempotencyPayloadHash:idempotencyPayloadHash||''};
   orders.unshift(o); return o;}};
vm.createContext(ctx); vm.runInContext(code,ctx);
function req(method,body,ip='1.2.3.4',headers={}){const r=Readable.from(body?[Buffer.from(JSON.stringify(body))]:[]);r.method=method;r.headers={'x-forwarded-for':ip,...headers};r.socket={remoteAddress:ip};return r;}
function res(){return{status:0,body:'',headers:{},writeHead(s,h){this.status=s;this.headers=h||{}},end(b){this.body=b||''}};}
(async()=>{
 const assert=(c,m)=>{if(!c)throw new Error(m);console.log('PASS',m)};
 const KUNCI='kunci-uji-0123456789abcdef0123456789abcdef';
 const payload={nama:'Budi',jamAmbil:'12.30',idempotencyKey:KUNCI,items:[{id:'a1',qty:2,price:1},{id:'b2',qty:1,price:1}]};
 // harga palsu dikoreksi server
 let r=res(); await ctx.handlePesanApi(req('POST',payload),r,new URL('http://x/pesan-api/order'));
 let j=JSON.parse(r.body); console.log(r.status,j); assert(r.status===201&&j.total===33000,'harga server 33000 bukan harga APK');
 const ord1=orders.find(o=>o.id===j.id);
 assert(j.token&&ord1.tokenHash&&!JSON.stringify(ord1).includes(j.token),'token hash saja tersimpan');
 assert(ord1.idempotencyKeyHash&&!JSON.stringify(ord1).includes(KUNCI),'idempotency key hanya hash tersimpan');
 assert(fs.existsSync(path.join(strukDir,'.pesan-api-secret')),'secret pesan-api persisten dibuat');
 assert(!JSON.stringify(orders).includes(fs.readFileSync(path.join(strukDir,'.pesan-api-secret'),'utf8').trim()),'secret tidak ikut tersimpan di order');
 // retry key+isi sama: pesanan sama, token sama, tidak kena rate limit jeda
 r=res(); await ctx.handlePesanApi(req('POST',payload),r,new URL('http://x/pesan-api/order'));
 let jr=JSON.parse(r.body);
 assert(r.status===201&&jr.duplikat===true&&jr.id===j.id&&jr.token===j.token&&orders.length===1,'retry idempotency kembalikan pesanan+token sama tanpa order baru/rate limit');
 // retry tetap dijawab walau warung keburu tutup
 open=false;
 r=res(); await ctx.handlePesanApi(req('POST',payload),r,new URL('http://x/pesan-api/order'));
 assert(r.status===201&&JSON.parse(r.body).id===j.id,'retry idempotency tetap dijawab saat tutup');
 open=true;
 // key sama isi beda ditolak
 r=res(); await ctx.handlePesanApi(req('POST',{...payload,items:[{id:'a1',qty:1}]}),r,new URL('http://x/pesan-api/order'));
 assert(r.status===409&&orders.length===1,'key sama isi beda 409');
 // format key tidak valid
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'12.30',idempotencyKey:'pendek',items:[{id:'a1',qty:1}]},'9.9.9.1'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===400,'format idempotency key tidak valid ditolak');
 // client lama tanpa key tetap bisa pesan
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Sari',jamAmbil:'12.30',items:[{id:'a1',qty:1}]},'9.9.9.2'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===201&&JSON.parse(r.body).token,'order tanpa key (client lama) tetap diterima');
 // status: header Authorization Bearer, query lama tetap kompatibel
 r=res(); await ctx.handlePesanApi(req('GET',null,'1.2.3.4',{authorization:'Bearer '+j.token}),r,new URL(`http://x/pesan-api/status?id=${j.id}`));
 assert(r.status===200&&JSON.parse(r.body).order.status==='baru','status token header Bearer');
 r=res(); await ctx.handlePesanApi(req('GET',null,'1.2.3.4',{authorization:'Bearer salah'}),r,new URL(`http://x/pesan-api/status?id=${j.id}`));
 assert(r.status===404,'status token header salah ditolak');
 r=res(); await ctx.handlePesanApi(req('GET'),r,new URL(`http://x/pesan-api/status?id=${j.id}&token=${j.token}`));
 assert(r.status===200&&JSON.parse(r.body).order.status==='baru','status token query lama tetap jalan');
 r=res(); await ctx.handlePesanApi(req('GET'),r,new URL(`http://x/pesan-api/status?id=${j.id}&token=salah`));
 assert(r.status===404,'token salah ditolak');
 assert(src.includes("'Access-Control-Allow-Headers': 'content-type, authorization'"),'CORS izinkan header authorization');
 // struk final dari kasir terekspos di status
 ord1.status='selesai'; ord1.selesaiPada=new Date().toISOString();
 ord1.strukFinal={bayar:'qris',selesaiPada:ord1.selesaiPada,kasir:'Kasir Raja Rasa'};
 r=res(); await ctx.handlePesanApi(req('GET',null,'1.2.3.4',{authorization:'Bearer '+j.token}),r,new URL(`http://x/pesan-api/status?id=${j.id}`));
 let sf=JSON.parse(r.body).order.strukFinal;
 assert(r.status===200&&sf&&sf.bayar==='qris'&&sf.kasir==='Kasir Raja Rasa'&&sf.selesaiPada,'strukFinal qris terekspos di status');
 assert(src.includes("bayarValid = ['tunai', 'qris']")&&src.includes('order.strukFinal = {'),'bot validasi bayar tunai/qris + simpan strukFinal');
 ord1.bayarStatus='lunas'; ord1.bayarMetode='qris'; ord1.bayarPada=new Date().toISOString();
 r=res(); await ctx.handlePesanApi(req('GET'),r,new URL(`http://x/pesan-api/status?id=${j.id}&token=${j.token}`));
 let ob=JSON.parse(r.body).order;
 assert(ob.bayarStatus==='lunas'&&ob.bayarMetode==='qris'&&ob.bayarPada,'bayarStatus lunas terekspos di status');
 assert(src.includes("'/webproxy/api/orders/bayar'")&&src.includes('Pembayaran diterima, pesananmu *LUNAS*'),'bot endpoint bayar + notifikasi WA lunas');
 // gambar struk kasir: status ekspos ketersediaan tanpa path, unduh hanya token benar
 const pngKasir=Buffer.concat([Buffer.from([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a]),Buffer.from('isi-struk-kasir')]);
 fs.writeFileSync(path.join(strukDir,ord1.id+'.png'),pngKasir);
 ord1.strukKasir={file:ord1.id+'.png',terkirimPada:new Date().toISOString(),ukuran:pngKasir.length};
 r=res(); await ctx.handlePesanApi(req('GET'),r,new URL(`http://x/pesan-api/status?id=${j.id}&token=${j.token}`));
 ob=JSON.parse(r.body).order;
 assert(ob.strukKasirTersedia===true&&ob.strukKasirTerkirimPada&&!JSON.stringify(ob).includes(strukDir),'status ekspos strukKasirTersedia tanpa path server');
 r=res();
 await ctx.handlePesanApi(req('GET',null,'1.2.3.4',{authorization:'Bearer '+j.token}),r,new URL(`http://x/pesan-api/struk?id=${j.id}`));
 assert(r.status===200&&Buffer.isBuffer(r.body)&&r.body.equals(pngKasir)&&r.headers['Content-Type']==='image/png','unduh PNG struk kasir token header Bearer');
 r=res();
 await ctx.handlePesanApi(req('GET'),r,new URL(`http://x/pesan-api/struk?id=${j.id}&token=${j.token}`));
 assert(r.status===200&&Buffer.isBuffer(r.body)&&r.body.equals(pngKasir),'unduh PNG struk kasir token query lama');
 r=res(); await ctx.handlePesanApi(req('GET'),r,new URL(`http://x/pesan-api/struk?id=${j.id}&token=salah`));
 assert(r.status===404,'unduh struk token salah ditolak');
 assert(src.includes("'/webproxy/api/orders/struk'")&&src.includes('magicPng')&&src.includes('700 * 1024')&&src.includes('struk-orders'),'bot upload struk terproteksi + validasi PNG maks 700KB');
 // honeypot (ip beda agar bukan rate)
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Bot',jamAmbil:'12.30',website:'spam',items:[{id:'a1',qty:1}]},'5.5.5.5'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===400,'honeypot ditolak');
 // luar jam
 open=false; r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'12.30',items:[{id:'a1',qty:1}]},'6.6.6.6'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===403,'luar jam ditolak'); open=true;
 // rate limit jeda 10 detik ip sama untuk pesanan BARU
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'12.30',items:[{id:'a1',qty:1}]}),r,new URL('http://x/pesan-api/order'));
 assert(r.status===429,'rate limit jeda pesanan baru');
 // qty berlebihan
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'12.30',items:[{id:'a1',qty:99}]},'7.7.7.7'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===400,'qty berlebihan ditolak');
 // jam ambil sudah lewat (sekarang 12.00 WIB), toleransi 5 menit, batas 07.00-20.00
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'11.00',items:[{id:'a1',qty:1}]},'8.8.8.1'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===400&&JSON.parse(r.body).error.includes('sudah lewat'),'jam ambil lewat ditolak pesan jelas');
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'11.57',items:[{id:'a1',qty:1}]},'8.8.8.2'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===201,'jam ambil lewat 3 menit masih toleransi');
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'20.00',items:[{id:'a1',qty:1}]},'8.8.8.3'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===201,'jam ambil 20.00 diterima');
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'20.01',items:[{id:'a1',qty:1}]},'8.8.8.4'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===400,'jam ambil 20.01 ditolak');
 r=res(); await ctx.handlePesanApi(req('POST',{nama:'Budi',jamAmbil:'06.59',items:[{id:'a1',qty:1}]},'8.8.8.5'),r,new URL('http://x/pesan-api/order'));
 assert(r.status===400,'jam ambil 06.59 ditolak');
 // status batal/ditolak dari kasir + notifikasi WA ke pembeliJid
 const awalStatus=src.indexOf("if (requestUrl.pathname === '/webproxy/api/orders/status'");
 const akhirStatus=src.indexOf("if (requestUrl.pathname === '/webproxy/api/orders/bayar'",awalStatus);
 assert(awalStatus>0&&akhirStatus>awalStatus,'blok orders/status ditemukan');
 const blokStatus=src.slice(awalStatus,akhirStatus);
 const orderBatal={id:'ord-batal',status:'dibuat',items:[{name:'Soto Ayam Biasa',qty:1,price:15000}],total:15000,namaJam:'Budi, 12.30',pembeliJid:'pembeli@s.whatsapp.net',bayarStatus:'belum',bayarMetode:null};
 const terkirim=[];
 const ctx2={fs,path,Buffer,console,log:()=>{},
   strukOrdersDir:strukDir,
   namaFileStrukOrder:(id)=>String(id||'').replace(/[^a-zA-Z0-9_-]/g,'_').slice(0,80)+'.png',
   sotoOrders:[orderBatal],simpanPesananSoto:()=>{},
   proxyReadBody:async(req)=>Buffer.from(JSON.stringify(req._data)),
   botSockets:{soto:{}},healthSoto:{connected:true},
   kirimSoto:async(sock,jid,msg)=>{terkirim.push({jid,msg});},
   SOTO:{nama:'Soto Ayam Raja Rasa Lamongan'},SOTO_FOOTER:'\n\n_Bot Soto_',
   rp:(n)=>'Rp'+Number(n).toLocaleString('id-ID'),cors:{}};
 vm.createContext(ctx2);
 async function ubahStatus(data){
   ctx2.requestUrl=new URL('http://x/webproxy/api/orders/status');
   ctx2.req={method:'POST',_data:data};
   ctx2.res={status:0,body:'',writeHead(s){this.status=s},end(b){this.body=b||''}};
   await vm.runInContext(`(async()=>{ ${blokStatus} })()`,ctx2);
   return ctx2.res;
 }
 r=await ubahStatus({id:'ord-batal',status:'batal'});
 assert(r.status===200&&orderBatal.status==='batal','kasir bisa set status batal');
 assert(terkirim.length===1&&terkirim[0].msg.includes('dibatalkan'),'notifikasi WA batal terkirim ke pembeliJid');
 r=await ubahStatus({id:'ord-batal',status:'ngawur'});
 assert(r.status===400&&orderBatal.status==='batal','status tidak valid ditolak');
 r=await ubahStatus({id:'ord-batal',status:'ditolak'});
 assert(r.status===200&&orderBatal.status==='ditolak'&&terkirim.some(t=>t.msg.includes('ditolak')),'kasir bisa set status ditolak + notifikasi WA');
 console.log('ALL PASS');
})().catch(e=>{console.error(e);process.exit(1)});
