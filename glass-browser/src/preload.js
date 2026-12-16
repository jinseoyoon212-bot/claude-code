const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('glass', {
  platform: process.platform,
  win: (action) => ipcRenderer.send('win', action),
  setTheme: (theme) => ipcRenderer.send('theme', theme),
  on: (channel, cb) => {
    const allowed = ['command', 'open-tab', 'win:state', 'win:focus'];
    if (!allowed.includes(channel)) return;
    ipcRenderer.on(channel, (_e, data) => cb(data));
  },
});
