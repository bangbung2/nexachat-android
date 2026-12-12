#!/usr/bin/env python3
# Tambahkan "jembatan" app Android ke worker.js NexaChat.  Pakai:  python patch_worker.py worker.js
import sys
p = sys.argv[1] if len(sys.argv) > 1 else "worker.js"
s = open(p, encoding="utf-8").read()
if "NexaApp" in s:
    print("Sudah di-patch sebelumnya."); sys.exit(0)

R = [
 ('$("connectionText").textContent="Terhubung";var saved=localStorage.getItem("chat_room");',
  '$("connectionText").textContent="Terhubung";if(window.NexaApp)try{NexaApp.onLogin(state.token,state.me.usernameKey)}catch(e){}'
  'var qs=new URLSearchParams(location.search);var saved=qs.get("room")||localStorage.getItem("chat_room");'
  'state.autoAnswer=qs.get("answer")||"";if(location.search)history.replaceState(null,"","/");'),
 ('function logoutLocal(){',
  'function logoutLocal(){if(window.NexaApp)try{NexaApp.onLogout()}catch(e){}'),
 ('async function pollIncomingCall(){if(!state.token||state.currentCall||state.incomingCall||state.callPollBusy)return;',
  'async function pollIncomingCall(){if(state.incomingCall&&!state.currentCall&&!state.callPollBusy){state.callPollBusy=true;'
  'try{var st=await api("/api/calls/"+encodeURIComponent(state.incomingCall.id));if(["ended","rejected","cancelled","missed","failed"].indexOf(st.call.status)>=0){state.callStatus=st.call.status;updateCallUi();setTimeout(resetCallState,900)}}catch(e){}'
  'finally{state.callPollBusy=false}return}'
  'if(!state.token||state.currentCall||state.incomingCall||state.callPollBusy)return;'),
 ('setCallScreen("incoming",data.call);',
  'setCallScreen("incoming",data.call);if(state.autoAnswer&&state.autoAnswer===data.call.id){state.autoAnswer="";setTimeout(acceptIncomingCall,150)}'),
 ('function setCallScreen(mode,call){',
  'function setCallScreen(mode,call){if(window.NexaApp)try{NexaApp.callState(true)}catch(e){}'),
 ('function resetCallState(){',
  'function resetCallState(){if(window.NexaApp)try{NexaApp.callState(false)}catch(e){}'),
 ('function notifyNew(msg){if(Notification.permission==="granted")',
  'function notifyNew(msg){if(window.Notification&&Notification.permission==="granted")'),
 ('document.hidden&&Notification.permission==="granted"',
  'document.hidden&&window.Notification&&Notification.permission==="granted"'),
 ('initTheme();setupAuth();setupEvents();setupPwa();',
  'window.nexaAnswer=function(id){state.autoAnswer=id;if(state.incomingCall&&state.incomingCall.id===id){state.autoAnswer="";acceptIncomingCall()}else pollIncomingCall()};'
  'window.nexaOpenRoom=function(id){if(state.rooms.some(function(r){return r.id===id})){setSideView("chats");openRoom(id,true)}};'
  'initTheme();setupAuth();setupEvents();setupPwa();'),
 ('nexachat-shell-v13-camera-switch-fixed', 'nexachat-shell-v14-app'),
]
for a, b in R:
    n = s.count(a)
    if n != 1:
        print("GAGAL (ditemukan %d kali): %s" % (n, a[:70])); sys.exit(1)
    s = s.replace(a, b)
open(p, "w", encoding="utf-8").write(s)
print("OK - worker.js berhasil di-patch. Deploy ulang worker-nya.")
