import {classify,flags} from './core.js'
const extensionId='obmihgejcnlngnkikjnbfhomeldiniad', storeUrl=''
const $=id=>document.getElementById(id),video=document.querySelector('video'),canvas=document.createElement('canvas'),ctx=canvas.getContext('2d',{willReadFrequently:true})
let camera=true,token=0,item={},copyText='',blocked=false
function stop(){
 token++
 video.srcObject?.getTracks().forEach(t=>t.stop())
 video.srcObject=null
 video.hidden=$('stop').hidden=true
 $('prompt').hidden=false
 canvas.width=canvas.height=0
}
function reset(){
 stop();item={};copyText='';blocked=false
 for(const id of ['host','value','report','kind','status'])$(id).textContent=''
 $('file').value=''
 $('steps').hidden=$('fallback').hidden=$('result').hidden=true
 $('empty').hidden=false
 $('normal').disabled=$('secret').disabled=$('check').disabled=false
 $('reveal').textContent='비밀번호 보기'
}
function mode(cam){
 reset();camera=cam
 $('cam').classList.toggle('active',cam)
 $('fileTab').classList.toggle('active',!cam)
 $('hint').textContent=cam?'QR 코드를 카메라에 비춰주세요':'이미지를 끌어놓거나 붙여넣으세요'
 $('start').textContent=cam?'카메라 시작':'이미지 선택'
}
function display(raw){
 reset()
 item=classify(raw)
 $('result').hidden=false;$('empty').hidden=true
 $('kind').textContent=item.kind
 $('host').textContent=item.host||item.fields?.S||''
 $('links').hidden=!item.url
 $('reveal').hidden=!item.fields?.P
 if(item.fields){
  copyText=item.fields.P||item.fields.S||''
  $('copy').textContent=item.fields.P?'비밀번호 복사':'네트워크 이름 복사'
  wifi(false)
 }else{
  copyText=item.url||raw
  $('copy').textContent='복사'
  $('value').textContent=copyText
 }
 $('status').textContent='인식 완료 · 다시 스캔하면 결과가 교체돼요.'
}
function wifi(show){
 const f=item.fields
 $('value').textContent='보안 방식 · '+(f.T||'미확인')+'\n비밀번호 · '+(f.P?(show?f.P:'••••••'):'없음')
 $('reveal').textContent=show?'비밀번호 숨기기':'비밀번호 보기'
}
$('reveal').onclick=()=>wifi($('reveal').textContent==='비밀번호 보기')
$('copy').onclick=async()=>{try{await navigator.clipboard.writeText(copyText);$('status').textContent='클립보드에 복사했어요.'}catch{$('status').textContent='내용을 직접 선택해 복사해주세요.'}}
async function decode(src,w,h){
 const scale=Math.min(1,1600/Math.max(w,h))
 canvas.width=Math.round(w*scale);canvas.height=Math.round(h*scale)
 ctx.drawImage(src,0,0,canvas.width,canvas.height)
 if(window.jsQR)return window.jsQR(ctx.getImageData(0,0,canvas.width,canvas.height).data,canvas.width,canvas.height)?.data
 if(window.BarcodeDetector)return (await new BarcodeDetector({formats:['qr_code']}).detect(canvas))[0]?.rawValue
 throw Error('decoder')
}
async function scanImage(file){
 mode(false)
 if(!file||!['image/png','image/jpeg','image/webp'].includes(file.type)||file.size>12*1024*1024){$('status').textContent='12MB 이하 PNG, JPG, WebP를 선택하세요.';return}
 const id=token
 let img
 try{
  img=await createImageBitmap(file)
  if(id!==token)return
  const raw=await decode(img,img.width,img.height)
  if(id!==token)return
  if(raw)display(raw)
  else $('status').textContent='QR을 찾지 못했어요. 코드를 더 크게 잘라보세요.'
 }catch{if(id===token)$('status').textContent='이미지 또는 QR 모듈을 읽을 수 없어요.'}
 finally{img?.close();if(id===token){canvas.width=0;$('file').value=''}}
}
$('start').onclick=async()=>{
 if(!camera){$('file').click();return}
 reset()
 const id=token
 $('status').textContent='카메라 권한을 허용해주세요.'
 try{
  const stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:'environment'}},audio:false})
  if(id!==token){stream.getTracks().forEach(t=>t.stop());return}
  video.srcObject=stream;video.hidden=$('stop').hidden=false;$('prompt').hidden=true
  await video.play()
  if(id!==token)return
  $('status').textContent='스캔 중 · 코드를 화면 가운데에 맞춰주세요.'
  while(id===token){
   if(video.videoWidth){
    const raw=await decode(video,video.videoWidth,video.videoHeight)
    if(id!==token)return
    if(raw){display(raw);return}
   }
   await new Promise(r=>setTimeout(r,160))
  }
 }catch(e){if(id===token){stop();$('status').textContent=e.message==='decoder'?'QR 모듈 설치가 필요해요. npm install을 확인하세요.':'카메라 권한과 HTTPS 연결을 확인하거나 이미지를 선택하세요.'}}
}
$('clear').onclick=reset;$('stop').onclick=reset
$('cam').onclick=()=>mode(true);$('fileTab').onclick=()=>mode(false)
$('file').onchange=e=>scanImage(e.target.files[0])
window.ondragover=e=>e.preventDefault()
window.ondrop=e=>{e.preventDefault();scanImage(e.dataTransfer.files[0])}
window.onpaste=e=>{if(e.clipboardData.files.length)scanImage(e.clipboardData.files[0])}
window.onpagehide=reset
document.onvisibilitychange=()=>{if(document.hidden&&!item.kind){stop();$('status').textContent='카메라가 꺼져 있어요.'}}
function allow(){
 if(!item.url||blocked||$('check').disabled)return false
 const reasons=flags(item.url)
 return !reasons.length||confirm(reasons.join('\n')+'\n'+item.host+' 사이트를 열까요?')
}
$('normal').onclick=()=>{if(allow())window.open(item.url,'_blank','noopener,noreferrer')}
$('guide').onclick=()=>{$('steps').hidden=false}
$('dismiss').onclick=()=>{$('fallback').hidden=true;$('steps').hidden=true}
$('secret').onclick=async()=>{
 if(!allow())return
 $('fallback').hidden=true
 const current=item
 try{
  if(!extensionId)throw Error()
  const res=await window.chrome.runtime.sendMessage(extensionId,{action:'open',url:item.url})
  if(!res?.ok)throw Error()
 }catch{if(item===current){$('fallback').hidden=false;if(storeUrl){$('store').href=storeUrl;$('store').hidden=false}}}
}
$('check').onclick=async()=>{
 const current=item
 const reasons=flags(item.url)
 const report=$('report')
 const explain=reasons.length?'\n'+reasons.join('\n'):'\n주소 형식에서 특이점 없음'
 $('check').disabled=true
 report.textContent='검사 중…'+explain
 try{
  const r=await fetch('/api/check',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({url:item.url}),signal:AbortSignal.timeout(8000)})
  const result=await r.json()
  if(current!==item)return
  if(!r.ok||typeof result.flagged!=='boolean')throw Error()
  blocked=result.flagged
  $('normal').disabled=$('secret').disabled=blocked
  if(blocked)$('fallback').hidden=true
  report.textContent=(blocked?'위험 의심 · Google 목록에 일치하는 주소가 있어 열기를 차단했어요.':(reasons.length?'주의 · ':'')+'Google 목록에서 위협 미탐지 · 안전을 보장하지 않아요.')+explain+'\n최종 이동 주소와 페이지 내용은 검사하지 않아요.'
 }catch{if(current===item)report.textContent='외부 검사 미완료 · 주소 형식만 확인했어요.'+explain}
 finally{if(current===item)$('check').disabled=false}
}
