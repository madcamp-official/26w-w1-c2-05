import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {createHash} from 'node:crypto'
import vm from 'node:vm'
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8')
test('extension ID matches client',()=>{
 const key=JSON.parse(read('extension/manifest.json')).key
 const id=createHash('sha256').update(Buffer.from(key,'base64')).digest('hex').slice(0,32).replace(/./g,x=>String.fromCharCode(97+parseInt(x,16)))
 assert.ok(read('public/scan.js').includes(id))
})
test('only requests from local top-level scanner open incognito',async()=>{
 let receive,windows=[]
 const chrome={runtime:{onMessageExternal:{addListener:fn=>receive=fn}},windows:{create:async opts=>windows.push(opts)}}
 vm.runInNewContext(read('extension/worker.js'),{chrome,URL})
 const send=(url,origin='http://127.0.0.1:3000',frameId=0)=>receive({action:'open',url},{origin,frameId},()=>{})
 send('javascript:alert(1)');send('https://example.org/','https://other.test');send('https://example.org/',undefined,1)
 assert.equal(windows.length,0)
 send('https://example.org/')
 assert.equal(windows.length,1);assert.equal(windows[0].incognito,true)
})
test('no preview or auto-removal',()=>{
 assert.doesNotMatch(read('public/index.html'),/<iframe/i)
 assert.doesNotMatch(read('extension/worker.js'),/uninstallSelf|chrome\.alarms/)
})
