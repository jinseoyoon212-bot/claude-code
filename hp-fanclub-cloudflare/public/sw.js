/* Service worker: shows push notifications. The push itself carries no text;
   we ask the server what is waiting for this device. */
self.addEventListener('install',()=>self.skipWaiting());
self.addEventListener('activate',e=>e.waitUntil(self.clients.claim()));
self.addEventListener('push',e=>{e.waitUntil((async()=>{
  let items=[];
  try{const sub=await self.registration.pushManager.getSubscription();
    if(sub){const r=await fetch('/api/push/peek',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({endpoint:sub.endpoint})});
      if(r.ok)items=(await r.json()).items||[]}}catch(err){}
  const wins=await self.clients.matchAll({type:'window',includeUncontrolled:true});
  const watching=wins.some(c=>c.visibilityState==='visible'&&c.focused);
  if(watching)items=items.filter(i=>i.tag!=='chat');   // already looking at the page
  if(!items.length){
    if(watching||(await self.registration.getNotifications()).length)return;
    items=[{title:'Harry Potter Fan Club',body:'There is something new on the board.',tag:'more',tab:'board'}]}
  for(const i of items)await self.registration.showNotification(i.title,{body:i.body,tag:i.tag,renotify:true,icon:'/logo.png',badge:'/logo.png',data:{tab:i.tab}})
})())});
self.addEventListener('notificationclick',e=>{e.notification.close();const tab=(e.notification.data&&e.notification.data.tab)||'board';
  e.waitUntil((async()=>{const wins=await self.clients.matchAll({type:'window',includeUncontrolled:true});
    if(wins.length){const c=wins[0];await c.focus();c.postMessage({tab});return}
    await self.clients.openWindow('/#'+tab)})())});
