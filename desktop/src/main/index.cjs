const { app, BrowserWindow, dialog, ipcMain, Menu, protocol, safeStorage, session } = require('electron');
const fs = require('node:fs/promises');
const path = require('node:path');
const { Library } = require('./library.cjs');
const { Phone } = require('./phone-client.cjs');
const { ReaderAgent } = require('./reader-agent.mjs');

const scheme = 'bandu';
const home = 'bandu://desktop/index.html';
const contentPolicy = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
protocol.registerSchemesAsPrivileged([{ scheme, privileges: { standard: true, secure: true } }]);
app.setName('Bandu Desktop');

const files = {
  '/index.html': ['src/renderer/index.html', 'text/html; charset=utf-8'],
  '/renderer.js': ['src/renderer/renderer.js', 'text/javascript; charset=utf-8'],
  '/reader-agent.js': ['build/reader-agent.js', 'text/javascript; charset=utf-8'],
  '/styles.css': ['src/renderer/styles.css', 'text/css; charset=utf-8'],
  '/bandu.png': ['assets/bandu.png', 'image/png'],
};

let window;
let library;
let phone;
let readerAgent;
let quitAfterWrites = false;
let finishClosing;

function closePhone() {
  phone?.close();
  phone = null;
}

function currentPhone() {
  if (!phone?.protocolVersion) throw new Error('请先连接手机。');
  return phone;
}

function bookId(id) {
  if (typeof id !== 'string' || !/^book:[A-Za-z0-9-]+$/.test(id)) throw new Error('找不到这本手机书籍。');
  return id;
}

function handle(channel, callback) {
  ipcMain.handle(channel, (event, ...args) => {
    const sender = event.senderFrame;
    if (event.sender !== window?.webContents || sender?.parent !== null || sender.url !== home) {
      throw new Error('无法验证请求来源。');
    }
    return callback(...args);
  });
}

function registerActions() {
  handle('books:list', () => library.pending.then(() => library.list()));
  handle('books:import', async files => {
    if (!files) {
      const result = await dialog.showOpenDialog(window, {
        title: '导入 EPUB',
        properties: ['openFile', 'multiSelections'],
        filters: [{ name: 'EPUB 电子书', extensions: ['epub'] }],
      });
      if (result.canceled) return null;
      files = result.filePaths;
    }
    if (!Array.isArray(files) || files.length > 100 || files.some(file => typeof file !== 'string' || !path.isAbsolute(file))) {
      throw new Error('每次最多可以导入 100 个 EPUB 文件。');
    }
    return library.import(files);
  });
  handle('books:details', id => library.details(id));
  handle('books:chapter', (id, chapter) => library.chapter(id, chapter));
  handle('books:progress', (id, chapter, ratio) => library.saveProgress(id, chapter, ratio));
  handle('books:flushed', () => finishClosing?.());

  handle('agent:settings', () => readerAgent.settings());
  handle('agent:save-settings', value => readerAgent.saveSettings(value));
  handle('agent:open', (source, id, sessionId) => readerAgent.open(source, id, sessionId));
  handle('agent:ask', request => {
    const view = window.webContents;
    return readerAgent.ask(request, update => {
      if (!view.isDestroyed()) view.send('agent:update', request.requestId, update);
    });
  });
  handle('agent:stop', id => { if (typeof id === 'string') readerAgent.stop(id); });

  handle('phone:connect', async (address, password) => {
    closePhone();
    const connection = new Phone(address, password);
    phone = connection;
    try {
      await connection.initialize();
      return await connection.shelf();
    } catch (error) {
      if (phone === connection) closePhone();
      throw error;
    }
  });
  handle('phone:disconnect', () => {
    closePhone();
  });
  handle('phone:shelf', () => currentPhone().shelf());
  handle('phone:book', id => currentPhone().book(bookId(id)));
  handle('phone:chapter', (id, chapter, cursor) => {
    const args = { book_id: bookId(id), max_characters: 6000 };
    if (chapter !== null) {
      if (typeof chapter !== 'string' || chapter.length > 80) throw new Error('手机目录位置无效。');
      args.chapter_id = chapter;
    }
    if (cursor) {
      if (!Number.isSafeInteger(cursor.segment_index) || cursor.segment_index < 0 ||
          !Number.isSafeInteger(cursor.character_offset) || cursor.character_offset < 0) {
        throw new Error('手机正文位置无效。');
      }
      Object.assign(args, { segment_index: cursor.segment_index, character_offset: cursor.character_offset });
    }
    return currentPhone().tool('read_book_content', args);
  });
}

function createWindow() {
  window = new BrowserWindow({
    width: 1240,
    height: 820,
    minWidth: 700,
    minHeight: 540,
    title: '伴读',
    backgroundColor: '#f1f4f6',
    icon: path.join(app.getAppPath(), 'assets/bandu.png'),
    webPreferences: {
      preload: path.join(app.getAppPath(), 'src/preload.cjs'),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
    },
  });
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  window.webContents.on('will-navigate', event => event.preventDefault());
  const current = window;
  let readyToClose = false;
  let closeTimer;
  window.on('close', event => {
    if (readyToClose || current.webContents.isDestroyed() || current.webContents.isCrashed()) return;
    event.preventDefault();
    if (closeTimer) return;
    finishClosing = () => {
      clearTimeout(closeTimer);
      finishClosing = null;
      readyToClose = true;
      if (!current.isDestroyed()) current.close();
    };
    closeTimer = setTimeout(finishClosing, 900);
    current.webContents.send('books:flush-request');
  });
  window.on('closed', () => {
    clearTimeout(closeTimer);
    finishClosing = null;
    window = null;
    readerAgent.stop();
    closePhone();
  });
  return window.loadURL(home);
}

if (!app.requestSingleInstanceLock()) app.exit();
else {
  app.on('second-instance', () => {
    if (window?.isMinimized()) window.restore();
    window?.focus();
  });
  app.whenReady().then(async () => {
    if (process.platform === 'win32') app.setAppUserModelId('cn.aibandu.desktop');
    Menu.setApplicationMenu(null);
    library = new Library(path.join(app.getPath('userData'), 'books'));
    await library.load();
    readerAgent = new ReaderAgent(path.join(app.getPath('userData'), 'reader-agent'), library, currentPhone, safeStorage);
    session.defaultSession.setPermissionRequestHandler((_web, _permission, callback) => callback(false));
    session.defaultSession.setPermissionCheckHandler(() => false);
    protocol.handle(scheme, async request => {
      const url = new URL(request.url);
      if (url.host !== 'desktop' || request.method !== 'GET') return new Response(null, { status: 404 });
      try {
        if (url.pathname === '/book-image') {
          const image = await library.image(url.searchParams.get('book'), url.searchParams.get('path'));
          if (!image) return new Response(null, { status: 404 });
          return new Response(image.bytes, {
            headers: { 'Content-Type': image.type, 'Cache-Control': 'private, max-age=86400', 'X-Content-Type-Options': 'nosniff' },
          });
        }
        const file = Object.hasOwn(files, url.pathname) && files[url.pathname];
        if (!file) return new Response(null, { status: 404 });
        return new Response(await fs.readFile(path.join(app.getAppPath(), file[0])), {
          headers: { 'Content-Type': file[1], 'Content-Security-Policy': contentPolicy },
        });
      } catch {
        return new Response(null, { status: 404 });
      }
    });
    registerActions();
    await createWindow();
    app.on('activate', () => { if (!window) void createWindow(); });
  }).catch(error => {
    dialog.showErrorBox('伴读无法启动', error.message);
    app.quit();
  });
  app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });
  app.on('before-quit', event => {
    if (quitAfterWrites || !library) return;
    event.preventDefault();
    readerAgent?.stop();
    Promise.allSettled([library.pending, readerAgent?.active?.done]).then(() => {
      quitAfterWrites = true;
      app.quit();
    });
  });
}
