const fs=require('fs');
let JSDOM;
try { ({JSDOM}=require('jsdom')); }
catch (e) { ({JSDOM}=require('/home/hatch/workspace/tools/kasir-rajarasa/node_modules/jsdom')); }
const html=fs.readFileSync(require('path').join(__dirname,'..','www','index.html'),'utf8');
const calls=[]; const canvasTexts=[];
// Waktu tetap 10.00 WIB supaya validasi jam ambil deterministik.
const TETAP=Date.UTC(2026,11,18,3,0,0);
let upayaOrder=0;
let releaseMock={tag_name:'v1.8',body:'Perbaikan menu dan status.',html_url:'https://github.com/suromadu/RajaRasa-App/releases/tag/v1.8',assets:[{name:'apk-pembeli-raja-rasa-v1.8.apk',browser_download_url:'https://github.com/suromadu/RajaRasa-App/releases/download/v1.8/apk-pembeli-raja-rasa-v1.8.apk'}]};
let statusObj={id:'ord1',status:'selesai',total:33000,items:[{name:'Soto Ayam Biasa',qty:2,price:15000}],namaJam:'Budi, 12.30',pembeli:'Budi',selesaiPada:'2026-12-18T05:30:00.000Z',bayarStatus:'lunas',bayarMetode:'qris',bayarPada:'2026-12-18T05:30:00.000Z',strukKasirTersedia:true,strukKasirTerkirimPada:'2026-12-18T05:31:00.000Z'};
const dom=new JSDOM(html,{runScripts:'dangerously',url:'https://localhost/',beforeParse(w){
  w.Date=class extends Date{
    constructor(...a){super(...(a.length?a:[TETAP]));}
    static now(){return TETAP;}
  };
  try{
    w.localStorage.setItem('riwayatPesanan',JSON.stringify([{id:'lama',token:'rahasia-lama',status:'selesai'}]));
    w.localStorage.setItem('pesananAktif','{rusak');
  }catch(e){}
  w.HTMLCanvasElement.prototype.getContext=function(){return{fillStyle:'',strokeStyle:'',lineWidth:1,font:'',textAlign:'',
    fillRect(){},strokeRect(){},beginPath(){},moveTo(){},lineTo(){},stroke(){},setLineDash(){},drawImage(){},
    fillText(t){canvasTexts.push(String(t))}}};
  w.HTMLCanvasElement.prototype.toDataURL=()=>'data:image/png;base64,iVBORw0KGgo=';
  w.AndroidNative={
    http(id,url,method,headers,body){calls.push({url,method,headers,body});
      let status=200,obj={};
      if(url.includes('/api/menu')) obj=[
        {id:'a1',name:'Soto Ayam Biasa',price:15000,category:'makanan'},
        {id:'b2',name:'Es Teh Manis',price:3000,category:'minuman'},
        {id:'x1',name:'Tanpa Kategori',price:1000},
        {id:'x2',name:'',price:1000,category:'makanan'},
        {id:'x3',name:'Harga Rusak',price:'abc',category:'makanan'},
        {name:'Tanpa Id',price:1000,category:'makanan'},null];
      else if(url.includes('/pesan-api/order')){
        upayaOrder++;
        if(upayaOrder===1){setTimeout(()=>w.__httpDone(id,0,'{}','{"error":"timeout"}'),0);return;}
        status=201;obj={ok:true,id:'ord1',token:'tok123',status:'baru',total:33000,items:[{name:'Soto Ayam Biasa',qty:2,price:15000},{name:'Es Teh Manis',qty:1,price:3000}],namaJam:'Budi, 12.30'};}
      else if(url.includes('/pesan-api/struk')){setTimeout(()=>w.__httpDone(id,200,'{"content-type":"image/png"}','iVBORw0KGgoAAAANSUhEUg=='),0);return;}
      else if(url.includes('api.github.com/repos/')) obj=releaseMock;
      else if(url.includes('/pesan-api/status')) obj={ok:true,order:statusObj};
      setTimeout(()=>w.__httpDone(id,status,'{}',JSON.stringify(obj)),0);},
    simpanPesananAktif(...a){calls.push({simpan:a})},
    notify(...a){calls.push({notify:a})},
    openUrl(url){calls.push({openUrl:url})},
  };
}});
const w=dom.window, d=w.document;
const wait=()=>new Promise(r=>setTimeout(r,30));
const assert=(c,m)=>{if(!c)throw new Error(m);console.log('PASS',m)};
(async()=>{
  await wait();
  assert(d.body.textContent.includes('Soto Ayam Biasa'),'menu tampil');
  assert(d.body.textContent.includes('Lainnya')&&d.body.textContent.includes('Tanpa Kategori'),'menu tanpa category tampil sebagai Lainnya, tidak crash');
  assert(!d.body.textContent.includes('Harga Rusak')&&!d.body.textContent.includes('Tanpa Id'),'menu price/id rusak disaring');
  assert(html.includes('.qty button{width:48px;height:48px'),'tombol qty 48px');
  assert(!String(w.eval("store.get('riwayatPesanan')")).includes('rahasia-lama'),'migrasi riwayat lama: token dibuang');
  d.querySelector('[data-tambah="a1"]').click(); await wait();
  d.querySelector('[data-tambah="a1"]').click(); await wait();
  d.querySelector('[data-tambah="b2"]').click(); await wait();
  assert(d.getElementById('totalHarga').textContent==='Rp33.000','total keranjang Rp33.000');
  d.getElementById('nama').value='Budi';
  // Jam ambil sudah lewat / di luar jam buka ditolak sebelum kirim
  d.getElementById('jamAmbil').value='09:00';
  d.getElementById('btnPesan').click(); await wait();
  assert(d.getElementById('toast').textContent.includes('sudah lewat'),'jam ambil lewat ditolak pesan jelas');
  assert(!calls.some(c=>c.url&&c.url.includes('/pesan-api/order')),'jam lewat tidak terkirim ke server');
  assert(w.validasiJamAmbil('06:59').includes('07.00–20.00'),'jam 06.59 di luar jam buka');
  assert(w.validasiJamAmbil('20:01').includes('07.00–20.00'),'jam 20.01 di luar jam buka');
  assert(w.validasiJamAmbil('20:00')==='','jam 20.00 diterima');
  assert(w.validasiJamAmbil('09:57')==='','jam lewat 3 menit masih toleransi 5 menit');
  assert(w.validasiJamAmbil('')!=='','jam kosong ditolak');
  d.getElementById('jamAmbil').value='12:30';
  // Upaya pertama timeout: key sama dipakai retry, tidak ganda
  d.getElementById('btnPesan').click(); await wait(); await wait();
  assert(d.getElementById('toast').textContent.includes('tidak akan ganda'),'timeout: pesan retry tidak akan ganda');
  assert(d.getElementById('totalHarga').textContent==='Rp33.000','keranjang utuh setelah timeout');
  d.getElementById('btnPesan').click(); await wait(); await wait();
  const orderCalls=calls.filter(c=>c.url&&c.url.includes('/pesan-api/order'));
  assert(orderCalls.length===2,'retry terkirim setelah timeout');
  const kunci1=JSON.parse(orderCalls[0].body).idempotencyKey;
  const kunci2=JSON.parse(orderCalls[1].body).idempotencyKey;
  assert(/^[A-Za-z0-9_-]{16,128}$/.test(kunci1),'idempotency key format valid terkirim');
  assert(kunci1===kunci2,'retry memakai idempotency key yang sama');
  assert(JSON.parse(orderCalls[1].body).items.length===2,'pesanan terkirim 2 item');
  assert(!orderCalls[1].body.includes('15000'),'harga tidak dikirim APK');
  assert(calls.some(c=>c.simpan&&c.simpan[1]==='ord1'),'pesanan aktif disimpan native');
  assert(d.getElementById('statusPesanan').textContent.includes('Gambar struk dari kasir sudah diterima'),'status gambar struk kasir diterima tampil');
  const riwayat=JSON.parse(w.eval("store.get('riwayatPesanan')"));
  assert(riwayat.length===2&&!JSON.stringify(riwayat).includes('tok123')&&!JSON.stringify(riwayat).includes('rahasia-lama'),'riwayat tersimpan lokal tanpa token');
  // Token status/struk lewat header Authorization, bukan query string
  const statusCalls=calls.filter(c=>c.url&&c.url.includes('/pesan-api/status'));
  const strukCalls=()=>calls.filter(c=>c.url&&c.url.includes('/pesan-api/struk'));
  assert(statusCalls.length>=1&&statusCalls.every(c=>!c.url.includes('token=')
    &&JSON.parse(c.headers).authorization==='Bearer tok123'),'token status via header Bearer, tanpa query');
  assert(strukCalls().length===1&&!strukCalls()[0].url.includes('token=')
    &&JSON.parse(strukCalls()[0].headers).authorization==='Bearer tok123','token struk via header Bearer, tanpa query');
  d.getElementById('btnWa').click();
  assert(calls.some(c=>c.openUrl==='https://wa.me/628888703920'),'tombol WA nomor baru');
  assert(!!d.getElementById('btnStruk'),'tombol struk digital tampil');
  assert(typeof w.buatCanvasStruk==='function' || d.getElementById('btnStruk'),'fungsi struk ada');
  assert(d.getElementById('btnStruk').textContent.includes('Lihat Struk dari Kasir'),'tombol lihat struk dari kasir');
  await wait(); await wait();
  const imgStruk=d.querySelector('#pratinjauStruk img');
  assert(imgStruk&&imgStruk.src.startsWith('data:image/png;base64,iVBOR'),'gambar PNG kasir tampil apa adanya');
  assert(d.getElementById('btnSimpanStruk').textContent.includes('Simpan Struk dari Kasir'),'tombol simpan struk dari kasir');
  assert(d.getElementById('statusPesanan').textContent.includes('LUNAS · QRIS'),'badge LUNAS QRIS tampil');
  assert(calls.some(c=>c.notify&&String(c.notify[1]).includes('Struk dari kasir diterima')),'notifikasi struk kasir tiba');
  // Polling ulang data sama: tidak render ulang, struk tidak diunduh ulang,
  // polling berhenti karena selesai+struk+lunas
  await w.muatStatus(); await wait();
  assert(strukCalls().length===1,'struk kasir dari cache, tidak diunduh ulang tiap polling');
  assert(d.querySelector('#pratinjauStruk img')===imgStruk,'render status tidak diulang bila data sama');
  assert(w.eval('timerPollingStatus')===null,'polling berhenti setelah selesai+struk+lunas');
  d.getElementById('btnStruk').click(); await wait();
  assert(strukCalls().length===1&&d.querySelector('#pratinjauStruk img'),'tombol lihat struk memakai cache');
  canvasTexts.length=0;
  w.buatCanvasStruk({status:'selesai',total:33000,pembeli:'Budi',namaJam:'Budi, 12.30',items:[{name:'Soto Ayam Biasa',qty:2,price:15000}],bayarStatus:'lunas',bayarMetode:'qris',strukFinal:{bayar:'qris',selesaiPada:new Date().toISOString(),kasir:'Kasir Raja Rasa'}});
  assert(canvasTexts.some(t=>t.includes('STRUK PESANAN (sementara)')),'canvas fallback label sementara bukan final');
  assert(canvasTexts.some(t=>t.includes('Pembayaran: LUNAS (QRIS)')),'canvas pembayaran lunas qris');
  assert(canvasTexts.some(t=>t.startsWith('Selesai:')),'canvas jam selesai');
  canvasTexts.length=0;
  w.buatCanvasStruk({status:'siap',total:15000,pembeli:'Budi',namaJam:'Budi, 12.30',items:[{name:'Soto Ayam Biasa',qty:1,price:15000}]});
  assert(canvasTexts.includes('STRUK PESANAN (sementara)'),'canvas label struk pesanan sementara');
  assert(canvasTexts.some(t=>t.includes('Pembayaran: BELUM BAYAR')),'canvas belum bayar tampil');
  // Key baru setelah sukses + riwayat rusak tidak menghentikan alur sukses
  w.localStorage.setItem('riwayatPesanan','{rusak');
  d.querySelector('[data-tambah="a1"]').click(); await wait();
  d.getElementById('btnPesan').click(); await wait(); await wait();
  const orderCalls2=calls.filter(c=>c.url&&c.url.includes('/pesan-api/order'));
  assert(orderCalls2.length===3,'pesanan berikutnya terkirim');
  assert(JSON.parse(orderCalls2[2].body).idempotencyKey!==kunci1,'key baru setelah pesanan sukses');
  const riwayat2=JSON.parse(w.eval("store.get('riwayatPesanan')"));
  assert(riwayat2.length===1&&!JSON.stringify(riwayat2).includes('tok123'),'riwayat rusak direset aman tanpa token, alur sukses jalan');
  // Status batal: label tampil, tombol struk hilang, polling berhenti
  statusObj={...statusObj,status:'batal',strukKasirTersedia:false,bayarStatus:'belum',bayarMetode:null};
  await w.muatStatus(); await wait();
  assert(d.getElementById('statusPesanan').textContent.includes('Pesanan dibatalkan'),'label status batal tampil');
  assert(!d.getElementById('btnStruk'),'tombol struk hilang saat batal');
  assert(w.eval('timerPollingStatus')===null,'polling berhenti saat batal');
  // Menu gagal: pesan error + tombol Coba lagi yang memuat ulang
  let menuUpaya=0;
  const dom2=new JSDOM(html,{runScripts:'dangerously',url:'https://localhost/',beforeParse(w2){
    w2.AndroidNative={http(id,url,method,headers,body){
      menuUpaya++;
      if(menuUpaya===1) setTimeout(()=>w2.__httpDone(id,500,'{}','{"error":"server"}'),0);
      else setTimeout(()=>w2.__httpDone(id,200,'{}',JSON.stringify([{id:'a1',name:'Soto Ayam Biasa',price:15000,category:'makanan'}])),0);
    }};
  }});
  await wait();
  const d2=dom2.window.document;
  assert(!!d2.getElementById('btnCobaMenu'),'menu gagal tampil tombol Coba lagi');
  d2.getElementById('btnCobaMenu').click(); await wait(); await wait();
  assert(d2.body.textContent.includes('Soto Ayam Biasa'),'menu tampil setelah Coba lagi');
  // Update GitHub Releases: placeholder aman, versi baru popup, lama tidak
  assert(d.getElementById('versiApp').textContent==='1.7','versi app 1.7 tampil di Info');
  assert(!!d.getElementById('btnCekUpdate'),'tombol Cek Update di Info');
  assert(w.eval('GITHUB_REPO')==='suromadu/RajaRasa-App','GITHUB_REPO repo resmi Kang');
  w.eval("GITHUB_REPO='OWNER/REPO'");
  d.getElementById('popupUpdate').classList.remove('tampil');
  const githubSebelumPlaceholder=calls.filter(c=>c.url&&c.url.includes('api.github.com')).length;
  await w.cekUpdate(false); await wait();
  assert(calls.filter(c=>c.url&&c.url.includes('api.github.com')).length===githubSebelumPlaceholder,'placeholder OWNER/REPO tidak fetch GitHub');
  assert(!d.getElementById('popupUpdate').classList.contains('tampil'),'placeholder tidak popup error');
  w.eval("GITHUB_REPO='suromadu/RajaRasa-App'");
  await w.cekUpdate(false); await wait();
  assert(calls.some(c=>c.url==='https://api.github.com/repos/suromadu/RajaRasa-App/releases/latest'),'cek release latest GitHub');
  assert(d.getElementById('popupUpdate').classList.contains('tampil'),'popup update versi lebih baru tampil');
  assert(d.getElementById('versiUpdate').textContent.includes('1.8'),'popup menyebut versi 1.8');
  assert(d.getElementById('catatanUpdate').textContent.includes('Perbaikan menu'),'catatan rilis tampil');
  d.getElementById('btnDownloadUpdate').click(); await wait();
  assert(calls.some(c=>c.openUrl==='https://github.com/suromadu/RajaRasa-App/releases/download/v1.8/apk-pembeli-raja-rasa-v1.8.apk'),'tombol Download membuka asset APK release');
  assert(!d.getElementById('popupUpdate').classList.contains('tampil'),'popup tertutup setelah Download');
  releaseMock={...releaseMock,tag_name:'v1.6',body:'Versi lama'};
  await w.cekUpdate(false); await wait();
  assert(!d.getElementById('popupUpdate').classList.contains('tampil'),'release lebih lama tidak popup');
  assert(d.getElementById('toast').textContent.includes('Sudah versi terbaru'),'cek manual versi lama: sudah terbaru');
  // Otomatis maks 1x/6 jam
  const githubCalls=()=>calls.filter(c=>c.url&&c.url.includes('api.github.com')).length;
  const sebelumAuto=githubCalls();
  releaseMock={...releaseMock,tag_name:'v1.9'};
  await w.cekUpdate(true); await wait();
  assert(githubCalls()===sebelumAuto,'cek otomatis ditahan throttle 6 jam');
  w.localStorage.setItem('cekUpdateTerakhir',String(w.Date.now()-7*60*60*1000));
  await w.cekUpdate(true); await wait();
  assert(githubCalls()===sebelumAuto+1&&d.getElementById('popupUpdate').classList.contains('tampil'),'cek otomatis jalan setelah 6 jam dan popup');
  d.getElementById('btnNantiUpdate').click();
  assert(!d.getElementById('popupUpdate').classList.contains('tampil'),'tombol Nanti menutup popup');
  console.log('ALL PASS'); process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});
