'use strict';

const http = require('node:http');
const https = require('node:https');
const { createHmac } = require('node:crypto');

const BASE_URL = 'https://api.simps.io/v1';
const REPORT = ['ext', 'msg_id', 'mobile', 'status', 'time', 'price'];
const REPLY = ['content', 'mobile', 'msg_id', 'ext', 'time'];
const TIME = /^(?:\d{14}|\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2})$/;

class SmsError extends Error {
  constructor(kind, message, status = 0, response = null, body = '') {
    super(message);
    this.name = 'SmsError';
    this.kind = kind;
    this.status = status;
    this.code = response?.code;
    this.response = response;
    this.body = body;
  }
}

function check(value, field) {
  if (typeof value !== 'string' || !value.trim()) {
    throw new SmsError('validation', field + ' must be a non-empty string');
  }
}

function checkMobile(mobile) {
  check(mobile, 'mobile');
  if (mobile.includes(',')) throw new SmsError('validation', 'Expected one mobile per entry');
}

function encode(value) {
  return encodeURIComponent(value).replace(/[!'()*]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase());
}

function signature(method, params, password) {
  const query = Object.keys(params).sort().map(k => encode(k) + '=' + encode(params[k])).join('&');
  const hex = createHmac('sha1', password).update(method + '&%2F&' + query).digest('hex');
  return Buffer.from(hex).toString('base64');
}

// One fresh connection per call. Following a redirect could send or consume a message twice.
function request(url, method, target, body, headers, timeout) {
  const transport = url.protocol === 'https:' ? https : http;
  return new Promise((resolve, reject) => {
    const req = transport.request(url, {
      method, path: target, headers, agent: false, signal: AbortSignal.timeout(timeout),
    }, async res => {
      try {
        const chunks = [];
        for await (const chunk of res) chunks.push(chunk);
        resolve({ status: res.statusCode, raw: Buffer.concat(chunks) });
      } catch (error) {
        reject(error);
      }
    });
    req.on('error', reject);
    req.end(body || undefined);
  });
}

function parseRows(text, fields) {
  if (typeof text !== 'string') throw new SmsError('protocol', 'Expected SMS text');
  const data = text.replace(/^[\r\n]+|[\r\n]+$/g, '');
  if (!data) return [];
  return data.split('|').map((row, index) => {
    const invalid = () => new SmsError('protocol', 'Invalid SMS record ' + (index + 1), 0, null, text);
    const values = row.split(',');
    let replyId;
    if (fields === REPORT) {
      if (values.length < 6 || values.slice(1, 6).includes('') || !TIME.test(values[4])) throw invalid();
    } else {
      if (![4, 5].includes(values.length) || !values[1]) throw invalid();
      // Two-way callbacks append reply_id after the timestamp.
      if (values.length === 5 && !TIME.test(values[4]) && /^\d+$/.test(values[4])) {
        replyId = values.pop();
      }
      if (values.length === 4) values.splice(2, 0, '');
      if (!TIME.test(values[4])) throw invalid();
      try {
        values[0] = decodeURIComponent(values[0].replace(/\+/g, ' '));
      } catch {
        throw invalid();
      }
    }
    const record = Object.fromEntries(fields.map((key, i) => [key, values[i]]));
    if (replyId !== undefined) record.reply_id = replyId;
    return record;
  });
}

function parseReports(text) {
  return parseRows(text, REPORT);
}

function parseReplies(text) {
  return parseRows(text, REPLY);
}

function parse(endpoint, status, raw) {
  let result = null;
  try {
    const text = new TextDecoder('utf-8', { fatal: true }).decode(raw);
    result = JSON.parse(text, (key, value, context) => {
      if (key === 'msg_id' && typeof value === 'number' && Number.isInteger(value)) {
        // Node 22+ exposes the original token even for IDs outside JS's safe range.
        return context?.source ?? (Number.isSafeInteger(value) ? String(value) : null);
      }
      return value;
    });
  } catch {
    // Non-JSON HTTP errors are still HTTP errors.
  }
  if (!result || typeof result !== 'object' || Array.isArray(result)) result = null;
  const error = (kind, msg) => new SmsError(kind, msg, status, result, raw.toString());
  if (status < 200 || status >= 300) throw error('http', 'HTTP ' + status);
  const code = result?.code;
  if (!Number.isSafeInteger(code) && !(typeof code === 'string' && /^(0|-?[1-9][0-9]*)$/.test(code))) {
    throw error('protocol', 'Invalid SMS response code');
  }
  if (code !== 0 && code !== '0') throw error('business', result.msg || 'SMS error ' + code);

  const invalid = () => error('protocol', 'Invalid SMS response data');
  if (endpoint === 'send-sms-single' || endpoint === 'send-sms-batch') {
    if (typeof result.msg_id !== 'string' || !result.msg_id) throw invalid();
    if (endpoint === 'send-sms-batch') {
      const failed = result.failed_data;
      if (Array.isArray(failed) && !failed.length) result.failed_data = {};
      else if (!failed || typeof failed !== 'object' || Array.isArray(failed)) throw invalid();
      if (Object.keys(result.failed_data).length) throw error('batch', 'One or more recipients failed');
    }
  } else if (endpoint === 'balance') {
    if (typeof result.data?.balance !== 'string' || !result.data.balance) throw invalid();
  } else {
    try {
      result.records = endpoint === 'report' ? parseReports(result.data) : parseReplies(result.data);
    } catch (err) {
      if (err instanceof SmsError) throw error(err.kind, err.message);
      throw err;
    }
  }
  return result;
}

class Client {
  #url;
  #spId;
  #password;
  #timeout;
  #gatewayAuth;

  constructor({ spId, password, baseUrl = BASE_URL, timeoutMs = 10000, gatewayAuth } = {}) {
    check(spId, 'spId');
    check(password, 'password');
    try {
      this.#url = new URL(baseUrl);
    } catch {
      throw new SmsError('validation', 'Invalid baseUrl');
    }
    const { protocol, username, password: pass, search, hash } = this.#url;
    if (!['http:', 'https:'].includes(protocol) || username || pass || search || hash) {
      throw new SmsError('validation', 'Invalid baseUrl');
    }
    if (!Number.isSafeInteger(timeoutMs) || timeoutMs <= 0 || timeoutMs > 2147483647) {
      throw new SmsError('validation', 'Invalid timeoutMs');
    }
    this.#timeout = timeoutMs;
    this.#spId = spId;
    this.#password = password;
    this.#gatewayAuth = gatewayAuth;
  }

  async sendSingle(mobile, content, { ext, uuid, replyId } = {}) {
    checkMobile(mobile);
    return this.#send('send-sms-single', content, { mobile, ext, uuid, reply_id: replyId });
  }

  async sendBatch(mobiles, content, { ext } = {}) {
    if (!Array.isArray(mobiles) || !mobiles.length || mobiles.length > 10000) {
      throw new SmsError('validation', 'Expected 1 to 10000 mobiles');
    }
    for (const mobile of mobiles) checkMobile(mobile);
    return this.#send('send-sms-batch', content, { mobiles: mobiles.join(','), ext });
  }

  getReports() { return this.#request('report'); }
  getReplies() { return this.#request('get-reply'); }
  getBalance() { return this.#request('balance'); }

  #send(endpoint, content, params) {
    check(content, 'content');
    params.content = content.replace(/^[ \t\n\r\0\v]+|[ \t\n\r\0\v]+$/g, '');
    if (!params.content) throw new SmsError('validation', 'Empty content');
    for (const [key, value] of Object.entries(params)) {
      if (value === undefined || value === '') delete params[key];
      else check(value, key);
    }
    return this.#request(endpoint, params);
  }

  async #request(endpoint, fields) {
    const method = fields ? 'POST' : 'GET';
    const params = { sp_id: this.#spId, ...fields };
    const headers = { Accept: 'application/json' };
    let target = this.#url.pathname.replace(/\/+$/, '') + '/' + endpoint;
    let body = '';
    try {
      params.signature = signature(method, params, this.#password);
      if (fields) {
        body = JSON.stringify(params);
        headers['Content-Type'] = 'application/json';
      } else {
        target += '?' + new URLSearchParams(params);
      }
    } catch {
      throw new SmsError('validation', 'Invalid request parameters');
    }
    if (this.#gatewayAuth) {
      try {
        Object.assign(headers, await this.#gatewayAuth(method, target, body));
      } catch {
        throw new SmsError('auth', 'Gateway authentication failed');
      }
    }
    let response;
    try {
      response = await request(this.#url, method, target, body, headers, this.#timeout);
    } catch {
      throw new SmsError('transport', 'SMS request failed');
    }
    return parse(endpoint, response.status, response.raw);
  }
}

exports.Client = Client;
exports.SmsError = SmsError;
exports.parseReports = parseReports;
exports.parseReplies = parseReplies;
