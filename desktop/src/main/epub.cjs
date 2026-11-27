const path = require('node:path').posix;
const { buffer } = require('node:stream/consumers');
const { DOMParser } = require('@xmldom/xmldom');
const yauzl = require('yauzl');

const imageTypes = new Set(['image/jpeg', 'image/png', 'image/gif', 'image/webp', 'image/avif', 'image/bmp']);
const contentTags = new Set(
  'article section div p h1 h2 h3 h4 h5 h6 blockquote aside figure figcaption ul ol li dl dt dd table thead tbody tfoot tr th td pre code em strong i b u s small sub sup ruby rt rp span br hr a img'.split(' ')
);
const hiddenTags = new Set(['head', 'script', 'style', 'template', 'iframe', 'object', 'embed', 'audio', 'video', 'form', 'input', 'button']);
const NS_EPUB = 'http://www.idpf.org/2007/ops';
const MAX_XML = 8 * 1024 * 1024;
const MAX_IMAGE = 24 * 1024 * 1024;

async function withArchive(file, operation) {
  const zip = await yauzl.openPromise(file, { autoClose: false, strictFileNames: true });
  try {
    if (zip.entryCount > 20000) throw new Error('EPUB 里的文件太多，无法打开。');
    const entries = new Map();
    for await (const entry of zip.eachEntry()) {
      if (entry.fileName.endsWith('/')) continue;
      if (entries.has(entry.fileName)) throw new Error('EPUB 里存在重名文件。');
      entries.set(entry.fileName, entry);
    }
    const read = async (name, limit) => {
      const entry = entries.get(name);
      if (!entry) throw new Error('EPUB 缺少目录或正文文件。');
      if (entry.uncompressedSize > limit) throw new Error('EPUB 的单个文件过大，无法打开。');
      return buffer(await zip.openReadStreamPromise(entry));
    };
    return await operation(entries, read);
  } finally {
    zip.close();
  }
}

function asXml(bytes) {
  const encoding = bytes[0] === 0xff && bytes[1] === 0xfe ? 'utf-16le'
    : bytes[0] === 0xfe && bytes[1] === 0xff ? 'utf-16be' : 'utf-8';
  const source = new TextDecoder(encoding).decode(bytes);
  return new DOMParser({ onError(level, message) {
    if (level === 'fatalError') throw new Error(message);
  } }).parseFromString(source, 'application/xml');
}

function children(node, name) {
  return Array.from(node?.childNodes ?? []).filter(child => child.nodeType === 1 && (!name || child.localName === name));
}

function first(node, name) {
  return children(node, name)[0];
}

function clean(value) {
  return (value ?? '').replace(/\s+/gu, ' ').trim().slice(0, 300);
}

function resolveRef(base, raw) {
  if (!raw || /^[a-z][a-z\d+.-]*:|^\/|\\/i.test(raw)) return null;
  const [location, fragment = ''] = raw.split('#', 2);
  try {
    const file = location ? path.normalize(path.join(path.dirname(base), decodeURIComponent(location))) : base;
    if (file === '..' || file.startsWith('../') || path.isAbsolute(file) || /[\\\0]/.test(file)) return null;
    return { file, fragment: decodeURIComponent(fragment) };
  } catch {
    return null;
  }
}

function readToc(list, parentTag, linkTag, labelTag, base, spine, depth = 0) {
  if (depth > 30) return [];
  const toc = [];
  for (const item of children(list, parentTag)) {
    const link = first(item, linkTag);
    const target = resolveRef(base, link?.getAttribute('href') || link?.getAttribute('src'));
    const title = clean((labelTag ? first(item, labelTag) : link)?.textContent);
    if (target && title && spine.has(target.file)) {
      toc.push({ title, depth, chapter: spine.get(target.file), fragment: target.fragment });
    }
    const nested = parentTag === 'li' ? first(item, 'ol') : item;
    toc.push(...readToc(nested, parentTag, linkTag, labelTag, base, spine, depth + 1));
  }
  return toc;
}

async function readBook(file, fallbackTitle) {
  return withArchive(file, async (entries, read) => {
    const xml = async name => asXml(await read(name, MAX_XML));
    const container = await xml('META-INF/container.xml');
    const roots = children(first(container.documentElement, 'rootfiles'), 'rootfile');
    const opfName = roots.find(root => root.getAttribute('media-type') === 'application/oebps-package+xml')
      ?.getAttribute('full-path') || roots[0]?.getAttribute('full-path');
    if (!opfName) throw new Error('找不到 EPUB 的书籍清单。');
    const { documentElement: opf } = await xml(opfName);
    const metadata = first(opf, 'metadata');
    const items = children(first(opf, 'manifest'), 'item').map(item => ({
      id: item.getAttribute('id'),
      media: item.getAttribute('media-type'),
      properties: (item.getAttribute('properties') || '').split(/\s+/),
      file: resolveRef(opfName, item.getAttribute('href'))?.file,
    })).filter(item => entries.has(item.file));
    const manifest = new Map(items.map(item => [item.id, item]));
    const spine = first(opf, 'spine');
    const chapters = [];
    for (const reference of children(spine, 'itemref')) {
      const item = manifest.get(reference.getAttribute('idref'));
      if (item && (['application/xhtml+xml', 'text/html'].includes(item.media) ||
          (!item.media && /\.(xhtml|html|htm)$/i.test(item.file)))) {
        const entry = entries.get(item.file);
        if (entry.generalPurposeBitFlag & 1) throw new Error('这本 EPUB 的正文已加密。');
        chapters.push({ file: item.file, title: '' });
      }
    }
    if (!chapters.length) throw new Error('没有找到可阅读的 EPUB 正文。');
    const spineIndex = new Map(chapters.map(({ file }, index) => [file, index]));
    const nav = items.find(item => item.properties.includes('nav'));
    const ncx = manifest.get(spine.getAttribute('toc')) || items.find(item => item.media === 'application/x-dtbncx+xml');
    let toc = [];
    if (nav) {
      try {
        const document = await xml(nav.file);
        const navs = Array.from(document.getElementsByTagNameNS('*', 'nav'));
        const index = navs.find(node => (node.getAttributeNS(NS_EPUB, 'type') || node.getAttribute('epub:type') || '')
          .split(/\s+/).includes('toc'));
        toc = readToc(first(index, 'ol'), 'li', 'a', null, nav.file, spineIndex);
      } catch { /* The package spine can still provide a reading order. */ }
    }
    if (!toc.length && ncx) {
      try {
        const document = await xml(ncx.file);
        toc = readToc(first(document.documentElement, 'navMap'), 'navPoint', 'content', 'navLabel', ncx.file, spineIndex);
      } catch { /* Keep the spine fallback. */ }
    }
    for (const entry of toc) {
      chapters[entry.chapter].title ||= entry.title;
    }
    chapters.forEach((chapter, index) => { chapter.title ||= '第 ' + (index + 1) + ' 节'; });
    if (!toc.length) toc = chapters.map(({ title }, chapter) => ({ title, chapter, fragment: '', depth: 0 }));
    const oldCoverId = children(metadata, 'meta').find(meta => meta.getAttribute('name') === 'cover')?.getAttribute('content');
    const cover = items.find(item => item.properties.includes('cover-image') && imageTypes.has(item.media))
      || manifest.get(oldCoverId);
    const assets = Object.fromEntries(items.filter(item => imageTypes.has(item.media)).map(item => [item.file, item.media]));
    return {
      title: clean(first(metadata, 'title')?.textContent) || fallbackTitle,
      author: children(metadata, 'creator').map(node => clean(node.textContent)).filter(Boolean).join('、').slice(0, 300),
      cover: cover && Object.hasOwn(assets, cover.file) ? cover.file : '',
      assets, chapters, toc,
    };
  });
}

function chapterContent(root, file, book) {
  const { chapters, assets } = book;
  const spine = new Map(chapters.map(({ file }, index) => [file, index]));
  let visited = 0;
  function convert(node, depth) {
    if (++visited > 150000) throw new Error('本章内容过长，无法显示。');
    if (node.nodeType === 3 || node.nodeType === 4) return node.nodeValue;
    if (node.nodeType !== 1 || depth > 80) return null;
    const name = node.localName.toLowerCase();
    if (hiddenTags.has(name)) return null;
    const anchor = node.getAttribute('id') || node.getAttribute('name');
    const attrs = anchor ? { anchor } : {};
    if (name === 'img' || (name === 'image' && node.namespaceURI === 'http://www.w3.org/2000/svg')) {
      const src = resolveRef(file, node.getAttribute('src') || node.getAttribute('href') || node.getAttribute('xlink:href'))?.file;
      if (!src || !Object.hasOwn(assets, src)) return null;
      return { tag: 'img', attrs: { ...attrs, src, alt: node.getAttribute('alt') || '' }, children: [] };
    }
    if (name === 'a') {
      const target = resolveRef(file, node.getAttribute('href'));
      if (target && spine.has(target.file)) attrs.link = { chapter: spine.get(target.file), fragment: target.fragment };
    }
    if (name === 'td' || name === 'th') {
      for (const field of ['colspan', 'rowspan']) {
        const value = Number(node.getAttribute(field));
        if (Number.isInteger(value) && value > 1 && value <= 100) attrs[field] = value;
      }
    }
    const tag = contentTags.has(name) && (name !== 'a' || attrs.link) ? name : 'span';
    const descendants = Array.from(node.childNodes).map(child => convert(child, depth + 1)).filter(child => child !== null);
    return { tag, attrs, children: descendants };
  }
  return Array.from(root.childNodes).map(node => convert(node, 0)).filter(node => node !== null);
}

async function readChapter(file, book, chapter) {
  const entry = book.chapters[chapter];
  return withArchive(file, async (_entries, read) => {
    const document = asXml(await read(entry.file, MAX_XML));
    const body = first(document.documentElement, 'body');
    if (!body) throw new Error('这一节的 EPUB 正文无法解析。');
    return chapterContent(body, entry.file, book);
  });
}

function readImage(file, asset) {
  return withArchive(file, (_entries, read) => read(asset, MAX_IMAGE));
}

module.exports = { readBook, readChapter, readImage };
