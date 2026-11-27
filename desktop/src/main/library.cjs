const { createHash, randomUUID } = require('node:crypto');
const fs = require('node:fs/promises');
const { createReadStream } = require('node:fs');
const path = require('node:path');
const { pipeline } = require('node:stream/promises');
const { readBook, readChapter, readImage } = require('./epub.cjs');

class Library {
  constructor(directory) {
    this.directory = directory;
    this.indexFile = path.join(directory, 'library.json');
    this.books = {};
    this.pending = Promise.resolve();
  }

  async load() {
    await fs.mkdir(this.directory, { recursive: true });
    try {
      this.books = JSON.parse(await fs.readFile(this.indexFile, 'utf8'));
    } catch (error) {
      if (error.code !== 'ENOENT') throw error;
    }
  }

  archive(id) {
    return path.join(this.directory, id + '.epub');
  }

  find(id) {
    if (typeof id !== 'string' || !/^[0-9a-f]{64}$/.test(id) || !Object.hasOwn(this.books, id)) {
      throw new Error('书架上找不到这本书。');
    }
    return this.books[id];
  }

  async commit(books) {
    const temporary = this.indexFile + '.tmp';
    try {
      await fs.writeFile(temporary, JSON.stringify(books), { flush: true });
      await fs.rename(temporary, this.indexFile);
      this.books = books;
    } finally {
      await fs.rm(temporary, { force: true }).catch(() => {});
    }
  }

  serial(operation) {
    const next = this.pending.then(operation);
    this.pending = next.catch(() => {});
    return next;
  }

  list() {
    return Object.entries(this.books).map(([id, book]) => ({
      id,
      title: book.title,
      author: book.author,
      cover: book.cover,
      chapterCount: book.chapters.length,
      importedAt: book.importedAt,
      progress: book.progress,
    })).sort((a, b) => b.importedAt - a.importedAt);
  }

  async import(paths) {
    const imported = [];
    const failures = [];
    for (const source of paths) {
      const name = path.basename(source);
      try {
        if (path.extname(source).toLowerCase() !== '.epub') throw new Error('请选择 EPUB 文件。');
        const info = await fs.stat(source);
        if (!info.isFile() || info.size > 300 * 1024 * 1024) throw new Error('单本 EPUB 需小于 300 MB。');
        const temporary = path.join(this.directory, randomUUID() + '.import');
        try {
          await fs.copyFile(source, temporary);
          const hash = createHash('sha256');
          await pipeline(createReadStream(temporary), hash);
          const id = hash.digest('hex');
          const duplicate = await this.serial(async () => {
            if (Object.hasOwn(this.books, id)) return true;
            const book = await readBook(temporary, path.basename(name, path.extname(name)));
            await fs.rename(temporary, this.archive(id));
            try {
              await this.commit({ ...this.books, [id]: { ...book, importedAt: Date.now(), progress: null } });
            } catch (error) {
              await fs.rm(this.archive(id), { force: true }).catch(() => {});
              throw error;
            }
            return false;
          });
          imported.push({ id, duplicate });
        } finally {
          await fs.rm(temporary, { force: true }).catch(() => {});
        }
      } catch (error) {
        const reason = /[\u4e00-\u9fff]/.test(error.message) ? error.message : '文件无法读取，请检查 EPUB 是否完整。';
        failures.push({ name, reason });
      }
    }
    return { imported, failures, books: this.list() };
  }

  details(id) {
    const { title, author, chapters, toc, progress } = this.find(id);
    return { id, title, author, chapters: chapters.map(entry => entry.title), toc, progress };
  }

  chapter(id, chapter) {
    const book = this.find(id);
    if (!Number.isInteger(chapter) || !book.chapters[chapter]) throw new Error('找不到这一节正文。');
    return readChapter(this.archive(id), book, chapter);
  }

  image(id, asset) {
    const book = this.find(id);
    if (!Object.hasOwn(book.assets, asset)) return null;
    return readImage(this.archive(id), asset).then(bytes => ({ bytes, type: book.assets[asset] }));
  }

  saveProgress(id, chapter, ratio) {
    return this.serial(async () => {
      const book = this.find(id);
      if (!Number.isInteger(chapter) || !book.chapters[chapter] || typeof ratio !== 'number' || !Number.isFinite(ratio)) {
        throw new Error('阅读位置无效。');
      }
      const progress = { chapter, ratio: Math.min(1, Math.max(0, ratio)), updatedAt: Date.now() };
      await this.commit({ ...this.books, [id]: { ...book, progress } });
      return progress;
    });
  }
}

module.exports = { Library };
