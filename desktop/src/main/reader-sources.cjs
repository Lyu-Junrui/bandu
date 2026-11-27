const scopes = { book: '本书', chapter: '本章节', page: '本页', sentence: '本句' };
const maxExcerpt = 8000;
const blocks = new Set('address article aside blockquote dd div dl dt figcaption figure footer h1 h2 h3 h4 h5 h6 header li main ol p pre section table td th tr ul'.split(' '));

function excerpt(text, limit) {
  const end = /[\uD800-\uDBFF]/.test(text[limit - 1] || '') ? limit - 1 : limit;
  return text.slice(0, end);
}

function localText(nodes, start, stop) {
  const parts = [];
  let reading = !start;
  let finished = false;
  function visit(node) {
    if (finished) return;
    if (typeof node === 'string') {
      if (reading) parts.push(node);
      return;
    }
    const anchor = node.attrs.anchor;
    if (anchor && anchor === stop) {
      finished = true;
      return;
    }
    if (anchor && anchor === start) reading = true;
    const block = blocks.has(node.tag) || node.tag === 'br';
    if (reading && block) parts.push('\n');
    for (const child of node.children) visit(child);
    if (reading && block) parts.push('\n');
  }
  for (const node of nodes) visit(node);
  const text = parts.join('').split('\n').map(line => line.trim()).filter(Boolean).join('\n');
  return text || (start && !reading ? localText(nodes) : '');
}

function remoteSource(phone, id) {
  const outline = phone.pageAll('get_book_outline', 'items', { book_id: id });
  return outline.then(items => {
    const chapters = items.length ? items : [{ chapter_id: null, title: '正文' }];
    return {
      chapters: chapters.map(item => item.title),
      async read(index, cursor, signal) {
        const chapter = chapters[index];
        const position = cursor ? /^([0-9]{1,9}):([0-9]{1,9})$/.exec(cursor) : null;
        if (cursor && !position) throw new Error('请传入上一段返回的 next_cursor。');
        signal?.throwIfAborted();
        const result = await phone.tool('read_book_content', {
          book_id: id, max_characters: 6000,
          ...(chapter.chapter_id && { chapter_id: chapter.chapter_id }),
          ...(position && { segment_index: Number(position[1]), character_offset: Number(position[2]) }),
        });
        return {
          text: result.segments.map(segment => segment.text).join('\n'),
          next_cursor: result.next ? `${result.next.segment_index}:${result.next.character_offset}` : null,
        };
      },
      search: async (query, from) => {
        const result = await phone.tool('search_book', { book_id: id, query, offset: from, limit: 8 });
        return { matches: result.items.map(item => ({ chapter: item.chapter, excerpt: item.excerpt })), next_from: result.next_offset };
      },
    };
  });
}

function epubSource(library, id, context) {
  const book = library.details(id);
  const cache = new Map();
  const tocEntry = book.toc[context.tocIndex];
  const current = context.scope === 'chapter' && tocEntry?.chapter === context.chapter ? tocEntry : null;
  const nextEntry = current && book.toc.slice(context.tocIndex + 1)
    .find(entry => entry.chapter === current.chapter && entry.fragment && entry.fragment !== current.fragment && entry.depth <= current.depth);
  const title = current?.title || book.chapters[context.chapter];
  function text(index) {
    if (!cache.has(index)) cache.set(index, library.chapter(id, index).then(nodes => localText(nodes, current?.fragment, nextEntry?.fragment)));
    return cache.get(index);
  }
  return {
    title,
    chapters: book.chapters,
    async read(index, cursor, signal) {
      if (cursor && !/^\d{1,9}$/.test(cursor)) throw new Error('请传入上一段返回的 next_cursor。');
      const offset = Number(cursor || 0);
      signal?.throwIfAborted();
      const body = await text(index);
      if (offset > body.length || /[\uDC00-\uDFFF]/.test(body[offset] || '')) throw new Error('正文位置无效。');
      const part = excerpt(body.slice(offset), 6000);
      const end = offset + part.length;
      return { text: part, next_cursor: end < body.length ? String(end) : null };
    },
    async search(query, from, signal) {
      const matches = [];
      let chapter = from;
      for (; chapter < book.chapters.length && chapter < from + 20 && matches.length < 8; chapter++) {
        signal?.throwIfAborted();
        const body = await text(chapter);
        const position = body.toLowerCase().indexOf(query.toLowerCase());
        if (position >= 0) matches.push({ chapter: chapter + 1, title: book.chapters[chapter], excerpt: body.slice(Math.max(0, position - 100), position + query.length + 140) });
        if (cache.size > 4) cache.delete(cache.keys().next().value);
      }
      return { matches, next_from: chapter < book.chapters.length ? chapter : null };
    },
  };
}

function readingTool(name, label, description, properties, required, execute) {
  return {
    name, label, description,
    parameters: { type: 'object', properties, required, additionalProperties: false },
    async execute(_id, params, signal) {
      const result = await execute(params, signal);
      return { content: [{ type: 'text', text: JSON.stringify(result) }] };
    },
  };
}

async function readingContext(context, library, phone) {
  const { source, id, scope, chapter } = context;
  if (scope === 'page' || scope === 'sentence') {
    return { text: context.excerpt, tools: [] };
  }
  const book = source === 'local' ? epubSource(library, id, context) : await remoteSource(phone(), id);
  const currentTitle = book.title || book.chapters[chapter];
  if (!currentTitle) throw new Error('找不到当前章节，请重新打开正文。');
  const cursor = { type: 'string', description: '上一段返回的 next_cursor。首次读取时省略。' };
  if (scope === 'chapter') {
    const first = await book.read(chapter);
    const tools = first.next_cursor ? [readingTool('read_chapter', '读取当前章节', '继续读取本章节正文。', { cursor }, ['cursor'],
      async (params, signal) => ({ title: currentTitle, ...await book.read(chapter, params.cursor, signal) }))] : [];
    return { text: `${currentTitle}\n${first.text}${first.next_cursor ? `\n后续正文游标：${first.next_cursor}。可调用 read_chapter 继续阅读。` : ''}`, tools };
  }
  const total = book.chapters.length;
  const outline = (from = 1) => ({
    total, chapters: book.chapters.slice(from - 1, from + 29).map((title, index) => ({ chapter: index + from, title })),
    next_from: from + 30 <= total ? from + 30 : null,
  });
  const tools = [
    readingTool('book_outline', '查看目录', '返回当前书籍的目录，每次最多 30 章。',
      { from: { type: 'integer', minimum: 1, maximum: total } }, [], params => outline(params.from)),
    readingTool('read_book_chapter', '读取书中章节', '按目录中的章号分段读取当前书籍的正文。',
      { chapter: { type: 'integer', minimum: 1, maximum: total }, cursor }, ['chapter'],
      async (params, signal) => ({ chapter: params.chapter, title: book.chapters[params.chapter - 1], ...await book.read(params.chapter - 1, params.cursor, signal) })),
    readingTool('search_book', '搜索书中原文', '在当前书籍中搜索原文关键词。继续搜索时传入返回的 next_from。',
      { query: { type: 'string', minLength: 1, maxLength: 100 }, from: { type: 'integer', minimum: 0, maximum: 100000 } }, ['query'],
      (params, signal) => {
        const query = params.query.trim();
        if (!query) throw new Error('请输入原文关键词。');
        return book.search(query, params.from ?? 0, signal);
      }),
  ];
  return { text: `当前正在读第 ${chapter + 1} 章《${currentTitle}》。目录开头：${JSON.stringify(outline())}`, tools };
}

module.exports = { excerpt, maxExcerpt, readingContext, scopes };
