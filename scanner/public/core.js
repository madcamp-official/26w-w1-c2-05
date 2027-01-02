export function classify(raw){
 const value=raw.trim()
 if(/^WIFI:/i.test(value)){
  const fields={}
  for(const m of value.slice(5).matchAll(/([A-Z]+):((?:\\.|[^;\\])*)(?:;|$)/gi))
   fields[m[1].toUpperCase()]=m[2].replace(/\\(.)/g,'$1')
  return {kind:'Wi-Fi',fields}
 }
 if(/^https?:\/\//i.test(value)){
  try{
   const u=new URL(value)
   if(!u.username&&!u.password&&u.hostname&&!/[\x00-\x20\\]/.test(value))return {kind:'웹 주소',url:u.href,host:u.hostname}
  }catch{}
  return {kind:'확인이 필요한 주소'}
 }
 return {kind:/^tel:/i.test(value)?'전화번호':/^mailto:/i.test(value)?'이메일':/^BEGIN:VCARD/i.test(value)?'연락처':'텍스트'}
}
export function flags(url){
 const u=new URL(url),h=u.hostname
 const result=[]
 if(u.protocol==='http:')result.push('암호화되지 않은 HTTP 연결')
 if(h.includes('xn--'))result.push('국제화 도메인 · 유사 문자 확인 필요')
 if(/^[\d.]+$|^\[/.test(h))result.push('IP 주소로 연결')
 if(u.port)result.push('기본 포트가 아닌 주소')
 if(/(^|\.)(bit\.ly|t\.co|tinyurl\.com|is\.gd)$/i.test(h))result.push('단축 주소 · 최종 목적지 미확인')
 if(/\.(apk|exe|msi|dmg|scr|mobileconfig)$/i.test(u.pathname))result.push('설치 파일 링크')
 if([...u.searchParams.values()].some(x=>/^https?:/i.test(x)))result.push('다른 주소가 포함된 링크')
 return result
}
