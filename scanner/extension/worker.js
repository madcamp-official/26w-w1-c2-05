const origins=['http://127.0.0.1:3000','http://localhost:3000']
chrome.runtime.onMessageExternal.addListener((msg,sender,reply)=>{
 if(!origins.includes(sender.origin)||sender.frameId!==0||msg?.action!=='open'||typeof msg.url!=='string')return
 let u
 try{u=new URL(msg.url)}catch{return}
 if(!['https:','http:'].includes(u.protocol)||u.username||u.password)return
 chrome.windows.create({url:u.href,incognito:true}).then(()=>reply({ok:true}),()=>reply({ok:false}))
 return true
})
