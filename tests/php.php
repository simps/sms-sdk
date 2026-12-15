<?php

declare(strict_types=1);

use Simps\Sms\Client;
use Simps\Sms\SmsException;

require __DIR__ . '/../php/src/Client.php';
require __DIR__ . '/../php/src/SmsException.php';

function check(bool $condition): void
{
    if (!$condition) {
        throw new RuntimeException('Contract assertion failed');
    }
}

function client(string $case): Client
{
    $baseUrl = getenv('SMS_TEST_URL');
    check(is_string($baseUrl) && str_starts_with($baseUrl, 'http://127.0.0.1:'));
    return new Client('001234', 'test-password', $baseUrl, $case === 'timeout' ? 200 : 5000,
        static function ($method, $target, $body) use ($case) {
            if ($case === 'auth') {
                throw new RuntimeException('secret');
            }
            return ['X-Test-Case' => $case, 'X-Test-Signature' => hash('sha256', "$method\n$target\n$body")];
        }
    );
}

function single(string $case): array
{
    return client($case)->sendSingle('15500000001', " 验证码 123 +&/?!'()*~% ", '001', 'u-1', '007');
}

function batch(string $case): array
{
    return client($case)->sendBatch(['15500000001', '15500000002'], 'hello', '0');
}

function fails(string $kind, callable $call): SmsException
{
    try {
        $call();
    } catch (SmsException $e) {
        check($e->kind === $kind && !str_contains($e->getMessage(), 'secret'));
        return $e;
    }
    throw new RuntimeException("Expected $kind");
}

$cases = json_decode(file_get_contents(__DIR__ . '/../go/testdata/parsers.json'), true, flags: JSON_THROW_ON_ERROR);
foreach ($cases as $case) {
    $parse = $case['type'] === 'reports' ? Client::parseReports(...) : Client::parseReplies(...);
    if (isset($case['error'])) {
        $e = fails('protocol', fn () => $parse($case['text']));
        check($e->body === $case['text'] && str_ends_with($e->getMessage(), (string) $case['error']));
    } else {
        check($parse($case['text']) === $case['records']);
    }
}
if (in_array('--parsers', $argv, true)) {
    exit(0);
}

check(single('single')['msg_id'] === '17');
check(batch('batch')['msg_id'] === '018');
check(batch('batch-array')['failed_data'] === []);
$plain = new Client('001234', 'test-password', getenv('SMS_TEST_URL'));
check($plain->sendBatch(array_fill(0, 10000, '15500000001'), 'hello')['msg_id'] === '9007199254740993');
$reports = client('reports')->getReports();
check($reports['hash'] === 'abc' && str_ends_with($reports['data'], ',extra'));
check($reports['records'][0]['price'] === '0.20' && $reports['records'][1]['status'] === 'FAILED');
$replies = client('replies')->getReplies()['records'];
check($replies[0]['content'] === '退订 +,|' && $replies[1]['msg_id'] === '18');
check(client('empty')->getReports()['records'] === []);
check(client('balance')->getBalance()['data']['balance'] === '99999.80');

$partial = fails('batch', fn () => batch('partial'));
check($partial->response['msg_id'] === '20' && $partial->response['failed_data']['15500000002'] === 'WL:CWHM');
$blocked = fails('business', fn () => single('blocked'));
check($blocked->getCode() === -1 && $blocked->response['data'] === 'WL:NMLJ');
check(fails('http', fn () => single('redirect'))->status === 307);
check(fails('http', fn () => client('http')->getBalance())->status === 503);
fails('protocol', fn () => client('html')->getBalance());
fails('protocol', fn () => client('no-code')->getBalance());
check(fails('protocol', fn () => client('bad-row')->getReplies())->response['data'] === 'partial,row');
fails('protocol', fn () => client('bad-encoding')->getReplies());
fails('transport', fn () => client('disconnect')->getReports());
fails('transport', fn () => single('timeout'));
fails('auth', fn () => client('auth')->getBalance());
foreach ([[], ['1,2'], array_fill(0, 10001, '1'), ['']] as $mobiles) {
    fails('validation', fn () => client('invalid')->sendBatch($mobiles, 'hello'));
}
