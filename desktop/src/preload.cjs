const { contextBridge, ipcRenderer, webUtils } = require('electron');

contextBridge.exposeInMainWorld('bandu', {
  listBooks: () => ipcRenderer.invoke('books:list'),
  importBooks: () => ipcRenderer.invoke('books:import'),
  dropBooks: files => ipcRenderer.invoke('books:import', files.map(file => webUtils.getPathForFile(file)).filter(Boolean)),
  getBook: id => ipcRenderer.invoke('books:details', id),
  getChapter: (id, chapter) => ipcRenderer.invoke('books:chapter', id, chapter),
  saveProgress: (id, chapter, ratio) => ipcRenderer.invoke('books:progress', id, chapter, ratio),
  onClose: callback => { ipcRenderer.on('books:flush-request', async () => {
    try { await callback(); } finally { void ipcRenderer.invoke('books:flushed'); }
  }); },
  connectPhone: (address, password) => ipcRenderer.invoke('phone:connect', address, password),
  disconnectPhone: () => ipcRenderer.invoke('phone:disconnect'),
  getPhoneShelf: () => ipcRenderer.invoke('phone:shelf'),
  getPhoneBook: id => ipcRenderer.invoke('phone:book', id),
  getPhoneChapter: (id, chapter, cursor) => ipcRenderer.invoke('phone:chapter', id, chapter, cursor),
  agentSettings: () => ipcRenderer.invoke('agent:settings'),
  saveAgentSettings: settings => ipcRenderer.invoke('agent:save-settings', settings),
  openAgent: (source, id, sessionId) => ipcRenderer.invoke('agent:open', source, id, sessionId),
  askAgent: request => ipcRenderer.invoke('agent:ask', request),
  stopAgent: id => ipcRenderer.invoke('agent:stop', id),
  onAgentUpdate: callback => ipcRenderer.on('agent:update', (_event, requestId, update) => callback(requestId, update)),
});
