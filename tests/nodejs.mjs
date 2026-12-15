import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { Client, SmsError, parseReports, parseReplies } from '../nodejs/index.js';

const cases = JSON.parse(readFileSync(new URL('../go/testdata/parsers.json', import.meta.url), 'utf8'));
for (const { type, text, records, error } of cases) {
  const parse = type === 'reports' ? parseReports : parseReplies;
  if (error) {
    assert.throws(() => parse(text), err => err instanceof SmsError && err.kind === 'protocol' &&
      err.body === text && err.message.endsWith(String(error)));
  } else {
    assert.deepEqual(parse(text), records);
  }
}
if (process.argv.includes('--parsers')) process.exit(0);

const baseUrl = process.env.SMS_TEST_URL;
assert.match(baseUrl ?? '', /^http:\/\/127\.0\.0\.1:\d+\/v1\/$/);

function client(name) {
  return new Client({
    spId: '001234', password: 'test-password', baseUrl,
    timeoutMs: name === 'timeout' ? 200 : 5000,
    gatewayAuth(method, target, body) {
      if (name === 'auth') throw new Error('secret');
      const digest = createHash('sha256').update([method, target, body].join('\n')).digest('hex');
      return { 'X-Test-Case': name, 'X-Test-Signature': digest };
    },
  });
}

const single = name => client(name).sendSingle('15500000001', " 验证码 123 +&/?!'()*~% ", {
  ext: '001', uuid: 'u-1', replyId: '007',
});
const batch = name => client(name).sendBatch(['15500000001', '15500000002'], 'hello', { ext: '0' });

async function fails(kind, promise) {
  try {
    await promise;
  } catch (err) {
    assert(err instanceof SmsError);
    assert.equal(err.kind, kind);
    assert(!err.message.includes('secret'));
    return err;
  }
  assert.fail('Expected ' + kind);
}

assert.equal((await single('single')).msg_id, '17');
assert.equal((await batch('batch')).msg_id, '018');
assert.deepEqual((await batch('batch-array')).failed_data, {});
const plain = new Client({ spId: '001234', password: 'test-password', baseUrl });
assert.equal((await plain.sendBatch(Array(10000).fill('15500000001'), 'hello')).msg_id, '9007199254740993');
const reports = await client('reports').getReports();
assert.equal(reports.hash, 'abc');
assert(reports.data.endsWith(',extra'));
assert.equal(reports.records[0].price, '0.20');
assert.equal(reports.records[1].status, 'FAILED');
const replies = (await client('replies').getReplies()).records;
assert.equal(replies[0].content, '退订 +,|');
assert.equal(replies[1].msg_id, '18');
assert.deepEqual((await client('empty').getReports()).records, []);
assert.equal((await client('balance').getBalance()).data.balance, '99999.80');

const partial = await fails('batch', batch('partial'));
assert.equal(partial.response.msg_id, '20');
assert.equal(partial.response.failed_data['15500000002'], 'WL:CWHM');
const blocked = await fails('business', single('blocked'));
assert.equal(blocked.code, -1);
assert.equal(blocked.response.data, 'WL:NMLJ');
assert.equal((await fails('http', single('redirect'))).status, 307);
assert.equal((await fails('http', client('http').getBalance())).status, 503);
await fails('protocol', client('html').getBalance());
await fails('protocol', client('no-code').getBalance());
assert.equal((await fails('protocol', client('bad-row').getReplies())).response.data, 'partial,row');
await fails('protocol', client('bad-encoding').getReplies());
await fails('transport', client('disconnect').getReports());
await fails('transport', single('timeout'));
await fails('auth', client('auth').getBalance());
for (const mobiles of [[], ['1,2'], Array(10001).fill('1'), ['']]) {
  await fails('validation', client('invalid').sendBatch(mobiles, 'hello'));
}
