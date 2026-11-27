const { X509Certificate } = require('node:crypto');
const https = require('node:https');
const { isIPv4 } = require('node:net');
const tls = require('node:tls');

const version = '2025-11-25';
const timeout = 10000;
const supportedVersions = new Set([version, '2025-06-18', '2025-03-26']);
const certificateErrors = new Set([
  'DEPTH_ZERO_SELF_SIGNED_CERT', 'SELF_SIGNED_CERT_IN_CHAIN', 'CERT_HAS_EXPIRED', 'CERT_NOT_YET_VALID',
  'UNABLE_TO_VERIFY_LEAF_SIGNATURE', 'UNABLE_TO_GET_ISSUER_CERT_LOCALLY', 'ERR_TLS_CERT_ALTNAME_INVALID',
]);

class Phone {
  constructor(address, password) {
    let url;
    try { url = new URL(address); } catch { /* The form shows a single address error. */ }
    if (url?.protocol !== 'https:' || !isIPv4(url.hostname) || url.pathname !== '/mcp' ||
        url.search || url.username || url.password || !/^#[a-f0-9]{64}$/.test(url.hash)) {
      throw new Error('请在手机上点「复制服务地址」，然后粘贴完整地址。');
    }
    this.fingerprint = url.hash.slice(1);
    url.hash = '';
    if (typeof password !== 'string' || password.length < 8 || password.length > 128 || /[^A-Za-z0-9._~+/\-]/.test(password)) {
      throw new Error('请输入手机上设置的连接密码。');
    }
    this.url = url;
    this.password = password;
    this.sequence = 0;
    this.requests = new Set();
  }

  loadAuthority() {
    return new Promise((resolve, reject) => {
      // This socket only retrieves the certificate chain. The password is sent on verified HTTPS.
      const socket = tls.connect({
        host: this.url.hostname,
        port: Number(this.url.port || 443),
        rejectUnauthorized: false,
      });
      this.requests.add(socket);
      const deadline = setTimeout(() => socket.destroy(new Error('手机连接超时。')), timeout);
      socket.once('secureConnect', () => {
        let peer = socket.getPeerCertificate(true);
        const visited = new Set();
        while (peer?.raw && !visited.has(peer)) {
          if (peer.fingerprint256?.replaceAll(':', '').toLowerCase() === this.fingerprint) {
            this.ca = new X509Certificate(peer.raw).toString();
            socket.destroy();
            resolve();
            return;
          }
          visited.add(peer);
          peer = peer.issuerCertificate;
        }
        socket.destroy(new Error('无法验证手机身份，请从手机重新复制服务地址。'));
      });
      socket.once('error', error => {
        reject(error.code ? new Error('连不上手机，请检查同一网络和手机服务是否已开启。') : error);
      });
      socket.once('close', () => {
        clearTimeout(deadline);
        this.requests.delete(socket);
        reject(new Error('手机连接已断开。'));
      });
    });
  }

  request(method, params, notification = false) {
    const id = notification ? undefined : ++this.sequence;
    const body = JSON.stringify({ jsonrpc: '2.0', id, method, params });
    return new Promise((resolve, reject) => {
      const headers = {
        Accept: 'application/json, text/event-stream',
        'Content-Type': 'application/json',
        'Content-Length': Buffer.byteLength(body),
        Authorization: 'Bearer ' + this.password,
      };
      if (this.protocolVersion) headers['MCP-Protocol-Version'] = this.protocolVersion;
      const request = https.request(this.url, {
        method: 'POST', headers, ca: this.ca, rejectUnauthorized: true, agent: false,
      }, response => {
        if (response.statusCode === 401) {
          response.resume();
          reject(new Error('连接密码不正确，请检查手机上设置的密码。'));
          return;
        }
        if (notification && response.statusCode === 202) {
          response.resume();
          resolve();
          return;
        }
        if (response.statusCode !== 200) {
          response.resume();
          reject(new Error('手机服务返回错误（' + response.statusCode + '），请检查服务状态。'));
          return;
        }
        const chunks = [];
        let bytes = 0;
        response.on('data', chunk => {
          bytes += chunk.length;
          if (bytes > 1024 * 1024) request.destroy(new Error('手机响应过大。'));
          else chunks.push(chunk);
        });
        response.on('error', reject);
        response.on('end', () => {
          try {
            const message = JSON.parse(Buffer.concat(chunks).toString('utf8'));
            if (message.jsonrpc !== '2.0' || message.id !== id) throw new Error('手机返回了无效的响应。');
            if (message.error) throw new Error(message.error.message);
            resolve(message.result);
          } catch (error) {
            reject(error);
          }
        });
      });
      this.requests.add(request);
      const deadline = setTimeout(() => request.destroy(new Error('手机连接超时。')), timeout);
      request.on('close', () => {
        clearTimeout(deadline);
        this.requests.delete(request);
      });
      request.on('error', error => {
        if (certificateErrors.has(error.code)) {
          reject(new Error('无法验证手机身份，请从手机重新复制服务地址。'));
        } else if (error.code) {
          reject(new Error('连不上手机，请检查同一网络和手机服务是否已开启。'));
        } else {
          reject(error);
        }
      });
      request.end(body);
    });
  }

  async initialize() {
    await this.loadAuthority();
    const result = await this.request('initialize', {
      protocolVersion: version,
      capabilities: {},
      clientInfo: { name: 'Bandu Desktop', version: '0.1.0' },
    });
    if (result?.serverInfo?.name !== 'bandu' || !supportedVersions.has(result.protocolVersion)) {
      throw new Error('这个地址没有提供兼容的伴读服务。');
    }
    this.protocolVersion = result.protocolVersion;
    await this.request('notifications/initialized', undefined, true);
  }

  async tool(name, args = {}) {
    const result = await this.request('tools/call', { name, arguments: args });
    const text = result?.content?.find(item => item.type === 'text')?.text;
    if (result?.isError) throw new Error(text || '手机无法完成这次操作。');
    if (typeof text !== 'string') throw new Error('手机返回的书籍数据无法读取。');
    return JSON.parse(text);
  }

  async pageAll(name, key, args = {}) {
    const items = [];
    let offset = 0;
    while (offset !== null) {
      const page = await this.tool(name, { ...args, offset, limit: 50 });
      const next = page.next_offset;
      if (!Array.isArray(page[key]) || (next !== null && (!Number.isInteger(next) || next <= offset || next > 20000))) {
        throw new Error('手机返回了异常的分页数据。');
      }
      items.push(...page[key]);
      offset = next;
    }
    return items;
  }

  async shelf() {
    const [books, position] = await Promise.all([
      this.pageAll('list_books', 'books'),
      this.tool('get_reading_context'),
    ]);
    return { books, position, address: this.url.host };
  }

  async book(id) {
    const book_id = id;
    const [toc, position] = await Promise.all([
      this.pageAll('get_book_outline', 'items', { book_id }),
      this.tool('get_reading_context', { book_id }),
    ]);
    return { toc, position };
  }

  close() {
    for (const request of this.requests) request.destroy(new Error('手机连接已断开。'));
    this.password = '';
  }
}

module.exports = { Phone };
