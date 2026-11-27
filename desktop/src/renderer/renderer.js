const api = window.bandu;
const app = document.querySelector('#app');
const workspace = document.querySelector('#workspace');
const notice = document.querySelector('#notice');
const navigation = document.querySelector('#navigation');
const railBottom = document.querySelector('#rail-bottom');

const shapes = {
  shelf: 'M4 4h4v16H4z M11 4h4v16h-4z M16 6l3-1 4 14-3 1z',
  phone: 'M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z M11 18h2',
  plus: 'M12 5v14 M5 12h14',
  book: 'M12 7v14 M12 7C9 4 6 4 3 5v14c3-1 6-1 9 2 3-3 6-3 9-2V5c-3-1-6-1-9 2z',
  search: 'M10.5 17.5a7 7 0 1 1 0-14 7 7 0 0 1 0 14z M16 16l5 5',
  left: 'M19 12H5 M12 19l-7-7 7-7',
  right: 'M5 12h14 M12 5l7 7-7 7',
  list: 'M9 6h11 M9 12h11 M9 18h11 M4 6h.01 M4 12h.01 M4 18h.01',
  moon: 'M20.5 14.2A8 8 0 0 1 9.8 3.5a8.7 8.7 0 1 0 10.7 10.7z',
  sun: 'M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8z M12 2v2 M12 20v2 M2 12h2 M20 12h2 M5 5l1.5 1.5 M17.5 17.5 19 19 M5 19l1.5-1.5 M17.5 6.5 19 5',
  refresh: 'M20 11a8 8 0 0 0-14-5L3 9 M3 4v5h5 M4 13a8 8 0 0 0 14 5l3-3 M21 20v-5h-5',
  file: 'M5 3h9l5 5v13H5z M14 3v6h5 M8 14h8 M8 17h6',
  close: 'm6 6 12 12 M18 6 6 18',
};

let localBooks = null;
let activeView = 'local';
let phone = null;
let connectingPhone = false;
let phoneFeedback = '';
let reader = null;
let route = 0;
let busyImport = false;
let importButtons = [];
let notificationTimer;
let fontSize = Number(localStorage.getItem('font-size'));
if (![18, 20, 22, 24, 26, 28].includes(fontSize)) fontSize = 22;
let theme = localStorage.getItem('theme') === 'dark' ? 'dark' : 'light';
document.documentElement.dataset.theme = theme;

function element(tag, className, ...content) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  node.append(...content.filter(item => item !== null && item !== undefined));
  return node;
}

function icon(name) {
  const ns = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(ns, 'svg');
  const path = document.createElementNS(ns, 'path');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('class', 'icon');
  path.setAttribute('d', shapes[name]);
  svg.append(path);
  return svg;
}

function button(label, onClick, options = {}) {
  const node = element('button', options.className || 'button', options.icon && icon(options.icon),
    options.iconOnly ? null : label);
  node.type = 'button';
  if (options.iconOnly) {
    node.title = label;
    node.setAttribute('aria-label', label);
  }
  node.addEventListener('click', onClick);
  return node;
}

function message(text, error = false) {
  clearTimeout(notificationTimer);
  notice.replaceChildren(element('span', '', text),
    button('关闭提示', () => { notice.hidden = true; }, { icon: 'close', iconOnly: true, className: 'icon-button' }));
  notice.classList.toggle('error', error);
  notice.hidden = false;
  if (!error) notificationTimer = setTimeout(() => { notice.hidden = true; }, 4200);
}

function errorText(error) {
  return String(error.message || error).replace(/^Error invoking remote method '[^']+': (?:Error: )?/, '');
}

function markNavigation() {
  navigation.replaceChildren(
    button('本地书架', () => void showLibrary(), { icon: 'shelf', className: 'nav-link' }),
    button('连接手机', () => void showPhone(), { icon: 'phone', className: 'nav-link' }),
  );
  navigation.children[activeView === 'phone' ? 1 : 0].setAttribute('aria-current', 'page');
  railBottom.replaceChildren();
  const themeButton = button(theme === 'dark' ? '浅色模式' : '深色模式', toggleTheme, {
    icon: theme === 'dark' ? 'sun' : 'moon', className: 'nav-link',
  });
  railBottom.append(themeButton);
}

function toggleTheme() {
  theme = theme === 'dark' ? 'light' : 'dark';
  localStorage.setItem('theme', theme);
  document.documentElement.dataset.theme = theme;
  if (reader) updateThemeControl(reader.themeButton);
  else {
    markNavigation();
    railBottom.firstElementChild.focus();
  }
}

function updateThemeControl(control) {
  const label = theme === 'dark' ? '浅色模式' : '深色模式';
  control.replaceChildren(icon(theme === 'dark' ? 'sun' : 'moon'));
  control.title = label;
  control.setAttribute('aria-label', label);
}

function moveTo(view, isReader = false) {
  const previous = reader;
  reader = null;
  if (previous) void persist(previous);
  activeView = view;
  route += 1;
  notice.hidden = true;
  app.classList.toggle('reading', isReader);
  workspace.scrollTop = 0;
  importButtons = [];
  if (!isReader) markNavigation();
  return route;
}

function toolbar(label, ...actions) {
  return element('header', 'toolbar', element('span', 'location', label), element('div', 'actions', ...actions));
}

function heading(title, description) {
  return element('div', 'page-heading', element('h1', '', title), element('p', 'muted', description));
}

function importControl(className) {
  const control = button(busyImport ? '正在导入…' : '导入 EPUB', () => void importBooks(),
    { icon: 'plus', className });
  control.disabled = busyImport;
  control.title = '导入 EPUB (Ctrl+O)';
  importButtons.push(control);
  return control;
}

function imageUrl(id, path) {
  return '/book-image?' + new URLSearchParams({ book: id, path });
}

function cover(book) {
  const fallback = element('div', 'cover-fallback tone-' + (Number.parseInt(book.id.slice(0, 2), 16) % 4),
    element('span', 'cover-title', book.title), book.author && element('span', 'cover-author', book.author));
  const box = element('div', 'cover', fallback);
  box.setAttribute('aria-hidden', 'true');
  if (book.cover) {
    const image = element('img', 'cover-image');
    image.alt = '';
    image.src = imageUrl(book.id, book.cover);
    image.addEventListener('error', () => image.remove());
    box.append(image);
  }
  return box;
}

function percentage(book) {
  const position = book.progress;
  return position ? Math.floor((position.chapter + position.ratio) / book.chapterCount * 100) : 0;
}

function featuredBook(book) {
  const percentageRead = percentage(book);
  const progress = element('progress', 'progress-meter');
  progress.max = 100;
  progress.value = percentageRead;
  progress.setAttribute('aria-label', '阅读进度');
  const description = '第 ' + (book.progress.chapter + 1) + ' / ' + book.chapterCount + ' 节 · ' + percentageRead + '%';
  return element('section', 'featured',
    cover(book),
    element('div', 'featured-details', element('h2', '', book.title),
      element('p', 'muted', [book.author, description].filter(Boolean).join(' · ')), progress,
      button('继续阅读', () => void openLocal(book.id), { icon: 'right', className: 'button primary forward' })));
}

function shelfBook(book) {
  const extra = book.progress ? percentage(book) + '%' : '';
  const open = button(book.title, () => void openLocal(book.id), { className: 'book-card' });
  open.replaceChildren(cover(book), element('strong', 'book-name', book.title),
    element('span', 'book-meta', book.author || '未知作者', extra && element('span', '', extra)));
  open.title = book.title;
  return open;
}

function renderLibrary() {
  importButtons = [];
  const top = toolbar('', importControl('button primary'));
  if (localBooks === null) {
    workspace.replaceChildren(top, element('div', 'page', heading('本地书架', '正在加载书架…')));
    return;
  }
  const count = localBooks.length;
  const page = element('div', 'page shelf-page',
    heading('本地书架', count ? '共 ' + count + ' 本电子书' : '导入 EPUB 后，即可在电脑上离线阅读。'));
  if (count === 0) {
    const empty = element('section', 'drop-zone',
      element('div', 'empty-icon', icon('book')),
      element('h2', '', '添加第一本书'),
      element('p', 'muted', '拖入 EPUB 文件，或从电脑中选择。'),
      importControl('button primary'));
    page.append(empty);
  } else {
    const latest = localBooks.filter(book => book.progress).sort((a, b) => b.progress.updatedAt - a.progress.updatedAt)[0];
    if (latest) page.append(featuredBook(latest));
    const input = element('input');
    input.type = 'search';
    input.placeholder = '搜索书名或作者';
    input.setAttribute('aria-label', input.placeholder);
    const results = element('div', 'book-grid');
    const update = () => {
      const query = input.value.trim().toLocaleLowerCase();
      const found = localBooks.filter(book => [book.title, book.author].some(text => text.toLocaleLowerCase().includes(query)));
      results.replaceChildren(...found.map(shelfBook));
      if (!found.length) results.append(element('p', 'muted empty-result', '没有匹配的书籍。'));
    };
    input.addEventListener('input', update);
    update();
    page.append(element('section', 'shelf-results',
      element('div', 'section-heading', element('h2', '', '全部书籍'), element('label', 'search', icon('search'), input)),
      results));
  }
  workspace.replaceChildren(top, page);
}

async function showLibrary() {
  const currentRoute = moveTo('local');
  renderLibrary();
  try {
    localBooks = await api.listBooks();
    if (route === currentRoute) renderLibrary();
  } catch (error) {
    if (route === currentRoute) message(errorText(error), true);
  }
}

async function importBooks(files) {
  if (busyImport || activeView !== 'local' || app.classList.contains('reading')) return;
  busyImport = true;
  for (const control of importButtons) {
    control.disabled = true;
    control.replaceChildren(icon('plus'), '正在导入…');
  }
  try {
    const result = await (files ? api.dropBooks(files) : api.importBooks());
    if (!result) return;
    localBooks = result.books;
    const newCount = result.imported.filter(book => !book.duplicate).length;
    const duplicateCount = result.imported.length - newCount;
    const notes = [
      newCount && '已导入 ' + newCount + ' 本书',
      duplicateCount && duplicateCount + ' 本已在书架上',
      ...result.failures.map(failure => failure.name + ' · ' + failure.reason),
    ].filter(Boolean);
    if (notes.length) message(notes.join('；'), result.failures.length > 0);
  } catch (error) {
    message(errorText(error), true);
  } finally {
    busyImport = false;
    if (activeView === 'local' && !app.classList.contains('reading')) renderLibrary();
  }
}

function field(label, control) {
  return element('label', 'field', element('span', '', label), control);
}

function renderPhone() {
  const page = element('div', 'page phone-page');
  if (phone) renderPhoneShelf(page);
  else renderPhonePairing(page);
}

function renderPhoneShelf(page) {
  const refresh = button('刷新书架', async () => {
    refresh.disabled = true;
    try {
      const refreshed = await api.getPhoneShelf();
      if (activeView === 'phone' && !reader && refresh.isConnected) {
        phone = refreshed;
        renderPhone();
      }
    } catch (error) {
      if (refresh.isConnected) message(errorText(error), true);
    }
    finally { refresh.disabled = false; }
  }, { icon: 'refresh' });
  const disconnect = button('断开连接', async () => {
    phone = null;
    if (activeView === 'phone' && !app.classList.contains('reading')) renderPhone();
    try {
      await api.disconnectPhone();
    } catch (error) {
      message(errorText(error), true);
    }
  });
  const top = toolbar('', refresh, disconnect);
  page.append(heading('手机书架', '已连接 ' + phone.address + ' · 共 ' + phone.books.length + ' 本书'));
  if (phone.position?.book) {
    const { book, chapter } = phone.position;
    page.append(element('section', 'phone-current', element('div', 'phone-current-icon', icon('book')),
      element('div', 'phone-current-title', element('h2', '', book.title),
        element('p', 'muted', chapter?.title || '手机最近阅读')),
      button('接着手机读', () => void openPhoneBook(book), { icon: 'right', className: 'button primary forward' })));
  }
  const list = element('div', 'phone-books');
  for (const book of phone.books) {
    const row = button(book.title, () => void openPhoneBook(book), { className: 'phone-book' });
    row.replaceChildren(icon('book'), element('span', 'phone-book-title', element('strong', '', book.title),
      element('span', 'muted', book.author || '未知作者')), icon('right'));
    list.append(row);
  }
  page.append(phone.books.length ? element('section', 'phone-shelf', element('h2', '', '手机上的书'), list)
    : element('p', 'muted', '手机书架是空的。在手机上导入一本书后，点击刷新书架。'));
  workspace.replaceChildren(top, page);
}

function renderPhonePairing(page) {
  page.append(heading('连接手机', '在电脑上打开手机书架，从手机的阅读位置接着读。'));
  const address = element('input');
  address.type = 'text';
  address.required = true;
  address.placeholder = '粘贴手机上复制的完整地址';
  address.spellcheck = false;
  address.autocomplete = 'off';
  address.value = localStorage.getItem('phone-address') || '';
  const password = element('input');
  password.type = 'password';
  password.required = true;
  password.placeholder = '输入手机上设置的密码';
  password.autocomplete = 'off';
  const feedback = element('p', 'form-feedback');
  feedback.setAttribute('role', 'status');
  feedback.textContent = phoneFeedback;
  const submit = element('button', 'button primary', connectingPhone ? '正在连接…' : '连接手机');
  submit.type = 'submit';
  submit.disabled = address.disabled = password.disabled = connectingPhone;
  const form = element('form', 'pairing-form',
    field('服务地址', address), field('连接密码', password),
    feedback, element('div', 'form-actions', submit));
  const connectRoute = route;
  form.addEventListener('submit', async event => {
    event.preventDefault();
    if (connectingPhone) return;
    phoneFeedback = feedback.textContent = '';
    connectingPhone = true;
    submit.disabled = address.disabled = password.disabled = true;
    submit.textContent = '正在连接…';
    try {
      phone = await api.connectPhone(address.value.trim(), password.value);
      password.value = '';
      localStorage.setItem('phone-address', address.value.trim());
    } catch (error) {
      phoneFeedback = feedback.textContent = errorText(error);
    } finally {
      connectingPhone = false;
      submit.disabled = address.disabled = password.disabled = false;
      submit.textContent = '连接手机';
      if (activeView === 'phone' && !app.classList.contains('reading') && (phone || route !== connectRoute)) renderPhone();
    }
  });
  page.append(element('div', 'pairing-layout', form,
    element('aside', 'pairing-help', element('h2', '', '在手机上准备'),
      element('ol', '',
        element('li', '', '让手机和电脑接入同一个 Wi-Fi，或让电脑接入手机热点。'),
        element('li', '', '在安卓版阅读页打开「设置 → 连接电脑」，设置并保存密码，再开启服务。'),
        element('li', '', '在手机上点「复制服务地址」，把完整地址粘贴到这里，再输入连接密码。')))));
  workspace.replaceChildren(page);
}

function showPhone() {
  moveTo('phone');
  renderPhone();
}

function createReader(book, entries, chapterCount, source) {
  const state = {
    book, entries, chapterCount, source, chapter: -1, request: 0, anchors: new Map(),
    lastSaved: null, timer: null, restoring: false, nextPage: null,
  };
  state.scroller = element('div', 'reader-scroll');
  state.scroller.tabIndex = 0;
  state.scroller.setAttribute('aria-label', '正文');
  state.article = element('article', 'reader-article');
  state.article.dataset.fontSize = fontSize;
  state.extra = element('div', 'reader-extra');
  state.scroller.append(state.article, state.extra);
  state.scroller.addEventListener('scroll', () => {
    if (state.source !== 'local' || state.restoring || state.chapter < 0 || state.timer) return;
    state.timer = setTimeout(() => void persist(state), 300);
  }, { passive: true });

  state.directory = element('nav', 'chapter-list');
  state.directory.setAttribute('aria-label', '书籍目录');
  const sidebar = element('aside', 'directory', element('h2', '', '目录'), state.directory);
  const back = button(source === 'local' ? '本地书架' : '手机书架',
    () => { if (source === 'local') void showLibrary(); else showPhone(); }, { icon: 'left', className: 'button quiet' });
  const directory = button('显示或隐藏目录', () => {
    sidebar.classList.toggle('directory-hidden');
    directory.setAttribute('aria-expanded', String(!sidebar.classList.contains('directory-hidden')));
  }, { icon: 'list', iconOnly: true, className: 'icon-button' });
  directory.setAttribute('aria-expanded', 'true');
  const smaller = button('A−', () => resizeText(state, -2), { className: 'icon-button type-button' });
  const larger = button('A+', () => resizeText(state, 2), { className: 'icon-button type-button' });
  smaller.setAttribute('aria-label', '缩小字号');
  larger.setAttribute('aria-label', '放大字号');
  state.smaller = smaller;
  state.larger = larger;
  state.themeButton = button('深色模式', toggleTheme, { icon: 'moon', iconOnly: true, className: 'icon-button' });
  updateThemeControl(state.themeButton);
  updateTextControls(state);

  state.previous = button('上一节', () => void jump(state, state.chapter - 1), { icon: 'left' });
  state.next = button('下一节', () => void jump(state, state.chapter + 1), { icon: 'right', className: 'button forward' });
  state.counter = element('span', 'reader-counter');
  state.counter.setAttribute('aria-live', 'polite');
  const footer = element('footer', 'reader-footer', state.previous, state.counter, state.next);
  const header = element('header', 'toolbar reader-toolbar',
    element('div', 'reader-tools', back, directory),
    element('div', 'reader-book-title', book.title),
    element('div', 'reader-tools', smaller, larger, state.themeButton));
  state.bookTitle = header.querySelector('.reader-book-title');
  state.bookTitle.title = book.title;
  const body = element('div', 'reader-body', sidebar, element('div', 'reader-main', state.scroller, footer));
  workspace.replaceChildren(header, body);
  state.entries.forEach((entry, index) => {
    const control = button(entry.title, () => void jump(state, entry.chapter, entry.fragment, index), {
      className: 'chapter-link depth-' + Math.min(4, Math.max(0, entry.depth)),
    });
    control.title = entry.title;
    state.directory.append(control);
  });
  setReaderNav(state);
  reader = state;
  return state;
}

function setReaderNav(state, entryIndex) {
  state.previous.disabled = state.chapter <= 0;
  state.next.disabled = state.chapter < 0 || state.chapter >= state.chapterCount - 1;
  state.counter.textContent = state.chapter < 0 ? '' : '第 ' + (state.chapter + 1) + ' / ' + state.chapterCount + ' 节';
  const match = entryIndex ?? state.entries.findIndex(entry => entry.chapter === state.chapter);
  [...state.directory.children].forEach((control, index) => {
    if (match === index) {
      control.setAttribute('aria-current', 'location');
      control.scrollIntoView({ block: 'nearest', container: 'nearest' });
    }
    else control.removeAttribute('aria-current');
  });
}

function updateTextControls(state) {
  state.smaller.disabled = fontSize <= 18;
  state.larger.disabled = fontSize >= 28;
}

function scrollRatio(state) {
  const extent = state.scroller.scrollHeight - state.scroller.clientHeight;
  return extent > 1 ? Math.min(1, Math.max(0, state.scroller.scrollTop / extent)) : 0;
}

function scrollToRatio(state, ratio) {
  state.scroller.scrollTop = ratio * Math.max(0, state.scroller.scrollHeight - state.scroller.clientHeight);
}

function resizeText(state, step) {
  const ratio = scrollRatio(state);
  fontSize = Math.min(28, Math.max(18, fontSize + step));
  localStorage.setItem('font-size', String(fontSize));
  state.article.dataset.fontSize = fontSize;
  updateTextControls(state);
  scrollToRatio(state, ratio);
}

function persist(state) {
  clearTimeout(state.timer);
  state.timer = null;
  if (state.source !== 'local' || state.chapter < 0 || state.restoring) return Promise.resolve();
  const chapter = state.chapter;
  const ratio = scrollRatio(state);
  if (state.lastSaved?.chapter === chapter && Math.abs(state.lastSaved.ratio - ratio) < 0.0001) return Promise.resolve();
  const saved = { chapter, ratio };
  state.lastSaved = saved;
  return api.saveProgress(state.book.id, chapter, ratio).catch(error => {
    if (state.lastSaved === saved) state.lastSaved = null;
    message(errorText(error), true);
  });
}

function focusArticle(state) {
  state.scroller.focus({ preventScroll: true });
}

function jump(state, chapter, fragment, entryIndex) {
  if (chapter < 0 || chapter >= state.chapterCount) return;
  return state.source === 'local' ? renderLocalChapter(state, chapter, { fragment, entryIndex })
    : renderPhoneChapter(state, chapter);
}

function renderNode(state, value) {
  if (typeof value === 'string') return document.createTextNode(value);
  const node = document.createElement(value.tag);
  const { anchor, src, alt, link, colspan, rowspan } = value.attrs;
  if (anchor && !state.anchors.has(anchor)) state.anchors.set(anchor, node);
  if (src) {
    node.alt = alt;
    node.src = imageUrl(state.book.id, src);
    node.addEventListener('error', () => {
      node.replaceWith(element('span', 'muted missing-image', alt || '图片无法显示'));
    }, { once: true });
  }
  if (link) {
    node.href = '#';
    node.addEventListener('click', event => {
      event.preventDefault();
      void renderLocalChapter(state, link.chapter, { fragment: link.fragment });
    });
  }
  if (colspan) node.colSpan = colspan;
  if (rowspan) node.rowSpan = rowspan;
  for (const child of value.children) node.append(renderNode(state, child));
  return node;
}

function goToAnchor(state, fragment) {
  const anchor = state.anchors.get(fragment);
  if (!anchor?.isConnected) {
    state.scroller.scrollTop = 0;
    return;
  }
  state.scroller.scrollTop += anchor.getBoundingClientRect().top - state.scroller.getBoundingClientRect().top - 36;
}

async function renderLocalChapter(state, chapter, position = {}) {
  const request = ++state.request;
  if (state.chapter === chapter && !state.restoring) {
    goToAnchor(state, position.fragment);
    setReaderNav(state, position.entryIndex);
    focusArticle(state);
    void persist(state);
    return;
  }
  void persist(state);
  state.scroller.setAttribute('aria-busy', 'true');
  if (state.chapter < 0) state.article.replaceChildren(element('p', 'muted', '正在加载正文…'));
  try {
    const nodes = await api.getChapter(state.book.id, chapter);
    if (state !== reader || request !== state.request) return;
    void persist(state);
    state.restoring = true;
    state.anchors.clear();
    const content = document.createDocumentFragment();
    for (const node of nodes) content.append(renderNode(state, node));
    const first = content.firstElementChild;
    const existingHeading = first?.matches('h1,h2,h3') || first?.firstElementChild?.matches('h1,h2,h3');
    state.article.replaceChildren(...(existingHeading ? [] : [element('h1', '', state.book.chapters[chapter])]), content);
    state.chapter = chapter;
    setReaderNav(state, position.entryIndex);
    state.scroller.scrollTop = 0;
    if (position.fragment || position.ratio) {
      const images = [...state.article.querySelectorAll('img')].filter(image => !image.complete);
      let wait;
      await Promise.race([
        Promise.allSettled(images.map(image => image.decode())),
        new Promise(resolve => { wait = setTimeout(resolve, 900); }),
      ]);
      clearTimeout(wait);
      if (state !== reader || request !== state.request) return;
    }
    if (position.fragment) goToAnchor(state, position.fragment);
    else scrollToRatio(state, position.ratio ?? 0);
    state.restoring = false;
    focusArticle(state);
    void persist(state);
  } catch (error) {
    if (state !== reader || request !== state.request) return;
    state.restoring = false;
    if (state.chapter < 0) showChapterError(state, () => void renderLocalChapter(state, chapter, position), error);
    else message(errorText(error), true);
  } finally {
    if (state === reader && request === state.request) state.scroller.removeAttribute('aria-busy');
  }
}

function showChapterError(state, retry, error) {
  state.article.replaceChildren(element('h1', '', '无法打开正文'), element('p', 'muted', errorText(error)),
    button('重试', retry));
}

function opening(book, source) {
  const currentRoute = moveTo(source, true);
  const back = button(source === 'local' ? '本地书架' : '手机书架',
    () => { if (source === 'local') void showLibrary(); else showPhone(); }, { icon: 'left' });
  workspace.replaceChildren(toolbar(book.title, back), element('div', 'page', heading(book.title, '正在打开…')));
  return currentRoute;
}

async function openLocal(id) {
  const card = localBooks.find(book => book.id === id);
  const currentRoute = opening(card, 'local');
  try {
    const book = await api.getBook(id);
    if (route !== currentRoute) return;
    const state = createReader(book, book.toc, book.chapters.length, 'local');
    state.lastSaved = book.progress;
    await renderLocalChapter(state, book.progress?.chapter ?? 0, { ratio: book.progress?.ratio });
  } catch (error) {
    if (route !== currentRoute) return;
    void showLibrary();
    message(errorText(error), true);
  }
}

async function openPhoneBook(book) {
  const currentRoute = opening(book, 'phone');
  try {
    const { toc, position } = await api.getPhoneBook(book.book_id);
    if (route !== currentRoute) return;
    const chapters = toc.length ? toc : [{ title: '正文', chapter_id: null, depth: 0, start_segment: 0 }];
    const index = Math.max(0, chapters.findIndex(chapter => chapter.chapter_id === position.chapter?.chapter_id));
    const chapter = chapters[index];
    const segment = position.segment_index;
    const cursor = Number.isInteger(segment) &&
      (chapter.chapter_id === null || (segment >= chapter.start_segment && segment < chapter.end_segment_exclusive))
      ? { segment_index: segment, character_offset: position.offset || 0 } : null;
    const entries = chapters.map((entry, chapter) => ({ title: entry.title, chapter, depth: entry.depth }));
    const state = createReader(book, entries, chapters.length, 'phone');
    state.remoteChapters = chapters;
    await renderPhoneChapter(state, index, cursor);
  } catch (error) {
    if (route !== currentRoute) return;
    showPhone();
    message(errorText(error), true);
  }
}

function addPhoneSegments(state, segments) {
  for (const segment of segments) {
    if (segment.segment_index === state.lastSegment && segment.start_offset > 0) {
      state.article.lastElementChild.append(document.createTextNode(segment.text));
    } else {
      state.article.append(element('p', '', segment.text));
    }
    state.lastSegment = segment.segment_index;
  }
}

function phoneReaderActions(state, chapter, fromPosition) {
  const controls = [];
  if (fromPosition) controls.push(button('从本节开头读', () => void renderPhoneChapter(state, chapter)));
  if (state.nextPage) {
    const more = button('加载后续正文', async () => {
      more.disabled = true;
      const request = state.request;
      try {
        const result = await api.getPhoneChapter(state.book.book_id, state.remoteChapters[chapter].chapter_id, state.nextPage);
        if (state !== reader || request !== state.request) return;
        addPhoneSegments(state, result.segments);
        state.nextPage = result.next;
        phoneReaderActions(state, chapter, fromPosition);
        focusArticle(state);
      } catch (error) {
        if (state === reader && request === state.request) message(errorText(error), true);
      }
      finally { more.disabled = false; }
    }, { className: 'button primary' });
    controls.push(more);
  }
  state.extra.replaceChildren(...controls);
}

async function renderPhoneChapter(state, chapter, cursor = null) {
  const request = ++state.request;
  const entry = state.remoteChapters[chapter];
  state.scroller.setAttribute('aria-busy', 'true');
  if (state.chapter < 0) state.article.replaceChildren(element('p', 'muted', '正在从手机读取正文…'));
  try {
    const result = await api.getPhoneChapter(state.book.book_id, entry.chapter_id, cursor);
    if (state !== reader || request !== state.request) return;
    state.chapter = chapter;
    state.lastSegment = null;
    state.article.replaceChildren(element('h1', '', entry.title));
    const first = result.segments[0];
    const duplicateHeading = first?.start_offset === 0 && first.text.trim() === entry.title.trim()
      && result.next?.segment_index !== first.segment_index;
    const paragraphs = duplicateHeading ? result.segments.slice(1) : result.segments;
    addPhoneSegments(state, paragraphs);
    if (!paragraphs.length && !result.next) state.article.append(element('p', 'muted', '当前位置没有更多正文。'));
    state.nextPage = result.next;
    const fromPosition = Boolean(cursor && (cursor.segment_index > entry.start_segment || cursor.character_offset));
    phoneReaderActions(state, chapter, fromPosition);
    state.scroller.scrollTop = 0;
    setReaderNav(state);
    focusArticle(state);
  } catch (error) {
    if (state !== reader || request !== state.request) return;
    if (state.chapter < 0) showChapterError(state, () => void renderPhoneChapter(state, chapter, cursor), error);
    else message(errorText(error), true);
  } finally {
    if (state === reader && request === state.request) state.scroller.removeAttribute('aria-busy');
  }
}

document.addEventListener('keydown', event => {
  if (event.ctrlKey && !event.altKey && event.key.toLowerCase() === 'o' && activeView === 'local' && !reader) {
    event.preventDefault();
    void importBooks();
  }
});
document.addEventListener('dragover', event => {
  if (!event.dataTransfer.types.includes('Files')) return;
  event.preventDefault();
  const allowed = activeView === 'local' && !reader && !busyImport;
  event.dataTransfer.dropEffect = allowed ? 'copy' : 'none';
  app.classList.toggle('file-over', allowed);
});
document.addEventListener('dragleave', event => {
  if (!event.relatedTarget) app.classList.remove('file-over');
});
document.addEventListener('drop', event => {
  event.preventDefault();
  app.classList.remove('file-over');
  const files = [...event.dataTransfer.files];
  if (files.length) void importBooks(files);
});
document.addEventListener('visibilitychange', () => {
  if (document.hidden && reader) void persist(reader);
});
api.onClose(() => { if (reader) return persist(reader); });
void showLibrary();
