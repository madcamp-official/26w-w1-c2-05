import http from 'node:http'
import {createHmac,randomBytes} from 'node:crypto'
const secret=randomBytes(32),cache=new Map()
setInterval(()=>{for(const [k,v] of cache)if(v.until<=Date.now())cache.delete(k)},30000).unref()
import {readFile} from 'node:fs/promises'
import {classify} from './public/core.js'
const files={'/':'index.html','/app':'app.html','/style.css':'style.css','/core.js':'core.js','/scan.js':'scan.js','/jsqr.js':'jsqr.js','/screen1.png':'screen1.png','/screen2.png':'screen2.png','/screen3.png':'screen3.png'}
const types={html:'text/html',css:'text/css',js:'text/javascript',png:'image/png'}
const key=process.env.SAFE_BROWSING_KEY
export async function handler(req,res){
 res.setHeader('Cache-Control','no-store')
 res.setHeader('Referrer-Policy','no-referrer')
 res.setHeader('X-Content-Type-Options','nosniff')
 res.setHeader('Content-Security-Policy',"default-src 'self'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'none'; img-src 'self' blob:; media-src 'self' blob:")
 const reply=(status,obj)=>{res.writeHead(status,{'Content-Type':'application/json'});res.end(JSON.stringify(obj))}
 try{
 if(req.url==='/api/check'&&req.method==='POST'){
  if(req.headers['content-type']!=='application/json'||req.headers['sec-fetch-site']==='cross-site')return reply(403,{})
  let data=''
  req.setEncoding('utf8')
  for await(const part of req){data+=part;if(data.length>8192)return reply(413,{})}
  let input
  try{input=JSON.parse(data)?.url}catch{}
  if(typeof input!=='string'||!classify(input).url)return reply(400,{})
  if(!key)return reply(503,{reason:'no-key'})
  const url=new URL(input)
  url.hash=''
  const id=createHmac('sha256',secret).update(url.href).digest('hex')
  const hit=cache.get(id)
  if(hit?.until>Date.now())return reply(200,{flagged:hit.flagged})
  if(cache.size>=5000)return reply(503,{})
  const endpoint=new URL('https://safebrowsing.googleapis.com/v5/urls:search')
  endpoint.searchParams.set('alt','json')
  endpoint.searchParams.set('urls',url.href)
  const r=await fetch(endpoint,{headers:{'X-Goog-Api-Key':key},signal:AbortSignal.timeout(5000),redirect:'error'})
  if(!r.ok)return reply(502,{})
  const report=await r.json()
  if(!report||report.error||typeof report!=='object'||Array.isArray(report)||('threats' in report&&!Array.isArray(report.threats)))return reply(502,{})
  const flagged=!!report.threats?.length
  const ttl=parseFloat(report.cacheDuration)
  if(Number.isFinite(ttl)&&ttl>0)cache.set(id,{flagged,until:Date.now()+ttl*1000})
  return reply(200,{flagged})
 }
 if(req.method!=='GET'||!Object.hasOwn(files,req.url))return reply(404,{})
 const file=files[req.url]
 const bytes=await readFile(new URL('./public/'+file,import.meta.url))
 res.writeHead(200,{'Content-Type':types[file.split('.').pop()]+'; charset=utf-8'})
 res.end(bytes)
 }catch{reply(req.url==='/api/check'?502:404,{})}
}
if(process.argv[1] && process.argv[1].endsWith('server.js')){
 const server=http.createServer(handler)
 server.on('error',e=>{console.error(e.code==='EADDRINUSE'?'Port 3000 is busy. Close the old server first.':e.message);process.exitCode=1})
 server.listen(3000,'127.0.0.1',()=>console.log('SecretQR http://127.0.0.1:3000  |  Stop: Ctrl+C'))
}
