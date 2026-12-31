const { contextBridge, ipcRenderer } = require("electron");

contextBridge.exposeInMainWorld("freefall", {
  getState: () => ipcRenderer.invoke("state:get"),
  pair: (input) => ipcRenderer.invoke("pair", input),
  connect: () => ipcRenderer.invoke("connect"),
  disconnect: () => ipcRenderer.invoke("disconnect"),
  forget: () => ipcRenderer.invoke("forget"),
  saveSettings: (input) => ipcRenderer.invoke("settings:save", input),
  onState: (callback) => {
    const listener = (_event, state) => callback(state);
    ipcRenderer.on("state:update", listener);
    return () => ipcRenderer.removeListener("state:update", listener);
  },
  onActivity: (callback) => {
    const listener = (_event, entry) => callback(entry);
    ipcRenderer.on("activity:add", listener);
    return () => ipcRenderer.removeListener("activity:add", listener);
  }
});
