// 앱 화면에 필요한 최소 기능만 노출 (Node.js 전체를 열지 않음)
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('playnestDesktop', {
  fetchText: (url) => ipcRenderer.invoke('pn:fetch-text', String(url)),
  openExternal: (url) => ipcRenderer.invoke('pn:open-external', String(url)),
  setAdBlock: (on) => ipcRenderer.invoke('pn:set-adblock', Boolean(on)),
  preconnect: (url) => ipcRenderer.invoke('pn:preconnect', String(url)),
});
